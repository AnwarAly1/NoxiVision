import XCTest
@testable import NoxiCore

/// Checks NoxiCore against `OracleVectors`: Android's own results (Kotlin code, kotlinx.serialization,
/// OkHttp, the JVM) for thousands of inputs, ordinary and hostile. Each test reports at most 20
/// mismatches.
final class OracleTests: XCTestCase {
    private func check<Row, Value: Equatable>(
        _ name: String,
        _ rows: [Row],
        file: StaticString = #filePath,
        line: UInt = #line,
        _ body: (Row) -> (actual: Value, expected: Value, input: String)
    ) {
        XCTAssertFalse(rows.isEmpty, "\(name): no vectors", file: file, line: line)
        var failures = 0
        for row in rows {
            let result = body(row)
            if result.actual != result.expected {
                failures += 1
                if failures <= 20 {
                    XCTFail("\(name)(\(result.input)): got \(String(reflecting: result.actual)), Android \(String(reflecting: result.expected))", file: file, line: line)
                }
            }
        }
        if failures > 20 { XCTFail("\(name): \(failures) mismatches in all", file: file, line: line) }
    }

    private func show(_ s: String) -> String { String(reflecting: s) }

    func testLanguageTagNormalize() {
        check("SpeechLanguages.normalize", OracleVectors.normalize) { row in
            (SpeechLanguages.normalize(row.0), row.1, show(row.0))
        }
    }

    func testChannelDecode() {
        check("ChannelCodec.decode", OracleVectors.channelDecode) { row in
            (ChannelCodec.decode(row.0), row.1, show(row.0))
        }
    }

    func testHealthParse() {
        check("HealthParser.parse", OracleVectors.health) { row in
            (HealthParser.parse(row.0), row.1, show(row.0))
        }
    }

    func testChatResponseDecode() {
        check("GatewayCodec.decodeResponse", OracleVectors.chatResponse) { row in
            (GatewayCodec.decodeResponse(row.0), row.1, show(row.0))
        }
    }

    func testErrorBodyDecode() {
        check("GatewayCodec.decodeError", OracleVectors.errorBody) { row in
            (GatewayCodec.decodeError(row.0), row.1, show(row.0))
        }
    }

    func testChatRequestEncode() {
        check("GatewayCodec.encode", OracleVectors.chatRequest) { row in
            (GatewayCodec.encode(ChatRequestDto(text: row.0, images: row.1, conversationId: row.2)), row.3, show(row.0))
        }
    }

    func testChannelEncode() {
        check("ChannelCodec.encode", OracleVectors.channelEncode) { row in
            (ChannelCodec.encode(OutgoingFrame(id: row.0, text: row.1, source: row.2, imageBase64: row.3)), row.4, show(row.1))
        }
    }

    func testElevenLabsBody() {
        check("ElevenLabsClient.requestBody", OracleVectors.elevenLabsBody) { row in
            (ElevenLabsClient.requestBody(row.0), row.1, show(row.0))
        }
    }

    func testHttpBase() {
        check("EndpointUrls.httpBase", OracleVectors.httpBase) { row in
            (EndpointUrls.httpBase(host: row.0, port: row.1, secure: row.2)?.url, row.3, "\(show(row.0)), \(row.1), \(row.2)")
        }
    }

    func testIsValidHost() {
        check("EndpointUrls.isValidHost", OracleVectors.isValidHost) { row in
            (EndpointUrls.isValidHost(row.0), row.1, show(row.0))
        }
    }

    func testResolve() {
        check("HttpUrl.resolve", OracleVectors.resolve) { row in
            (HttpUrl(row.0)!.resolve(row.1)?.url, row.2, "\(row.0) + \(show(row.1))")
        }
    }

    func testParse() {
        check("HttpUrl.parse", OracleVectors.parse) { row in
            (HttpUrl(row.0)?.url, row.1, show(row.0))
        }
    }

    func testParsedUrlsAreStable() {
        // Android's own output parses back to itself.
        let urls = (OracleVectors.resolve.compactMap(\.2) + OracleVectors.parse.compactMap(\.1) + OracleVectors.httpBase.compactMap(\.3))
        check("HttpUrl round trip", urls) { url in
            (HttpUrl(url)?.url, url, show(url))
        }
    }

    func testElevenLabsUrl() {
        check("ElevenLabsClient.url", OracleVectors.elevenLabsUrl) { row in
            (ElevenLabsClient.url(voiceId: row.0).url, row.1, show(row.0))
        }
    }

    func testAddPathSegments() {
        check("HttpUrl.addingPathSegments", OracleVectors.pathSegments) { row in
            (HttpUrl(row.0)!.addingPathSegments(row.1).url, row.2, "\(row.0) + \(show(row.1))")
        }
    }

    func testRetryAfterHeader() {
        check("Retry-After trim().toIntOrNull()", OracleVectors.retryAfter) { row in
            (Kt.toIntOrNull(Kt.trim(row.0)), row.1, show(row.0))
        }
        // The header is used only when the body has no retryAfter.
        check("GatewayTransport 429 header", OracleVectors.retryAfter) { row in
            let outcome = GatewayTransport.chatOutcome(messageId: "m", statusCode: 429, body: "", retryAfterHeader: row.0)
            let expected = RequestFailure.rateLimited(retryAfterSeconds: max(row.1 ?? GatewayTransport.defaultRetryAfterS, 1))
            return (outcome.event, ServerEvent.requestFailed(messageId: "m", failure: expected), show(row.0))
        }
    }

    func testBackoff() {
        check("Backoff.delayFor", OracleVectors.backoff) { row in
            (Backoff(random: { row.0 }).delayFor(row.1), row.2, "random \(row.0), attempt \(row.1)")
        }
    }

    func testDirections() {
        check("Directions.parse", OracleVectors.directions) { row in
            let parsed = Directions.parse(row.0)
            let expected = Directions.Parsed(text: row.1, trip: row.2.map { Trip(destination: $0, mode: row.3) })
            return (parsed, expected, show(row.0))
        }
    }

    func testWireLine() {
        check("Whereabouts.wireLine", OracleVectors.wireLine) { row in
            let here = Whereabouts(latitude: row.0, longitude: row.1, accuracyM: row.2, speedMps: row.3, bearingDeg: row.4, address: row.5, ageMs: row.6)
            return (here.wireLine(), row.7, "\(row.0), \(row.1), \(String(describing: row.2)), \(String(describing: row.3)), \(String(describing: row.4)), \(row.6)")
        }
    }

    func testCompassPoint() {
        check("Whereabouts.compassPoint", OracleVectors.compassPoint) { row in
            (Whereabouts.compassPoint(row.0), row.1, "\(row.0)")
        }
    }

    func testModeDraft() {
        struct Out: Equatable { var canSave: Bool; var name: String; var prompt: String; var actions: [String] }
        check("ModeDraft", OracleVectors.modeDraft) { row in
            let draft = ModeDraft(name: row.0, icon: "star.fill", color: "#E87B35", systemPrompt: row.1, quickActions: row.2)
            let mode = draft.toMode(id: "custom_x")
            return (
                Out(canSave: draft.canSave, name: mode.name, prompt: mode.systemPrompt, actions: mode.quickActions),
                Out(canSave: row.3, name: row.4, prompt: row.5, actions: row.6),
                "\(show(row.0)), \(show(row.2))"
            )
        }
    }

    func testServerSettings() {
        struct Out: Equatable { var complete: Bool; var host: String; var token: String; var key: String }
        check("ServerSettings", OracleVectors.serverSettings) { row in
            let settings = ServerSettings(host: row.0, port: row.1, token: row.2, mode: row.3, gatewayKey: row.2, secure: false)
            let endpoint = settings.toEndpoint()
            return (
                Out(complete: settings.isComplete, host: endpoint.host, token: endpoint.token, key: endpoint.gatewayKey),
                Out(complete: row.4, host: row.5, token: row.6, key: row.6),
                "\(show(row.0)), \(row.1), \(row.3)"
            )
        }
    }

    func testMultipartUpload() {
        check("ChannelTransport.uploadBody", OracleVectors.multipart) { row in
            let jpeg = Data((0..<row.3).map { UInt8($0 % 251) })
            let body = ChannelTransport.uploadBody(OutgoingMessage(id: row.0, text: row.1, source: row.2, jpeg: jpeg), jpeg: jpeg, boundary: "b0undary-1")
            return (body.data.base64EncodedString(), row.4, "\(show(row.0)), \(show(row.1)), \(row.3) bytes")
        }
    }

    func testSpeechOptions() {
        check("SpeechLanguages.options", OracleVectors.speechOptions) { row in
            let support = RecognitionLanguages(
                installedOnDevice: Set(row.0), pendingOnDevice: Set(row.1), supportedOnDevice: Set(row.2), online: Set(row.3), complete: row.4
            )
            let rendered = SpeechLanguages.options(support: support, selected: row.5).map { option in
                "\(option.tag)|\(option.onDevice?.rawValue ?? "null")|\(option.online.map { String($0) } ?? "null")"
            }
            return (rendered, row.6, "\(row.0), \(row.3), \(show(row.5))")
        }
    }
}
