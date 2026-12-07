import Foundation

/// The rules of Android's Gateway-mode transport: REST to `server/` (PROTOCOL.md §2, PARITY K1–K5),
/// without its timers and requests, which are platform code. There is no socket, so "connected" means
/// the last `/health` answered as the Gateway (PROTOCOL.md §2.4).
/// - On each Connect the state becomes `connecting(attempt: 0)`; the conversation is forgotten when the
///   `host:port` differs from the last one's (`conversationServer`).
/// - A poll loop asks `/health` now (`probe`), with the key checked once per Connect (`checkKey`, then
///   `keyProbe`); `apply` gives the state and the wait before the next probe: `pollIntervalMs` while
///   connected, backoff while not; 401 or the wrong server stop it. While reconnecting, the state
///   becomes `connecting(attempt: failures)` when the next probe starts.
/// - `send` needs the state `.connected`; it posts `/chat` (`chatRequestBody`, header
///   `GatewayKeyCheck.header` when a key is set, `jsonContentType`) and returns at once. The answer, or
///   why there is none, arrives as an event within `chatTimeoutMs` (`chatOutcome`, `chatFailure`).
/// - The `conversation_id` the server returns goes with the next message, unless a Reset happened while
///   Claude was answering; Reset drops it (PARITY B9).
/// - Disconnect stops polling and drops the requests still waiting for Claude.
public enum GatewayTransport {
    /// PROTOCOL.md §2.4: "connected" is re-checked every 15 s.
    public static let pollIntervalMs: Int64 = 15_000

    /// PARITY K1: iOS waited 60 s; tool loops can take longer, so Android waits 120 s (read and call
    /// timeouts of `/chat`).
    public static let chatTimeoutMs: Int64 = 120_000

    /// When a 429 carries no `retryAfter` (nor a `Retry-After` header): the server's whole window.
    public static let defaultRetryAfterS = 60

    /// The `Content-Type` of the `/chat` body.
    public static let jsonContentType = "application/json; charset=utf-8"

    /// Gateway replies have no server id; this one is unique per message and never matches a user entry.
    public static func replyId(_ messageId: String) -> String { "gw-" + messageId }

    /// The `host:port` a conversation belongs to: a Connect elsewhere forgets the conversation.
    public static func conversationServer(_ endpoint: ServerEndpoint) -> String {
        "\(endpoint.host):\(endpoint.port)"
    }

    /// The `/chat` body for `message`: at most one image, the latest frame, as plain base64.
    public static func chatRequestBody(_ message: OutgoingMessage, conversationId: String?) -> String {
        let images = message.jpeg.map { [$0.base64EncodedString()] } ?? []
        return GatewayCodec.encode(ChatRequestDto(text: message.text, images: images, conversationId: conversationId))
    }

    // MARK: /health poll

    /// One probe's outcome (Kotlin's private `Probe`).
    public enum Probe: Equatable, Hashable, Sendable {
        case ok
        case keyRejected
        case wrongServer(found: ServerType?)
        case failed(ConnectionFailure)
    }

    /// What to do after `/health` answered.
    public enum ProbeStep: Equatable, Hashable, Sendable {
        case done(Probe)
        /// The Gateway answered and the key is still to be checked: `GET /tools`, then `keyProbe`.
        case checkKey
    }

    /// Android's `probe`, after `/health`. (No usable base URL for the endpoint is
    /// `.failed(.unreachable(reason: .dns))` before asking.)
    public static func probe(health: HealthResult, checkKey: Bool) -> ProbeStep {
        switch health {
        case .invalidAddress: return .done(.failed(.unreachable(reason: .dns)))
        case .unreachable(let reason): return .done(.failed(.unreachable(reason: reason)))
        case .httpError(let code): return .done(.failed(.httpError(code: code)))
        case .ok(let kind):
            switch kind {
            case .gateway: return checkKey ? .checkKey : .done(.ok)
            case .channel: return .done(.wrongServer(found: .channel))
            case .unknown: return .done(.wrongServer(found: nil))
            }
        }
    }

    public static func keyProbe(_ result: KeyCheckResult) -> Probe {
        switch result {
        case .accepted: return .ok
        case .rejected: return .keyRejected
        case .httpError(let code): return .failed(.httpError(code: code))
        case .unreachable(let reason): return .failed(.unreachable(reason: reason))
        }
    }

    /// A probe's effect (Android's `applyLocked`).
    public struct Applied: Equatable, Hashable, Sendable {
        /// The connection state to show.
        public var state: ConnectionState
        /// Consecutive failed probes.
        public var failures: Int
        /// True once the key was checked this Connect.
        public var keyChecked: Bool
        /// The wait before the next probe, or nil to stop polling (and forget the endpoint) until the
        /// next Connect.
        public var nextProbeInMs: Int64?

        public init(state: ConnectionState, failures: Int, keyChecked: Bool, nextProbeInMs: Int64?) {
            self.state = state
            self.failures = failures
            self.keyChecked = keyChecked
            self.nextProbeInMs = nextProbeInMs
        }
    }

    public static func apply(
        _ probe: Probe,
        checkedKey: Bool,
        failures: Int,
        keyChecked: Bool,
        backoff: Backoff,
        pollIntervalMs: Int64 = GatewayTransport.pollIntervalMs
    ) -> Applied {
        switch probe {
        case .ok:
            return Applied(state: .connected, failures: 0, keyChecked: keyChecked || checkedKey, nextProbeInMs: pollIntervalMs)
        case .keyRejected:
            return Applied(state: .keyRejected, failures: 0, keyChecked: keyChecked, nextProbeInMs: nil)
        case .wrongServer(let found):
            return Applied(state: .wrongServer(found: found), failures: 0, keyChecked: keyChecked, nextProbeInMs: nil)
        case .failed(let failure):
            let attempt = failures + 1
            let delayMs = backoff.delayFor(attempt)
            return Applied(
                state: .reconnecting(attempt: attempt, delayMs: delayMs, cause: failure),
                failures: attempt,
                keyChecked: keyChecked,
                nextProbeInMs: delayMs
            )
        }
    }

    // MARK: /chat

    /// The result of one `/chat` request.
    public struct ChatOutcome: Equatable, Hashable, Sendable {
        /// The event to emit.
        public var event: ServerEvent
        /// The conversation id to keep for the next message (only from a reply that carries one; apply it
        /// only if no Reset happened since the request was sent).
        public var conversationId: String?
        /// 401: stop polling, state `.keyRejected` (if the Connect that sent it is still current).
        public var keyRejected: Bool
        /// The request did not reach the server: probe `/health` now rather than at the next poll.
        public var probeNow: Bool

        public init(event: ServerEvent, conversationId: String? = nil, keyRejected: Bool = false, probeNow: Bool = false) {
            self.event = event
            self.conversationId = conversationId
            self.keyRejected = keyRejected
            self.probeNow = probeNow
        }
    }

    /// An HTTP answer to `/chat` for message `messageId`. `retryAfterHeader`: the response's
    /// `Retry-After` header (OkHttp's `header()`, the last one), if any.
    public static func chatOutcome(messageId: String, statusCode: Int, body: String, retryAfterHeader: String?) -> ChatOutcome {
        switch statusCode {
        case 200:
            guard let response = GatewayCodec.decodeResponse(body) else {
                return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .invalidResponse))
            }
            let tools = response.toolCalls.map(\.name).filter { !Kt.isBlank($0) }
            return ChatOutcome(
                event: .reply(id: replyId(messageId), text: response.text, audioUrl: nil, toolNames: tools),
                conversationId: response.conversationId
            )
        case 401:
            return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .keyRejected), keyRejected: true)
        case 429:
            let seconds = GatewayCodec.decodeError(body)?.retryAfter
                ?? retryAfterHeader.flatMap { Kt.toIntOrNull(Kt.trim($0)) }
                ?? defaultRetryAfterS
            return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .rateLimited(retryAfterSeconds: max(seconds, 1))))
        default:
            let error = GatewayCodec.decodeError(body)?.error.flatMap { Kt.isBlank($0) ? nil : $0 }
            return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .serverError(code: statusCode, message: error)))
        }
    }

    /// `/chat` failed without an HTTP answer: a timeout (`InterruptedIOException` that is not a connect
    /// failure: the server may still finish the turn), else unreachable, and `/health` is asked now.
    public static func chatFailure(messageId: String, error: IOErrorInfo) -> ChatOutcome {
        if error.isInterruptedIO && !isConnectFailure(error) {
            return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .timeout))
        }
        let reason = FailureClassifier.unreachableReason(error)
        return ChatOutcome(event: .requestFailed(messageId: messageId, failure: .unreachable(reason: reason)), probeNow: true)
    }

    /// `ConnectException`, `UnknownHostException`, `NoRouteToHostException`, or a message containing
    /// "connect" in any case (the error itself, not its causes).
    public static func isConnectFailure(_ error: IOErrorInfo) -> Bool {
        switch error.kind {
        case .connect, .unknownHost, .noRouteToHost: return true
        default: return Kt.contains(error.message ?? "", "connect", ignoreCase: true)
        }
    }
}
