import Foundation

/// The rules of Android's `RoutingTransport`, which picks the Channel or the Gateway transport on each
/// Connect (PROTOCOL.md §3, PARITY J10, K2):
/// - **Auto** shows `connecting(attempt: 0)` and asks `/health` first (`detection`), then connects to
///   whatever answers (`route(for:)`). While nothing answers it retries with backoff, like a dropped
///   connection (`reconnecting(attempt:delayMs:cause:)`, then `connecting(attempt:)` when the next ask
///   starts). A 4xx, or a body that is neither server, stops with `wrongServer(found: nil)`.
/// - **Channel** and **Gateway** connect at once; `/health` is asked alongside, once, for the record
///   (`alongside`). A Gateway at a Channel-mode address stops with `wrongServer(found: .gateway)` (the
///   Gateway transport checks the other way round itself).
/// - Once a transport runs, it handles its own reconnects. Reset reaches both transports.
public enum RoutingTransport {
    public enum Route: String, CaseIterable, Codable, Hashable, Sendable {
        case none = "NONE"
        case channel = "CHANNEL"
        case gateway = "GATEWAY"
    }

    /// A client error on `/health`: neither server has one, so something else answers there.
    public static let clientErrors: ClosedRange<Int> = 400...499

    /// What Connect does for the endpoint's mode: nil for Auto (detect first), else the transport to start.
    public static func route(for mode: ConnectionMode) -> Route? {
        switch mode {
        case .auto: return nil
        case .channel: return .channel
        case .gateway: return .gateway
        }
    }

    /// Auto: the transport for what `/health` found, or nil to stop with `wrongServer(found: nil)`.
    public static func route(for kind: ServerKind) -> Route? {
        switch kind {
        case .channel: return .channel
        case .gateway: return .gateway
        case .unknown: return nil
        }
    }

    public enum Detection: Equatable, Hashable, Sendable {
        /// Record the server kind and start `route(for:)` (or stop with `wrongServer(found: nil)`).
        case detected(ServerKind)
        /// A client error: record `ServerKind.unknown`, stop with `wrongServer(found: nil)`.
        case notNoxiVision
        /// Ask again after backoff.
        case retry(ConnectionFailure)
    }

    /// Auto: one `/health` answer.
    public static func detection(_ result: HealthResult) -> Detection {
        switch result {
        case .ok(let kind): return .detected(kind)
        case .httpError(let code):
            return clientErrors.contains(code) ? .notNoxiVision : .retry(.httpError(code: code))
        case .unreachable(let reason): return .retry(.unreachable(reason: reason))
        case .invalidAddress: return .retry(.unreachable(reason: .dns))
        }
    }

    public struct Alongside: Equatable, Hashable, Sendable {
        /// The server kind to record, if `/health` answered.
        public var serverKind: ServerKind?
        /// Stop: disconnect the Channel transport, route none, state `wrongServer(found: .gateway)`.
        public var stopWrongServer: Bool

        public init(serverKind: ServerKind?, stopWrongServer: Bool) {
            self.serverKind = serverKind
            self.stopWrongServer = stopWrongServer
        }
    }

    /// Channel or Gateway mode: the `/health` asked alongside. A failure changes nothing (PARITY A5 is
    /// only a check).
    public static func alongside(_ result: HealthResult, route: Route) -> Alongside {
        guard case .ok(let kind) = result else { return Alongside(serverKind: nil, stopWrongServer: false) }
        if case .gateway = kind, route == .channel {
            return Alongside(serverKind: kind, stopWrongServer: true)
        }
        return Alongside(serverKind: kind, stopWrongServer: false)
    }
}
