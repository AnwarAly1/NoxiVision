import Foundation

public enum ElevenLabsResult: Equatable, Hashable, Sendable {
    /// The MP3 bytes of the whole reply.
    case audio(mp3: Data)

    /// HTTP `httpCode` other than 200, or no answer at all when nil (timeout, no network).
    case failed(httpCode: Int?)
}

/// The app's own ElevenLabs text-to-speech (PROTOCOL.md §4, PARITY F3): the same request as the old iOS
/// `ElevenLabsTTSClient`. Used only for replies without server audio, when the user entered a key.
/// `POST` to `url(voiceId:)` with `headers(apiKey:)` and `requestBody(_:)`; connect, read and write
/// timeouts of `timeoutS` each.
public enum ElevenLabsClient {
    public static let defaultBaseUrl = HttpUrl("https://api.elevenlabs.io")!

    /// Kotlin: `MODEL_ID`.
    public static let modelId = "eleven_flash_v2_5"

    public static let timeoutS = 15

    /// `<base>/v1/text-to-speech/<voiceId>/stream`, the voice id percent-encoded as a path segment.
    public static func url(voiceId: String, base: HttpUrl = defaultBaseUrl) -> HttpUrl {
        base.addingPathSegments("v1/text-to-speech").addingPathSegment(voiceId).addingPathSegment("stream")
    }

    /// The request headers as sent. OkHttp replaces the `Content-Type` set on the request with the
    /// body's, which gets `; charset=utf-8`.
    public static func headers(apiKey: String) -> [String: String] {
        ["Content-Type": "application/json; charset=utf-8", "Accept": "audio/mpeg", "xi-api-key": apiKey]
    }

    /// The old iOS body, field for field. `optimize_streaming_latency` stays in the body for parity
    /// (PROTOCOL.md §4).
    public static func requestBody(_ text: String) -> String {
        "{\"text\":" + KxJsonWriter.quoted(text) + ",\"model_id\":" + KxJsonWriter.quoted(modelId) +
            ",\"voice_settings\":{\"stability\":0.5,\"similarity_boost\":0.75,\"style\":0.0,\"use_speaker_boost\":true}" +
            ",\"optimize_streaming_latency\":3}"
    }

    /// Exactly 200 is audio, as on iOS.
    public static func result(statusCode: Int, body: Data) -> ElevenLabsResult {
        statusCode == 200 ? .audio(mp3: body) : .failed(httpCode: statusCode)
    }

    /// No answer at all.
    public static let noAnswer = ElevenLabsResult.failed(httpCode: nil)
}
