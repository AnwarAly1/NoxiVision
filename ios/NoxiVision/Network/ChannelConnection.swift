import Foundation
import NoxiCore

/**
 * Channel mode: the WebSocket to `channel/server.ts` (PROTOCOL.md §1), with the rules of NoxiCore's
 * `ChannelTransport`, as Android's:
 * - the token only in the `Authorization` header;
 * - connected only after `{"type":"status","status":"connected"}`, 10 s at most after the socket opens;
 * - exponential backoff with jitter, reset on connected; no retry on 401;
 * - a ping every 30 s; a missed pong drops the socket, which reconnects;
 * - connect is idempotent (one socket at a time); callbacks from an older socket are ignored;
 * - a JPEG over 100 000 bytes goes to `POST /upload` first, and over the socket when that fails;
 * - the upgrade and `/upload` are signed with the phone's key (PROTOCOL.md §1.9); a 403 means the
 *   server takes only paired phones and not this one, retried with backoff;
 * - the assistant (PROTOCOL.md §1.8): once connected the phone says `hello` (the phone tools it runs,
 *   and its profile: the apps it opens, the user's notes for Claude), again when the profile changes,
 *   and answers prompts and tool calls with `confirm_answer` and `action_result`.
 */
@MainActor
final class ChannelConnection: NSObject, ClaudeTransport, URLSessionWebSocketDelegate {
    private(set) var connection: ConnectionState = .idle {
        didSet { if oldValue != connection { onConnection?(connection) } }
    }

    var onConnection: ((ConnectionState) -> Void)?
    var onEvent: ((ServerEvent) -> Void)?

    /** The phone tools this phone runs, said in the `hello` frame once connected. */
    var actions: [String] = []
    /** What Claude is told about the phone, in `hello` (Android `ChannelTransport.setProfile`). */
    private var profile: PhoneProfile?

    private let device = DeviceKey.shared
    private var urlSession: URLSession!
    private let backoff = Backoff()
    private var endpoint: ServerEndpoint?
    private var base: HttpUrl?
    private var socket: URLSessionWebSocketTask?
    private var opened = false
    private var failures = 0
    private var timer: Task<Void, Never>?
    private var pinger: Task<Void, Never>?

    override init() {
        super.init()
        let configuration = URLSessionConfiguration.default
        configuration.timeoutIntervalForRequest = TimeInterval(NetworkDefaults.readTimeoutMs) / 1_000
        configuration.waitsForConnectivity = false
        urlSession = URLSession(configuration: configuration, delegate: self, delegateQueue: .main)
    }

    func connect(_ endpoint: ServerEndpoint) {
        self.endpoint = endpoint
        base = EndpointUrls.httpBase(endpoint)
        failures = 0
        open()
    }

    func disconnect() {
        let old = socket
        socket = nil
        endpoint = nil
        base = nil
        failures = 0
        cancelTimers()
        old?.cancel(with: closeCode(ChannelTransport.normalClosure), reason: Data("client disconnect".utf8))
        connection = .idle
    }

    func retryNow() {
        guard endpoint != nil, case .reconnecting = connection else { return }
        open()
    }

    func send(_ message: OutgoingMessage) async -> SendResult {
        guard let endpoint, let base, socket != nil, connection == .connected else { return .notConnected }
        if let jpeg = message.jpeg, ChannelTransport.shouldUpload(jpeg) {
            if await upload(base: base, token: endpoint.token, message: message, jpeg: jpeg) { return .sent }
        }
        guard let socket, connection == .connected else { return .notConnected }
        do {
            try await socket.send(.string(ChannelTransport.socketFrame(message)))
            return .sent
        } catch {
            return .notConnected
        }
    }

    /** `POST /upload` (PROTOCOL.md §1.4). True only on `204 No Content`. */
    private func upload(base: HttpUrl, token: String, message: OutgoingMessage, jpeg: Data) async -> Bool {
        guard let url = EndpointUrls.upload(base).httpURL else { return false }
        let body = ChannelTransport.uploadBody(message, jpeg: jpeg)
        var request = URLRequest(url: url, timeoutInterval: TimeInterval(NetworkDefaults.writeTimeoutMs) / 1_000 * 3)
        request.httpMethod = "POST"
        request.setValue(ChannelTransport.authorizationHeader(token: token), forHTTPHeaderField: "Authorization")
        request.setValue(body.contentType, forHTTPHeaderField: "Content-Type")
        for (name, value) in device.headers(method: "POST", path: url.path, withKey: false) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        do {
            let (_, response) = try await URLSession.shared.upload(for: request, from: body.data)
            return ChannelTransport.isUploadAccepted(statusCode: (response as? HTTPURLResponse)?.statusCode ?? 0)
        } catch {
            return false
        }
    }

    /** Channel mode keeps no conversation on the client. */
    func resetConversation() {}

    /** The user's answer to a `confirm` prompt. False when not connected. */
    @discardableResult
    func answerConfirm(id: String, allow: Bool) -> Bool {
        sendFrame(.confirmAnswer(id: id, allow: allow))
    }

    /** What came of a phone tool; `text` goes to Claude as the tool's result. */
    @discardableResult
    func sendActionResult(id: String, ok: Bool, text: String) -> Bool {
        sendFrame(.actionResult(id: id, ok: ok, text: text))
    }

    /** Kept for every connect, and said again now when it changed. */
    func setProfile(_ profile: PhoneProfile) {
        guard !actions.isEmpty, self.profile != profile else { return }
        self.profile = profile
        sendFrame(.hello(platform: "ios", actions: actions, profile: profile))
    }

    /** Over the confirmed connection only; false when there is none. */
    @discardableResult
    private func sendFrame(_ frame: PhoneFrame) -> Bool {
        guard let socket, connection == .connected else { return false }
        socket.send(.string(ChannelCodec.encode(frame))) { _ in }
        return true
    }

    // MARK: - Socket

    private func open() {
        guard let endpoint else { return }
        let old = socket
        socket = nil
        cancelTimers()
        old?.cancel(with: .goingAway, reason: nil)
        guard let base, let url = EndpointUrls.webSocket(base).webSocketURL else {
            fail(ChannelTransport.invalidAddressFailure)
            return
        }
        connection = .connecting(attempt: failures)
        var request = URLRequest(url: url)
        request.setValue(ChannelTransport.authorizationHeader(token: endpoint.token), forHTTPHeaderField: "Authorization")
        for (name, value) in device.headers(method: "GET", path: url.path, withKey: true) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        let task = urlSession.webSocketTask(with: request)
        socket = task
        opened = false
        task.resume()
        receive(on: task)
    }

    private func receive(on task: URLSessionWebSocketTask) {
        task.receive { [weak self] result in
            Task { @MainActor [weak self] in
                guard let self, task === self.socket else { return }
                switch result {
                case let .success(message):
                    switch message {
                    case let .string(text): self.handle(text)
                    case let .data(data): if let text = String(data: data, encoding: .utf8) { self.handle(text) }
                    @unknown default: break
                    }
                    if task === self.socket { self.receive(on: task) }
                case let .failure(error):
                    self.failed(task, error: error)
                }
            }
        }
    }

    private func handle(_ text: String) {
        switch ChannelTransport.onMessage(text, base: base) {
        case .connected:
            timer?.cancel()
            timer = nil
            failures = 0
            connection = .connected
            startPinging()
            if let socket, !actions.isEmpty {
                socket.send(.string(ChannelCodec.encode(PhoneFrame.hello(platform: "ios", actions: actions, profile: profile)))) { _ in }
            }
        case .event(let event):
            onEvent?(event)
        case .ignored:
            break
        }
    }

    private func failed(_ task: URLSessionWebSocketTask, error: Error) {
        let status = (task.response as? HTTPURLResponse)?.statusCode
        // 101 is the upgrade itself: the socket opened and then broke.
        let httpStatus = status == 101 ? nil : status
        switch ChannelTransport.onFailure(httpStatus: httpStatus, error: IOErrors.info(error), opened: opened) {
        case .authFailed: authFailed()
        case .retry(let failure): fail(failure)
        }
    }

    /** Schedules the next attempt; the failed socket's late callbacks are ignored. */
    private func fail(_ failure: ConnectionFailure) {
        let old = socket
        socket = nil
        old?.cancel()
        cancelTimers()
        failures += 1
        let delayMs = backoff.delayFor(failures)
        connection = .reconnecting(attempt: failures, delayMs: delayMs, cause: failure)
        timer = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(max(0, delayMs)) * 1_000_000)
            guard let self, !Task.isCancelled, self.endpoint != nil else { return }
            self.open()
        }
    }

    private func authFailed() {
        socket?.cancel()
        socket = nil
        cancelTimers()
        endpoint = nil
        base = nil
        failures = 0
        connection = .authFailed
    }

    private func startPinging() {
        pinger?.cancel()
        pinger = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: UInt64(NetworkDefaults.pingIntervalMs) * 1_000_000)
                guard let self, !Task.isCancelled, let task = self.socket else { return }
                task.sendPing { [weak self] error in
                    guard error != nil else { return }
                    Task { @MainActor [weak self] in
                        guard let self, task === self.socket else { return }
                        self.fail(ChannelTransport.closedFailure)
                    }
                }
            }
        }
    }

    private func cancelTimers() {
        timer?.cancel()
        timer = nil
        pinger?.cancel()
        pinger = nil
    }

    private func closeCode(_ code: Int) -> URLSessionWebSocketTask.CloseCode {
        URLSessionWebSocketTask.CloseCode(rawValue: code) ?? .normalClosure
    }

    // MARK: - URLSessionWebSocketDelegate (main queue)

    nonisolated func urlSession(_ session: URLSession, webSocketTask: URLSessionWebSocketTask, didOpenWithProtocol protocol: String?) {
        Task { @MainActor [weak self] in
            guard let self, webSocketTask === self.socket else { return }
            self.opened = true
            self.timer?.cancel()
            self.timer = Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(ChannelTransport.defaultHandshakeTimeoutMs) * 1_000_000)
                guard let self, !Task.isCancelled, webSocketTask === self.socket, self.connection != .connected else { return }
                self.fail(ChannelTransport.handshakeFailure)
            }
        }
    }

    nonisolated func urlSession(
        _ session: URLSession,
        webSocketTask: URLSessionWebSocketTask,
        didCloseWith closeCode: URLSessionWebSocketTask.CloseCode,
        reason: Data?
    ) {
        Task { @MainActor [weak self] in
            guard let self, webSocketTask === self.socket else { return }
            self.fail(ChannelTransport.closedFailure)
        }
    }
}
