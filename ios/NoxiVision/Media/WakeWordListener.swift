import AVFoundation
import Foundation
import NoxiCore
import Speech

/**
 * "Hey Claude" on the phone's mic (Android `SherpaWakeWordListener`, ARCHITECTURE.md §6.6).
 *
 * Android spots the phrase with a small keyword model. iOS has Apple's recognizer on the phone,
 * so it listens with that, on the phone only: if the on-device model is missing, wake mode fails
 * rather than send the room's audio to a server. A task is restarted every minute and after each
 * result, as Apple's recognizer expects.
 *
 * Like "Hey Siri" for apps, this works while the app runs: on screen, or in the background with its
 * audio session alive (UIBackgroundModes `audio`). iOS stops it when the app is swiped away.
 */
@MainActor
final class WakeWordListener {
    private(set) var state: WakeWordState = .off {
        didSet { if oldValue != state { onStateChanged?(state) } }
    }

    var onStateChanged: ((WakeWordState) -> Void)?
    /** The phrase was heard; its time is a `MicFeed.now()` value. */
    var onWake: ((TimeInterval) -> Void)?
    /** Called before the mic opens, so the audio session records. */
    var prepareAudio: (() -> Void)?

    private static let restartSeconds: UInt64 = 55
    private let mic: MicFeed
    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-US"))
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var consumer: UUID?
    private var generation = 0
    private var restartTimer: Task<Void, Never>?

    init(mic: MicFeed) {
        self.mic = mic
    }

    func start() {
        guard state != .listening else { return }
        guard let recognizer, recognizer.isAvailable, recognizer.supportsOnDeviceRecognition else {
            NSLog("NoxiVision: no on-device recognizer for \"Hey Claude\"")
            state = .failed
            return
        }
        prepareAudio?()
        guard mic.open(for: "wake") else {
            state = .failed
            return
        }
        state = .listening
        listen(recognizer)
    }

    func stop() {
        generation += 1
        restartTimer?.cancel()
        restartTimer = nil
        endTask()
        mic.close(for: "wake")
        if state == .listening { state = .off }
    }

    private func listen(_ recognizer: SFSpeechRecognizer) {
        endTask()
        generation += 1
        let current = generation
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.requiresOnDeviceRecognition = true
        request.taskHint = .search
        self.request = request
        consumer = mic.addConsumer(since: nil) { [weak request] buffer in
            request?.append(buffer)
        }
        task = recognizer.recognitionTask(with: request) { [weak self] result, error in
            let text = result?.bestTranscription.formattedString ?? ""
            let done = (result?.isFinal ?? false) || error != nil
            Task { @MainActor [weak self] in
                self?.handle(generation: current, text: text, done: done)
            }
        }
        restartTimer?.cancel()
        restartTimer = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: Self.restartSeconds * 1_000_000_000)
            guard let self, !Task.isCancelled, self.generation == current, self.state == .listening else { return }
            self.listen(recognizer)
        }
    }

    private func handle(generation current: Int, text: String, done: Bool) {
        guard current == generation, state == .listening else { return }
        if WakePhrase.isHeard(in: text) {
            let heardAt = MicFeed.now()
            // A fresh task, so the same words do not wake it twice.
            if let recognizer { listen(recognizer) }
            onWake?(heardAt)
            return
        }
        if done, let recognizer {
            listen(recognizer)
        }
    }

    private func endTask() {
        task?.cancel()
        task = nil
        request?.endAudio()
        request = nil
        if let consumer { mic.removeConsumer(consumer) }
        consumer = nil
    }
}
