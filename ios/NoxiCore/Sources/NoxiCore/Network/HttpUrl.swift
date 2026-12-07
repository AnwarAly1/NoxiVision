import Foundation

/// An `http` or `https` URL, built and printed exactly as OkHttp 5's `HttpUrl` does on Android: host
/// canonicalization (IPv6 compressed and bracketed, IPv4-mapped IPv6 as IPv4, IDNA mapping and Punycode
/// for international names), default ports left out, path segments percent-encoded, `.` and `..`
/// resolved. Two URLs are equal when their strings are.
public struct HttpUrl: Hashable, Sendable, CustomStringConvertible {
    /// `http` or `https`.
    public let scheme: String
    public let encodedUsername: String
    public let encodedPassword: String
    /// Canonical host: lower case, Punycode for international names, IPv6 without brackets.
    public let host: String
    /// Explicit or default (80, 443).
    public let port: Int
    /// Never empty; the last one is `""` when the path ends with `/`.
    public let encodedPathSegments: [String]
    public let encodedQuery: String?
    public let encodedFragment: String?
    /// The whole URL (Kotlin `toString()`).
    public let url: String

    public var description: String { url }

    public var isHttps: Bool { scheme == "https" }

    public var encodedPath: String { "/" + encodedPathSegments.joined(separator: "/") }

    /// The same URL with `ws` or `wss`, for a WebSocket client that wants those schemes (OkHttp makes
    /// the WebSocket handshake on the `http`/`https` URL itself).
    public var webSocketString: String {
        (isHttps ? "wss" : "ws") + url.dropFirst(scheme.count)
    }

    public static func == (lhs: HttpUrl, rhs: HttpUrl) -> Bool { lhs.url == rhs.url }

    public func hash(into hasher: inout Hasher) { hasher.combine(url) }

    /// 80 for `http`, 443 for `https`, else -1.
    public static func defaultPort(_ scheme: String) -> Int {
        switch scheme {
        case "http": return 80
        case "https": return 443
        default: return -1
        }
    }

    /// Kotlin `String.toHttpUrlOrNull()`: nil unless `string` is a well-formed `http` or `https` URL.
    public init?(_ string: String) {
        guard let builder = try? HttpUrlBuilder().parse(base: nil, input: string), let url = try? builder.build() else {
            return nil
        }
        self = url
    }

    /// Kotlin `HttpUrl.Builder().scheme(scheme).host(host).port(port).build()`: nil where OkHttp throws
    /// `IllegalArgumentException` (another scheme, an invalid host, a port outside 1...65535).
    public init?(scheme: String, host: String, port: Int) {
        var builder = HttpUrlBuilder()
        guard (try? builder.setScheme(scheme)) != nil,
              (try? builder.setHost(host)) != nil,
              (try? builder.setPort(port)) != nil,
              let url = try? builder.build() else { return nil }
        self = url
    }

    init(builder: HttpUrlBuilder, scheme: String, host: String, port: Int) {
        self.scheme = scheme
        self.encodedUsername = builder.encodedUsername
        self.encodedPassword = builder.encodedPassword
        self.host = host
        self.port = port
        self.encodedPathSegments = builder.encodedPathSegments
        self.encodedQuery = builder.encodedQueryNamesAndValues.map(HttpUrlBuilder.queryString)
        self.encodedFragment = builder.encodedFragment
        self.url = builder.toString()
    }

    /// The URL reached by following `link` from this one (Kotlin `resolve`), or nil when it is not a
    /// well-formed `http`/`https` URL.
    public func resolve(_ link: String) -> HttpUrl? {
        guard let builder = try? HttpUrlBuilder().parse(base: self, input: link) else { return nil }
        return try? builder.build()
    }

    /// Kotlin `newBuilder().addPathSegment(segment).build()`: `segment` is percent-encoded as needed;
    /// `.` adds nothing and `..` goes up one level.
    public func addingPathSegment(_ segment: String) -> HttpUrl {
        var builder = newBuilder()
        builder.push(Array(segment.unicodeScalars.map(\.value)), 0, segment.unicodeScalars.count, addTrailingSlash: false, alreadyEncoded: false)
        return try! builder.build()
    }

    /// Kotlin `newBuilder().addPathSegments(segments).build()`: split at `/` and `\`.
    public func addingPathSegments(_ segments: String) -> HttpUrl {
        var builder = newBuilder()
        builder.addPathSegments(Array(segments.unicodeScalars.map(\.value)), alreadyEncoded: false)
        return try! builder.build()
    }

    func newBuilder() -> HttpUrlBuilder {
        var result = HttpUrlBuilder()
        result.scheme = scheme
        result.encodedUsername = encodedUsername
        result.encodedPassword = encodedPassword
        result.host = host
        result.port = port != HttpUrl.defaultPort(scheme) ? port : -1
        result.encodedPathSegments = encodedPathSegments
        result.setEncodedQuery(encodedQuery)
        result.encodedFragment = encodedFragment
        return result
    }
}

struct HttpUrlError: Error {
    var message: String
}

/// OkHttp's `HttpUrl.Builder`, working on Unicode scalars (a Swift string has no unpaired surrogates).
struct HttpUrlBuilder {
    var scheme: String?
    var encodedUsername = ""
    var encodedPassword = ""
    var host: String?
    var port = -1
    var encodedPathSegments: [String] = [""]
    var encodedQueryNamesAndValues: [String?]?
    var encodedFragment: String?

    static let usernameEncodeSet = " \"':;<=>@[]^`{}|/\\?#"
    static let passwordEncodeSet = " \"':;<=>@[]^`{}|/\\?#"
    static let pathSegmentEncodeSet = " \"<>^`{}|/\\?#"
    static let queryEncodeSet = " \"'<>#"
    static let fragmentEncodeSet = ""

    mutating func setScheme(_ scheme: String) throws {
        if Kt.equalsIgnoreCase(scheme, "http") {
            self.scheme = "http"
        } else if Kt.equalsIgnoreCase(scheme, "https") {
            self.scheme = "https"
        } else {
            throw HttpUrlError(message: "unexpected scheme: \(scheme)")
        }
    }

    mutating func setHost(_ host: String) throws {
        let chars = Array(host.unicodeScalars.map(\.value))
        guard let canonical = HostCanonicalizer.toCanonicalHost(UrlText.percentDecode(chars, 0, chars.count, plusIsSpace: false)) else {
            throw HttpUrlError(message: "unexpected host: \(host)")
        }
        self.host = canonical
    }

    mutating func setPort(_ port: Int) throws {
        guard (1...65535).contains(port) else { throw HttpUrlError(message: "unexpected port: \(port)") }
        self.port = port
    }

    mutating func setEncodedQuery(_ encodedQuery: String?) {
        encodedQueryNamesAndValues = encodedQuery.map { query in
            let chars = Array(query.unicodeScalars.map(\.value))
            let canonical = UrlText.canonicalize(chars, 0, chars.count, encodeSet: HttpUrlBuilder.queryEncodeSet, alreadyEncoded: true, plusIsSpace: true)
            return HttpUrlBuilder.toQueryNamesAndValues(canonical)
        }
    }

    func build() throws -> HttpUrl {
        guard let scheme else { throw HttpUrlError(message: "scheme == null") }
        guard let host else { throw HttpUrlError(message: "host == null") }
        return HttpUrl(builder: self, scheme: scheme, host: host, port: effectivePort())
    }

    private func effectivePort() -> Int { port != -1 ? port : HttpUrl.defaultPort(scheme!) }

    func toString() -> String {
        var out = ""
        if let scheme {
            out += scheme + "://"
        } else {
            out += "//"
        }
        if !encodedUsername.isEmpty || !encodedPassword.isEmpty {
            out += encodedUsername
            if !encodedPassword.isEmpty { out += ":" + encodedPassword }
            out += "@"
        }
        if let host {
            out += host.contains(":") ? "[" + host + "]" : host
        }
        if port != -1 || scheme != nil {
            let effectivePort = effectivePort()
            if scheme == nil || effectivePort != HttpUrl.defaultPort(scheme!) {
                out += ":" + String(effectivePort)
            }
        }
        for segment in encodedPathSegments { out += "/" + segment }
        if let encodedQueryNamesAndValues {
            out += "?" + HttpUrlBuilder.queryString(encodedQueryNamesAndValues)
        }
        if let encodedFragment { out += "#" + encodedFragment }
        return out
    }

    static func queryString(_ namesAndValues: [String?]) -> String {
        var out = ""
        var i = 0
        while i < namesAndValues.count {
            if i > 0 { out += "&" }
            out += namesAndValues[i] ?? "null"
            if let value = namesAndValues[i + 1] { out += "=" + value }
            i += 2
        }
        return out
    }

    static func toQueryNamesAndValues(_ query: String) -> [String?] {
        let s = Array(query.unicodeScalars)
        var result: [String?] = []
        var pos = 0
        func text(_ from: Int, _ to: Int) -> String {
            var string = ""
            string.unicodeScalars.append(contentsOf: s[from..<to])
            return string
        }
        while pos <= s.count {
            let ampersand = s[pos...].firstIndex(of: "&") ?? s.count
            let equals = s[pos...].firstIndex(of: "=")
            if let equals, equals <= ampersand {
                result.append(text(pos, equals))
                result.append(text(equals + 1, ampersand))
            } else {
                result.append(text(pos, ampersand))
                result.append(nil)
            }
            pos = ampersand + 1
        }
        return result
    }

    // MARK: Parsing

    func parse(base: HttpUrl?, input text: String) throws -> HttpUrlBuilder {
        var builder = self
        try builder.parseInPlace(base: base, input: Array(text.unicodeScalars.map(\.value)))
        return builder
    }

    private mutating func parseInPlace(base: HttpUrl?, input: [UInt32]) throws {
        var pos = UrlText.indexOfFirstNonAsciiWhitespace(input, 0, input.count)
        let limit = UrlText.indexOfLastNonAsciiWhitespace(input, pos, input.count)

        // Scheme.
        let schemeDelimiterOffset = HttpUrlBuilder.schemeDelimiterOffset(input, pos, limit)
        if schemeDelimiterOffset != -1 {
            if UrlText.startsWithIgnoreCase(input, "https:", at: pos) {
                scheme = "https"
                pos += 6
            } else if UrlText.startsWithIgnoreCase(input, "http:", at: pos) {
                scheme = "http"
                pos += 5
            } else {
                throw HttpUrlError(message: "Expected URL scheme 'http' or 'https'")
            }
        } else if let base {
            scheme = base.scheme
        } else {
            throw HttpUrlError(message: "Expected URL scheme 'http' or 'https' but no scheme was found")
        }

        // Authority.
        var hasUsername = false
        var hasPassword = false
        let slashCount = HttpUrlBuilder.slashCount(input, pos, limit)
        if slashCount >= 2 || base == nil || base!.scheme != scheme {
            pos += slashCount
            authority: while true {
                let componentDelimiterOffset = UrlText.delimiterOffset(input, "@/\\?#", pos, limit)
                let c: UInt32? = componentDelimiterOffset != limit ? input[componentDelimiterOffset] : nil
                switch c {
                case 0x40: // @
                    if !hasPassword {
                        let passwordColonOffset = UrlText.delimiterOffset(input, ":", pos, componentDelimiterOffset)
                        let canonicalUsername = UrlText.canonicalize(input, pos, passwordColonOffset, encodeSet: HttpUrlBuilder.usernameEncodeSet, alreadyEncoded: true)
                        encodedUsername = hasUsername ? encodedUsername + "%40" + canonicalUsername : canonicalUsername
                        if passwordColonOffset != componentDelimiterOffset {
                            hasPassword = true
                            encodedPassword = UrlText.canonicalize(input, passwordColonOffset + 1, componentDelimiterOffset, encodeSet: HttpUrlBuilder.passwordEncodeSet, alreadyEncoded: true)
                        }
                        hasUsername = true
                    } else {
                        encodedPassword = encodedPassword + "%40" + UrlText.canonicalize(input, pos, componentDelimiterOffset, encodeSet: HttpUrlBuilder.passwordEncodeSet, alreadyEncoded: true)
                    }
                    pos = componentDelimiterOffset + 1
                case nil, 0x2f, 0x5c, 0x3f, 0x23: // end, / \ ? #
                    let portColonOffset = HttpUrlBuilder.portColonOffset(input, pos, componentDelimiterOffset)
                    host = HostCanonicalizer.toCanonicalHost(UrlText.percentDecode(input, pos, portColonOffset, plusIsSpace: false))
                    if portColonOffset + 1 < componentDelimiterOffset {
                        port = HttpUrlBuilder.parsePort(input, portColonOffset + 1, componentDelimiterOffset)
                        if port == -1 { throw HttpUrlError(message: "Invalid URL port") }
                    } else {
                        port = HttpUrl.defaultPort(scheme!)
                    }
                    if host == nil { throw HttpUrlError(message: "Invalid URL host") }
                    pos = componentDelimiterOffset
                    break authority
                default:
                    break
                }
            }
        } else {
            let base = base!
            encodedUsername = base.encodedUsername
            encodedPassword = base.encodedPassword
            host = base.host
            port = base.port
            encodedPathSegments = base.encodedPathSegments
            if pos == limit || input[pos] == 0x23 {
                setEncodedQuery(base.encodedQuery)
            }
        }

        // Path.
        let pathDelimiterOffset = UrlText.delimiterOffset(input, "?#", pos, limit)
        resolvePath(input, pos, pathDelimiterOffset)
        pos = pathDelimiterOffset

        // Query.
        if pos < limit && input[pos] == 0x3f {
            let queryDelimiterOffset = UrlText.delimiterOffset(input, "#", pos, limit)
            encodedQueryNamesAndValues = HttpUrlBuilder.toQueryNamesAndValues(
                UrlText.canonicalize(input, pos + 1, queryDelimiterOffset, encodeSet: HttpUrlBuilder.queryEncodeSet, alreadyEncoded: true, plusIsSpace: true)
            )
            pos = queryDelimiterOffset
        }

        // Fragment.
        if pos < limit && input[pos] == 0x23 {
            encodedFragment = UrlText.canonicalize(input, pos + 1, limit, encodeSet: HttpUrlBuilder.fragmentEncodeSet, alreadyEncoded: true, unicodeAllowed: true)
        }
    }

    private mutating func resolvePath(_ input: [UInt32], _ startPos: Int, _ limit: Int) {
        var pos = startPos
        if pos == limit { return }
        let c = input[pos]
        if c == 0x2f || c == 0x5c {
            encodedPathSegments = [""]
            pos += 1
        } else {
            encodedPathSegments[encodedPathSegments.count - 1] = ""
        }
        var i = pos
        while i < limit {
            let pathSegmentDelimiterOffset = UrlText.delimiterOffset(input, "/\\", i, limit)
            let segmentHasTrailingSlash = pathSegmentDelimiterOffset < limit
            push(input, i, pathSegmentDelimiterOffset, addTrailingSlash: segmentHasTrailingSlash, alreadyEncoded: true)
            i = pathSegmentDelimiterOffset
            if segmentHasTrailingSlash { i += 1 }
        }
    }

    mutating func addPathSegments(_ pathSegments: [UInt32], alreadyEncoded: Bool) {
        var offset = 0
        repeat {
            let segmentEnd = UrlText.delimiterOffset(pathSegments, "/\\", offset, pathSegments.count)
            let addTrailingSlash = segmentEnd < pathSegments.count
            push(pathSegments, offset, segmentEnd, addTrailingSlash: addTrailingSlash, alreadyEncoded: alreadyEncoded)
            offset = segmentEnd + 1
        } while offset <= pathSegments.count
    }

    mutating func push(_ input: [UInt32], _ pos: Int, _ limit: Int, addTrailingSlash: Bool, alreadyEncoded: Bool) {
        let segment = UrlText.canonicalize(input, pos, limit, encodeSet: HttpUrlBuilder.pathSegmentEncodeSet, alreadyEncoded: alreadyEncoded)
        if HttpUrlBuilder.isDot(segment) { return }
        if HttpUrlBuilder.isDotDot(segment) {
            pop()
            return
        }
        if encodedPathSegments[encodedPathSegments.count - 1].isEmpty {
            encodedPathSegments[encodedPathSegments.count - 1] = segment
        } else {
            encodedPathSegments.append(segment)
        }
        if addTrailingSlash { encodedPathSegments.append("") }
    }

    private mutating func pop() {
        let removed = encodedPathSegments.removeLast()
        if removed.isEmpty && !encodedPathSegments.isEmpty {
            encodedPathSegments[encodedPathSegments.count - 1] = ""
        } else {
            encodedPathSegments.append("")
        }
    }

    private static func isDot(_ input: String) -> Bool {
        input == "." || Kt.equalsIgnoreCase(input, "%2e")
    }

    private static func isDotDot(_ input: String) -> Bool {
        input == ".." || Kt.equalsIgnoreCase(input, "%2e.") || Kt.equalsIgnoreCase(input, ".%2e") || Kt.equalsIgnoreCase(input, "%2e%2e")
    }

    private static func schemeDelimiterOffset(_ input: [UInt32], _ pos: Int, _ limit: Int) -> Int {
        if limit - pos < 2 { return -1 }
        let c0 = input[pos]
        if !UrlText.isAsciiLetter(c0) { return -1 }
        var i = pos + 1
        while i < limit {
            let c = input[i]
            if UrlText.isAsciiLetter(c) || (0x30...0x39).contains(c) || c == 0x2b || c == 0x2d || c == 0x2e {
                i += 1
                continue
            }
            return c == 0x3a ? i : -1
        }
        return -1
    }

    private static func slashCount(_ input: [UInt32], _ pos: Int, _ limit: Int) -> Int {
        var count = 0
        var i = pos
        while i < limit, input[i] == 0x5c || input[i] == 0x2f {
            count += 1
            i += 1
        }
        return count
    }

    private static func portColonOffset(_ input: [UInt32], _ pos: Int, _ limit: Int) -> Int {
        var i = pos
        while i < limit {
            switch input[i] {
            case 0x5b: // [
                i += 1
                while i < limit {
                    if input[i] == 0x5d { break }
                    i += 1
                }
            case 0x3a:
                return i
            default:
                break
            }
            i += 1
        }
        return limit
    }

    private static func parsePort(_ input: [UInt32], _ pos: Int, _ limit: Int) -> Int {
        let portString = UrlText.canonicalize(input, pos, limit, encodeSet: "")
        guard let i = Kt.toIntOrNull(portString) else { return -1 }
        return (1...65535).contains(i) ? i : -1
    }
}

/// OkHttp's percent-encoding helpers (`-Url.kt`, `-UtilCommon.kt`).
enum UrlText {
    static func isAsciiLetter(_ c: UInt32) -> Bool { (0x61...0x7a).contains(c) || (0x41...0x5a).contains(c) }

    static func isAsciiWhitespace(_ c: UInt32) -> Bool { c == 0x09 || c == 0x0a || c == 0x0c || c == 0x0d || c == 0x20 }

    static func indexOfFirstNonAsciiWhitespace(_ s: [UInt32], _ start: Int, _ end: Int) -> Int {
        var i = start
        while i < end {
            if !isAsciiWhitespace(s[i]) { return i }
            i += 1
        }
        return end
    }

    static func indexOfLastNonAsciiWhitespace(_ s: [UInt32], _ start: Int, _ end: Int) -> Int {
        var i = end - 1
        while i >= start {
            if !isAsciiWhitespace(s[i]) { return i + 1 }
            i -= 1
        }
        return start
    }

    static func delimiterOffset(_ s: [UInt32], _ delimiters: String, _ start: Int, _ end: Int) -> Int {
        let set = Set(delimiters.unicodeScalars.map(\.value))
        var i = start
        while i < end {
            if set.contains(s[i]) { return i }
            i += 1
        }
        return end
    }

    static func startsWithIgnoreCase(_ s: [UInt32], _ prefix: String, at pos: Int) -> Bool {
        let p = Array(prefix.unicodeScalars.map(\.value))
        if pos + p.count > s.count { return false }
        for i in p.indices {
            let a = s[pos + i]
            let b = p[i]
            if a == b { continue }
            if isAsciiLetter(a) && (a | 0x20) == (b | 0x20) { continue }
            return false
        }
        return true
    }

    static func parseHexDigit(_ c: UInt32) -> Int {
        switch c {
        case 0x30...0x39: return Int(c) - 0x30
        case 0x61...0x66: return Int(c) - 0x61 + 10
        case 0x41...0x46: return Int(c) - 0x41 + 10
        default: return -1
        }
    }

    static func isPercentEncoded(_ s: [UInt32], _ pos: Int, _ limit: Int) -> Bool {
        pos + 2 < limit && s[pos] == 0x25 && parseHexDigit(s[pos + 1]) != -1 && parseHexDigit(s[pos + 2]) != -1
    }

    private static let hexDigits = Array("0123456789ABCDEF".unicodeScalars)

    /// `canonicalize`: percent-encodes control characters, DEL, non-ASCII (unless `unicodeAllowed`), the
    /// characters of `encodeSet`, and `%` unless already encoded; drops tabs and line breaks from
    /// already-encoded input.
    static func canonicalize(
        _ input: [UInt32],
        _ pos: Int,
        _ limit: Int,
        encodeSet: String,
        alreadyEncoded: Bool = false,
        strict: Bool = false,
        plusIsSpace: Bool = false,
        unicodeAllowed: Bool = false
    ) -> String {
        let set = Set(encodeSet.unicodeScalars.map { UInt16($0.value) })
        var out = String.UnicodeScalarView()
        var i = pos
        while i < limit {
            let codePoint = input[i]
            if alreadyEncoded && (codePoint == 0x09 || codePoint == 0x0a || codePoint == 0x0c || codePoint == 0x0d) {
                // Skipped.
            } else if codePoint == 0x2b && plusIsSpace {
                out.append(contentsOf: (alreadyEncoded ? "+" : "%2B").unicodeScalars)
            } else if codePoint < 0x20 || codePoint == 0x7f || (codePoint >= 0x80 && !unicodeAllowed) ||
                set.contains(UInt16(truncatingIfNeeded: codePoint)) ||
                (codePoint == 0x25 && (!alreadyEncoded || (strict && !isPercentEncoded(input, i, limit)))) {
                for byte in String(Unicode.Scalar(codePoint)!).utf8 {
                    out.append("%")
                    out.append(hexDigits[Int(byte >> 4)])
                    out.append(hexDigits[Int(byte & 0xf)])
                }
            } else {
                out.append(Unicode.Scalar(codePoint)!)
            }
            i += 1
        }
        return String(out)
    }

    /// `percentDecode`: `%XX` becomes that byte; the bytes are read as UTF-8 (malformed ones as U+FFFD).
    static func percentDecode(_ encoded: [UInt32], _ pos: Int, _ limit: Int, plusIsSpace: Bool) -> [UInt32] {
        var bytes: [UInt8] = []
        var i = pos
        while i < limit {
            let codePoint = encoded[i]
            if codePoint == 0x25 && i + 2 < limit {
                let d1 = parseHexDigit(encoded[i + 1])
                let d2 = parseHexDigit(encoded[i + 2])
                if d1 != -1 && d2 != -1 {
                    bytes.append(UInt8((d1 << 4) + d2))
                    i += 3
                    continue
                }
            } else if codePoint == 0x2b && plusIsSpace {
                bytes.append(0x20)
                i += 1
                continue
            }
            bytes.append(contentsOf: String(Unicode.Scalar(codePoint)!).utf8)
            i += 1
        }
        return String(decoding: bytes, as: UTF8.self).unicodeScalars.map(\.value)
    }
}

/// OkHttp's host canonicalization (`-HostnamesCommon.kt`).
enum HostCanonicalizer {
    static func toCanonicalHost(_ host: [UInt32]) -> String? {
        if host.contains(0x3a) {
            let bytes: [UInt8]?
            if host.first == 0x5b && host.last == 0x5d {
                bytes = decodeIpv6(host, 1, host.count - 1)
            } else {
                bytes = decodeIpv6(host, 0, host.count)
            }
            guard let address = bytes else { return nil }
            if isMappedIpv4Address(address) {
                return address[12..<16].map { String($0) }.joined(separator: ".")
            }
            return inet6AddressToAscii(address)
        }
        guard let result = idnToAscii(host) else { return nil }
        if result.isEmpty { return nil }
        if containsInvalidHostnameAsciiCodes(result) { return nil }
        if containsInvalidLabelLengths(result) { return nil }
        return result
    }

    static func containsInvalidLabelLengths(_ s: String) -> Bool {
        let chars = Array(s.utf16)
        if !(1...253).contains(chars.count) { return true }
        var labelStart = 0
        while true {
            let dot = chars[labelStart...].firstIndex(of: 0x2e)
            let labelLength = (dot ?? chars.count) - labelStart
            if !(1...63).contains(labelLength) { return true }
            guard let dot else { break }
            if dot == chars.count - 1 { break } // A trailing '.' is allowed.
            labelStart = dot + 1
        }
        return false
    }

    static func containsInvalidHostnameAsciiCodes(_ s: String) -> Bool {
        for c in s.utf16 {
            if c <= 0x1f || c >= 0x7f { return true }
            if " #%/:?@[\\]".utf16.contains(c) { return true }
        }
        return false
    }

    private static func startsWith(_ s: [UInt32], _ prefix: [UInt32], at i: Int) -> Bool {
        i + prefix.count <= s.count && Array(s[i..<i + prefix.count]) == prefix
    }

    static func decodeIpv6(_ input: [UInt32], _ pos: Int, _ limit: Int) -> [UInt8]? {
        var address = [UInt8](repeating: 0, count: 16)
        var b = 0
        var compress = -1
        var groupOffset = -1
        var i = pos
        while i < limit {
            if b == address.count { return nil } // Too many groups.
            if i + 2 <= limit && startsWith(input, [0x3a, 0x3a], at: i) {
                if compress != -1 { return nil } // Multiple "::" delimiters.
                i += 2
                b += 2
                compress = b
                if i == limit { break }
            } else if b != 0 {
                if startsWith(input, [0x3a], at: i) {
                    i += 1
                } else if startsWith(input, [0x2e], at: i) {
                    if !decodeIpv4Suffix(input, groupOffset, limit, &address, b - 2) { return nil }
                    b += 2 // Rewound two bytes and then added four.
                    break
                } else {
                    return nil // Wrong delimiter.
                }
            }
            var value = 0
            groupOffset = i
            while i < limit {
                let hexDigit = UrlText.parseHexDigit(input[i])
                if hexDigit == -1 { break }
                value = (value << 4) + hexDigit
                i += 1
            }
            let groupLength = i - groupOffset
            if groupLength == 0 || groupLength > 4 { return nil } // Wrong group size.
            address[b] = UInt8((value >> 8) & 0xff)
            address[b + 1] = UInt8(value & 0xff)
            b += 2
        }
        if b != address.count {
            if compress == -1 { return nil } // No compression and not enough groups.
            let moved = Array(address[compress..<b])
            let destination = address.count - (b - compress)
            for (k, byte) in moved.enumerated() { address[destination + k] = byte }
            for k in compress..<(compress + (address.count - b)) { address[k] = 0 }
        }
        return address
    }

    private static func decodeIpv4Suffix(_ input: [UInt32], _ pos: Int, _ limit: Int, _ address: inout [UInt8], _ addressOffset: Int) -> Bool {
        var b = addressOffset
        var i = pos
        while i < limit {
            if b == address.count { return false } // Too many groups.
            if b != addressOffset {
                if input[i] != 0x2e { return false } // Wrong delimiter.
                i += 1
            }
            var value = 0
            let groupOffset = i
            while i < limit {
                let c = input[i]
                if c < 0x30 || c > 0x39 { break }
                if value == 0 && groupOffset != i { return false } // Unnecessary leading '0'.
                value = value * 10 + Int(c) - 0x30
                if value > 255 { return false } // Out of range.
                i += 1
            }
            if i - groupOffset == 0 { return false } // No digits.
            address[b] = UInt8(value)
            b += 1
        }
        return b == addressOffset + 4
    }

    private static func isMappedIpv4Address(_ address: [UInt8]) -> Bool {
        address.count == 16 && address[0..<10].allSatisfy { $0 == 0 } && address[10] == 0xff && address[11] == 0xff
    }

    static func inet6AddressToAscii(_ address: [UInt8]) -> String {
        var longestRunOffset = -1
        var longestRunLength = 0
        var i = 0
        while i < address.count {
            let currentRunOffset = i
            while i < 16 && address[i] == 0 && address[i + 1] == 0 { i += 2 }
            let currentRunLength = i - currentRunOffset
            if currentRunLength > longestRunLength && currentRunLength >= 4 {
                longestRunOffset = currentRunOffset
                longestRunLength = currentRunLength
            }
            i += 2
        }
        var result = ""
        i = 0
        while i < address.count {
            if i == longestRunOffset {
                result += ":"
                i += longestRunLength
                if i == 16 { result += ":" }
            } else {
                if i > 0 { result += ":" }
                let group = (Int(address[i]) << 8) | Int(address[i + 1])
                result += String(group, radix: 16)
                i += 2
            }
        }
        return result
    }

    /// `idnToAscii`: UTS #46 mapping (OkHttp's table), NFC, Punycode round trip.
    static func idnToAscii(_ host: [UInt32]) -> String? {
        var mapped: [UInt8] = []
        for codePoint in host {
            if !IdnaMappingTable.map(codePoint, &mapped) { return nil }
        }
        let normalized = nfc(String(decoding: mapped, as: UTF8.self))
        guard let decoded = Punycode.decode(normalized.unicodeScalars.map(\.value)) else { return nil }
        var decodedString = String.UnicodeScalarView()
        for codePoint in decoded { decodedString.append(Unicode.Scalar(codePoint) ?? "?") }
        let decodedText = String(decodedString)
        // Exact code points, not Swift's canonical equivalence.
        if Array(decodedText.unicodeScalars) != Array(nfc(decodedText).unicodeScalars) { return nil }
        guard let encoded = Punycode.encode(decodedText.unicodeScalars.map(\.value)) else { return nil }
        return String(String.UnicodeScalarView(encoded.compactMap(Unicode.Scalar.init)))
    }

    static func nfc(_ s: String) -> String {
        if s.unicodeScalars.allSatisfy({ $0.isASCII }) { return s }
        return s.precomposedStringWithCanonicalMapping
    }
}

/// OkHttp's `IdnaMappingTable` lookup over its compact UTS #46 table.
enum IdnaMappingTable {
    private static let sections: [UInt16] = Array(IdnaMappingData.sections.utf16)
    private static let ranges: [UInt16] = Array(IdnaMappingData.ranges.utf16)
    private static let mappings: [UInt16] = Array(IdnaMappingData.mappings.utf16)

    private static func read14BitInt(_ s: [UInt16], _ index: Int) -> Int {
        (Int(s[index]) << 7) + Int(s[index + 1])
    }

    private static func binarySearch(_ position: Int, _ limit: Int, _ compare: (Int) -> Int) -> Int {
        var low = position
        var high = limit - 1
        while low <= high {
            let mid = (low + high) / 2
            let result = compare(mid)
            if result < 0 {
                high = mid - 1
            } else if result > 0 {
                low = mid + 1
            } else {
                return mid
            }
        }
        return -low - 1
    }

    private static func compare(_ a: Int, _ b: Int) -> Int { a < b ? -1 : (a > b ? 1 : 0) }

    static func writeUtf8CodePoint(_ codePoint: Int, _ sink: inout [UInt8]) {
        if (0xd800...0xdfff).contains(codePoint) {
            sink.append(0x3f) // Okio writes '?' for a surrogate.
        } else if let scalar = Unicode.Scalar(UInt32(codePoint)) {
            sink.append(contentsOf: String(scalar).utf8)
        }
    }

    /// Appends the mapping of `codePoint` to `sink` (UTF-8). False when the code point is disallowed.
    static func map(_ codePoint: UInt32, _ sink: inout [UInt8]) -> Bool {
        let cp = Int(codePoint)
        let target = (cp & 0x1fff80) >> 7
        let sectionOffset = binarySearch(0, sections.count / 4) { compare(target, read14BitInt(sections, $0 * 4)) }
        let sectionsIndex = sectionOffset >= 0 ? sectionOffset * 4 : (-sectionOffset - 2) * 4
        let rangesPosition = read14BitInt(sections, sectionsIndex + 2)
        let rangesLimit = sectionsIndex + 4 < sections.count ? read14BitInt(sections, sectionsIndex + 6) : ranges.count / 4
        let rangeTarget = cp & 0x7f
        let rangeOffset = binarySearch(rangesPosition, rangesLimit) { compare(rangeTarget, Int(ranges[$0 * 4])) }
        let rangesIndex = rangeOffset >= 0 ? rangeOffset * 4 : (-rangeOffset - 2) * 4
        let b1 = Int(ranges[rangesIndex + 1])
        switch b1 {
        case 0...63:
            let beginIndex = read14BitInt(ranges, rangesIndex + 2)
            sink.append(contentsOf: String(decoding: mappings[beginIndex..<beginIndex + b1], as: UTF16.self).utf8)
        case 64...79:
            let delta = ((b1 & 0xf) << 14) | (Int(ranges[rangesIndex + 2]) << 7) | Int(ranges[rangesIndex + 3])
            writeUtf8CodePoint(cp - delta, &sink)
        case 80...95:
            let delta = ((b1 & 0xf) << 14) | (Int(ranges[rangesIndex + 2]) << 7) | Int(ranges[rangesIndex + 3])
            writeUtf8CodePoint(cp + delta, &sink)
        case 119:
            break // Ignored.
        case 120:
            writeUtf8CodePoint(cp, &sink) // Valid.
        case 121:
            writeUtf8CodePoint(cp, &sink) // Disallowed.
            return false
        case 122:
            sink.append(UInt8(ranges[rangesIndex + 2]))
        case 123:
            sink.append(UInt8(ranges[rangesIndex + 2] | 0x80))
        case 124:
            sink.append(UInt8(ranges[rangesIndex + 2]))
            sink.append(UInt8(ranges[rangesIndex + 3]))
        case 125:
            sink.append(UInt8(ranges[rangesIndex + 2] | 0x80))
            sink.append(UInt8(ranges[rangesIndex + 3]))
        case 126:
            sink.append(UInt8(ranges[rangesIndex + 2]))
            sink.append(UInt8(ranges[rangesIndex + 3] | 0x80))
        case 127:
            sink.append(UInt8(ranges[rangesIndex + 2] | 0x80))
            sink.append(UInt8(ranges[rangesIndex + 3] | 0x80))
        default:
            return false
        }
        return true
    }
}

/// OkHttp's `Punycode` (RFC 3492), on code points, with Kotlin's 32-bit `Int` arithmetic.
enum Punycode {
    private static let base: Int32 = 36
    private static let tMin: Int32 = 1
    private static let tMax: Int32 = 26
    private static let skew: Int32 = 38
    private static let damp: Int32 = 700
    private static let initialBias: Int32 = 72
    private static let initialN: Int32 = 0x80
    private static let prefix: [UInt32] = [0x78, 0x6e, 0x2d, 0x2d] // xn--

    static func encode(_ string: [UInt32]) -> [UInt32]? {
        var pos = 0
        let limit = string.count
        var result: [UInt32] = []
        while pos < limit {
            let dot = string[pos...].firstIndex(of: 0x2e) ?? limit
            if !encodeLabel(string, pos, dot, &result) { return nil }
            if dot < limit {
                result.append(0x2e)
                pos = dot + 1
            } else {
                break
            }
        }
        return result
    }

    private static func encodeLabel(_ string: [UInt32], _ pos: Int, _ limit: Int, _ result: inout [UInt32]) -> Bool {
        let input = Array(string[pos..<limit])
        if !input.contains(where: { $0 >= UInt32(initialN) }) {
            result.append(contentsOf: input)
            return true
        }
        result.append(contentsOf: prefix)
        let codePoints = input.map { Int32(bitPattern: $0) }
        var b: Int32 = 0
        for codePoint in codePoints where codePoint < initialN {
            result.append(UInt32(codePoint))
            b += 1
        }
        if b > 0 { result.append(0x2d) }
        var n = initialN
        var delta: Int32 = 0
        var bias = initialBias
        var h = b
        while Int(h) < codePoints.count {
            var m = codePoints[0]
            var minKey = Int32.max
            for (index, codePoint) in codePoints.enumerated() {
                let key = codePoint >= n ? codePoint : Int32.max
                if index == 0 || key < minKey {
                    minKey = key
                    m = codePoint
                }
            }
            let increment = (m &- n) &* (h &+ 1)
            if delta > Int32.max &- increment { return false } // Prevent overflow.
            delta = delta &+ increment
            n = m
            for c in codePoints {
                if c < n {
                    if delta == Int32.max { return false } // Prevent overflow.
                    delta += 1
                } else if c == n {
                    var q = delta
                    var k = base
                    while k < Int32.max {
                        let t = k <= bias ? tMin : (k >= bias &+ tMax ? tMax : k &- bias)
                        if q < t { break }
                        result.append(punycodeDigit(t &+ ((q &- t) % (base &- t))))
                        q = (q &- t) / (base &- t)
                        let (next, overflow) = k.addingReportingOverflow(base)
                        if overflow { break }
                        k = next
                    }
                    result.append(punycodeDigit(q))
                    bias = adapt(delta, h &+ 1, h == b)
                    delta = 0
                    h += 1
                }
            }
            delta = delta &+ 1
            n = n &+ 1
        }
        return true
    }

    static func decode(_ string: [UInt32]) -> [UInt32]? {
        var pos = 0
        let limit = string.count
        var result: [UInt32] = []
        while pos < limit {
            let dot = string[pos...].firstIndex(of: 0x2e) ?? limit
            if !decodeLabel(string, pos, dot, &result) { return nil }
            if dot < limit {
                result.append(0x2e)
                pos = dot + 1
            } else {
                break
            }
        }
        return result
    }

    private static func decodeLabel(_ string: [UInt32], _ start: Int, _ limit: Int, _ result: inout [UInt32]) -> Bool {
        let hasPrefix = start + 4 <= string.count && (0..<4).allSatisfy { i in
            let c = string[start + i]
            return c == prefix[i] || (UrlText.isAsciiLetter(c) && (c | 0x20) == prefix[i])
        }
        if !hasPrefix {
            result.append(contentsOf: string[start..<limit])
            return true
        }
        var pos = start + 4
        var codePoints: [Int32] = []
        let searchFrom = min(limit, string.count - 1)
        var lastDelimiter = -1
        if searchFrom >= 0 {
            var j = searchFrom
            while j >= 0 {
                if string[j] == 0x2d {
                    lastDelimiter = j
                    break
                }
                j -= 1
            }
        }
        if lastDelimiter >= pos {
            while pos < lastDelimiter {
                let c = string[pos]
                pos += 1
                if UrlText.isAsciiLetter(c) || (0x30...0x39).contains(c) || c == 0x2d {
                    codePoints.append(Int32(c))
                } else {
                    return false // Malformed.
                }
            }
            pos += 1 // Consume '-'.
        }
        var n = initialN
        var i: Int32 = 0
        var bias = initialBias
        while pos < limit {
            let oldi = i
            var w: Int32 = 1
            var k = base
            while k < Int32.max {
                if pos == limit { return false } // Malformed.
                let c = string[pos]
                pos += 1
                let digit: Int32
                switch c {
                case 0x61...0x7a: digit = Int32(c) - 0x61
                case 0x41...0x5a: digit = Int32(c) - 0x41
                case 0x30...0x39: digit = Int32(c) - 0x30 + 26
                default: return false // Malformed.
                }
                let deltaI = digit &* w
                if i > Int32.max &- deltaI { return false } // Prevent overflow.
                i = i &+ deltaI
                let t = k <= bias ? tMin : (k >= bias &+ tMax ? tMax : k &- bias)
                if digit < t { break }
                let scaleW = base &- t
                if w > Int32.max / scaleW { return false } // Prevent overflow.
                w = w &* scaleW
                let (next, overflow) = k.addingReportingOverflow(base)
                if overflow { break }
                k = next
            }
            let count = Int32(codePoints.count) &+ 1
            bias = adapt(i &- oldi, count, oldi == 0)
            let deltaN = i / count
            if n > Int32.max &- deltaN { return false } // Prevent overflow.
            n = n &+ deltaN
            i %= count
            if n > 0x10ffff { return false } // Not a valid code point.
            codePoints.insert(n, at: Int(i))
            i += 1
        }
        for codePoint in codePoints {
            // Okio writes '?' for a surrogate.
            result.append((0xd800...0xdfff).contains(codePoint) ? 0x3f : UInt32(codePoint))
        }
        return true
    }

    private static func adapt(_ delta: Int32, _ numpoints: Int32, _ first: Bool) -> Int32 {
        var delta = first ? delta / damp : delta / 2
        delta = delta &+ delta / numpoints
        var k: Int32 = 0
        while delta > ((base - tMin) * tMax) / 2 {
            delta /= (base - tMin)
            k += base
        }
        return k &+ (((base - tMin + 1) &* delta) / (delta &+ skew))
    }

    private static func punycodeDigit(_ value: Int32) -> UInt32 {
        if value < 26 { return UInt32(bitPattern: value &+ 0x61) }
        if value < 36 { return UInt32(bitPattern: value - 26 + 0x30) }
        return 0x3f
    }
}
