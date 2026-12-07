import Foundation
import NoxiCore

/**
 * Gateway mode: REST to `server/` (PROTOCOL.md §2, PARITY K1–K5), with the rules of NoxiCore's
 * `GatewayTransport`, as Android's. There is no socket, so "connected" means the last `/health`
 * answered as the Gateway. It is asked every 15 s while connected, and with backoff while not.
 *
 * - On each Connect the key is checked once (`GET /tools`); 401 stops without retrying.
 * - `/health` answering as the Channel server, or as something else, stops too (wrong server).
 * - `send` posts `/chat` and returns at once; the reply, or why there is none, comes as an event
 *   within 120 s.
 * - The `conversation_id` the server returns goes with the next message; Reset drops it, and so
 *   does a Connect to another address.
 */
@MainActor
final class GatewayConnection: ClaudeTransport {
    private(set) var connection: ConnectionState = .idle {
        didSet { if oldValue != connection { onConnection?(connection) } }
    }

    var onConnection: ((ConnectionState) -> Void)?
    var onEvent: ((ServerEvent) -> Void)?

    private let backoff = Backoff()
    private let chatSession: URLSession
    private var endpoint: ServerEndpoint?
    private var base: HttpUrl?
    private var generation = 0
    private var loop: Task<Void, Never>?
    private var failures = 0
    private var keyChecked = false
    private var chats: [UUID: Task<Void, Never>] = [:]
    private var conversationId: String?
    private var conversationGeneration = 0
    private var conversationServer: String?

    init() {
        let configuration = URLSessionConfiguration.default
        let timeout = TimeInterval(GatewayTransport.chatTimeoutMs) / 1_000
        configuration.timeoutIntervalForRequest = timeout
        configuration.timeoutIntervalForResource = timeout
        chatSession = URLSession(configuration: configuration)
    }

    func connect(_ endpoint: ServerEndpoint) {
        let server = GatewayTransport.conversationServer(endpoint)
        if server != conversationServer {
            conversationId = nil
            conversationGeneration += 1
            conversationServer = server
        }
        self.endpoint = endpoint
        base = EndpointUrls.httpBase(endpoint)
        generation += 1
        failures = 0
        keyChecked = false
        connection = .connecting(attempt: 0)
        startLoop()
    }

    /** Stops polling and drops the requests still waiting for Claude. */
    func disconnect() {
        stop()
        chats.values.forEach { $0.cancel() }
        chats.removeAll()
        connection = .idle
    }

    func retryNow() {
        guard endpoint != nil, case .reconnecting = connection else { return }
        startLoop()
    }

    func send(_ message: OutgoingMessage) async -> SendResult {
        guard let endpoint, let base, connection == .connected else { return .notConnected }
        let body = GatewayTransport.chatRequestBody(message, conversationId: conversationId)
        let chat = PendingChat(base: base, key: endpoint.gatewayKey, generation: generation, conversationGeneration: conversationGeneration)
        let id = UUID()
        chats[id] = Task { @MainActor [weak self] in
            await self?.post(messageId: message.id, chat: chat, body: body)
            self?.chats[id] = nil
        }
        return .sent
    }

    func resetConversation() {
        conversationId = nil
        conversationGeneration += 1
    }

    // MARK: - /chat

    private struct PendingChat {
        let base: HttpUrl
        let key: String
        let generation: Int
        let conversationGeneration: Int
    }

    private func post(messageId: String, chat: PendingChat, body: String) async {
        guard let url = EndpointUrls.chat(chat.base).httpURL else { return }
        var request = URLRequest(url: url, timeoutInterval: TimeInterval(GatewayTransport.chatTimeoutMs) / 1_000)
        request.httpMethod = "POST"
        request.setValue(GatewayTransport.jsonContentType, forHTTPHeaderField: "Content-Type")
        for (name, value) in GatewayKeyCheck.headers(key: chat.key) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        request.httpBody = Data(body.utf8)
        let outcome: GatewayTransport.ChatOutcome
        do {
            let (data, response) = try await chatSession.data(for: request)
            if Task.isCancelled { return }
            let http = response as? HTTPURLResponse
            outcome = GatewayTransport.chatOutcome(
                messageId: messageId,
                statusCode: http?.statusCode ?? 0,
                body: String(decoding: data, as: UTF8.self),
                retryAfterHeader: http?.value(forHTTPHeaderField: "Retry-After")
            )
        } catch {
            if Task.isCancelled { return }
            outcome = GatewayTransport.chatFailure(messageId: messageId, error: IOErrors.info(error))
        }
        // A Reset while Claude was answering wins: the next message starts a new conversation.
        if let id = outcome.conversationId, chat.conversationGeneration == conversationGeneration {
            conversationId = id
        }
        if outcome.keyRejected, chat.generation == generation {
            stop()
            connection = .keyRejected
        }
        // The server may be gone: ask /health now rather than at the next poll.
        if outcome.probeNow, chat.generation == generation, endpoint != nil {
            startLoop()
        }
        onEvent?(outcome.event)
    }

    // MARK: - /health poll

    /** (Re)starts the poll loop with a probe now. */
    private func startLoop() {
        loop?.cancel()
        let gen = generation
        loop = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                guard let self, gen == self.generation, let endpoint = self.endpoint else { return }
                let checkKey = !self.keyChecked
                if case .reconnecting = self.connection { self.connection = .connecting(attempt: self.failures) }
                let probe = await Self.probe(endpoint, checkKey: checkKey)
                guard !Task.isCancelled, gen == self.generation else { return }
                let applied = GatewayTransport.apply(
                    probe,
                    checkedKey: checkKey,
                    failures: self.failures,
                    keyChecked: self.keyChecked,
                    backoff: self.backoff
                )
                self.failures = applied.failures
                self.keyChecked = applied.keyChecked
                guard let waitMs = applied.nextProbeInMs else {
                    self.stop()
                    self.connection = applied.state
                    return
                }
                self.connection = applied.state
                try? await Task.sleep(nanoseconds: UInt64(max(0, waitMs)) * 1_000_000)
            }
        }
    }

    private static func probe(_ endpoint: ServerEndpoint, checkKey: Bool) async -> GatewayTransport.Probe {
        guard let base = EndpointUrls.httpBase(endpoint) else { return .failed(.unreachable(reason: .dns)) }
        switch GatewayTransport.probe(health: await ServerRequests.health(endpoint), checkKey: checkKey) {
        case .done(let probe):
            return probe
        case .checkKey:
            return GatewayTransport.keyProbe(await ServerRequests.checkKey(base: base, key: endpoint.gatewayKey))
        }
    }

    /** No more polling or retries until the next Connect. */
    private func stop() {
        generation += 1
        loop?.cancel()
        loop = nil
        endpoint = nil
        base = nil
        failures = 0
    }
}
