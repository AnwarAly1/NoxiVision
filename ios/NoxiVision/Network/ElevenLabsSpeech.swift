import Foundation
import NoxiCore

/**
 * The app's own ElevenLabs text-to-speech (PROTOCOL.md §4, PARITY F3): the request NoxiCore's
 * `ElevenLabsClient` describes, as Android sends it. Used only for replies without server audio, when
 * a key was entered.
 */
struct ElevenLabsSpeech {
    func synthesize(apiKey: String, voiceId: String, text: String) async -> ElevenLabsResult {
        guard let url = ElevenLabsClient.url(voiceId: voiceId).httpURL else { return ElevenLabsClient.noAnswer }
        var request = URLRequest(url: url, timeoutInterval: TimeInterval(ElevenLabsClient.timeoutS))
        request.httpMethod = "POST"
        for (name, value) in ElevenLabsClient.headers(apiKey: apiKey) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        request.httpBody = Data(ElevenLabsClient.requestBody(text).utf8)
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            return ElevenLabsClient.result(statusCode: (response as? HTTPURLResponse)?.statusCode ?? 0, body: data)
        } catch {
            return ElevenLabsClient.noAnswer
        }
    }
}
