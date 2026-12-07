import Foundation
import NoxiCore

/**
 * Picks the Channel or the Gateway connection on each Connect, with the rules of NoxiCore's
 * `RoutingTransport` (Android `RoutingTransport`, PROTOCOL.md §3, PARITY J10, K2).
 *
 * - Auto asks `/health` first and connects to whatever answers. While nothing answers it retries
 *   with backoff. A 4xx, or a body that is neither server, stops with a wrong-server state.
 * - Channel and Gateway connect at once; `/health` is asked alongside (PARITY A5). A Gateway at a
 *   Channel-mode address stops with a wrong-server state.
 */
@MainActor
final class RoutingConnection: ClaudeTransport {
    typealias Route = RoutingTransport.Route

    private(set) var connection: ConnectionState = .idle {
        didSet { if oldValue != connection { onConnection?(connection) } }
    }

    var onConnection: ((ConnectionState) -> Void)?
    var onEvent: ((ServerEvent) -> Void)?
    /** What `/health` said for the current connection, or nil before it answered. */
    var onServerKind: ((ServerKind?) -> Void)?
    private(set) var serverKind: ServerKind? {
        didSet { if oldValue != serverKind { onServerKind?(serverKind) } }
    }

    private let channel: ChannelConnection
    private let gateway: GatewayConnection
    private let backoff = Backoff()
    private var route: Route = .none
    private var own: ConnectionState = .idle
    private var endpoint: ServerEndpoint?
    private var generation = 0
    private var job: Task<Void, Never>?
    private var detectFailures = 0

    init() {
        channel = ChannelConnection()
        gateway = GatewayConnection()
        channel.onConnection = { [weak self] state in
            guard let self, self.route == .channel else { return }
            self.connection = state
        }
        gateway.onConnection = { [weak self] state in
            guard let self, self.route == .gateway else { return }
            self.connection = state
        }
        channel.onEvent = { [weak self] event in self?.onEvent?(event) }
        gateway.onEvent = { [weak self] event in self?.onEvent?(event) }
    }

    func connect(_ endpoint: ServerEndpoint) {
        let gen = reset()
        self.endpoint = endpoint
        if let route = RoutingTransport.route(for: endpoint.mode) {
            start(route, endpoint)
            probeAlongside(endpoint, route: route, generation: gen)
        } else {
            setOwn(.connecting(attempt: 0))
            detect(endpoint, generation: gen)
        }
    }

    func disconnect() {
        _ = reset()
        setOwn(.idle)
    }

    func retryNow() {
        switch route {
        case .channel:
            channel.retryNow()
        case .gateway:
            gateway.retryNow()
        case .none:
            guard let endpoint, case .reconnecting = own else { return }
            job?.cancel()
            setOwn(.connecting(attempt: detectFailures))
            detect(endpoint, generation: generation)
        }
    }

    func send(_ message: OutgoingMessage) async -> SendResult {
        switch route {
        case .channel: return await channel.send(message)
        case .gateway: return await gateway.send(message)
        case .none: return .notConnected
        }
    }

    /** The phone tools this phone runs (the Channel server's `hello`, PROTOCOL.md §1.8). */
    var actions: [String] {
        get { channel.actions }
        set { channel.actions = newValue }
    }

    /** Kept by the Channel connection for its next connect, whichever route is in use now. */
    func setProfile(_ profile: PhoneProfile) {
        channel.setProfile(profile)
    }

    /** Channel only: the user's answer to Claude Code's prompt. */
    @discardableResult
    func answerConfirm(id: String, allow: Bool) -> Bool {
        route == .channel && channel.answerConfirm(id: id, allow: allow)
    }

    /** Channel only: what came of a phone tool. */
    @discardableResult
    func sendActionResult(id: String, ok: Bool, text: String) -> Bool {
        route == .channel && channel.sendActionResult(id: id, ok: ok, text: text)
    }

    /** Both: a later Gateway session must not pick up a conversation the user reset. */
    func resetConversation() {
        channel.resetConversation()
        gateway.resetConversation()
    }

    private func setOwn(_ state: ConnectionState) {
        own = state
        if route == .none { connection = state }
    }

    /** Stops whatever runs; returns the new generation. */
    private func reset() -> Int {
        generation += 1
        job?.cancel()
        job = nil
        endpoint = nil
        detectFailures = 0
        serverKind = nil
        switch route {
        case .channel: channel.disconnect()
        case .gateway: gateway.disconnect()
        case .none: break
        }
        route = .none
        connection = own
        return generation
    }

    private func start(_ target: Route, _ endpoint: ServerEndpoint) {
        route = target
        switch target {
        case .channel:
            channel.connect(endpoint)
            connection = channel.connection
        case .gateway:
            gateway.connect(endpoint)
            connection = gateway.connection
        case .none:
            break
        }
    }

    /** Auto: `/health` until it answers, then the matching connection. */
    private func detect(_ endpoint: ServerEndpoint, generation gen: Int) {
        job = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                let result = await ServerRequests.health(endpoint)
                guard let self, !Task.isCancelled, gen == self.generation else { return }
                switch RoutingTransport.detection(result) {
                case .detected(let kind):
                    self.serverKind = kind
                    if let route = RoutingTransport.route(for: kind) {
                        self.start(route, endpoint)
                    } else {
                        self.setOwn(.wrongServer(found: nil))
                    }
                    return
                case .notNoxiVision:
                    self.serverKind = .unknown
                    self.setOwn(.wrongServer(found: nil))
                    return
                case .retry(let failure):
                    self.detectFailures += 1
                    let delayMs = self.backoff.delayFor(self.detectFailures)
                    self.setOwn(.reconnecting(attempt: self.detectFailures, delayMs: delayMs, cause: failure))
                    try? await Task.sleep(nanoseconds: UInt64(max(0, delayMs)) * 1_000_000)
                    guard !Task.isCancelled, gen == self.generation else { return }
                    self.setOwn(.connecting(attempt: self.detectFailures))
                }
            }
        }
    }

    /** PARITY A5 in a fixed mode: `/health` is asked once, for the record, while the connection starts. */
    private func probeAlongside(_ endpoint: ServerEndpoint, route: Route, generation gen: Int) {
        job = Task { @MainActor [weak self] in
            let result = await ServerRequests.health(endpoint)
            guard let self, gen == self.generation else { return }
            let alongside = RoutingTransport.alongside(result, route: route)
            if let kind = alongside.serverKind { self.serverKind = kind }
            if alongside.stopWrongServer {
                self.route = .none
                self.channel.disconnect()
                self.setOwn(.wrongServer(found: .gateway))
            }
        }
    }
}
