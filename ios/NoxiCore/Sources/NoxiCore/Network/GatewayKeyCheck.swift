import Foundation

public enum KeyCheckResult: Equatable, Hashable, Sendable {
    /// The key is right, or the Gateway has none set (it then accepts every request).
    case accepted

    case rejected

    case httpError(code: Int)

    case unreachable(reason: UnreachableReason)
}

/// `/health` needs no key (PROTOCOL.md §2.1), so it cannot tell whether the key is right. `GET /tools`
/// (`EndpointUrls.tools`) is the Gateway's cheapest call behind the key check: it lists the tools and
/// calls neither Claude nor a tool. It counts toward the rate limit (30 per minute), so it runs once per
/// Connect and per Test Connection, never in the 15 s health poll.
public enum GatewayKeyCheck {
    /// Kotlin: `HEADER`.
    public static let header = "X-Gateway-Key"

    /// The request headers: the key only when one is set.
    public static func headers(key: String) -> [String: String] {
        key.isEmpty ? [:] : [header: key]
    }

    public static func result(statusCode: Int) -> KeyCheckResult {
        switch statusCode {
        case 200: return .accepted
        case 401: return .rejected
        default: return .httpError(code: statusCode)
        }
    }

    /// The request failed without an HTTP response.
    public static func result(error: IOErrorInfo) -> KeyCheckResult {
        .unreachable(reason: FailureClassifier.unreachableReason(error))
    }
}
