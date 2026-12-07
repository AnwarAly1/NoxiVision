import Foundation

// MARK: - Settings (PARITY E4, E9, F2-F4, J5, J6)

/// Speech-to-text and system-voice settings. `languageTag` is BCP 47 (`en-US`, `fr-FR`, `ar-…`).
public struct SpeechSettings: Equatable, Hashable, Codable, Sendable {
    public static let defaultPauseThresholdMs: Int64 = 1_500

    /// iOS slider: 0.5 to 3.0 s, step 0.5 s.
    public static let pauseThresholdRangeMs: ClosedRange<Int64> = 500...3_000
    public static let pauseThresholdStepMs: Int64 = 500

    public var languageTag: String
    /// Silence after the last partial result that ends an utterance (iOS `speechPauseThreshold`).
    public var pauseThresholdMs: Int64
    /// "Hey Claude" (ARCHITECTURE.md §6.6): the phone's mic waits for the wake phrase all the time,
    /// which keeps the phone awake. Off unless chosen.
    public var wakeWord: Bool
    /// The phone's own voice for English replies (`PhoneVoices`; Android's Kokoro ids).
    public var phoneVoice: String
    /// "Hey Meta, start Noxi Vision" through the glasses (ARCHITECTURE.md §6.6): Meta AI calls the app.
    public var heyMeta: Bool

    public init(
        languageTag: String = SpeechLanguages.defaultTag,
        pauseThresholdMs: Int64 = SpeechSettings.defaultPauseThresholdMs,
        wakeWord: Bool = false,
        phoneVoice: String = PhoneVoices.defaultId,
        heyMeta: Bool = true
    ) {
        self.languageTag = languageTag
        self.pauseThresholdMs = pauseThresholdMs
        self.wakeWord = wakeWord
        self.phoneVoice = phoneVoice
        self.heyMeta = heyMeta
    }

    public func coerced() -> SpeechSettings {
        SpeechSettings(
            languageTag: SpeechLanguages.normalize(languageTag) ?? SpeechLanguages.defaultTag,
            pauseThresholdMs: pauseThresholdMs.coerceIn(SpeechSettings.pauseThresholdRangeMs),
            wakeWord: wakeWord,
            phoneVoice: PhoneVoices.byId(phoneVoice).id,
            heyMeta: heyMeta
        )
    }
}

/// The stored settings' version (Android `StoredSettings.CURRENT_VERSION`), numbered as Android's so a
/// version means the same change on both. iOS stored none before 3: a missing one reads as 0.
public enum SettingsVersion {
    /// 3 (2026-12-07): "Hey Claude" off, "Hey Meta" on.
    public static let current = 3

    /// What speech settings stored at `version` become now. 3: "Hey Meta" through the glasses calls the
    /// app; "Hey Claude" kept the phone's mic open all the time, which drained the battery, so it is
    /// off until chosen again. ("Hey Meta" is on when it was never stored.)
    public static func migrate(_ speech: SpeechSettings, from version: Int) -> SpeechSettings {
        var speech = speech
        if version < 3 { speech.wakeWord = false }
        return speech
    }
}

/// The app's own ElevenLabs key and voice (iOS `elevenLabsAPIKey`, `elevenLabsVoiceId`). Its
/// description never prints the key.
public struct ElevenLabsSettings: Equatable, Hashable, Codable, Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var apiKey: String
    public var voiceId: String

    public init(apiKey: String = "", voiceId: String = ElevenLabsVoices.defaultId) {
        self.apiKey = apiKey
        self.voiceId = voiceId
    }

    public var enabled: Bool { !Kt.isBlank(apiKey) }

    public var description: String {
        "ElevenLabsSettings(apiKey=\(apiKey.isEmpty ? "<empty>" : "<redacted>"), voiceId=\(voiceId))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["description": description])
    }
}

public enum VoiceGender: String, CaseIterable, Codable, Hashable, Sendable {
    case female = "FEMALE"
    case male = "MALE"
}

/// A voice of Android's own engine for English replies (Kokoro, ARCHITECTURE.md §6.4). Ported for
/// parity of the setting; the iOS app speaks with Apple voices instead.
public struct PhoneVoice: Equatable, Hashable, Codable, Sendable, Identifiable {
    public var id: String
    public var name: String
    public var description: String

    public init(id: String, name: String, description: String) {
        self.id = id
        self.name = name
        self.description = description
    }
}

/// The British men of Kokoro v1.0 (design/DECISIONS.md, 2026-12-06). George is the owner's pick; the
/// descriptions are their measured pitch on the S26 (median 144, 128, 126 and 94 Hz). Android-specific
/// voices: iOS uses Apple voices, but keeps these ids so a shared setting means the same thing.
public enum PhoneVoices {
    public static let defaultId = "bm_george"

    public static let all: [PhoneVoice] = [
        PhoneVoice(id: "bm_george", name: "George", description: "Lighter"),
        PhoneVoice(id: "bm_daniel", name: "Daniel", description: "Middle pitch"),
        PhoneVoice(id: "bm_fable", name: "Fable", description: "Middle pitch, wide range"),
        PhoneVoice(id: "bm_lewis", name: "Lewis", description: "Deep"),
    ]

    /// An unknown id falls back to George.
    public static func byId(_ id: String) -> PhoneVoice {
        all.first { $0.id == id } ?? all.first { $0.id == defaultId }!
    }
}

public struct ElevenLabsVoice: Equatable, Hashable, Codable, Sendable, Identifiable {
    public var id: String
    public var name: String
    public var description: String
    public var gender: VoiceGender

    public init(id: String, name: String, description: String, gender: VoiceGender) {
        self.id = id
        self.name = name
        self.description = description
        self.gender = gender
    }
}

/// The picker: Eldrin, the default, then the 10 voices of the old iOS picker in their order (PARITY F4,
/// `SpeechManager.swift:17-28`). Android's `VisionModeTest`/`SpeechTest` read this list from this file:
/// keep one voice per line, in this exact shape.
public enum ElevenLabsVoices {
    /// Eldrin, "Crisp British Baritone": the assistant speaks as a British man (design/DECISIONS.md,
    /// 2026-12-06). One of ElevenLabs' Infinity voices, which they keep; their default voices (George and
    /// Daniel, the British men, and iOS's Sarah) expire on 2026-12-31. Kotlin: `DEFAULT_ID`.
    public static let defaultId = "6WwXjDDEMyNmFG95zycZ"

    /// The old iOS app's default (Rachel), and Android's until 2026-12-06. Kotlin: `IOS_DEFAULT_ID`.
    public static let iosDefaultId = "21m00Tcm4TlvDq8ikWAM"

    public static let all: [ElevenLabsVoice] = [
        ElevenLabsVoice(id: "6WwXjDDEMyNmFG95zycZ", name: "Eldrin", description: "Crisp British baritone", gender: .male),
        ElevenLabsVoice(id: "21m00Tcm4TlvDq8ikWAM", name: "Rachel", description: "Calm & warm", gender: .female),
        ElevenLabsVoice(id: "29vD33N1CtxCmqQRPOHJ", name: "Drew", description: "Well-rounded", gender: .male),
        ElevenLabsVoice(id: "2EiwWnXFnvU5JabPnv8n", name: "Clyde", description: "Deep & strong", gender: .male),
        ElevenLabsVoice(id: "5Q0t7uMcjvnagumLfvZi", name: "Paul", description: "Ground news", gender: .male),
        ElevenLabsVoice(id: "AZnzlk1XvdvUeBnXmlld", name: "Domi", description: "Assertive", gender: .female),
        ElevenLabsVoice(id: "CYw3kZ02Hs0563khs1Fj", name: "Dave", description: "British conversational", gender: .male),
        ElevenLabsVoice(id: "D38z5RcWu1voky8WS1ja", name: "Fin", description: "Irish", gender: .male),
        ElevenLabsVoice(id: "EXAVITQu4vr4xnSDxMaL", name: "Sarah", description: "Soft & young", gender: .female),
        ElevenLabsVoice(id: "ErXwobaYiN019PkySvjV", name: "Antoni", description: "Well-rounded", gender: .male),
        ElevenLabsVoice(id: "MF3mGyEYCl7XYWbV9V6O", name: "Elli", description: "Young & emotional", gender: .female),
    ]

    /// iOS `ElevenLabsVoice.voice(for:)`: an unknown id falls back to the default.
    public static func byId(_ id: String) -> ElevenLabsVoice {
        all.first { $0.id == id } ?? all.first { $0.id == defaultId }!
    }
}

// MARK: - Speech languages (PARITY E9)

/// How the recognizer can handle a language on this phone.
public enum OnDeviceStatus: String, CaseIterable, Codable, Hashable, Sendable {
    /// The on-device model is installed: offline and private.
    case installed = "INSTALLED"

    /// A download was requested and is in progress.
    case pending = "PENDING"

    /// On-device is supported; the model can be downloaded.
    case downloadable = "DOWNLOADABLE"

    /// No on-device model for this language.
    case none = "NONE"
}

/// What the recognizers report about their languages. Tags are normalized.
public struct RecognitionLanguages: Equatable, Hashable, Codable, Sendable {
    public var installedOnDevice: Set<String>
    public var pendingOnDevice: Set<String>
    public var supportedOnDevice: Set<String>
    public var online: Set<String>
    /// Every recognizer on the phone listed its languages. When false, a language missing here may
    /// still work, so it is shown as unknown rather than unsupported.
    public var complete: Bool

    public init(
        installedOnDevice: Set<String> = [],
        pendingOnDevice: Set<String> = [],
        supportedOnDevice: Set<String> = [],
        online: Set<String> = [],
        complete: Bool = true
    ) {
        self.installedOnDevice = installedOnDevice
        self.pendingOnDevice = pendingOnDevice
        self.supportedOnDevice = supportedOnDevice
        self.online = online
        self.complete = complete
    }

    public func onDeviceStatus(_ tag: String) -> OnDeviceStatus {
        guard let normalized = SpeechLanguages.normalize(tag) else { return .none }
        if installedOnDevice.contains(normalized) { return .installed }
        if pendingOnDevice.contains(normalized) { return .pending }
        if supportedOnDevice.contains(normalized) { return .downloadable }
        return .none
    }

    public func isOnline(_ tag: String) -> Bool {
        guard let normalized = SpeechLanguages.normalize(tag) else { return false }
        return online.contains(normalized)
    }

    public var all: Set<String> {
        installedOnDevice.union(pendingOnDevice).union(supportedOnDevice).union(online)
    }
}

/// One entry of the speech-language picker. `onDevice` and `online` are nil when the phone cannot tell:
/// the language is offered and tried.
public struct SpeechLanguageOption: Equatable, Hashable, Codable, Sendable {
    public var tag: String
    public var onDevice: OnDeviceStatus?
    public var online: Bool?

    public init(tag: String, onDevice: OnDeviceStatus?, online: Bool?) {
        self.tag = tag
        self.onDevice = onDevice
        self.online = online
    }
}

public enum SpeechLanguages {
    /// Kotlin: `DEFAULT`.
    public static let defaultTag = "en-US"
    public static let french = "fr-FR"

    /// Offered when the recognizer cannot list its Arabic locales. Kotlin: `ARABIC_FALLBACK`.
    public static let arabicFallback = "ar"

    /// `ar_SA`, `AR-sa` → `ar-SA`; nil for a blank or invalid tag. The same result as Android's
    /// `Locale.forLanguageTag(tag).toLanguageTag()`, computed without the platform `Locale`.
    public static func normalize(_ tag: String) -> String? {
        let cleaned = Kt.trim(tag).replacingOccurrences(of: "_", with: "-")
        if cleaned.isEmpty { return nil }
        let normalized = LanguageTagNormalizer.javaNormalize(cleaned)
        return normalized == "und" ? nil : normalized
    }

    public static func isArabic(_ tag: String) -> Bool {
        guard let normalized = normalize(tag) else { return false }
        return normalized.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) == "ar"
    }

    /// The picker (decided 2026-12-04): en-US and fr-FR always, then every Arabic locale a recognizer
    /// reports (not hard-coded), sorted. If none is reported and a recognizer could not list its
    /// languages, plain `ar` is offered and tried. A saved choice that is no longer reported stays in the
    /// list so it can still be seen and changed.
    public static func options(support: RecognitionLanguages?, selected: String) -> [SpeechLanguageOption] {
        let reported = (support?.all.filter(isArabic) ?? []).sorted(by: LanguageTagNormalizer.javaLess)
        let arabic = reported.isEmpty && support?.complete != true ? [arabicFallback] : reported
        var tags = [defaultTag, french] + arabic
        if let normalized = normalize(selected), !tags.contains(normalized) { tags.append(normalized) }
        return tags.map { tag in
            if let support, support.complete || support.all.contains(tag) {
                return SpeechLanguageOption(tag: tag, onDevice: support.onDeviceStatus(tag), online: support.isOnline(tag))
            }
            return SpeechLanguageOption(tag: tag, onDevice: nil, online: nil)
        }
    }
}

// MARK: - Speech-to-text (PARITY E1-E8, ARCHITECTURE.md §6.3)

/// Why listening ended without text (PARITY E7).
public enum SttError: String, CaseIterable, Codable, Hashable, Sendable {
    /// Nothing was said (no match / speech timeout). Not shown to the user.
    case noSpeech = "NO_SPEECH"
    case noPermission = "NO_PERMISSION"
    case audio = "AUDIO"
    case network = "NETWORK"
    case busy = "BUSY"

    /// The recognizer cannot handle the chosen language.
    case languageUnavailable = "LANGUAGE_UNAVAILABLE"
    case server = "SERVER"
    case other = "OTHER"
}

/// Kotlin: sealed interface `SttEvent` (the Flow-based `SpeechToText` interface is Android-only).
public enum SttEvent: Equatable, Hashable, Sendable {
    /// The recognizer is listening.
    case ready

    /// The recognizer hears speech; its words follow as `partial`s a moment later.
    case speechBegan

    /// The words of the current part so far (cumulative).
    case partial(text: String)

    /// A finished part; the recognizer keeps listening (segmented session).
    case segment(text: String)

    /// A segmented session ended: after the requested silence, or after stop(). Its parts came as `segment`s.
    case end

    /// The recognizer ended its session with this last part (possibly empty). Without segmented
    /// sessions this can happen at any short pause, so it does not have to end the utterance.
    case `final`(text: String)

    /// Listening ended with an error.
    case error(SttError)
}

// MARK: - Speech output (PARITY F1-F9, B11, ARCHITECTURE.md §6.4)

/// Kotlin: sealed interface `SpeechItem`.
public enum SpeechItem: Equatable, Hashable, Sendable {
    /// The server's MP3 (`audio_url`). If it cannot be played, `text` is spoken instead.
    case remoteAudio(url: String, text: String)

    /// Spoken with ElevenLabs when the app has a key, otherwise with the system voice.
    case text(String)
}

/// Something about the voice the user should know. Kotlin: sealed interface `SpeechNotice`.
public enum SpeechNotice: Equatable, Hashable, Sendable {
    /// The system voice has no data for `languageTag`, so it speaks en-US (PARITY F6).
    case systemVoiceFallback(languageTag: String)

    /// ElevenLabs failed (HTTP `httpCode`, or no answer when nil); the system voice spoke instead (F5).
    case elevenLabsFailed(httpCode: Int?)

    /// No speech engine could play the reply.
    case noVoice
}

// MARK: - Audio routing and focus (PARITY G1 phone path, G4, ARCHITECTURE.md §6.5)

public enum AudioInterruption: String, CaseIterable, Codable, Hashable, Sendable {
    /// Another app took audio focus (a call ringing, an alarm, another media app).
    case focusLost = "FOCUS_LOST"

    /// A phone or VoIP call started.
    case call = "CALL"
}
