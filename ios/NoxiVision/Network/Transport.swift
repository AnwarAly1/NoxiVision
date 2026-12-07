import Foundation
import NoxiCore

/**
 * The connection to Claude (Android `ClaudeTransport`): the Channel WebSocket, the Gateway's REST
 * calls, or the router that picks one. Main actor; state and events come through callbacks.
 */
@MainActor
protocol ClaudeTransport: AnyObject {
    var connection: ConnectionState { get }
    var onConnection: ((ConnectionState) -> Void)? { get set }
    var onEvent: ((ServerEvent) -> Void)? { get set }

    /** Idempotent: closes any existing connection first. */
    func connect(_ endpoint: ServerEndpoint)
    /** Closes the connection and stops retrying. */
    func disconnect()
    /** While waiting to reconnect, try now (the network came back, say). */
    func retryNow()
    /** Sends over the current, confirmed connection. */
    func send(_ message: OutgoingMessage) async -> SendResult
    /** Forgets the server-side conversation (PARITY B9). */
    func resetConversation()
}

extension HttpUrl {
    /** The same address as a Foundation URL, for HTTP requests. */
    var httpURL: URL? { URL(string: url) }

    /** `ws://` or `wss://`, for `URLSessionWebSocketTask`. */
    var webSocketURL: URL? { URL(string: webSocketString) }
}

/**
 * Foundation's network errors in the terms of Android's exceptions, which NoxiCore's
 * `FailureClassifier` reads (PARITY A10).
 */
enum IOErrors {
    static func info(_ error: Error) -> IOErrorInfo {
        guard let urlError = error as? URLError else { return IOErrorInfo(.other, message: String(describing: error)) }
        switch urlError.code {
        case .timedOut:
            return IOErrorInfo(.socketTimeout, message: "timeout")
        case .cannotFindHost, .dnsLookupFailed:
            return IOErrorInfo(.unknownHost, message: "Unable to resolve host")
        case .cannotConnectToHost:
            return IOErrorInfo(.connect, message: "Connection refused")
        case .notConnectedToInternet, .internationalRoamingOff, .dataNotAllowed, .networkConnectionLost:
            return IOErrorInfo(.noRouteToHost, message: "Network is unreachable")
        default:
            return IOErrorInfo(.other, message: urlError.localizedDescription)
        }
    }

    /** No answer was ever going to come: the URL could not be built. */
    static let invalidAddress = IOErrorInfo(.unknownHost, message: "invalid address")
}

/** The plain HTTP requests both transports and Test Connection make, with NoxiCore's rules. */
enum ServerRequests {
    /** `GET /health`, no auth (PARITY A5): on Connect, in Auto mode, and by Test Connection. */
    static func health(_ endpoint: ServerEndpoint) async -> HealthResult {
        guard let base = EndpointUrls.httpBase(endpoint), let url = EndpointUrls.health(base).httpURL else {
            return .invalidAddress
        }
        let request = URLRequest(
            url: url,
            cachePolicy: .reloadIgnoringLocalCacheData,
            timeoutInterval: TimeInterval(HealthProbe.defaultTimeoutMs) / 1_000
        )
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            return HealthProbe.result(statusCode: code, body: String(decoding: data, as: UTF8.self))
        } catch {
            return HealthProbe.result(error: IOErrors.info(error))
        }
    }

    /**
     * `GET /tools` with the gateway key (Android `GatewayKeyCheck`): `/health` needs no key, so it
     * cannot tell whether the key is right. Once per Connect and per Test Connection.
     */
    static func checkKey(base: HttpUrl, key: String) async -> KeyCheckResult {
        guard let url = EndpointUrls.tools(base).httpURL else { return GatewayKeyCheck.result(error: IOErrors.invalidAddress) }
        var request = URLRequest(
            url: url,
            cachePolicy: .reloadIgnoringLocalCacheData,
            timeoutInterval: TimeInterval(NetworkDefaults.readTimeoutMs) / 1_000
        )
        for (name, value) in GatewayKeyCheck.headers(key: key) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        do {
            let (_, response) = try await URLSession.shared.data(for: request)
            return GatewayKeyCheck.result(statusCode: (response as? HTTPURLResponse)?.statusCode ?? 0)
        } catch {
            return GatewayKeyCheck.result(error: IOErrors.info(error))
        }
    }

    /**
     * Test Connection in the endpoint's mode (Android `ConnectionTester`, PARITY J2, J10): `/health`,
     * then a short WebSocket probe for the Channel server (the token) or `GET /tools` for the Gateway
     * (the key).
     */
    static func testConnection(_ endpoint: ServerEndpoint) async -> ConnectionTestResult {
        guard let base = EndpointUrls.httpBase(endpoint) else { return .invalidAddress }
        switch ConnectionTester.afterHealth(await health(endpoint), mode: endpoint.mode) {
        case .done(let result):
            return result
        case .checkGatewayKey:
            return ConnectionTester.afterKeyCheck(await checkKey(base: base, key: endpoint.gatewayKey))
        case .probeWebSocket(let onConnected):
            return await probeWebSocket(base: base, token: endpoint.token, onConnected: onConnected)
        }
    }

    private static func probeWebSocket(base: HttpUrl, token: String, onConnected: ConnectionTestResult) async -> ConnectionTestResult {
        guard let url = EndpointUrls.webSocket(base).webSocketURL else { return .invalidAddress }
        var request = URLRequest(url: url)
        request.setValue(ChannelTransport.authorizationHeader(token: token), forHTTPHeaderField: "Authorization")
        for (name, value) in DeviceKey.shared.headers(method: "GET", path: url.path, withKey: true) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        let task = URLSession.shared.webSocketTask(with: request)
        task.resume()
        let outcome = await withTaskGroup(of: ConnectionTestResult?.self) { group -> ConnectionTestResult in
            group.addTask {
                while true {
                    do {
                        let message = try await task.receive()
                        let text: String?
                        switch message {
                        case .string(let string): text = string
                        case .data(let data): text = String(data: data, encoding: .utf8)
                        @unknown default: text = nil
                        }
                        if let text, let result = ConnectionTester.webSocketMessage(text, onConnected: onConnected) {
                            return result
                        }
                    } catch {
                        let status = (task.response as? HTTPURLResponse)?.statusCode
                        if let status, status == 101 { return ConnectionTester.webSocketClosed }
                        return ConnectionTester.webSocketFailure(httpStatus: status, error: IOErrors.info(error))
                    }
                }
            }
            group.addTask {
                try? await Task.sleep(nanoseconds: UInt64(ConnectionTester.defaultHandshakeTimeoutMs) * 1_000_000)
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first ?? .noHandshake
        }
        if case .channelOk = outcome {
            task.cancel(
                with: URLSessionWebSocketTask.CloseCode(rawValue: ConnectionTester.closeCode) ?? .normalClosure,
                reason: Data(ConnectionTester.closeReason.utf8)
            )
        } else {
            task.cancel()
        }
        return outcome
    }
}
