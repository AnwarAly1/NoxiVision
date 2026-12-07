import Foundation

/// Accepts what people paste (Android `HostInput`): `192.168.1.20`, `http://192.168.1.20:18790/`,
/// `ws://mac.local:18790/ws`, `192.168.1.20:18790`, `https://noxivision.example.com`. Returns the
/// bare host, the port if one was included, and whether the scheme asked for TLS (`https`, `wss`:
/// true; `http`, `ws`: false; none: nil). IPv6 literals keep their colons (`[fe80::1]:18790`
/// gives host `fe80::1`, port 18790).
enum HostInput {
    struct Parsed: Equatable {
        let host: String
        let port: Int?
        var secure: Bool?
    }

    private static let schemes = ["https://", "http://", "wss://", "ws://"]
    private static let secureSchemes: Set<String> = ["https://", "wss://"]

    static func parse(_ raw: String) -> Parsed {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let scheme = schemes.first { text.lowercased().hasPrefix($0) }
        if let scheme {
            text = String(text.dropFirst(scheme.count))
        }
        let secure = scheme.map { secureSchemes.contains($0) }
        text = before(before(before(text, "/"), "?"), "#")

        if text.hasPrefix("["), let close = text.firstIndex(of: "]"), close > text.startIndex {
            let host = String(text[text.index(after: text.startIndex)..<close])
            var rest = String(text[text.index(after: close)...])
            if rest.hasPrefix(":") { rest.removeFirst() }
            return Parsed(host: host, port: Int(rest), secure: secure)
        }
        if text.filter({ $0 == ":" }).count == 1, let colon = text.firstIndex(of: ":") {
            let host = String(text[..<colon])
            if let port = Int(text[text.index(after: colon)...]) {
                return Parsed(host: host, port: port, secure: secure)
            }
        }
        return Parsed(host: text, port: nil, secure: secure)
    }

    /// Kotlin `substringBefore`: the text before the first [delimiter], or all of it.
    private static func before(_ text: String, _ delimiter: Character) -> String {
        guard let index = text.firstIndex(of: delimiter) else { return text }
        return String(text[..<index])
    }
}
