import Foundation

/// Kotlin/JVM standard-library behaviour the Android code relies on, reproduced exactly so results
/// match on both platforms (whitespace, trimming, rounding, number formatting).
enum Kt {
    /// Kotlin `Char.isWhitespace()` on the JVM: `Character.isWhitespace(c) || Character.isSpaceChar(c)`.
    /// Unlike Swift's `Character.isWhitespace`, it includes U+001C–U+001F and excludes U+0085.
    static func isWhitespace(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.value {
        case 0x09...0x0D, 0x1C...0x1F: return true // Character.isWhitespace controls
        case 0x20, 0xA0, 0x1680, 0x2000...0x200A, 0x202F, 0x205F, 0x3000: return true // Zs
        case 0x2028, 0x2029: return true // Zl, Zp
        default: return false
        }
    }

    /// Kotlin `String.trim()`.
    static func trim(_ s: String) -> String {
        let scalars = Array(s.unicodeScalars)
        var start = 0
        var end = scalars.count
        while start < end, isWhitespace(scalars[start]) { start += 1 }
        while end > start, isWhitespace(scalars[end - 1]) { end -= 1 }
        if start == 0, end == scalars.count { return s }
        var view = String.UnicodeScalarView()
        view.append(contentsOf: scalars[start..<end])
        return String(view)
    }

    /// Kotlin `String.trim(vararg chars)`: removes the given characters (UTF-16 units in Kotlin; all BMP here).
    static func trim(_ s: String, chars: Set<Unicode.Scalar>) -> String {
        let scalars = Array(s.unicodeScalars)
        var start = 0
        var end = scalars.count
        while start < end, chars.contains(scalars[start]) { start += 1 }
        while end > start, chars.contains(scalars[end - 1]) { end -= 1 }
        var view = String.UnicodeScalarView()
        view.append(contentsOf: scalars[start..<end])
        return String(view)
    }

    /// Kotlin `CharSequence.isBlank()`.
    static func isBlank(_ s: String) -> Bool {
        s.unicodeScalars.allSatisfy(isWhitespace)
    }

    /// Kotlin `CharSequence.lines()`: splits at `\r\n`, `\n` and `\r`.
    static func lines(_ s: String) -> [String] {
        var result: [String] = []
        var current = String.UnicodeScalarView()
        var iterator = Array(s.unicodeScalars)[...]
        while let scalar = iterator.popFirst() {
            if scalar == "\r" {
                result.append(String(current))
                current = String.UnicodeScalarView()
                if iterator.first == "\n" { iterator.removeFirst() }
            } else if scalar == "\n" {
                result.append(String(current))
                current = String.UnicodeScalarView()
            } else {
                current.append(scalar)
            }
        }
        result.append(String(current))
        return result
    }

    /// Kotlin `Float.roundToInt()` (`Math.round`: ties toward positive infinity), clamped to the
    /// 32-bit `Int` range. Kotlin throws for NaN; NaN gives 0 here.
    static func roundToInt(_ x: Float) -> Int {
        if x.isNaN { return 0 }
        if x >= Float(Int32.max) { return Int(Int32.max) }
        if x <= Float(Int32.min) { return Int(Int32.min) }
        let floor = x.rounded(.down)
        return Int(x - floor >= 0.5 ? floor + 1 : floor)
    }

    /// Kotlin `Double.roundToLong()` (`Math.round`: ties toward positive infinity), clamped to the
    /// `Long` range. Kotlin throws for NaN; NaN gives 0 here.
    static func roundToLong(_ x: Double) -> Int64 {
        if x.isNaN { return 0 }
        if x >= 9_223_372_036_854_775_807.0 { return Int64.max }
        if x <= -9_223_372_036_854_775_808.0 { return Int64.min }
        let floor = x.rounded(.down)
        return Int64(x - floor >= 0.5 ? floor + 1 : floor)
    }

    /// Kotlin `Float.toInt()`: truncates toward zero; NaN is 0; saturates at the 32-bit range.
    static func toInt(_ x: Float) -> Int {
        if x.isNaN { return 0 }
        if x >= Float(Int32.max) { return Int(Int32.max) }
        if x <= Float(Int32.min) { return Int(Int32.min) }
        return Int(x.rounded(.towardZero))
    }

    /// Kotlin `Double.toInt()`: truncates toward zero; NaN is 0; saturates at the 32-bit range.
    static func toInt(_ x: Double) -> Int {
        if x.isNaN { return 0 }
        if x >= Double(Int32.max) { return Int(Int32.max) }
        if x <= Double(Int32.min) { return Int(Int32.min) }
        return Int(x.rounded(.towardZero))
    }

    /// Kotlin `Double.toLong()`: truncates toward zero; NaN is 0; saturates at the `Long` range.
    static func toLong(_ x: Double) -> Int64 {
        if x.isNaN { return 0 }
        if x >= 9_223_372_036_854_775_807.0 { return Int64.max }
        if x <= -9_223_372_036_854_775_808.0 { return Int64.min }
        return Int64(x.rounded(.towardZero))
    }

    /// `String.format(Locale.ROOT, "%.<decimals>f", value)` on the JVM: the shortest decimal digits of
    /// the double, rounded HALF_UP (C's printf rounds the exact binary value instead, so 0.125 gives
    /// "0.12" there and "0.13" here).
    static func formatFixed(_ value: Double, decimals: Int) -> String {
        if value.isNaN { return "NaN" }
        if value.isInfinite { return value < 0 ? "-Infinity" : "Infinity" }
        let negative = value.sign == .minus
        // Shortest round-trip digits, as Java's FloatingDecimal gives them.
        var (digits, pointPosition) = shortestDigits(abs(value))
        // digits: [UInt8] 0...9 without leading zeros (or [0]); value = 0.d1d2d3... × 10^pointPosition
        // Integer part digits: first `pointPosition` digits (padded with zeros).
        let keep = pointPosition + decimals // number of digits to keep
        if keep < 0 {
            digits = [0]
            pointPosition = 1
        } else if keep < digits.count {
            let roundUp = digits[keep] >= 5
            digits = Array(digits[0..<keep])
            if roundUp {
                var i = digits.count - 1
                var carry = true
                while carry, i >= 0 {
                    if digits[i] == 9 {
                        digits[i] = 0
                        i -= 1
                    } else {
                        digits[i] += 1
                        carry = false
                    }
                }
                if carry {
                    digits.insert(1, at: 0)
                    pointPosition += 1
                }
            }
            if digits.isEmpty {
                digits = [0]
                pointPosition = 1
            }
        }
        var integerPart = ""
        if pointPosition <= 0 {
            integerPart = "0"
        } else {
            for i in 0..<pointPosition {
                integerPart.append(i < digits.count ? Character(String(digits[i])) : "0")
            }
            // Strip leading zeros, keeping one.
            while integerPart.count > 1, integerPart.first == "0" { integerPart.removeFirst() }
        }
        var fraction = ""
        for i in 0..<decimals {
            let index = pointPosition + i
            if index >= 0, index < digits.count {
                fraction.append(Character(String(digits[index])))
            } else {
                fraction.append("0")
            }
        }
        var result = (negative ? "-" : "") + integerPart
        if decimals > 0 { result += "." + fraction }
        return result
    }

    /// The shortest round-trip decimal digits of a finite, non-negative double: `0.d1d2… × 10^exponent`.
    private static func shortestDigits(_ value: Double) -> ([UInt8], Int) {
        if value == 0 { return ([0], 1) }
        // Swift's description is the shortest representation that round-trips, e.g. "33.573109",
        // "1e-05", "1e+16", "5e-324", "100.0".
        let text = value.description
        var mantissa = text
        var exponent = 0
        if let e = text.firstIndex(where: { $0 == "e" || $0 == "E" }) {
            mantissa = String(text[..<e])
            exponent = Int(text[text.index(after: e)...]) ?? 0
        }
        var integerDigits = mantissa
        var fractionDigits = ""
        if let dot = mantissa.firstIndex(of: ".") {
            integerDigits = String(mantissa[..<dot])
            fractionDigits = String(mantissa[mantissa.index(after: dot)...])
        }
        var all = Array((integerDigits + fractionDigits).utf8).map { $0 - 48 }
        var point = integerDigits.count + exponent
        while all.count > 1, all.first == 0 {
            all.removeFirst()
            point -= 1
        }
        while all.count > 1, all.last == 0 { all.removeLast() }
        return (all, point)
    }
    /// Kotlin `String.toIntOrNull()` on the JVM: an optional `+` or `-`, then decimal digits
    /// (`Character.digit`: any Unicode decimal digit of the Basic Multilingual Plane), within `Int` range.
    static func toIntOrNull(_ s: String) -> Int? {
        let chars = Array(s.unicodeScalars)
        if chars.isEmpty { return nil }
        var start = 0
        var negative = false
        if chars[0].value < 0x30 {
            if chars.count == 1 { return nil }
            start = 1
            if chars[0] == "-" {
                negative = true
            } else if chars[0] != "+" {
                return nil
            }
        }
        var result: Int64 = 0
        for scalar in chars[start...] {
            guard let digit = decimalDigit(scalar) else { return nil }
            result = result * 10 + Int64(digit)
            if result > Int64(Int32.max) + (negative ? 1 : 0) { return nil }
        }
        return Int(negative ? -result : result)
    }

    /// Java `Character.digit(c, 10)` for one UTF-16 unit; supplementary characters are two units, neither a digit.
    static func decimalDigit(_ scalar: Unicode.Scalar) -> Int? {
        if (0x30...0x39).contains(scalar.value) { return Int(scalar.value - 0x30) }
        if scalar.value > 0xFFFF { return nil }
        guard scalar.properties.generalCategory == .decimalNumber, let value = scalar.properties.numericValue else { return nil }
        return Int(value)
    }

    /// Java `String.equalsIgnoreCase` / `regionMatches(ignoreCase = true)` for one character pair:
    /// equal, or equal after simple upper-casing, or after lower-casing those.
    static func equalsIgnoreCase(_ a: Unicode.Scalar, _ b: Unicode.Scalar) -> Bool {
        if a == b { return true }
        let ua = simpleUpper(a)
        let ub = simpleUpper(b)
        return ua == ub || simpleLower(ua) == simpleLower(ub)
    }

    /// Java `String.equalsIgnoreCase`.
    static func equalsIgnoreCase(_ a: String, _ b: String) -> Bool {
        let x = Array(a.unicodeScalars)
        let y = Array(b.unicodeScalars)
        return x.count == y.count && zip(x, y).allSatisfy { equalsIgnoreCase($0, $1) }
    }

    private static func simpleUpper(_ s: Unicode.Scalar) -> Unicode.Scalar {
        let mapped = s.properties.uppercaseMapping.unicodeScalars
        return mapped.count == 1 ? mapped.first! : s
    }

    private static func simpleLower(_ s: Unicode.Scalar) -> Unicode.Scalar {
        let mapped = s.properties.lowercaseMapping.unicodeScalars
        return mapped.count == 1 ? mapped.first! : s
    }

    /// Kotlin `CharSequence.contains(other, ignoreCase)`, code point by code point (Swift's `contains`
    /// works on grapheme clusters, which a combining mark can merge).
    static func contains(_ s: String, _ needle: String, ignoreCase: Bool = false) -> Bool {
        let haystack = Array(s.unicodeScalars)
        let pattern = Array(needle.unicodeScalars)
        if pattern.isEmpty { return true }
        if pattern.count > haystack.count { return false }
        for start in 0...(haystack.count - pattern.count) {
            var matches = true
            for i in pattern.indices {
                let a = haystack[start + i]
                let b = pattern[i]
                if ignoreCase ? !equalsIgnoreCase(a, b) : a != b {
                    matches = false
                    break
                }
            }
            if matches { return true }
        }
        return false
    }

    /// Kotlin `String.lowercase()` (locale-independent).
    static func lowercase(_ s: String) -> String { s.lowercased() }
}
