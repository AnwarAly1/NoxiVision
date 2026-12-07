import XCTest
@testable import NoxiCore

/// A seeded uniform `0..<1` source (SplitMix64), standing in for Kotlin's `Random(seed)`.
final class SeededRandom: @unchecked Sendable {
    private var state: UInt64
    init(_ seed: UInt64) { state = seed }
    func next() -> Double {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        z ^= z >> 31
        return Double(z >> 11) * 0x1.0p-53
    }
}

/// Port of android core/network BackoffTest.kt. (`delayFor(0)` is a precondition failure here, which
/// XCTest cannot catch; Kotlin's test expects `IllegalArgumentException`.)
final class BackoffTests: XCTestCase {
    func testWithoutJitterTheDelaysDoubleUpToThe30sCap() {
        let backoff = Backoff(jitter: 0.0)
        XCTAssertEqual((1...8).map { backoff.delayFor($0) }, [1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000, 30_000])
    }

    func testVeryLargeAttemptNumbersDoNotOverflow() {
        let backoff = Backoff(jitter: 0.0)
        XCTAssertEqual(backoff.delayFor(1_000), 30_000)
        XCTAssertEqual(backoff.delayFor(Int(Int32.max)), 30_000)
        XCTAssertEqual(backoff.delayFor(Int.max), 30_000)
    }

    func testJitterStaysWithinPlusOrMinus20PercentAndUnderTheCap() {
        let random = SeededRandom(42)
        let backoff = Backoff(random: random.next)
        for _ in 0..<2_000 {
            XCTAssertTrue((800...1_200).contains(backoff.delayFor(1)))
            XCTAssertTrue((6_400...9_600).contains(backoff.delayFor(4)))
            XCTAssertTrue((24_000...30_000).contains(backoff.delayFor(10)))
        }
        // The extremes of the random source.
        XCTAssertEqual(Backoff(random: { 0.0 }).delayFor(1), 800)
        XCTAssertEqual(Backoff(random: { 0.999_999_999 }).delayFor(1), 1_200)
        XCTAssertEqual(Backoff(random: { 0.999_999_999 }).delayFor(10), 30_000)
    }

    func testJitterActuallyVariesTheDelay() {
        let random = SeededRandom(7)
        let backoff = Backoff(random: random.next)
        XCTAssertGreaterThan(Set((1...50).map { _ in backoff.delayFor(3) }).count, 10)
    }
}

/// Port of android core/network EndpointUrlsTest.kt, plus HttpUrl basics.
final class EndpointUrlsTests: XCTestCase {
    func testIpv4Host() throws {
        let base = try XCTUnwrap(EndpointUrls.httpBase(ServerEndpoint(host: "192.168.1.20", port: 18790, token: "t")))
        XCTAssertEqual(base.description, "http://192.168.1.20:18790/")
        XCTAssertEqual(EndpointUrls.webSocket(base).description, "http://192.168.1.20:18790/ws")
        XCTAssertEqual(EndpointUrls.health(base).description, "http://192.168.1.20:18790/health")
        XCTAssertEqual(EndpointUrls.chat(base).url, "http://192.168.1.20:18790/chat")
        XCTAssertEqual(EndpointUrls.tools(base).url, "http://192.168.1.20:18790/tools")
        XCTAssertEqual(EndpointUrls.webSocket(base).webSocketString, "ws://192.168.1.20:18790/ws")
    }

    func testSecureEndpointUsesHttpsAndWssForTheSocket() throws {
        let base = try XCTUnwrap(EndpointUrls.httpBase(ServerEndpoint(host: "noxivision.example.com", port: 443, token: "t", secure: true)))
        XCTAssertEqual(base.description, "https://noxivision.example.com/")
        XCTAssertTrue(base.isHttps)
        XCTAssertEqual(EndpointUrls.webSocket(base).description, "https://noxivision.example.com/ws")
        XCTAssertEqual(EndpointUrls.webSocket(base).webSocketString, "wss://noxivision.example.com/ws")
        XCTAssertEqual(EndpointUrls.upload(base).description, "https://noxivision.example.com/upload")
        XCTAssertEqual(EndpointUrls.httpBase(host: "noxivision.example.com", port: 8443, secure: true)?.description, "https://noxivision.example.com:8443/")
    }

    func testPlainEndpointStaysHttpUnlessAsked() {
        XCTAssertEqual(EndpointUrls.httpBase(ServerEndpoint(host: "192.168.1.20", port: 18790, token: "t", secure: false))?.isHttps, false)
        XCTAssertEqual(EndpointUrls.httpBase(host: "192.168.1.20", port: 18790)?.isHttps, false)
    }

    func testHostnameAndSurroundingSpaces() {
        XCTAssertEqual(EndpointUrls.httpBase(host: "  my-mac.local ", port: 8080)?.description, "http://my-mac.local:8080/")
    }

    func testIpv6LiteralGetsBrackets() {
        XCTAssertEqual(EndpointUrls.httpBase(host: "fe80::1", port: 18790)?.description, "http://[fe80::1]:18790/")
    }

    func testInvalidHostsAreRejected() {
        XCTAssertNil(EndpointUrls.httpBase(host: "http://192.168.1.20", port: 18790))
        XCTAssertFalse(EndpointUrls.isValidHost(""))
        XCTAssertFalse(EndpointUrls.isValidHost("has space"))
        XCTAssertTrue(EndpointUrls.isValidHost("192.168.1.20"))
        XCTAssertNil(EndpointUrls.httpBase(host: "192.168.1.20", port: 0))
        XCTAssertNil(EndpointUrls.httpBase(host: "192.168.1.20", port: 65536))
    }

    func testAudioPathResolvesAgainstTheServerAsIosBuildsIt() throws {
        let base = try XCTUnwrap(EndpointUrls.httpBase(host: "192.168.1.20", port: 18790))
        XCTAssertEqual(EndpointUrls.resolve(base, "/files/tts-1764859200456.mp3"), "http://192.168.1.20:18790/files/tts-1764859200456.mp3")
    }

    func testHttpUrlParts() throws {
        let url = try XCTUnwrap(HttpUrl("HTTPS://User:Pa%20ss@Example.COM:8443/a/b%2Fc?q=1#frag"))
        XCTAssertEqual(url.scheme, "https")
        XCTAssertEqual(url.encodedUsername, "User")
        XCTAssertEqual(url.encodedPassword, "Pa%20ss")
        XCTAssertEqual(url.host, "example.com")
        XCTAssertEqual(url.port, 8443)
        XCTAssertEqual(url.encodedPathSegments, ["a", "b%2Fc"])
        XCTAssertEqual(url.encodedPath, "/a/b%2Fc")
        XCTAssertEqual(url.encodedQuery, "q=1")
        XCTAssertEqual(url.encodedFragment, "frag")
        XCTAssertEqual(url.url, "https://User:Pa%20ss@example.com:8443/a/b%2Fc?q=1#frag")
        XCTAssertEqual(HttpUrl.defaultPort("http"), 80)
        XCTAssertEqual(HttpUrl.defaultPort("https"), 443)
        XCTAssertEqual(HttpUrl.defaultPort("ftp"), -1)
        XCTAssertNil(HttpUrl("ftp://example.com/"))
        XCTAssertEqual(HttpUrl("http://example.com"), HttpUrl("http://example.com/"))
        XCTAssertEqual(HttpUrl(scheme: "http", host: "a.b", port: 80)?.url, "http://a.b/")
        XCTAssertNil(HttpUrl(scheme: "ws", host: "a.b", port: 80))
    }

    func testNetworkDefaults() {
        XCTAssertEqual(NetworkDefaults.connectTimeoutMs, 5_000)
        XCTAssertEqual(NetworkDefaults.pingIntervalMs, 30_000)
        XCTAssertEqual(NetworkDefaults.readTimeoutMs, 10_000)
        XCTAssertEqual(NetworkDefaults.writeTimeoutMs, 10_000)
    }
}

/// Port of android core/network MessageIdFactoryTest.kt.
final class MessageIdFactoryTests: XCTestCase {
    func testIdsAreAndroidMillisCounterAndStayUniqueWithinOneMillisecond() {
        var now: Int64 = 1_764_859_200_000
        let ids = MessageIdFactory(clock: FunctionClock { now })
        XCTAssertEqual(ids.next(), "android-1764859200000-1")
        XCTAssertEqual(ids.next(), "android-1764859200000-2")
        now += 5
        XCTAssertEqual(ids.next(), "android-1764859200005-3")
    }

    func testThePrefixIsTheCallersChoice() {
        let ids = MessageIdFactory(clock: FunctionClock { 7 }, prefix: "ios")
        XCTAssertEqual(ids.next(), "ios-7-1")
    }

    func testTheSystemClockIsEpochMillis() {
        let now = SystemWallClock().nowMs()
        let expected = Int64(Date().timeIntervalSince1970 * 1_000)
        XCTAssertLessThan(abs(now - expected), 5_000)
    }
}

/// Port of android core/network FailureClassifierTest.kt. JVM exceptions become `IOErrorInfo`.
final class FailureClassifierTests: XCTestCase {
    private func okhttpWrapped(_ cause: IOErrorInfo) -> IOErrorInfo {
        IOErrorInfo(.connect, message: "Failed to connect to /192.168.1.20:18790", cause: cause)
    }

    func testDnsFailure() {
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.unknownHost, message: "mac.local")), .dns)
    }

    func testConnectTimeoutWrappedByOkhttp() {
        XCTAssertEqual(FailureClassifier.unreachableReason(okhttpWrapped(IOErrorInfo(.socketTimeout, message: "connect timed out"))), .timeout)
    }

    func testConnectionRefusedWrappedByOkhttp() {
        XCTAssertEqual(FailureClassifier.unreachableReason(okhttpWrapped(IOErrorInfo(.connect, message: "Connection refused"))), .refused)
    }

    func testAndroidStyleRefusedMessage() {
        let error = IOErrorInfo(.connect, message: "failed to connect to /192.168.1.20 (port 18790) after 5000ms: isConnected failed: ECONNREFUSED (Connection refused)")
        XCTAssertEqual(FailureClassifier.unreachableReason(error), .refused)
    }

    func testNoRouteToHost() {
        XCTAssertEqual(FailureClassifier.unreachableReason(okhttpWrapped(IOErrorInfo(.noRouteToHost, message: "No route to host"))), .noRoute)
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.connect, message: "Network is unreachable")), .noRoute)
    }

    func testAnythingElse() {
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.other, message: "unexpected end of stream")), .other)
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.connect)), .other)
    }

    func testAnHttpResponseMeansAnHttpError() {
        XCTAssertEqual(FailureClassifier.classify(IOErrorInfo(.other, message: "x"), httpStatus: 400, opened: false), .httpError(code: 400))
    }

    func testFailureAfterOpenMeansTheConnectionDropped() {
        XCTAssertEqual(FailureClassifier.classify(IOErrorInfo(.socketTimeout, message: "sent ping but didn't receive pong"), httpStatus: nil, opened: true), .dropped)
    }

    func testFailureBeforeOpenMeansUnreachable() {
        XCTAssertEqual(FailureClassifier.classify(IOErrorInfo(.unknownHost, message: "x"), httpStatus: nil, opened: false), .unreachable(reason: .dns))
    }

    func testTheCauseChainIsSearchedEightLevelsDeep() {
        var error = IOErrorInfo(.unknownHost)
        for _ in 0..<7 { error = IOErrorInfo(.other, cause: error) }
        XCTAssertEqual(FailureClassifier.unreachableReason(error), .dns)
        error = IOErrorInfo(.other, cause: error)
        XCTAssertEqual(FailureClassifier.unreachableReason(error), .other)
    }

    func testMessagesMatchInAnyCase() {
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.connect, message: "CONNECTION REFUSED")), .refused)
        XCTAssertEqual(FailureClassifier.unreachableReason(IOErrorInfo(.connect, message: "Connect Timeout")), .timeout)
    }
}

/// Port of the pure parts of android core/network ElevenLabsClientTest.kt (the request itself is
/// platform code).
final class ElevenLabsClientTests: XCTestCase {
    func testTheRequestMatchesIos() throws {
        XCTAssertEqual(
            ElevenLabsClient.url(voiceId: "21m00Tcm4TlvDq8ikWAM").url,
            "https://api.elevenlabs.io/v1/text-to-speech/21m00Tcm4TlvDq8ikWAM/stream"
        )
        let base = try XCTUnwrap(HttpUrl("http://127.0.0.1:8080/"))
        XCTAssertEqual(ElevenLabsClient.url(voiceId: "21m00Tcm4TlvDq8ikWAM", base: base).encodedPath, "/v1/text-to-speech/21m00Tcm4TlvDq8ikWAM/stream")
        let headers = ElevenLabsClient.headers(apiKey: "sk_test")
        XCTAssertEqual(headers["xi-api-key"], "sk_test")
        XCTAssertEqual(headers["Accept"], "audio/mpeg")
        XCTAssertTrue(headers["Content-Type"]!.hasPrefix("application/json"))

        let body = ElevenLabsClient.requestBody("Bonjour, ça va ?")
        XCTAssertEqual(
            body,
            "{\"text\":\"Bonjour, ça va ?\",\"model_id\":\"eleven_flash_v2_5\",\"voice_settings\":{\"stability\":0.5,\"similarity_boost\":0.75,\"style\":0.0,\"use_speaker_boost\":true},\"optimize_streaming_latency\":3}"
        )
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any])
        XCTAssertEqual(Set(json.keys), ["text", "model_id", "voice_settings", "optimize_streaming_latency"])
        XCTAssertEqual(json["text"] as? String, "Bonjour, ça va ?")
        XCTAssertEqual(json["model_id"] as? String, "eleven_flash_v2_5")
        XCTAssertEqual((json["optimize_streaming_latency"] as? NSNumber)?.intValue, 3)
        let voice = try XCTUnwrap(json["voice_settings"] as? [String: Any])
        XCTAssertEqual(Set(voice.keys), ["stability", "similarity_boost", "style", "use_speaker_boost"])
        XCTAssertEqual((voice["stability"] as? NSNumber)?.doubleValue, 0.5)
        XCTAssertEqual((voice["similarity_boost"] as? NSNumber)?.doubleValue, 0.75)
        XCTAssertEqual((voice["style"] as? NSNumber)?.doubleValue, 0.0)
        XCTAssertEqual((voice["use_speaker_boost"] as? NSNumber)?.boolValue, true)
    }

    func testOnly200IsAudio() {
        let mp3 = Data([0x49, 0x44, 0x33, 0x04])
        XCTAssertEqual(ElevenLabsClient.result(statusCode: 200, body: mp3), .audio(mp3: mp3))
        XCTAssertEqual(ElevenLabsClient.result(statusCode: 401, body: Data("{\"detail\":{\"status\":\"invalid_api_key\"}}".utf8)), .failed(httpCode: 401))
        XCTAssertEqual(ElevenLabsClient.result(statusCode: 204, body: Data()), .failed(httpCode: 204))
        XCTAssertEqual(ElevenLabsClient.noAnswer, .failed(httpCode: nil))
    }

    func testTextWithQuotesAndNewlinesIsEscaped() throws {
        let body = ElevenLabsClient.requestBody("He said \"hi\"\nthen left")
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any])
        XCTAssertEqual(json["text"] as? String, "He said \"hi\"\nthen left")
    }
}

/// Port of android core/network ChannelCodecTest.kt (test vectors from PROTOCOL.md §5).
final class ChannelCodecTests: XCTestCase {
    private func isMalformed(_ frame: ServerFrame) -> Bool {
        if case .malformed = frame { return true }
        return false
    }

    func testStatusConnected() {
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"status","status":"connected"}"#), .status(status: "connected"))
    }

    func testThinking() {
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"thinking","text":"Looking…"}"#), .thinking(text: "Looking…"))
    }

    func testReplyWithAudioUrl() {
        let raw = #"{"type":"reply","id":"vc1764859200123-1","text":"A red mug.","audio_url":"/files/tts-1764859200456.mp3"}"#
        XCTAssertEqual(ChannelCodec.decode(raw), .reply(id: "vc1764859200123-1", text: "A red mug.", audioPath: "/files/tts-1764859200456.mp3"))
    }

    func testEditReusesTheIdAndHasNoAudioUrl() {
        let raw = #"{"type":"reply","id":"vc1764859200123-1","text":"A red ceramic mug."}"#
        XCTAssertEqual(ChannelCodec.decode(raw), .reply(id: "vc1764859200123-1", text: "A red ceramic mug.", audioPath: nil))
    }

    func testReplyWithoutAudioUrl() {
        let raw = #"{"type":"reply","id":"vc1764859299999-2","text":"No audio this time."}"#
        XCTAssertEqual(ChannelCodec.decode(raw), .reply(id: "vc1764859299999-2", text: "No audio this time.", audioPath: nil))
    }

    func testUnknownFieldsAreIgnored() {
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"reply","id":"a","text":"b","audio_url":null,"extra":{"x":1}}"#), .reply(id: "a", text: "b", audioPath: nil))
    }

    func testUnknownTypeIsReportedNotAnError() {
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"something_new","x":1}"#), .unknown(type: "something_new"))
    }

    func testNotJsonIsMalformed() {
        XCTAssertTrue(isMalformed(ChannelCodec.decode("not json")))
    }

    func testJsonThatIsNotAnObjectIsMalformed() {
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"["reply"]"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode("42")))
    }

    func testMissingOrNonStringTypeIsMalformed() {
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"status":"connected"}"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":7}"#)))
    }

    func testReplyMissingRequiredFieldsIsMalformed() {
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":"reply","text":"no id"}"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":"reply","id":"x"}"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":"reply","id":"x","text":null}"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":"status"}"#)))
        XCTAssertTrue(isMalformed(ChannelCodec.decode(#"{"type":"thinking"}"#)))
    }

    func testTextOnlyFrameFromThePhoneHasNoImageKey() {
        let encoded = ChannelCodec.encode(OutgoingFrame(id: "android-1764859200000-1", text: "[Mode: General] You are…\n\nUser: hi", source: .phone))
        XCTAssertEqual(encoded, #"{"id":"android-1764859200000-1","text":"[Mode: General] You are…\n\nUser: hi","source":"iphone"}"#)
    }

    func testFrameWithImageFromTheGlasses() throws {
        let encoded = ChannelCodec.encode(OutgoingFrame(id: "android-1764859200000-2", text: "[Mode: General] …\n\nUser: read this", source: .glasses, imageBase64: "/9j/4AAQ"))
        XCTAssertEqual(encoded, #"{"id":"android-1764859200000-2","text":"[Mode: General] …\n\nUser: read this","source":"rayban","image":"/9j/4AAQ"}"#)
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(encoded.utf8)) as? [String: Any])
        XCTAssertEqual(json["text"] as? String, "[Mode: General] …\n\nUser: read this")
    }

    func testSourceWireValuesAreExactlyIphoneAndRayban() throws {
        XCTAssertEqual(FrameSourceType.allCases.map(\.wire), ["iphone", "rayban"])
        for type in FrameSourceType.allCases {
            let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(ChannelCodec.encode(OutgoingFrame(id: "i", text: "t", source: type)).utf8)) as? [String: Any])
            XCTAssertEqual(json["source"] as? String, type.wire)
        }
    }

    func testOutgoingDescriptionDoesNotDumpTextOrImage() {
        let frame = OutgoingFrame(id: "id1", text: "secret words", source: .phone, imageBase64: "AAAA")
        for text in [String(describing: frame), String(reflecting: frame)] {
            XCTAssertFalse(text.contains("secret words"))
            XCTAssertFalse(text.contains("AAAA"))
        }
        let message = OutgoingMessage(id: "id1", text: "secret words", source: .phone, jpeg: Data([1, 2, 3]))
        XCTAssertFalse(String(describing: message).contains("secret words"))
    }
}

/// Port of android core/network HealthParserTest.kt.
final class HealthParserTests: XCTestCase {
    func testChannelServer() {
        XCTAssertEqual(
            HealthParser.parse(#"{"status":"ok","mode":"channel","clients":1,"tts":true,"auth":"required"}"#),
            .channel(clients: 1, tts: true, authRequired: true)
        )
    }

    func testGatewayServer() {
        let body = #"{"status":"ok","uptime":123.4,"mcp":{"servers":[],"totalTools":0},"skills":{"count":0,"loaded":[]},"conversations":0}"#
        XCTAssertEqual(HealthParser.parse(body), .gateway(uptimeSeconds: 123.4))
    }

    func testOtherModesAndShapesAreUnknown() {
        XCTAssertEqual(HealthParser.parse(#"{"status":"ok","mode":"something"}"#), .unknown)
        XCTAssertEqual(HealthParser.parse(#"{"status":"ok"}"#), .unknown)
        XCTAssertEqual(HealthParser.parse("ok"), .unknown)
        XCTAssertEqual(HealthParser.parse("[1,2]"), .unknown)
        XCTAssertEqual(HealthParser.parse(#"{"mode":"channel","clients":"many"}"#), .unknown)
    }

    func testHealthProbeResults() {
        XCTAssertEqual(HealthProbe.result(statusCode: 200, body: #"{"mode":"channel"}"#), .ok(.channel(clients: nil, tts: nil, authRequired: false)))
        XCTAssertEqual(HealthProbe.result(statusCode: 204, body: ""), .ok(.unknown))
        var read = false
        XCTAssertEqual(HealthProbe.result(statusCode: 503, body: { read = true; return "" }()), .httpError(code: 503))
        XCTAssertFalse(read, "the body is read only for a 2xx")
        XCTAssertEqual(HealthProbe.result(error: IOErrorInfo(.connect, message: "Connection refused")), .unreachable(reason: .refused))
    }
}

/// Port of android core/network GatewayCodecTest.kt (PROTOCOL.md §5, Gateway vectors).
final class GatewayCodecTests: XCTestCase {
    func testFirstTurnHasTextAndTheImageNoConversationId() {
        XCTAssertEqual(GatewayCodec.encode(ChatRequestDto(text: "…", images: ["/9j/4AAQ…"])), #"{"text":"…","images":["/9j/4AAQ…"]}"#)
    }

    func testLaterTurnHasNoImageAndTheConversationId() {
        XCTAssertEqual(GatewayCodec.encode(ChatRequestDto(text: "…", images: [], conversationId: "6f1c…")), #"{"text":"…","images":[],"conversation_id":"6f1c…"}"#)
    }

    func testResponseWithToolCallsWhoseResultsAreAnyJson() {
        let dto = GatewayCodec.decodeResponse(
            #"{"text":"That's a mug.","tool_calls":[{"name":"slack_send","result":{"ok":true}},{"name":"n","result":"x"},{"name":"m","result":null}],"conversation_id":"uuid","extra":1}"#
        )
        XCTAssertEqual(dto, ChatResponseDto(text: "That's a mug.", toolCalls: [ToolCallDto(name: "slack_send"), ToolCallDto(name: "n"), ToolCallDto(name: "m")], conversationId: "uuid"))
    }

    func testNotAResponse() {
        XCTAssertNil(GatewayCodec.decodeResponse("<html>"))
        XCTAssertNil(GatewayCodec.decodeResponse("[1,2]"))
    }

    func testErrorBodies() {
        XCTAssertEqual(GatewayCodec.decodeError(#"{"error":"Too many requests — try again later","retryAfter":42}"#), ErrorDto(error: "Too many requests — try again later", retryAfter: 42))
        XCTAssertEqual(GatewayCodec.decodeError(#"{"error":"Must provide text or images"}"#), ErrorDto(error: "Must provide text or images", retryAfter: nil))
        XCTAssertNil(GatewayCodec.decodeError("Bad Gateway"))
    }
}
