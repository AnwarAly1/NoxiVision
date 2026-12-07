import Foundation

// A port of the parts of kotlinx.serialization JSON 1.13.0 that Android's codecs use, so that every body
// is accepted or refused exactly as on Android: the lexer (`AbstractJsonLexer`, `StringJsonLexer`), the
// tree reader behind `parseToJsonElement` (`JsonTreeReader`), the streaming object and list decoding
// behind `decodeFromString` (`StreamingJsonDecoder`), and string quoting (`printQuoted`). Default
// configuration: not lenient, no trailing commas, no comments, nesting limit 400. Strings are handled as
// UTF-16 code units, as on the JVM; an unpaired surrogate (from a `\uD800` escape) becomes U+FFFD when
// the result is turned into a Swift string.

struct KxJsonError: Error, Equatable {
    var message: String
}

/// A JSON tree (Kotlin `JsonElement`). Object members keep their first position; a repeated key keeps
/// the last value (Kotlin `LinkedHashMap`).
enum KxJsonElement: Equatable {
    case object(KxJsonObject)
    case array([KxJsonElement])
    /// `content` as written (quoted strings unescaped); `isString` for quoted ones. Unquoted literals
    /// are not checked: `abc` is a literal as well as `12`.
    case literal(content: String, isString: Bool)
    case null
}

/// Keys are compared code unit by code unit, as in Kotlin (Swift's `String ==` would treat canonically
/// equivalent keys as one).
struct KxJsonObject: Equatable {
    private(set) var keys: [[UInt16]] = []
    private var values: [[UInt16]: KxJsonElement] = [:]

    subscript(key: String) -> KxJsonElement? {
        values[Array(key.utf16)]
    }

    mutating func put(_ key: [UInt16], _ value: KxJsonElement) {
        if values.updateValue(value, forKey: key) == nil { keys.append(key) }
    }
}

enum KxToken {
    static let other: UInt8 = 0
    static let string: UInt8 = 1
    static let stringEsc: UInt8 = 2
    static let whitespace: UInt8 = 3
    static let comma: UInt8 = 4
    static let colon: UInt8 = 5
    static let beginObj: UInt8 = 6
    static let endObj: UInt8 = 7
    static let beginList: UInt8 = 8
    static let endList: UInt8 = 9
    static let eof: UInt8 = 10
    static let invalid: UInt8 = 127

    /// `charToTokenClass`.
    static func of(_ c: UInt16) -> UInt8 {
        if c >= 0x7e { return other }
        switch c {
        case 0x09, 0x0a, 0x0d, 0x20: return whitespace
        case 0x00...0x20: return invalid
        case 0x2c: return comma
        case 0x3a: return colon
        case 0x7b: return beginObj
        case 0x7d: return endObj
        case 0x5b: return beginList
        case 0x5d: return endList
        case 0x22: return string
        case 0x5c: return stringEsc
        default: return other
        }
    }
}

private let quote: UInt16 = 0x22
private let backslash: UInt16 = 0x5c

/// `StringJsonLexer` with the default configuration. Positions are UTF-16 offsets; -1 marks EOF, as in Kotlin.
final class KxLexer {
    let source: [UInt16]
    var currentPosition = 0
    private var peekedString: [UInt16]?
    private var escapedString: [UInt16] = []

    init(_ text: String) {
        source = Array(text.utf16)
    }

    private var length: Int { source.count }

    private func isWs(_ c: UInt16) -> Bool { c == 0x20 || c == 0x0a || c == 0x0d || c == 0x09 }

    func fail(_ message: String) -> KxJsonError { KxJsonError(message: message) }

    func prefetchOrEof(_ position: Int) -> Int { position < length ? position : -1 }

    func peekNextToken() -> UInt8 {
        var cpos = currentPosition
        while true {
            cpos = prefetchOrEof(cpos)
            if cpos == -1 { break }
            let ch = source[cpos]
            if isWs(ch) {
                cpos += 1
                continue
            }
            currentPosition = cpos
            return KxToken.of(ch)
        }
        currentPosition = cpos
        return KxToken.eof
    }

    func consumeNextToken() -> UInt8 {
        var cpos = currentPosition
        while cpos != -1 && cpos < length {
            let c = source[cpos]
            cpos += 1
            if isWs(c) { continue }
            currentPosition = cpos
            return KxToken.of(c)
        }
        currentPosition = length
        return KxToken.eof
    }

    func consumeNextToken(_ expected: UInt8) throws {
        if consumeNextToken() != expected { throw fail("unexpected token") }
    }

    func consumeNextToken(char expected: UInt16) throws {
        if currentPosition == -1 { throw fail("unexpected token") }
        var cpos = currentPosition
        while cpos < length {
            let c = source[cpos]
            cpos += 1
            if isWs(c) { continue }
            currentPosition = cpos
            if c == expected { return }
            throw fail("unexpected token")
        }
        currentPosition = -1
        throw fail("unexpected EOF")
    }

    func canConsumeValue() -> Bool {
        var current = currentPosition
        if current == -1 { return false }
        while current < length {
            let c = source[current]
            if isWs(c) {
                current += 1
                continue
            }
            currentPosition = current
            return c != 0x7d && c != 0x5d && c != 0x3a && c != 0x2c
        }
        currentPosition = current
        return false
    }

    func skipWhitespaces() -> Int {
        var current = currentPosition
        if current == -1 { return current }
        while current < length, isWs(source[current]) { current += 1 }
        currentPosition = current
        return current
    }

    func tryConsumeComma() -> Bool {
        let current = skipWhitespaces()
        if current >= length || current == -1 { return false }
        if source[current] == 0x2c {
            currentPosition += 1
            return true
        }
        return false
    }

    func tryConsumeNull() -> Bool {
        var current = skipWhitespaces()
        current = prefetchOrEof(current)
        let len = length - current
        if len < 4 || current == -1 { return false }
        let null: [UInt16] = [0x6e, 0x75, 0x6c, 0x6c]
        for i in 0..<4 where null[i] != source[current + i] { return false }
        if len > 4 && KxToken.of(source[current + 4]) == KxToken.other { return false }
        currentPosition = current + 4
        return true
    }

    func expectEof() throws {
        if consumeNextToken() != KxToken.eof { throw fail("Expected EOF") }
    }

    // MARK: Strings

    func consumeString() throws -> [UInt16] {
        if let peeked = peekedString {
            peekedString = nil
            return peeked
        }
        return try consumeKeyString()
    }

    func consumeKeyString() throws -> [UInt16] {
        try consumeNextToken(char: quote)
        let current = currentPosition
        guard let closingQuote = source[current...].firstIndex(of: quote) else {
            _ = try consumeStringLenient()
            throw fail("Expected quotation mark")
        }
        for i in current..<closingQuote where source[i] == backslash {
            return try consumeString(startPosition: currentPosition, current: i)
        }
        currentPosition = closingQuote + 1
        return Array(source[current..<closingQuote])
    }

    private func consumeString(startPosition: Int, current: Int) throws -> [UInt16] {
        var currentPosition = current
        var lastPosition = startPosition
        var char = source[currentPosition]
        var usedAppend = false
        while char != quote {
            if char == backslash {
                usedAppend = true
                currentPosition = prefetchOrEof(try appendEscape(lastPosition, currentPosition))
                if currentPosition == -1 { throw fail("Unexpected EOF") }
                lastPosition = currentPosition
            } else {
                currentPosition += 1
                if currentPosition >= length {
                    throw fail("Unexpected EOF")
                }
            }
            char = source[currentPosition]
        }
        let string = usedAppend ? decodedString(lastPosition, currentPosition) : Array(source[lastPosition..<currentPosition])
        self.currentPosition = currentPosition + 1
        return string
    }

    private func appendEscape(_ lastPosition: Int, _ current: Int) throws -> Int {
        escapedString.append(contentsOf: source[lastPosition..<current])
        return try appendEsc(current + 1)
    }

    private func decodedString(_ lastPosition: Int, _ currentPosition: Int) -> [UInt16] {
        escapedString.append(contentsOf: source[lastPosition..<currentPosition])
        let result = escapedString
        escapedString.removeAll()
        return result
    }

    private func appendEsc(_ startPosition: Int) throws -> Int {
        var currentPosition = prefetchOrEof(startPosition)
        if currentPosition == -1 { throw fail("Expected escape sequence to continue, got EOF") }
        let currentChar = source[currentPosition]
        currentPosition += 1
        if currentChar == 0x75 { // u
            return try appendHex(currentPosition)
        }
        let c: UInt16
        switch currentChar {
        case 0x62: c = 0x08 // b
        case 0x74: c = 0x09 // t
        case 0x6e: c = 0x0a // n
        case 0x66: c = 0x0c // f
        case 0x72: c = 0x0d // r
        case 0x2f, 0x22, 0x5c: c = currentChar // / " \
        default: throw fail("Invalid escaped char")
        }
        escapedString.append(c)
        return currentPosition
    }

    private func appendHex(_ startPos: Int) throws -> Int {
        if startPos + 4 >= length { throw fail("Unexpected EOF during unicode escape") }
        var value: UInt16 = 0
        for i in 0..<4 {
            value = (value << 4) + UInt16(try hexValue(source[startPos + i]))
        }
        escapedString.append(value)
        return startPos + 4
    }

    private func hexValue(_ c: UInt16) throws -> Int {
        switch c {
        case 0x30...0x39: return Int(c) - 0x30
        case 0x61...0x66: return Int(c) - 0x61 + 10
        case 0x41...0x46: return Int(c) - 0x41 + 10
        default: throw fail("Invalid toHexChar char in unicode escape")
        }
    }

    func consumeStringLenient() throws -> [UInt16] {
        if let peeked = peekedString {
            peekedString = nil
            return peeked
        }
        var current = skipWhitespaces()
        if current >= length || current == -1 { throw fail("EOF") }
        let token = KxToken.of(source[current])
        if token == KxToken.string { return try consumeString() }
        if token != KxToken.other { throw fail("Expected beginning of the string") }
        while KxToken.of(source[current]) == KxToken.other {
            current += 1
            if current >= length {
                let result = Array(source[currentPosition..<current])
                currentPosition = current
                return result
            }
        }
        let result = Array(source[currentPosition..<current])
        currentPosition = current
        return result
    }

    // MARK: Primitives

    /// `consumeNumericLiteral`, with Kotlin's `Long` arithmetic (which wraps on overflow). A quoted
    /// number that runs to the end of the input (`"42`) makes Kotlin throw an index exception that
    /// escapes Android's codecs; here it is an ordinary decoding error.
    func consumeNumericLiteral() throws -> Int64 {
        var current = skipWhitespaces()
        current = prefetchOrEof(current)
        if current >= length || current == -1 { throw fail("EOF") }
        let hasQuotation: Bool
        if source[current] == quote {
            current += 1
            if current == length { throw fail("EOF") }
            hasQuotation = true
        } else {
            hasQuotation = false
        }
        var accumulator: Int64 = 0
        var exponentAccumulator: Int64 = 0
        var isNegative = false
        var isExponentPositive = false
        var hasExponent = false
        let start = current
        while current != length {
            let ch = source[current]
            if (ch == 0x65 || ch == 0x45) && !hasExponent { // e E
                if current == start { throw fail("Unexpected symbol in numeric literal") }
                isExponentPositive = true
                hasExponent = true
                current += 1
                continue
            }
            if ch == 0x2d && hasExponent { // -
                if current == start { throw fail("Unexpected symbol '-' in numeric literal") }
                isExponentPositive = false
                current += 1
                continue
            }
            if ch == 0x2b && hasExponent { // +
                if current == start { throw fail("Unexpected symbol '+' in numeric literal") }
                isExponentPositive = true
                current += 1
                continue
            }
            if ch == 0x2d {
                if current != start { throw fail("Unexpected symbol '-' in numeric literal") }
                isNegative = true
                current += 1
                continue
            }
            if KxToken.of(ch) != KxToken.other { break }
            current += 1
            let digit = Int64(ch) - 0x30
            if !(0...9).contains(digit) { throw fail("Unexpected symbol in numeric literal") }
            if hasExponent {
                exponentAccumulator = exponentAccumulator &* 10 &+ digit
                continue
            }
            accumulator = accumulator &* 10 &- digit
            if accumulator > 0 { throw fail("Numeric value overflow") }
        }
        if start == current || (isNegative && start == current - 1) {
            throw fail("Expected numeric literal")
        }
        if hasQuotation {
            if current >= length { throw fail("index out of bounds (Kotlin: StringIndexOutOfBoundsException)") }
            if source[current] != quote { throw fail("Expected closing quotation mark") }
            current += 1
        }
        currentPosition = current
        if hasExponent {
            let exponent = Double(exponentAccumulator)
            let scale = isExponentPositive ? pow(10.0, exponent) : pow(10.0, -exponent)
            let doubleAccumulator = Double(accumulator) * scale
            if doubleAccumulator > Double(Int64.max) || doubleAccumulator < Double(Int64.min) {
                throw fail("Numeric value overflow")
            }
            if doubleAccumulator.rounded(.down) != doubleAccumulator { throw fail("Can't convert to Long") }
            accumulator = Kt.toLong(doubleAccumulator)
        }
        if isNegative { return accumulator }
        if accumulator != Int64.min { return -accumulator }
        throw fail("Numeric value overflow")
    }

    /// `decodeInt`: a numeric literal within the range of Kotlin's `Int`.
    func consumeInt() throws -> Int {
        let value = try consumeNumericLiteral()
        guard value == Int64(Int32(truncatingIfNeeded: value)) else { throw fail("Failed to parse int") }
        return Int(value)
    }

    func consumeBooleanLenient() throws -> Bool {
        var current = skipWhitespaces()
        if current == length { throw fail("EOF") }
        let hasQuotation: Bool
        if current != -1 && source[current] == quote {
            current += 1
            hasQuotation = true
        } else {
            hasQuotation = false
        }
        let result = try consumeBoolean(current)
        if hasQuotation {
            if currentPosition == length { throw fail("EOF") }
            if source[currentPosition] != quote { throw fail("Expected closing quotation mark") }
            currentPosition += 1
        }
        return result
    }

    private func consumeBoolean(_ start: Int) throws -> Bool {
        var current = prefetchOrEof(start)
        if current >= length || current == -1 { throw fail("EOF") }
        let first = source[current] | 0x20
        current += 1
        switch first {
        case 0x74: // t
            try consumeBooleanLiteral([0x72, 0x75, 0x65], current)
            return true
        case 0x66: // f
            try consumeBooleanLiteral([0x61, 0x6c, 0x73, 0x65], current)
            return false
        default:
            throw fail("Expected valid boolean literal prefix")
        }
    }

    private func consumeBooleanLiteral(_ suffix: [UInt16], _ current: Int) throws {
        if length - current < suffix.count { throw fail("Unexpected end of boolean literal") }
        for i in suffix.indices where suffix[i] != source[current + i] | 0x20 {
            throw fail("Expected valid boolean literal prefix")
        }
        currentPosition = current + suffix.count
    }

    /// `decodeDouble`: a lenient string read as Java's `Double.parseDouble`, which must be finite.
    func consumeDouble() throws -> Double {
        let text = try consumeStringLenient()
        guard let value = JavaDouble.parse(text) else { throw fail("Failed to parse type 'double'") }
        guard value.isFinite else { throw fail("Unexpected special floating-point value") }
        return value
    }

    /// `skipElement(allowLenientStrings = false)`: an ignored value. A primitive must be a lenient string;
    /// inside an object or array any token is skipped as long as brackets match.
    func skipElement() throws {
        var tokenStack: [UInt8] = []
        var lastToken = peekNextToken()
        if lastToken != KxToken.beginList && lastToken != KxToken.beginObj {
            _ = try consumeStringLenient()
            return
        }
        while true {
            lastToken = peekNextToken()
            if lastToken == KxToken.string {
                _ = try consumeKeyString()
                continue
            }
            switch lastToken {
            case KxToken.beginList, KxToken.beginObj:
                tokenStack.append(lastToken)
            case KxToken.endList:
                if tokenStack.last != KxToken.beginList { throw fail("found ] instead of }") }
                tokenStack.removeLast()
            case KxToken.endObj:
                if tokenStack.last != KxToken.beginObj { throw fail("found } instead of ]") }
                tokenStack.removeLast()
            case KxToken.eof:
                throw fail("Unexpected end of input due to malformed JSON during ignoring unknown keys")
            default:
                break
            }
            _ = consumeNextToken()
            if tokenStack.isEmpty { return }
        }
    }
}

extension Array where Element == UInt16 {
    /// A Swift string; an unpaired surrogate becomes U+FFFD.
    var kxString: String { String(decoding: self, as: UTF16.self) }
}

// MARK: - Tree reader (`Json.parseToJsonElement`)

enum KxJsonTree {
    static let maxNestingDepth = 400

    static func parse(_ text: String) throws -> KxJsonElement {
        let lexer = KxLexer(text)
        var reader = Reader(lexer: lexer)
        let element = try reader.read()
        try lexer.expectEof()
        return element
    }

    private struct Reader {
        let lexer: KxLexer
        var stackDepth = -1

        mutating func read() throws -> KxJsonElement {
            switch lexer.peekNextToken() {
            case KxToken.string:
                return .literal(content: try lexer.consumeString().kxString, isString: true)
            case KxToken.other:
                let content = try lexer.consumeStringLenient().kxString
                return content == "null" ? .null : .literal(content: content, isString: false)
            case KxToken.beginObj:
                stackDepth += 1
                if stackDepth >= KxJsonTree.maxNestingDepth { throw lexer.fail("Json input is too nested") }
                let result = try readObject()
                stackDepth -= 1
                return result
            case KxToken.beginList:
                stackDepth += 1
                if stackDepth >= KxJsonTree.maxNestingDepth { throw lexer.fail("Json input is too nested") }
                let result = try readArray()
                stackDepth -= 1
                return result
            default:
                throw lexer.fail("Cannot read Json element")
            }
        }

        private mutating func readObject() throws -> KxJsonElement {
            var lastToken = lexer.consumeNextToken()
            if lastToken != KxToken.beginObj { throw lexer.fail("Expected start of the object") }
            if lexer.peekNextToken() == KxToken.comma { throw lexer.fail("Unexpected leading comma") }
            var result = KxJsonObject()
            while lexer.canConsumeValue() {
                let key = try lexer.consumeString()
                try lexer.consumeNextToken(KxToken.colon)
                let element = try read()
                result.put(key, element)
                lastToken = lexer.consumeNextToken()
                if lastToken == KxToken.comma { continue }
                if lastToken == KxToken.endObj { break }
                throw lexer.fail("Expected end of the object or comma")
            }
            if lastToken == KxToken.beginObj {
                try lexer.consumeNextToken(KxToken.endObj)
            } else if lastToken == KxToken.comma {
                throw lexer.fail("Trailing comma before the end of JSON object")
            }
            return .object(result)
        }

        private mutating func readArray() throws -> KxJsonElement {
            var lastToken = lexer.consumeNextToken()
            if lexer.peekNextToken() == KxToken.comma { throw lexer.fail("Unexpected leading comma") }
            var result: [KxJsonElement] = []
            while lexer.canConsumeValue() {
                result.append(try read())
                lastToken = lexer.consumeNextToken()
                if lastToken != KxToken.comma {
                    if lastToken != KxToken.endList { throw lexer.fail("Expected end of the array or comma") }
                    break
                }
            }
            if lastToken == KxToken.beginList {
                try lexer.consumeNextToken(KxToken.endList)
            } else if lastToken == KxToken.comma {
                throw lexer.fail("Trailing comma before the end of JSON array")
            }
            return .array(result)
        }
    }
}

// MARK: - Streaming decoding (`Json.decodeFromString` of a @Serializable class)

enum KxStreaming {
    /// Decodes the whole input as one value, then requires the end of the input.
    static func decode<T>(_ text: String, _ read: (KxLexer) throws -> T) throws -> T {
        let lexer = KxLexer(text)
        let value = try read(lexer)
        try lexer.expectEof()
        return value
    }

    /// One object with the given property names (`ignoreUnknownKeys = true`). `field` decodes the value
    /// of property `index`. Members need no comma between them, as in Kotlin's decoder.
    static func object(_ lexer: KxLexer, names: [String], field: (Int) throws -> Void) throws {
        let names = names.map { Array($0.utf16) }
        try lexer.consumeNextToken(char: 0x7b)
        if lexer.peekNextToken() == KxToken.comma { throw lexer.fail("Unexpected leading comma") }
        while true {
            var hasComma = lexer.tryConsumeComma()
            var index: Int?
            while lexer.canConsumeValue() {
                hasComma = false
                let key = try lexer.consumeKeyString()
                try lexer.consumeNextToken(char: 0x3a)
                if let known = names.firstIndex(of: key) {
                    index = known
                    break
                }
                try lexer.skipElement()
                hasComma = lexer.tryConsumeComma()
            }
            guard let index else {
                if hasComma { throw lexer.fail("Trailing comma before the end of JSON object") }
                break
            }
            try field(index)
        }
        if lexer.tryConsumeComma() { throw lexer.fail("Trailing comma") }
        try lexer.consumeNextToken(char: 0x7d)
    }

    /// One array; `element` decodes each element.
    static func list<T>(_ lexer: KxLexer, _ element: (KxLexer) throws -> T) throws -> [T] {
        try lexer.consumeNextToken(char: 0x5b)
        if lexer.peekNextToken() == KxToken.comma { throw lexer.fail("Unexpected leading comma") }
        var result: [T] = []
        var currentIndex = -1
        while true {
            let hasComma = lexer.tryConsumeComma()
            if lexer.canConsumeValue() {
                if currentIndex != -1 && !hasComma { throw lexer.fail("Expected end of the array or comma") }
                currentIndex += 1
                result.append(try element(lexer))
            } else {
                if hasComma { throw lexer.fail("Trailing comma before the end of JSON array") }
                break
            }
        }
        if lexer.tryConsumeComma() { throw lexer.fail("Trailing comma") }
        try lexer.consumeNextToken(char: 0x5d)
        return result
    }

    static func string(_ lexer: KxLexer) throws -> String {
        try lexer.consumeString().kxString
    }

    static func nullableString(_ lexer: KxLexer) throws -> String? {
        lexer.tryConsumeNull() ? nil : try lexer.consumeString().kxString
    }

    static func nullableInt(_ lexer: KxLexer) throws -> Int? {
        lexer.tryConsumeNull() ? nil : try lexer.consumeInt()
    }

    static func nullableBoolean(_ lexer: KxLexer) throws -> Bool? {
        lexer.tryConsumeNull() ? nil : try lexer.consumeBooleanLenient()
    }

    static func nullableDouble(_ lexer: KxLexer) throws -> Double? {
        lexer.tryConsumeNull() ? nil : try lexer.consumeDouble()
    }
}

// MARK: - Encoding

enum KxJsonWriter {
    /// `printQuoted`: quotes, backslashes and control characters escaped; nothing else (not `/`, not
    /// non-ASCII).
    static func quoted(_ value: String) -> String {
        var out = "\""
        for unit in value.unicodeScalars {
            switch unit.value {
            case 0x22: out += "\\\""
            case 0x5c: out += "\\\\"
            case 0x09: out += "\\t"
            case 0x08: out += "\\b"
            case 0x0a: out += "\\n"
            case 0x0d: out += "\\r"
            case 0x0c: out += "\\f"
            case 0x00...0x1f:
                let hex = String(unit.value, radix: 16)
                out += "\\u" + String(repeating: "0", count: 4 - hex.count) + hex
            default: out.unicodeScalars.append(unit)
            }
        }
        out += "\""
        return out
    }
}

// MARK: - Java's Double.parseDouble

enum JavaDouble {
    /// `java.lang.Double.parseDouble`: trims characters up to U+0020; accepts an optional sign, `NaN`,
    /// `Infinity`, decimal and hexadecimal (`0x1.8p1`) forms, and a trailing `f`, `F`, `d` or `D`.
    /// Nil where Java throws `NumberFormatException`.
    static func parse(_ text: [UInt16]) -> Double? {
        var start = 0
        var end = text.count
        while start < end, text[start] <= 0x20 { start += 1 }
        while end > start, text[end - 1] <= 0x20 { end -= 1 }
        let s = Array(text[start..<end])
        if s.isEmpty { return nil }
        var i = 0
        var negative = false
        if s[i] == 0x2b || s[i] == 0x2d {
            negative = s[i] == 0x2d
            i += 1
        }
        let rest = String(decoding: s[i...], as: UTF16.self)
        if rest == "NaN" { return .nan }
        if rest == "Infinity" { return negative ? -.infinity : .infinity }
        if i + 1 < s.count, s[i] == 0x30, s[i + 1] == 0x78 || s[i + 1] == 0x58 {
            return parseHex(s, from: i + 2, negative: negative)
        }
        var intDigits = ""
        var fracDigits = ""
        while i < s.count, isDigit(s[i]) {
            intDigits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
            i += 1
        }
        if i < s.count, s[i] == 0x2e {
            i += 1
            while i < s.count, isDigit(s[i]) {
                fracDigits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
                i += 1
            }
        }
        if intDigits.isEmpty && fracDigits.isEmpty { return nil }
        var exponent = ""
        if i < s.count, s[i] == 0x65 || s[i] == 0x45 {
            i += 1
            var sign = ""
            if i < s.count, s[i] == 0x2b || s[i] == 0x2d {
                sign = s[i] == 0x2d ? "-" : ""
                i += 1
            }
            var digits = ""
            while i < s.count, isDigit(s[i]) {
                digits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
                i += 1
            }
            if digits.isEmpty { return nil }
            exponent = "e" + sign + digits
        }
        if i < s.count, isSuffix(s[i]) { i += 1 }
        if i != s.count { return nil }
        let literal = (negative ? "-" : "") + (intDigits.isEmpty ? "0" : intDigits) + "." + (fracDigits.isEmpty ? "0" : fracDigits) + exponent
        return Double(literal)
    }

    private static func parseHex(_ s: [UInt16], from start: Int, negative: Bool) -> Double? {
        var i = start
        var intDigits = ""
        var fracDigits = ""
        while i < s.count, isHexDigit(s[i]) {
            intDigits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
            i += 1
        }
        if i < s.count, s[i] == 0x2e {
            i += 1
            while i < s.count, isHexDigit(s[i]) {
                fracDigits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
                i += 1
            }
        }
        if intDigits.isEmpty && fracDigits.isEmpty { return nil }
        guard i < s.count, s[i] == 0x70 || s[i] == 0x50 else { return nil } // p P: required
        i += 1
        var sign = ""
        if i < s.count, s[i] == 0x2b || s[i] == 0x2d {
            sign = s[i] == 0x2d ? "-" : ""
            i += 1
        }
        var digits = ""
        while i < s.count, isDigit(s[i]) {
            digits.unicodeScalars.append(Unicode.Scalar(UInt8(s[i])))
            i += 1
        }
        if digits.isEmpty { return nil }
        if i < s.count, isSuffix(s[i]) { i += 1 }
        if i != s.count { return nil }
        let literal = (negative ? "-" : "") + "0x" + (intDigits.isEmpty ? "0" : intDigits) + "." + (fracDigits.isEmpty ? "0" : fracDigits) + "p" + sign + digits
        return Double(literal)
    }

    private static func isDigit(_ c: UInt16) -> Bool { (0x30...0x39).contains(c) }

    private static func isHexDigit(_ c: UInt16) -> Bool {
        (0x30...0x39).contains(c) || (0x41...0x46).contains(c) || (0x61...0x66).contains(c)
    }

    private static func isSuffix(_ c: UInt16) -> Bool { c == 0x66 || c == 0x46 || c == 0x64 || c == 0x44 }
}
