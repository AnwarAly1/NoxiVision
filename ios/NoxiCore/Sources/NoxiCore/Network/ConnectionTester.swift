import Foundation

public enum ConnectionTestResult: Equatable, Hashable, Sendable {
    /// Server reachable and the token accepted.
    case channelOk(clients: Int?, serverTts: Bool?)

    case tokenRejected

    case unreachable(reason: UnreachableReason)

    case httpError(code: Int)

    /// The Gateway answers and accepts the key (or has none set).
    case gatewayOk

    /// The Gateway refused the key: 401 on `GET /tools` (PROTOCOL.md §2.1).
    case gatewayKeyRejected

    /// `found` answers, but the connection mode asks for the other server.
    case wrongServer(found: ServerType)

    /// Something answers `/health`, but it is neither Noxi Vision server.
    case unknownServer

    /// `/health` is fine, but the WebSocket never confirmed the connection.
    case noHandshake

    /// 403 on the probe: the server takes only paired phones, and this one is not (PROTOCOL.md §1.9).
    case notPaired

    case invalidAddress
}

/// Test Connection (PARITY J2, J10), in the endpoint's mode. `/health` alone checks neither the token
/// nor the gateway key (PROTOCOL.md §1.6, §2.1), so a Channel server also gets a short WebSocket probe
/// (with the token's `Authorization` header) and a Gateway a `GET /tools` (`GatewayKeyCheck`). The steps:
/// no usable base URL → `.invalidAddress`; then `afterHealth`; then `webSocketMessage` /
/// `webSocketFailure` / `webSocketClosed` (or `.noHandshake` after `defaultHandshakeTimeoutMs`), or
/// `afterKeyCheck`. A socket that got `.channelOk` is closed with `closeCode` and `closeReason`; any
/// other is cancelled.
public enum ConnectionTester {
    public static let defaultHandshakeTimeoutMs: Int64 = 5_000
    public static let closeCode = 1000
    public static let closeReason = "connection test"

    public enum Step: Equatable, Hashable, Sendable {
        case done(ConnectionTestResult)
        /// Open the WebSocket; `onConnected` is the result once it confirms.
        case probeWebSocket(onConnected: ConnectionTestResult)
        /// `GET /tools` with the key, then `afterKeyCheck`.
        case checkGatewayKey
    }

    public static func afterHealth(_ health: HealthResult, mode: ConnectionMode) -> Step {
        switch health {
        case .invalidAddress: return .done(.invalidAddress)
        case .unreachable(let reason): return .done(.unreachable(reason: reason))
        case .httpError(let code): return .done(.httpError(code: code))
        case .ok(let kind):
            switch kind {
            case let .channel(clients, tts, _, _, _):
                return mode == .gateway ? .done(.wrongServer(found: .channel)) : .probeWebSocket(onConnected: .channelOk(clients: clients, serverTts: tts))
            case .gateway:
                return mode == .channel ? .done(.wrongServer(found: .gateway)) : .checkGatewayKey
            case .unknown:
                return .done(.unknownServer)
            }
        }
    }

    public static func afterKeyCheck(_ result: KeyCheckResult) -> ConnectionTestResult {
        switch result {
        case .accepted: return .gatewayOk
        case .rejected: return .gatewayKeyRejected
        case .httpError(let code): return .httpError(code: code)
        case .unreachable(let reason): return .unreachable(reason: reason)
        }
    }

    /// A text frame from the probe socket: `onConnected` for the `connected` status, else nil (keep waiting).
    public static func webSocketMessage(_ text: String, onConnected: ConnectionTestResult) -> ConnectionTestResult? {
        if case .status(ChannelTransport.statusConnected) = ChannelCodec.decode(text) { return onConnected }
        return nil
    }

    /// The probe socket failed: 401 is a rejected token; otherwise as classified before opening.
    public static func webSocketFailure(httpStatus: Int?, error: IOErrorInfo) -> ConnectionTestResult {
        if httpStatus == 401 { return .tokenRejected }
        if httpStatus == ChannelTransport.httpForbidden { return .notPaired }
        switch FailureClassifier.classify(error, httpStatus: httpStatus, opened: false) {
        case .unreachable(let reason): return .unreachable(reason: reason)
        case .httpError(let code): return .httpError(code: code)
        default: return .noHandshake
        }
    }

    /// The server closed the probe socket before confirming.
    public static let webSocketClosed = ConnectionTestResult.noHandshake
}
