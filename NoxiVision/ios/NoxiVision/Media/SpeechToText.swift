import AVFoundation
import Foundation
import NoxiCore
import Speech

/**
 * Speech to text with Apple's recognizer (Android `AndroidSpeechToText`, PARITY E1–E8). On the
 * phone when the language's on-device model is there (offline and private), Apple's servers
 * otherwise. The session's own silence timer ends an utterance (PARITY E4); `stop()` asks for the
 * final result of what was heard, `cancel()` drops it.
 */
@MainActor
final class SpeechToText {
    var onEvent: ((SttEvent) -> Void)?

    private let mic: MicFeed
    private var recognizer: SFSpeechRecognizer?
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var consumer: UUID?
    private var session = 0
    private var heardSpeech = false

    init(mic: MicFeed) {
        self.mic = mic
    }

    /** False when the phone has no recognizer for the language: the mic is off, typing still works. */
    func isAvailable(languageTag: String) -> Bool {
        SFSpeechRecognizer(locale: Locale(identifier: languageTag))?.isAvailable ?? false
    }

    /**
     * Starts listening in `languageTag`, ending any earlier session first. `audioSince` (a
     * `MicFeed.now()` time): the mic was already recording for the wake word, and the recognizer
     * hears it from then. `endSilenceMs` is the Android recognizer's hint; Apple's has none, so the
     * session's own silence timer does the work.
     */
    func start(languageTag: String, endSilenceMs: Int, audioSince: TimeInterval? = nil) {
        teardown(cancel: true)
        session += 1
        let current = session
        heardSpeech = false
        guard let recognizer = SFSpeechRecognizer(locale: Locale(identifier: languageTag)), recognizer.isAvailable else {
            onEvent?(.error(.languageUnavailable))
            return
        }
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.addsPunctuation = true
        if recognizer.supportsOnDeviceRecognition { request.requiresOnDeviceRecognition = true }
        self.recognizer = recognizer
        self.request = request
        guard mic.open(for: "stt") else {
            onEvent?(.error(.audio))
            return
        }
        consumer = mic.addConsumer(since: audioSince) { [weak request] buffer in
            request?.append(buffer)
        }
        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            let text = result?.bestTranscription.formattedString
            let isFinal = result?.isFinal ?? false
            let nsError = error as NSError?
            Task { @MainActor [weak self] in
                self?.handle(session: current, text: text, isFinal: isFinal, error: nsError)
            }
        }
        onEvent?(.ready)
    }

    /** Stops listening; the recognizer still delivers a final result for what it heard. */
    func stop() {
        request?.endAudio()
        if let consumer { mic.removeConsumer(consumer) }
        consumer = nil
        mic.close(for: "stt")
    }

    /** Stops listening without a result. */
    func cancel() {
        session += 1
        teardown(cancel: true)
    }

    /** Languages for the picker: the recognizer's locales, and which run on the phone. */
    static func supportedLanguages() -> RecognitionLanguages {
        var onDevice = Set<String>()
        var online = Set<String>()
        for locale in SFSpeechRecognizer.supportedLocales() {
            guard let tag = SpeechLanguages.normalize(locale.identifier) else { continue }
            online.insert(tag)
            if SFSpeechRecognizer(locale: locale)?.supportsOnDeviceRecognition == true { onDevice.insert(tag) }
        }
        return RecognitionLanguages(installedOnDevice: onDevice, online: online, complete: true)
    }

    private func handle(session current: Int, text: String?, isFinal: Bool, error: NSError?) {
        guard current == session else { return }
        if let text, !text.isEmpty {
            if !heardSpeech {
                heardSpeech = true
                onEvent?(.speechBegan)
            }
            if isFinal {
                teardown(cancel: false)
                onEvent?(.final(text: text))
                return
            }
            onEvent?(.partial(text: text))
            return
        }
        if isFinal {
            teardown(cancel: false)
            onEvent?(.final(text: ""))
            return
        }
        if let error {
            teardown(cancel: false)
            if let mapped = Self.map(error) { onEvent?(.error(mapped)) }
        }
    }

    /** Apple's recognizer errors as the session knows them; nil for a cancel the app asked for. */
    private static func map(_ error: NSError) -> SttError? {
        if error.domain == "kAFAssistantErrorDomain" {
            switch error.code {
            case 1110, 203: return .noSpeech
            case 216, 301: return nil
            case 1101, 1107: return .network
            case 1700: return .languageUnavailable
            default: return .other
            }
        }
        if error.domain == NSURLErrorDomain { return .network }
        return .other
    }

    private func teardown(cancel: Bool) {
        if cancel { task?.cancel() }
        task = nil
        request?.endAudio()
        request = nil
        if let consumer { mic.removeConsumer(consumer) }
        consumer = nil
        mic.close(for: "stt")
    }
}
