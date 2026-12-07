import Foundation

/// BCP 47 normalisation, self-contained (no platform `Locale`): the result of Java's
/// `Locale.forLanguageTag(tag).toLanguageTag()` (OpenJDK 21), which Android's
/// `SpeechLanguages.normalize` uses. Language lower case, script title case, region upper case,
/// variants as written, extensions lower case and sorted, private use last. Parsing stops at the first
/// ill-formed subtag and keeps what came before it; nothing usable gives "und".
///
/// Also reproduced: grandfathered tags (`i-klingon` → `tlh`), an extended language replacing the
/// language (`zh-yue` → `yue`), the old codes `iw`/`ji`/`in` → `he`/`yi`/`id`, duplicate extensions and
/// Unicode keywords (the first wins), sorted Unicode attributes and keywords, and Java's private-use
/// variants (`x-lvariant-…`). Only ASCII letters and digits count, as in Java.
enum LanguageTagNormalizer {
    static func javaNormalize(_ tag: String) -> String {
        let parsed = parse(tag)
        let locale = buildLocale(parsed)
        return toLanguageTag(locale)
    }

    // MARK: - Character classes (sun.util.locale.LocaleUtils)

    private static func isAlpha(_ c: UInt8) -> Bool { (c >= 65 && c <= 90) || (c >= 97 && c <= 122) }
    private static func isDigit(_ c: UInt8) -> Bool { c >= 48 && c <= 57 }
    private static func isAlphaString(_ s: [UInt8]) -> Bool { s.allSatisfy(isAlpha) }
    private static func isNumericString(_ s: [UInt8]) -> Bool { s.allSatisfy(isDigit) }
    private static func isAlphaNumericString(_ s: [UInt8]) -> Bool { s.allSatisfy { isAlpha($0) || isDigit($0) } }

    private static func lower(_ s: String) -> String {
        String(s.unicodeScalars.map { scalar -> Character in
            (scalar.value >= 65 && scalar.value <= 90) ? Character(Unicode.Scalar(scalar.value + 32)!) : Character(scalar)
        })
    }

    private static func upper(_ s: String) -> String {
        String(s.unicodeScalars.map { scalar -> Character in
            (scalar.value >= 97 && scalar.value <= 122) ? Character(Unicode.Scalar(scalar.value - 32)!) : Character(scalar)
        })
    }

    private static func title(_ s: String) -> String {
        guard let first = s.first else { return s }
        return upper(String(first)) + lower(String(s.dropFirst()))
    }

    private static func bytes(_ s: String) -> [UInt8]? {
        // Non-ASCII characters are never letters or digits for Java's LocaleUtils.
        var result: [UInt8] = []
        for scalar in s.unicodeScalars {
            guard scalar.value < 128 else { return nil }
            result.append(UInt8(scalar.value))
        }
        return result
    }

    private static func check(_ s: String, _ predicate: ([UInt8]) -> Bool) -> Bool {
        guard let b = bytes(s) else { return false }
        return predicate(b)
    }

    private static func isLanguage(_ s: String) -> Bool { check(s) { (2...8).contains($0.count) && isAlphaString($0) } }
    private static func isExtlang(_ s: String) -> Bool { check(s) { $0.count == 3 && isAlphaString($0) } }
    private static func isScript(_ s: String) -> Bool { check(s) { $0.count == 4 && isAlphaString($0) } }
    private static func isRegion(_ s: String) -> Bool {
        check(s) { ($0.count == 2 && isAlphaString($0)) || ($0.count == 3 && isNumericString($0)) }
    }

    private static func isVariant(_ s: String) -> Bool {
        check(s) { b in
            if (5...8).contains(b.count) { return isAlphaNumericString(b) }
            if b.count == 4 { return isDigit(b[0]) && isAlphaNumericString(b) }
            return false
        }
    }

    private static func isExtensionSingleton(_ s: String) -> Bool {
        check(s) { $0.count == 1 && isAlphaString($0) && $0[0] != 120 && $0[0] != 88 }
    }

    private static func isExtensionSubtag(_ s: String) -> Bool { check(s) { (2...8).contains($0.count) && isAlphaNumericString($0) } }
    private static func isPrivateusePrefix(_ s: String) -> Bool { s == "x" || s == "X" }
    private static func isPrivateuseSubtag(_ s: String) -> Bool { check(s) { (1...8).contains($0.count) && isAlphaNumericString($0) } }
    private static func isUnicodeAttribute(_ s: String) -> Bool { check(s) { (3...8).contains($0.count) && isAlphaNumericString($0) } }
    private static func isUnicodeKey(_ s: String) -> Bool { check(s) { $0.count == 2 && isAlphaNumericString($0) } }

    // MARK: - StringTokenIterator

    /// Tokens between "-" (empty tokens included), with their UTF-16 start and end offsets.
    private struct Tokens {
        let parts: [(token: String, start: Int, end: Int)]
        var index = 0

        init(_ text: String) {
            var parts: [(String, Int, Int)] = []
            var start = 0
            var current = String.UnicodeScalarView()
            var offset = 0
            for scalar in text.unicodeScalars {
                if scalar == "-" {
                    parts.append((String(current), start, offset))
                    current = String.UnicodeScalarView()
                    offset += 1
                    start = offset
                } else {
                    current.append(scalar)
                    offset += scalar.utf16.count
                }
            }
            parts.append((String(current), start, offset))
            self.parts = parts
        }

        var isDone: Bool { index >= parts.count }
        var current: String { parts[index].token }
        var currentStart: Int { parts[index].start }
        var currentEnd: Int { parts[index].end }
        var hasNext: Bool { index + 1 < parts.count }
        mutating func next() { index += 1 }
    }

    // MARK: - LanguageTag.parse

    private struct Parsed {
        var language = ""
        var extlangs: [String] = []
        var script = ""
        var region = ""
        var variants: [String] = []
        var extensions: [String] = []
        var privateuse = ""
    }

    private static let grandfathered: [String: String] = [
        "art-lojban": "jbo",
        "cel-gaulish": "xtg-x-cel-gaulish",
        "en-gb-oed": "en-GB-x-oed",
        "i-ami": "ami",
        "i-bnn": "bnn",
        "i-default": "en-x-i-default",
        "i-enochian": "und-x-i-enochian",
        "i-hak": "hak",
        "i-klingon": "tlh",
        "i-lux": "lb",
        "i-mingo": "see-x-i-mingo",
        "i-navajo": "nv",
        "i-pwn": "pwn",
        "i-tao": "tao",
        "i-tay": "tay",
        "i-tsu": "tsu",
        "no-bok": "nb",
        "no-nyn": "nn",
        "sgn-be-fr": "sfb",
        "sgn-be-nl": "vgt",
        "sgn-ch-de": "sgg",
        "zh-guoyu": "cmn",
        "zh-hakka": "hak",
        "zh-min": "nan-x-zh-min",
        "zh-min-nan": "nan",
        "zh-xiang": "hsn",
    ]

    private static func parse(_ tag: String) -> Parsed {
        var itr = Tokens(grandfathered[lower(tag)] ?? tag)
        var result = Parsed()
        var error = false
        var parseLength = 0

        // Language, then extlangs, script, region, variants and extensions.
        if !itr.isDone, isLanguage(itr.current) {
            result.language = itr.current
            parseLength = itr.currentEnd
            itr.next()
            while !itr.isDone, isExtlang(itr.current) {
                result.extlangs.append(itr.current)
                parseLength = itr.currentEnd
                itr.next()
                if result.extlangs.count == 3 { break }
            }
            if !itr.isDone, isScript(itr.current) {
                result.script = itr.current
                parseLength = itr.currentEnd
                itr.next()
            }
            if !itr.isDone, isRegion(itr.current) {
                result.region = itr.current
                parseLength = itr.currentEnd
                itr.next()
            }
            while !itr.isDone, isVariant(itr.current) {
                result.variants.append(itr.current)
                parseLength = itr.currentEnd
                itr.next()
            }
            while !itr.isDone, isExtensionSingleton(itr.current) {
                let start = itr.currentStart
                var ext = itr.current
                itr.next()
                while !itr.isDone, isExtensionSubtag(itr.current) {
                    ext += "-" + itr.current
                    parseLength = itr.currentEnd
                    itr.next()
                }
                if parseLength <= start {
                    error = true // Incomplete extension.
                    break
                }
                result.extensions.append(ext)
            }
        }

        // Private use.
        if !error, !itr.isDone, isPrivateusePrefix(itr.current) {
            let start = itr.currentStart
            var privateuse = itr.current
            itr.next()
            while !itr.isDone, isPrivateuseSubtag(itr.current) {
                privateuse += "-" + itr.current
                parseLength = itr.currentEnd
                itr.next()
            }
            if parseLength > start { result.privateuse = privateuse }
        }
        return result
    }

    // MARK: - InternalLocaleBuilder / BaseLocale / LocaleExtensions

    private struct JavaLocale {
        var language = ""
        var script = ""
        var region = ""
        var variant = ""
        /// Sorted by key; values lower case. The Unicode extension ("u") is already canonical.
        var extensions: [(key: Character, value: String)] = []
        var privateuse: String?
    }

    private static func buildLocale(_ tag: Parsed) -> JavaLocale {
        var language = ""
        if let extlang = tag.extlangs.first {
            language = extlang
        } else if tag.language != "und" {
            language = tag.language
        }
        let script = tag.script
        let region = tag.region
        var variant = tag.variants.joined(separator: "_")

        // setExtensions: the first occurrence of each singleton wins.
        var others: [Character: String] = [:]
        var uAttributes: Set<String> = []
        var uKeywords: [String: String] = [:]
        var hasUnicode = false
        var done: Set<Character> = []
        for ext in tag.extensions {
            let key = Character(lower(String(ext.first!)))
            if done.contains(key) { continue }
            done.insert(key)
            let value = String(ext.dropFirst(2))
            if key == "u" {
                hasUnicode = true
                (uAttributes, uKeywords) = unicodeExtension(value)
            } else {
                others[key] = value
            }
        }
        var privuse: String? = tag.privateuse.isEmpty ? nil : String(tag.privateuse.dropFirst(2))

        // getBaseLocale: "lvariant" in private use is a Java variant.
        if let privuse {
            var itr = Tokens(privuse)
            var sawPrefix = false
            var variantStart = -1
            while !itr.isDone {
                if sawPrefix {
                    variantStart = itr.currentStart
                    break
                }
                if lower(itr.current) == "lvariant" { sawPrefix = true }
                itr.next()
            }
            if variantStart != -1 {
                let utf16 = Array(privuse.utf16)
                let suffix = String(decoding: utf16[variantStart...], as: UTF16.self).replacingOccurrences(of: "-", with: "_")
                variant = variant.isEmpty ? suffix : variant + "_" + suffix
            }
        }
        // LocaleExtensions: private use without its variant part.
        if let value = privuse {
            privuse = removePrivateuseVariant(value)
        }

        var locale = JavaLocale()
        locale.language = convertOldISOCode(lower(language))
        locale.script = script.isEmpty ? "" : title(script)
        locale.region = upper(region)
        locale.variant = variant
        var map: [Character: String] = [:]
        for (key, value) in others { map[key] = lower(value) }
        if hasUnicode {
            let attributes = uAttributes.map(lower).sorted(by: javaLess)
            var keywords: [String: String] = [:]
            for (key, type) in uKeywords { keywords[lower(key)] = lower(type) }
            var parts = attributes
            for key in keywords.keys.sorted(by: javaLess) {
                parts.append(key)
                if let type = keywords[key], !type.isEmpty { parts.append(type) }
            }
            if !parts.isEmpty { map["u"] = parts.joined(separator: "-") }
        }
        locale.extensions = map.keys.sorted().map { ($0, map[$0]!) }
        locale.privateuse = privuse.map(lower)

        // Locale.forLanguageTag: compatibility extensions for ja_JP_JP and th_TH_TH.
        if locale.extensions.isEmpty, locale.privateuse == nil, !locale.variant.isEmpty {
            if locale.language == "ja", locale.script.isEmpty, locale.region == "JP", locale.variant == "JP" {
                locale.extensions = [("u", "ca-japanese")]
            } else if locale.language == "th", locale.script.isEmpty, locale.region == "TH", locale.variant == "TH" {
                locale.extensions = [("u", "nu-thai")]
            }
        }
        return locale
    }

    /// Java's `String.compareTo` (UTF-16 code units).
    static func javaLess(_ a: String, _ b: String) -> Bool {
        a.utf16.lexicographicallyPrecedes(b.utf16)
    }

    private static func convertOldISOCode(_ language: String) -> String {
        switch language {
        case "iw": return "he"
        case "ji": return "yi"
        case "in": return "id"
        default: return language
        }
    }

    /// InternalLocaleBuilder.setUnicodeLocaleExtension: attributes, then keywords (key and its type
    /// subtags); a repeated key keeps its first type.
    private static func unicodeExtension(_ subtags: String) -> (Set<String>, [String: String]) {
        var attributes: Set<String> = []
        var keywords: [String: String] = [:] // lower-cased key → type as written
        var itr = Tokens(subtags)
        let utf16 = Array(subtags.utf16)
        while !itr.isDone, isUnicodeAttribute(itr.current) {
            attributes.insert(lower(itr.current))
            itr.next()
        }
        var key: String?
        var typeStart = -1
        var typeEnd = -1
        func type() -> String {
            typeStart == -1 ? "" : String(decoding: utf16[typeStart..<typeEnd], as: UTF16.self)
        }
        while !itr.isDone {
            if let current = key {
                if isUnicodeKey(itr.current) {
                    keywords[lower(current)] = type()
                    let next = itr.current
                    key = keywords[lower(next)] != nil ? nil : next
                    typeStart = -1
                    typeEnd = -1
                } else {
                    if typeStart == -1 { typeStart = itr.currentStart }
                    typeEnd = itr.currentEnd
                }
            } else if isUnicodeKey(itr.current) {
                key = itr.current
                if keywords[lower(itr.current)] != nil { key = nil }
            }
            if !itr.hasNext {
                if let current = key { keywords[lower(current)] = type() }
                break
            }
            itr.next()
        }
        return (attributes, keywords)
    }

    /// InternalLocaleBuilder.removePrivateuseVariant: drops "lvariant" and what follows; nil when the
    /// private use was only that.
    private static func removePrivateuseVariant(_ value: String) -> String? {
        var itr = Tokens(value)
        var prefixStart = -1
        var sawVariant = false
        while !itr.isDone {
            if prefixStart != -1 {
                sawVariant = true
                break
            }
            if lower(itr.current) == "lvariant" { prefixStart = itr.currentStart }
            itr.next()
        }
        if !sawVariant { return value }
        if prefixStart == 0 { return nil }
        let utf16 = Array(value.utf16)
        return String(decoding: utf16[0..<(prefixStart - 1)], as: UTF16.self)
    }

    // MARK: - Locale.toLanguageTag (LanguageTag.parseLocale)

    private static func toLanguageTag(_ locale: JavaLocale) -> String {
        var language = isLanguage(locale.language) ? locale.language : ""
        var hasSubtag = false
        var script = ""
        var region = ""
        if isScript(locale.script) {
            script = title(locale.script)
            hasSubtag = true
        }
        if isRegion(locale.region) {
            region = upper(locale.region)
            hasSubtag = true
        }
        var variant = locale.variant
        if language == "no", region == "NO", variant == "NY" {
            language = "nn"
            variant = ""
        }
        var variants: [String] = []
        var privateVariant: String?
        if !variant.isEmpty {
            var itr = Tokens(variant.replacingOccurrences(of: "_", with: "-"))
            while !itr.isDone, isVariant(itr.current) {
                variants.append(itr.current)
                itr.next()
            }
            if !variants.isEmpty { hasSubtag = true }
            var ill: [String] = []
            while !itr.isDone, isPrivateuseSubtag(itr.current) {
                ill.append(itr.current)
                itr.next()
            }
            if !ill.isEmpty { privateVariant = ill.joined(separator: "-") }
        }
        let extensions = locale.extensions.map { "\($0.key)-\($0.value)" }
        if !extensions.isEmpty { hasSubtag = true }
        var privateuse = locale.privateuse
        if let privateVariant {
            privateuse = privateuse.map { "\($0)-lvariant-\(privateVariant)" } ?? "lvariant-\(privateVariant)"
        }
        if language.isEmpty, hasSubtag || privateuse == nil {
            language = "und"
        }

        var parts: [String] = []
        if !language.isEmpty { parts.append(lower(language)) }
        if !script.isEmpty { parts.append(script) }
        if !region.isEmpty { parts.append(region) }
        parts.append(contentsOf: variants)
        parts.append(contentsOf: extensions.map(lower))
        if let privateuse, !privateuse.isEmpty { parts.append("x-" + privateuse) }
        return parts.joined(separator: "-")
    }
}
