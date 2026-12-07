import XCTest
@testable import NoxiCore

/// The decision parts of android core/network ConnectionTesterTest, RoutingTransportTest,
/// ChannelTransportTest and GatewayTransportTest. Their sockets, requests and timers are platform code;
/// these are the rules those tests check.
final class ConnectionTesterTests: XCTestCase {
    private let channelHealth = #"{"status":"ok","mode":"channel","clients":0,"tts":false,"auth":"required"}"#
    private let gatewayHealth = #"{"status":"ok","uptime":123.4,"mcp":{"servers":[],"totalTools":0},"skills":{"count":0,"loaded":[]},"conversations":0}"#
    private let statusConnected = #"{"type":"status","status":"connected"}"#

    func testChannelServerWithAValidToken() {
        let health = HealthProbe.result(statusCode: 200, body: channelHealth)
        let step = ConnectionTester.afterHealth(health, mode: .auto)
        XCTAssertEqual(step, .probeWebSocket(onConnected: .channelOk(clients: 0, serverTts: false)))
        XCTAssertNil(ConnectionTester.webSocketMessage(#"{"type":"thinking","text":"x"}"#, onConnected: .channelOk(clients: 0, serverTts: false)))
        XCTAssertEqual(ConnectionTester.webSocketMessage(statusConnected, onConnected: .channelOk(clients: 0, serverTts: false)), .channelOk(clients: 0, serverTts: false))
        XCTAssertEqual(ChannelTransport.authorizationHeader(token: "token-123"), "Bearer token-123")
        XCTAssertEqual(ConnectionTester.closeCode, 1000)
        XCTAssertEqual(ConnectionTester.closeReason, "connection test")
    }

    func testChannelServerWithAWrongToken() {
        XCTAssertEqual(ConnectionTester.webSocketFailure(httpStatus: 401, error: IOErrorInfo(.other)), .tokenRejected)
    }

    func testChannelServerThatNeverConfirms() {
        XCTAssertEqual(ConnectionTester.webSocketClosed, .noHandshake)
        XCTAssertNil(ConnectionTester.webSocketMessage(#"{"type":"status","status":"starting"}"#, onConnected: .channelOk(clients: nil, serverTts: nil)))
        XCTAssertEqual(ConnectionTester.defaultHandshakeTimeoutMs, 5_000)
    }

    func testOtherWebSocketFailures() {
        XCTAssertEqual(ConnectionTester.webSocketFailure(httpStatus: 500, error: IOErrorInfo(.other)), .httpError(code: 500))
        // 403 is a server that takes only paired phones (AssistantTests).
        XCTAssertEqual(ConnectionTester.webSocketFailure(httpStatus: nil, error: IOErrorInfo(.connect, message: "Connection refused")), .unreachable(reason: .refused))
    }

    func testGatewayServerHasItsKeyCheckedOnToolsWithoutAWebSocketProbe() {
        XCTAssertEqual(ConnectionTester.afterHealth(HealthProbe.result(statusCode: 200, body: gatewayHealth), mode: .gateway), .checkGatewayKey)
        XCTAssertEqual(ConnectionTester.afterKeyCheck(GatewayKeyCheck.result(statusCode: 200)), .gatewayOk)
        XCTAssertEqual(GatewayKeyCheck.headers(key: "gk-1"), ["X-Gateway-Key": "gk-1"])
        XCTAssertEqual(GatewayKeyCheck.headers(key: ""), [:])
    }

    func testGatewayServerWithAWrongKey() {
        XCTAssertEqual(ConnectionTester.afterHealth(HealthProbe.result(statusCode: 200, body: gatewayHealth), mode: .auto), .checkGatewayKey)
        XCTAssertEqual(ConnectionTester.afterKeyCheck(GatewayKeyCheck.result(statusCode: 401)), .gatewayKeyRejected)
        XCTAssertEqual(ConnectionTester.afterKeyCheck(GatewayKeyCheck.result(statusCode: 500)), .httpError(code: 500))
        XCTAssertEqual(ConnectionTester.afterKeyCheck(GatewayKeyCheck.result(error: IOErrorInfo(.unknownHost))), .unreachable(reason: .dns))
    }

    func testTheModeAsksForTheOtherServer() {
        XCTAssertEqual(ConnectionTester.afterHealth(.ok(HealthParser.parse(gatewayHealth)), mode: .channel), .done(.wrongServer(found: .gateway)))
        XCTAssertEqual(ConnectionTester.afterHealth(.ok(HealthParser.parse(channelHealth)), mode: .gateway), .done(.wrongServer(found: .channel)))
    }

    func testSomethingElseAnsweringHealth() {
        XCTAssertEqual(ConnectionTester.afterHealth(HealthProbe.result(statusCode: 200, body: "<html>router</html>"), mode: .auto), .done(.unknownServer))
    }

    func testHealthHttpError() {
        XCTAssertEqual(ConnectionTester.afterHealth(HealthProbe.result(statusCode: 503, body: ""), mode: .auto), .done(.httpError(code: 503)))
    }

    func testNothingListening() {
        let health = HealthProbe.result(error: IOErrorInfo(.connect, message: "Failed to connect to /127.0.0.1:1", cause: IOErrorInfo(.connect, message: "Connection refused")))
        XCTAssertEqual(ConnectionTester.afterHealth(health, mode: .auto), .done(.unreachable(reason: .refused)))
    }

    func testInvalidAddress() {
        XCTAssertNil(EndpointUrls.httpBase(ServerEndpoint(host: "http://x", port: 18790, token: "t")))
        XCTAssertEqual(ConnectionTester.afterHealth(.invalidAddress, mode: .auto), .done(.invalidAddress))
    }
}

final class RoutingTransportTests: XCTestCase {
    private let gateway = ServerKind.gateway(uptimeSeconds: 1)
    private let channel = ServerKind.channel(clients: 0, tts: false, authRequired: true)

    func testTheModePicksTheRoute() {
        XCTAssertNil(RoutingTransport.route(for: ConnectionMode.auto))
        XCTAssertEqual(RoutingTransport.route(for: ConnectionMode.channel), .channel)
        XCTAssertEqual(RoutingTransport.route(for: ConnectionMode.gateway), .gateway)
    }

    func testAutoConnectsToWhateverHealthFinds() {
        XCTAssertEqual(RoutingTransport.detection(.ok(channel)), .detected(channel))
        XCTAssertEqual(RoutingTransport.route(for: channel), .channel)
        XCTAssertEqual(RoutingTransport.detection(.ok(gateway)), .detected(gateway))
        XCTAssertEqual(RoutingTransport.route(for: gateway), .gateway)
    }

    func testAutoKeepsAskingWithBackoffWhileNothingAnswers() {
        XCTAssertEqual(RoutingTransport.detection(.unreachable(reason: .refused)), .retry(.unreachable(reason: .refused)))
        XCTAssertEqual(RoutingTransport.detection(.invalidAddress), .retry(.unreachable(reason: .dns)))
        let backoff = Backoff(jitter: 0)
        XCTAssertEqual(backoff.delayFor(1), 1_000)
        XCTAssertEqual(backoff.delayFor(2), 2_000)
    }

    func testAutoStopsOnSomethingThatIsNotANoxiVisionServer() {
        XCTAssertEqual(RoutingTransport.detection(.ok(.unknown)), .detected(.unknown))
        XCTAssertNil(RoutingTransport.route(for: ServerKind.unknown))
    }

    func testAutoTreatsAClientErrorOnHealthAsAnotherServerAndAServerErrorAsARetry() {
        XCTAssertEqual(RoutingTransport.detection(.httpError(code: 404)), .notNoxiVision)
        XCTAssertEqual(RoutingTransport.detection(.httpError(code: 400)), .notNoxiVision)
        XCTAssertEqual(RoutingTransport.detection(.httpError(code: 499)), .notNoxiVision)
        XCTAssertEqual(RoutingTransport.detection(.httpError(code: 503)), .retry(.httpError(code: 503)))
        XCTAssertEqual(RoutingTransport.detection(.httpError(code: 302)), .retry(.httpError(code: 302)))
    }

    func testChannelModeStopsIfTheGatewayAnswersThere() {
        XCTAssertEqual(RoutingTransport.alongside(.ok(gateway), route: .channel), RoutingTransport.Alongside(serverKind: gateway, stopWrongServer: true))
    }

    func testChannelModeKeepsConnectingWhenHealthFails() {
        XCTAssertEqual(RoutingTransport.alongside(.unreachable(reason: .timeout), route: .channel), RoutingTransport.Alongside(serverKind: nil, stopWrongServer: false))
        XCTAssertEqual(RoutingTransport.alongside(.httpError(code: 500), route: .channel), RoutingTransport.Alongside(serverKind: nil, stopWrongServer: false))
        XCTAssertEqual(RoutingTransport.alongside(.ok(channel), route: .channel), RoutingTransport.Alongside(serverKind: channel, stopWrongServer: false))
    }

    func testGatewayModeRecordsTheKindAndLeavesTheWrongServerToTheGatewayTransport() {
        XCTAssertEqual(RoutingTransport.alongside(.ok(gateway), route: .gateway), RoutingTransport.Alongside(serverKind: gateway, stopWrongServer: false))
        XCTAssertEqual(RoutingTransport.alongside(.ok(channel), route: .gateway), RoutingTransport.Alongside(serverKind: channel, stopWrongServer: false))
    }
}

final class ChannelTransportTests: XCTestCase {
    private let base = HttpUrl("http://192.168.1.20:18790/")

    func testTheTokenGoesInTheAuthorizationHeaderAndConnectsAfterTheStatusFrame() {
        XCTAssertEqual(ChannelTransport.authorizationHeader(token: "0123456789abcdef0123456789abcdef"), "Bearer 0123456789abcdef0123456789abcdef")
        XCTAssertEqual(ChannelTransport.onMessage(#"{"type":"status","status":"connected"}"#, base: base), .connected)
        XCTAssertEqual(ChannelTransport.onMessage(#"{"type":"status","status":"other"}"#, base: base), .ignored(log: nil))
        XCTAssertEqual(ChannelTransport.defaultHandshakeTimeoutMs, 10_000)
        XCTAssertEqual(ChannelTransport.handshakeFailure, .handshakeTimeout)
    }

    func test401MeansTokenRejectedAndNoRetry() {
        XCTAssertEqual(ChannelTransport.onFailure(httpStatus: 401, error: IOErrorInfo(.other), opened: false), .authFailed)
    }

    func testOtherFailuresRetry() {
        XCTAssertEqual(ChannelTransport.onFailure(httpStatus: nil, error: IOErrorInfo(.connect, message: "Connection refused"), opened: false), .retry(.unreachable(reason: .refused)))
        XCTAssertEqual(ChannelTransport.onFailure(httpStatus: 500, error: IOErrorInfo(.other), opened: false), .retry(.httpError(code: 500)))
        XCTAssertEqual(ChannelTransport.onFailure(httpStatus: nil, error: IOErrorInfo(.other, message: "pong"), opened: true), .retry(.dropped))
        XCTAssertEqual(ChannelTransport.closedFailure, .dropped)
        XCTAssertEqual(ChannelTransport.invalidAddressFailure, .unreachable(reason: .dns))
    }

    func testReplyAndThinkingFramesBecomeEventsUnknownAndMalformedFramesAreIgnored() {
        XCTAssertEqual(ChannelTransport.onMessage(#"{"type":"something_new","x":1}"#, base: base), .ignored(log: "ignored frame type 'something_new'"))
        if case .ignored(let log?) = ChannelTransport.onMessage("not json", base: base) {
            XCTAssertTrue(log.hasPrefix("ignored malformed frame: "), log)
        } else {
            XCTFail("not json must be ignored with a log line")
        }
        XCTAssertEqual(ChannelTransport.onMessage(#"{"type":"thinking","text":"Looking…"}"#, base: base), .event(.thinking(text: "Looking…")))
        XCTAssertEqual(
            ChannelTransport.onMessage(#"{"type":"reply","id":"vc1-1","text":"A red mug.","audio_url":"/files/tts-1.mp3"}"#, base: base),
            .event(.reply(id: "vc1-1", text: "A red mug.", audioUrl: "http://192.168.1.20:18790/files/tts-1.mp3"))
        )
        XCTAssertEqual(
            ChannelTransport.onMessage(#"{"type":"reply","id":"vc1-1","text":"A red ceramic mug."}"#, base: base),
            .event(.reply(id: "vc1-1", text: "A red ceramic mug.", audioUrl: nil))
        )
        XCTAssertEqual(
            ChannelTransport.onMessage(#"{"type":"reply","id":"vc1-1","text":"x","audio_url":"/a.mp3"}"#, base: nil),
            .event(.reply(id: "vc1-1", text: "x", audioUrl: nil))
        )
    }

    func testSendWritesTheClientFrame() {
        XCTAssertEqual(
            ChannelTransport.socketFrame(OutgoingMessage(id: "android-1-1", text: "[Mode: General] P\n\nUser: hi", source: .phone)),
            #"{"id":"android-1-1","text":"[Mode: General] P\n\nUser: hi","source":"iphone"}"#
        )
    }

    private func jpegOf(_ size: Int) -> Data {
        var bytes = [UInt8](repeating: 0, count: size)
        for i in 0..<size { bytes[i] = UInt8(truncatingIfNeeded: i) }
        bytes[0] = 0xFF
        if size > 1 { bytes[1] = 0xD8 }
        return Data(bytes)
    }

    func testAJpegOver100000BytesIsUploadedAsMultipart() {
        let jpeg = jpegOf(100_001)
        XCTAssertTrue(ChannelTransport.shouldUpload(jpeg))
        let body = ChannelTransport.uploadBody(OutgoingMessage(id: "android-1-1", text: "[Mode: General] P\n\nUser: hi", source: .phone, jpeg: jpeg), jpeg: jpeg, boundary: "b")
        XCTAssertTrue(body.contentType.hasPrefix("multipart/form-data; boundary="))
        // ISO-8859-1, as the Kotlin test reads it.
        let latin1 = String(body.data.map { Character(Unicode.Scalar($0)) })
        XCTAssertTrue(latin1.contains("Content-Disposition: form-data; name=\"id\"\r\n\r\nandroid-1-1\r\n"))
        XCTAssertTrue(latin1.contains("name=\"source\"\r\n\r\niphone\r\n"))
        XCTAssertTrue(latin1.contains("[Mode: General] P\n\nUser: hi"))
        XCTAssertTrue(latin1.contains("Content-Disposition: form-data; name=\"image\"; filename=\"frame.jpg\"\r\nContent-Type: image/jpeg"))
        XCTAssertNotNil(body.data.range(of: jpeg))
        XCTAssertTrue(ChannelTransport.isUploadAccepted(statusCode: 204))
        XCTAssertFalse(ChannelTransport.isUploadAccepted(statusCode: 200))
        XCTAssertFalse(ChannelTransport.isUploadAccepted(statusCode: 500))
    }

    func testTheMultipartBodyIsOkHttpsByteForByte() {
        var body = MultipartBody(boundary: "B")
        body.addFormDataPart(name: "a\"b\nc\rd", value: "v")
        body.addFormDataPart(name: "f", filename: "x.jpg", contentType: "image/jpeg", data: Data([0x01]))
        XCTAssertEqual(
            String(decoding: body.data, as: UTF8.self),
            "--B\r\nContent-Disposition: form-data; name=\"a%22b%0Ac%0Dd\"\r\n\r\nv\r\n--B\r\nContent-Disposition: form-data; name=\"f\"; filename=\"x.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n\u{01}\r\n--B--\r\n"
        )
        XCTAssertEqual(body.contentType, "multipart/form-data; boundary=B")
    }

    func testExactly100000BytesStillGoesOverTheSocketAsBase64() {
        let jpeg = jpegOf(100_000)
        XCTAssertFalse(ChannelTransport.shouldUpload(jpeg))
        XCTAssertEqual(
            ChannelTransport.socketFrame(OutgoingMessage(id: "android-1-2", text: "hi", source: .phone, jpeg: jpeg)),
            #"{"id":"android-1-2","text":"hi","source":"iphone","image":""# + jpeg.base64EncodedString() + #""}"#
        )
    }

    func testAFailedUploadFallsBackToTheSocketWithTheImage() {
        let jpeg = jpegOf(150_000)
        let frame = ChannelTransport.socketFrame(OutgoingMessage(id: "android-1-3", text: "hi", source: .glasses, jpeg: jpeg))
        XCTAssertTrue(frame.hasPrefix(#"{"id":"android-1-3","text":"hi","source":"rayban","image":""#))
        XCTAssertTrue(frame.contains(jpeg.base64EncodedString()))
    }

    func testTheDefaultBoundaryIsALowerCaseUuid() {
        let body = ChannelTransport.uploadBody(OutgoingMessage(id: "i", text: "t", source: .phone), jpeg: Data([1]))
        XCTAssertEqual(body.boundary, body.boundary.lowercased())
        XCTAssertNotNil(UUID(uuidString: body.boundary))
    }
}

final class GatewayTransportTests: XCTestCase {
    private let gatewayHealth = #"{"status":"ok","uptime":123.4,"mcp":{"servers":[],"totalTools":0},"skills":{"count":0,"loaded":[]},"conversations":0}"#

    func testConnectsOnceHealthAnswersAsTheGatewayAndTheKeyIsAccepted() {
        let health = HealthProbe.result(statusCode: 200, body: gatewayHealth)
        XCTAssertEqual(GatewayTransport.probe(health: health, checkKey: true), .checkKey)
        let probe = GatewayTransport.keyProbe(GatewayKeyCheck.result(statusCode: 200))
        XCTAssertEqual(probe, .ok)
        let applied = GatewayTransport.apply(probe, checkedKey: true, failures: 0, keyChecked: false, backoff: Backoff(jitter: 0))
        XCTAssertEqual(applied, GatewayTransport.Applied(state: .connected, failures: 0, keyChecked: true, nextProbeInMs: 15_000))
        // Once the key was checked, the next polls only ask /health.
        XCTAssertEqual(GatewayTransport.probe(health: health, checkKey: false), .done(.ok))
    }

    func testARejectedKeyStopsWithoutRetrying() {
        let probe = GatewayTransport.keyProbe(GatewayKeyCheck.result(statusCode: 401))
        XCTAssertEqual(probe, .keyRejected)
        XCTAssertEqual(
            GatewayTransport.apply(probe, checkedKey: true, failures: 2, keyChecked: false, backoff: Backoff(jitter: 0)),
            GatewayTransport.Applied(state: .keyRejected, failures: 0, keyChecked: false, nextProbeInMs: nil)
        )
    }

    func testTheChannelServerAtThisAddressStopsWithWrongServer() {
        let step = GatewayTransport.probe(health: .ok(.channel(clients: 0, tts: false, authRequired: true)), checkKey: true)
        XCTAssertEqual(step, .done(.wrongServer(found: .channel)))
        XCTAssertEqual(GatewayTransport.probe(health: .ok(.unknown), checkKey: true), .done(.wrongServer(found: nil)))
        XCTAssertEqual(
            GatewayTransport.apply(.wrongServer(found: .channel), checkedKey: false, failures: 0, keyChecked: false, backoff: Backoff(jitter: 0)),
            GatewayTransport.Applied(state: .wrongServer(found: .channel), failures: 0, keyChecked: false, nextProbeInMs: nil)
        )
    }

    func testAnUnreachableGatewayIsRetriedWithBackoffUntilItAnswers() {
        let backoff = Backoff(jitter: 0)
        let step = GatewayTransport.probe(health: .httpError(code: 503), checkKey: true)
        XCTAssertEqual(step, .done(.failed(.httpError(code: 503))))
        let first = GatewayTransport.apply(.failed(.httpError(code: 503)), checkedKey: false, failures: 0, keyChecked: false, backoff: backoff)
        XCTAssertEqual(first, GatewayTransport.Applied(state: .reconnecting(attempt: 1, delayMs: 1_000, cause: .httpError(code: 503)), failures: 1, keyChecked: false, nextProbeInMs: 1_000))
        let second = GatewayTransport.apply(.failed(.httpError(code: 503)), checkedKey: false, failures: first.failures, keyChecked: false, backoff: backoff)
        XCTAssertEqual(second, GatewayTransport.Applied(state: .reconnecting(attempt: 2, delayMs: 2_000, cause: .httpError(code: 503)), failures: 2, keyChecked: false, nextProbeInMs: 2_000))
        XCTAssertEqual(GatewayTransport.probe(health: .unreachable(reason: .refused), checkKey: false), .done(.failed(.unreachable(reason: .refused))))
        XCTAssertEqual(GatewayTransport.probe(health: .invalidAddress, checkKey: false), .done(.failed(.unreachable(reason: .dns))))
        XCTAssertEqual(GatewayTransport.keyProbe(.httpError(code: 500)), .failed(.httpError(code: 500)))
        XCTAssertEqual(GatewayTransport.keyProbe(.unreachable(reason: .timeout)), .failed(.unreachable(reason: .timeout)))
    }

    func testTheHealthPollNoticesAGatewayThatWentAway() {
        let applied = GatewayTransport.apply(.failed(.httpError(code: 502)), checkedKey: false, failures: 0, keyChecked: true, backoff: Backoff(jitter: 0))
        XCTAssertEqual(applied.state, .reconnecting(attempt: 1, delayMs: 1_000, cause: .httpError(code: 502)))
        XCTAssertTrue(applied.keyChecked, "the key is checked once per Connect")
    }

    func testFirstTurnHasTheImageAndNoConversationIdTheNextOneKeepsTheId() {
        let jpeg = Data([0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3])
        let first = GatewayTransport.chatRequestBody(OutgoingMessage(id: "android-1-1", text: "[Mode: General] …\n\nUser: hi", source: .phone, jpeg: jpeg), conversationId: nil)
        XCTAssertEqual(first, #"{"text":"[Mode: General] …\n\nUser: hi","images":[""# + jpeg.base64EncodedString() + #""]}"#)
        let outcome = GatewayTransport.chatOutcome(
            messageId: "android-1-1",
            statusCode: 200,
            body: #"{"text":"A red mug.","tool_calls":[{"name":"slack_send","result":{"ok":true}},{"name":"calendar_list","result":[1,2]}],"conversation_id":"6f1c-uuid"}"#,
            retryAfterHeader: nil
        )
        XCTAssertEqual(outcome, GatewayTransport.ChatOutcome(
            event: .reply(id: "gw-android-1-1", text: "A red mug.", audioUrl: nil, toolNames: ["slack_send", "calendar_list"]),
            conversationId: "6f1c-uuid"
        ))
        let second = GatewayTransport.chatRequestBody(OutgoingMessage(id: "android-1-2", text: "hi", source: .phone), conversationId: outcome.conversationId)
        XCTAssertEqual(second, #"{"text":"hi","images":[],"conversation_id":"6f1c-uuid"}"#)
        let secondOutcome = GatewayTransport.chatOutcome(messageId: "android-1-2", statusCode: 200, body: #"{"text":"Still a mug.","tool_calls":[],"conversation_id":"6f1c-uuid"}"#, retryAfterHeader: nil)
        XCTAssertEqual(secondOutcome.event, .reply(id: "gw-android-1-2", text: "Still a mug.", audioUrl: nil, toolNames: []))
        XCTAssertEqual(GatewayTransport.jsonContentType, "application/json; charset=utf-8")
    }

    func test429ReportsTheWaitTheServerAsksFor() {
        let body = #"{"error":"Too many requests — try again later","retryAfter":17}"#
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "android-1-1", statusCode: 429, body: body, retryAfterHeader: nil),
            GatewayTransport.ChatOutcome(event: .requestFailed(messageId: "android-1-1", failure: .rateLimited(retryAfterSeconds: 17)))
        )
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "m", statusCode: 429, body: "", retryAfterHeader: " 30 ").event,
            .requestFailed(messageId: "m", failure: .rateLimited(retryAfterSeconds: 30))
        )
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "m", statusCode: 429, body: "", retryAfterHeader: nil).event,
            .requestFailed(messageId: "m", failure: .rateLimited(retryAfterSeconds: 60))
        )
    }

    func test500CarriesTheServersErrorText() {
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "android-1-1", statusCode: 500, body: #"{"error":"MCP server slack crashed"}"#, retryAfterHeader: nil).event,
            .requestFailed(messageId: "android-1-1", failure: .serverError(code: 500, message: "MCP server slack crashed"))
        )
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "m", statusCode: 502, body: "Bad Gateway", retryAfterHeader: nil).event,
            .requestFailed(messageId: "m", failure: .serverError(code: 502, message: nil))
        )
    }

    func test401OnChatStopsTheConnection() {
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "android-1-1", statusCode: 401, body: #"{"error":"Unauthorized — provide X-Gateway-Key header"}"#, retryAfterHeader: nil),
            GatewayTransport.ChatOutcome(event: .requestFailed(messageId: "android-1-1", failure: .keyRejected), keyRejected: true)
        )
    }

    func testA200ThatIsNotAChatResponse() {
        XCTAssertEqual(
            GatewayTransport.chatOutcome(messageId: "android-1-1", statusCode: 200, body: "<html>proxy</html>", retryAfterHeader: nil).event,
            .requestFailed(messageId: "android-1-1", failure: .invalidResponse)
        )
    }

    func testNoAnswerWithinTheTimeout() {
        XCTAssertEqual(
            GatewayTransport.chatFailure(messageId: "android-1-1", error: IOErrorInfo(.interruptedIO, message: "timeout")),
            GatewayTransport.ChatOutcome(event: .requestFailed(messageId: "android-1-1", failure: .timeout))
        )
        XCTAssertEqual(GatewayTransport.chatTimeoutMs, 120_000)
    }

    func testAChatThatDidNotReachTheServerProbesNow() {
        XCTAssertEqual(
            GatewayTransport.chatFailure(messageId: "m", error: IOErrorInfo(.connect, message: "Connection refused")),
            GatewayTransport.ChatOutcome(event: .requestFailed(messageId: "m", failure: .unreachable(reason: .refused)), probeNow: true)
        )
        XCTAssertEqual(
            GatewayTransport.chatFailure(messageId: "m", error: IOErrorInfo(.socketTimeout, message: "connect timed out")),
            GatewayTransport.ChatOutcome(event: .requestFailed(messageId: "m", failure: .unreachable(reason: .timeout)), probeNow: true)
        )
    }

    func testTheConversationBelongsToHostAndPort() {
        XCTAssertEqual(GatewayTransport.conversationServer(ServerEndpoint(host: "mac.local", port: 3000, token: "")), "mac.local:3000")
        XCTAssertEqual(GatewayTransport.replyId("android-1-1"), "gw-android-1-1")
        XCTAssertEqual(GatewayTransport.pollIntervalMs, 15_000)
    }
}
