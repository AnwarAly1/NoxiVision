import Foundation

/// What `/health` says about the server (PROTOCOL.md §1.6, §2.4, §3).
public enum ServerKind: Equatable, Hashable, Sendable {
    case channel(clients: Int?, tts: Bool?, authRequired: Bool)
    case gateway(uptimeSeconds: Double)
    case unknown
}

public enum HealthResult: Equatable, Hashable, Sendable {
    case ok(ServerKind)
    case httpError(code: Int)
    case unreachable(reason: UnreachableReason)
    case invalidAddress
}

public enum HealthParser {
    private static let names = ["status", "mode", "clients", "tts", "auth", "uptime"]

    /// Channel: `"mode":"channel"`. Gateway: no `mode`, numeric `uptime`. Else unknown, as is any body
    /// Android's decoder refuses (for example `"clients":"many"`).
    public static func parse(_ body: String) -> ServerKind {
        var mode: String?
        var clients: Int?
        var tts: Bool?
        var auth: String?
        var uptime: Double?
        let decoded: Void? = try? KxStreaming.decode(body) { lexer in
            try KxStreaming.object(lexer, names: names) { index in
                switch index {
                case 0: _ = try KxStreaming.nullableString(lexer)
                case 1: mode = try KxStreaming.nullableString(lexer)
                case 2: clients = try KxStreaming.nullableInt(lexer)
                case 3: tts = try KxStreaming.nullableBoolean(lexer)
                case 4: auth = try KxStreaming.nullableString(lexer)
                default: uptime = try KxStreaming.nullableDouble(lexer)
                }
            }
        }
        guard decoded != nil else { return .unknown }
        if mode == "channel" { return .channel(clients: clients, tts: tts, authRequired: auth == "required") }
        if mode == nil, let uptime { return .gateway(uptimeSeconds: uptime) }
        return .unknown
    }
}

/// `GET /health` (no auth), used on Connect (PARITY A5) and by Test Connection.
public enum HealthProbe {
    /// The whole call's timeout.
    public static let defaultTimeoutMs: Int64 = 5_000

    /// An HTTP answer: a 2xx is parsed, anything else is an HTTP error. `body` is read only for a 2xx.
    public static func result(statusCode: Int, body: @autoclosure () -> String) -> HealthResult {
        guard (200...299).contains(statusCode) else { return .httpError(code: statusCode) }
        return .ok(HealthParser.parse(body()))
    }

    /// No HTTP answer (or the body could not be read).
    public static func result(error: IOErrorInfo) -> HealthResult {
        .unreachable(reason: FailureClassifier.unreachableReason(error))
    }
}
