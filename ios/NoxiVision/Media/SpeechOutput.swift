import AVFoundation
import Foundation
import NoxiCore

/**
 * The reply voice (Android `AndroidSpeechOutput`, ARCHITECTURE.md §6.4, PARITY F1–F7): one ordered queue.
 *
 * - Remote audio: the server's MP3. If it cannot be played, its text is spoken instead.
 * - Text: ElevenLabs when the app has a key; on any failure, or without a key, the phone's own
 *   voice. English replies use a British man's voice (Android uses Kokoro's George; iOS uses the
 *   best British male voice installed, or the one picked in Settings). Other languages use the
 *   speech language's voice, or en-US with a notice when the phone has none.
 */
@MainActor
final class SpeechOutput: NSObject, AVSpeechSynthesizerDelegate, AVAudioPlayerDelegate {
    /** True from the first queued item until the queue has been played or stopped. */
    private(set) var speaking = false {
        didSet { if oldValue != speaking { onSpeakingChanged?(speaking) } }
    }

    var onSpeakingChanged: ((Bool) -> Void)?
    var onNotice: ((SpeechNotice) -> Void)?

    private let settings: SettingsStore
    private let elevenLabs = ElevenLabsSpeech()
    private let synthesizer = AVSpeechSynthesizer()
    private var queue: [SpeechItem] = []
    private var worker: Task<Void, Never>?
    private var finishPlayback: ((Bool) -> Void)?
    private var player: AVAudioPlayer?
    private var utterance: AVSpeechUtterance?
    private var streamPlayer: AVPlayer?
    private var streamObservers: [NSObjectProtocol] = []
    private var fallbackReported = Set<String>()

    init(settings: SettingsStore) {
        self.settings = settings
        super.init()
        synthesizer.delegate = self
    }

    /** Plays after everything already queued (ordered queue, PARITY B11). */
    func enqueue(_ item: SpeechItem) {
        queue.append(item)
        speaking = true
        if worker == nil {
            worker = Task { @MainActor [weak self] in await self?.drain() }
        }
    }

    /** A reply is coming soon. Apple's voices need no warm-up. */
    func prepare() {}

    /** Stops playback at once and clears the queue (tap-to-interrupt, PARITY F7). */
    func stopAll() {
        queue.removeAll()
        worker?.cancel()
        worker = nil
        stopEngines()
        speaking = false
    }

    private func drain() async {
        while !Task.isCancelled, !queue.isEmpty {
            let item = queue.removeFirst()
            await play(item)
        }
        if !Task.isCancelled {
            worker = nil
            speaking = false
        }
    }

    private func play(_ item: SpeechItem) async {
        switch item {
        case let .remoteAudio(url, text):
            if let remote = URL(string: url), await playStream(remote) { return }
            if Task.isCancelled { return }
            await speakText(text)
        case let .text(text):
            await speakText(text)
        }
    }

    private func speakText(_ text: String) async {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        let voice = settings.settings.elevenLabs
        if voice.enabled {
            switch await elevenLabs.synthesize(apiKey: voice.apiKey, voiceId: voice.voiceId, text: text) {
            case let .audio(mp3):
                if Task.isCancelled { return }
                if await playData(mp3) { return }
                onNotice?(.elevenLabsFailed(httpCode: nil))
            case let .failed(code):
                NSLog("NoxiVision: ElevenLabs failed: \(code.map(String.init) ?? "no answer")")
                onNotice?(.elevenLabsFailed(httpCode: code))
            }
        }
        if Task.isCancelled { return }
        if !(await speakWithSystemVoice(text)) { onNotice?(.noVoice) }
    }

    // MARK: - Playback

    /** Plays MP3 bytes to the end. False if they could not be played. */
    private func playData(_ data: Data) async -> Bool {
        guard let next = try? AVAudioPlayer(data: data) else { return false }
        next.delegate = self
        player = next
        return await withCheckedContinuation { continuation in
            finishPlayback = { played in continuation.resume(returning: played) }
            if !next.play() { complete(false) }
        }
    }

    /** Streams the server's audio to the end. False if it could not be played. */
    private func playStream(_ url: URL) async -> Bool {
        let item = AVPlayerItem(url: url)
        let next = AVPlayer(playerItem: item)
        streamPlayer = next
        player = nil
        return await withCheckedContinuation { continuation in
            finishPlayback = { played in continuation.resume(returning: played) }
            let center = NotificationCenter.default
            streamObservers = [
                center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main) { [weak self] _ in
                    Task { @MainActor in
                        guard let self, self.streamPlayer === next else { return }
                        self.complete(true)
                    }
                },
                center.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: item, queue: .main) { [weak self] _ in
                    Task { @MainActor in
                        guard let self, self.streamPlayer === next else { return }
                        self.complete(false)
                    }
                },
            ]
            next.play()
            // A URL that never loads (the server is gone) fails here instead of waiting forever.
            Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: 15_000_000_000)
                guard let self, self.streamPlayer === next, item.status != .readyToPlay else { return }
                self.complete(false)
            }
        }
    }

    private func complete(_ played: Bool) {
        streamObservers.forEach(NotificationCenter.default.removeObserver)
        streamObservers = []
        let finish = finishPlayback
        finishPlayback = nil
        finish?(played)
    }

    private func stopEngines() {
        player?.stop()
        player = nil
        streamPlayer?.pause()
        streamPlayer = nil
        utterance = nil
        if synthesizer.isSpeaking { synthesizer.stopSpeaking(at: .immediate) }
        complete(false)
    }

    // A late callback from a stopped player or utterance must not end the next one (a reply queued
    // right after stopAll is never cut off by the old one's cleanup).
    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor [weak self] in
            guard let self, self.player === player else { return }
            self.complete(flag)
        }
    }

    nonisolated func audioPlayerDecodeErrorDidOccur(_ player: AVAudioPlayer, error: Error?) {
        Task { @MainActor [weak self] in
            guard let self, self.player === player else { return }
            self.complete(false)
        }
    }

    // MARK: - System voice (PARITY F6; English in a British man's voice)

    private func speakWithSystemVoice(_ text: String) async -> Bool {
        guard let voice = systemVoice() else { return false }
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = voice
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate
        self.utterance = utterance
        return await withCheckedContinuation { continuation in
            finishPlayback = { played in continuation.resume(returning: played) }
            synthesizer.speak(utterance)
        }
    }

    /** English: the voice picked in Settings, else the best British male one; other languages: theirs, else en-US. */
    private func systemVoice() -> AVSpeechSynthesisVoice? {
        let tag = settings.settings.speech.languageTag
        let language = tag.split(separator: "-").first.map(String.init) ?? tag
        if language == "en" {
            if let id = settings.systemVoiceId, let picked = AVSpeechSynthesisVoice(identifier: id) { return picked }
            if let british = Self.britishMaleVoices().first { return british }
        }
        if let exact = AVSpeechSynthesisVoice(language: tag) { return exact }
        if let sameLanguage = AVSpeechSynthesisVoice.speechVoices().first(where: { $0.language.hasPrefix(language + "-") || $0.language == language }) {
            return sameLanguage
        }
        if tag != SpeechLanguages.defaultTag, fallbackReported.insert(tag).inserted {
            onNotice?(.systemVoiceFallback(languageTag: tag))
        }
        return AVSpeechSynthesisVoice(language: SpeechLanguages.defaultTag)
    }

    /** The phone's British male voices, best quality first (premium, enhanced, then the default ones). */
    static func britishMaleVoices() -> [AVSpeechSynthesisVoice] {
        AVSpeechSynthesisVoice.speechVoices()
            .filter { $0.language == "en-GB" && $0.gender == .male }
            .sorted { $0.quality.rawValue > $1.quality.rawValue }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor [weak self] in
            guard let self, self.utterance === utterance else { return }
            self.utterance = nil
            self.complete(true)
        }
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        Task { @MainActor [weak self] in
            guard let self, self.utterance === utterance else { return }
            self.utterance = nil
            self.complete(false)
        }
    }
}
