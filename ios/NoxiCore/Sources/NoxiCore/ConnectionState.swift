import Foundation

/// Connection to the server, as the transport sees it (docs/ARCHITECTURE.md §6.2). "Connected" means
/// the server's `{"type":"status","status":"connected"}` frame arrived, not merely that the socket
/// opened (PROTOCOL.md §1.2). Kotlin: sealed interface `ConnectionState`.
public enum ConnectionState: Equatable, Hashable, Codable, Sendable {
    /// Not connected and not trying (never connected, or the user disconnected).
    case idle

    /// Socket opening or waiting for the server's status frame. `attempt` 0 = first try.
    case connecting(attempt: Int)

    case connected

    /// The last try failed; the next one starts after `delayMs`.
    case reconnecting(attempt: Int, delayMs: Int64, cause: ConnectionFailure)

    /// HTTP 401 on the upgrade: the token is wrong. No automatic retry.
    case authFailed

    /// HTTP 401 from the Gateway: the gateway key is missing or wrong (PROTOCOL.md §2.1). No automatic retry.
    case keyRejected

    /// `/health` answered, but not as the server the connection mode asks for: `found` is the other
    /// Noxi Vision server, or nil for something else (PROTOCOL.md §3). No automatic retry.
    case wrongServer(found: ServerType?)

    /// Stopped for a reason the user has to fix in Settings; saving them connects again.
    public var needsSettingsFix: Bool {
        switch self {
        case .authFailed, .keyRejected, .wrongServer: return true
        default: return false
        }
    }

    /// True while the transport is connected or trying to (re)connect.
    public var isActive: Bool {
        switch self {
        case .connecting, .connected, .reconnecting: return true
        default: return false
        }
    }
}

/// Kotlin: sealed interface `ConnectionFailure`.
public enum ConnectionFailure: Equatable, Hashable, Codable, Sendable {
    /// The server could not be reached at all.
    case unreachable(reason: UnreachableReason)

    /// The server answered the upgrade with an HTTP error other than 401.
    case httpError(code: Int)

    /// The socket opened but never got the server's status frame in time.
    case handshakeTimeout

    /// An open connection was closed or broke.
    case dropped

    /// HTTP 403 on the upgrade: the server takes only phones it paired (PROTOCOL.md §1.9), and this
    /// one is not, or its signature did not check. Retried with backoff: pairing may open meanwhile.
    case notPaired
}

public enum UnreachableReason: String, CaseIterable, Codable, Hashable, Sendable {
    case timeout = "TIMEOUT"
    case refused = "REFUSED"
    case dns = "DNS"
    case noRoute = "NO_ROUTE"
    case other = "OTHER"
}
