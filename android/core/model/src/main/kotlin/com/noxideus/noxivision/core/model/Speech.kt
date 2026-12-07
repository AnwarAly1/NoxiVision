package com.noxideus.noxivision.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Settings (PARITY E4, E9, F2-F4, J5, J6)
// ---------------------------------------------------------------------------------------------

/** Speech-to-text and system-voice settings. [languageTag] is BCP 47 (`en-US`, `fr-FR`, `ar-…`). */
data class SpeechSettings(
    val languageTag: String = SpeechLanguages.DEFAULT,
    /** Silence after the last partial result that ends an utterance (iOS `speechPauseThreshold`). */
    val pauseThresholdMs: Long = DEFAULT_PAUSE_THRESHOLD_MS,
    /**
     * "Hey Claude" (ARCHITECTURE.md §6.6): the phone's mic listens for the phrase all the time, which
     * keeps the phone awake. Off unless chosen.
     */
    val wakeWord: Boolean = false,
    /** The phone's own voice for English replies ([PhoneVoices]). */
    val phoneVoice: String = PhoneVoices.DEFAULT_ID,
    /** "Hey Meta, start Noxi Vision" through the glasses ([HeyMeta]): no mic until it is said. */
    val heyMeta: Boolean = true,
    /**
     * Opening the app starts a conversation (ARCHITECTURE.md §6.6): by its icon, or by name through
     * Bixby or Google, which open it the same way.
     */
    val listenOnOpen: Boolean = true,
) {
    fun coerced(): SpeechSettings = SpeechSettings(
        languageTag = SpeechLanguages.normalize(languageTag) ?: SpeechLanguages.DEFAULT,
        pauseThresholdMs = pauseThresholdMs.coerceIn(PAUSE_THRESHOLD_RANGE_MS),
        wakeWord = wakeWord,
        phoneVoice = PhoneVoices.byId(phoneVoice).id,
        heyMeta = heyMeta,
        listenOnOpen = listenOnOpen,
    )

    companion object {
        const val DEFAULT_PAUSE_THRESHOLD_MS = 1_500L

        /** iOS slider: 0.5 to 3.0 s, step 0.5 s. */
        val PAUSE_THRESHOLD_RANGE_MS = 500L..3_000L
        const val PAUSE_THRESHOLD_STEP_MS = 500L
    }
}

/** The app's own ElevenLabs key and voice (iOS `elevenLabsAPIKey`, `elevenLabsVoiceId`). */
data class ElevenLabsSettings(
    val apiKey: String = "",
    val voiceId: String = ElevenLabsVoices.DEFAULT_ID,
) {
    val enabled: Boolean get() = apiKey.isNotBlank()

    override fun toString(): String =
        "ElevenLabsSettings(apiKey=${if (apiKey.isEmpty()) "<empty>" else "<redacted>"}, voiceId=$voiceId)"
}

enum class VoiceGender { FEMALE, MALE }

/** A voice of the phone's own engine for English replies (Kokoro, ARCHITECTURE.md §6.4). */
data class PhoneVoice(val id: String, val name: String, val description: String)

/**
 * The British men of Kokoro v1.0 (design/DECISIONS.md, 2026-12-06). George is the owner's pick; the
 * descriptions are their measured pitch on the S26 (median 144, 128, 126 and 94 Hz).
 */
object PhoneVoices {
    const val DEFAULT_ID = "bm_george"

    val all: List<PhoneVoice> = listOf(
        PhoneVoice("bm_george", "George", "Lighter"),
        PhoneVoice("bm_daniel", "Daniel", "Middle pitch"),
        PhoneVoice("bm_fable", "Fable", "Middle pitch, wide range"),
        PhoneVoice("bm_lewis", "Lewis", "Deep"),
    )

    /** An unknown id falls back to George. */
    fun byId(id: String): PhoneVoice = all.firstOrNull { it.id == id } ?: all.first { it.id == DEFAULT_ID }
}

data class ElevenLabsVoice(val id: String, val name: String, val description: String, val gender: VoiceGender)

/**
 * The picker: Eldrin, the default, then the 10 voices of the iOS picker in their order (PARITY F4,
 * `SpeechManager.swift:17-28`).
 */
object ElevenLabsVoices {
    /**
     * Eldrin, "Crisp British Baritone": the assistant speaks as a British man (design/DECISIONS.md,
     * 2026-12-06). One of ElevenLabs' Infinity voices, which they keep; their default voices (George and
     * Daniel, the British men, and iOS's Sarah) expire on 2026-12-31 (ElevenLabs help centre, "What are
     * Default voices?").
     */
    const val DEFAULT_ID = "6WwXjDDEMyNmFG95zycZ"

    /** iOS's default (`SpeechManager.swift`), and Android's until 2026-12-06. */
    const val IOS_DEFAULT_ID = "21m00Tcm4TlvDq8ikWAM"

    val all: List<ElevenLabsVoice> = listOf(
        ElevenLabsVoice(DEFAULT_ID, "Eldrin", "Crisp British baritone", VoiceGender.MALE),
        ElevenLabsVoice("21m00Tcm4TlvDq8ikWAM", "Rachel", "Calm & warm", VoiceGender.FEMALE),
        ElevenLabsVoice("29vD33N1CtxCmqQRPOHJ", "Drew", "Well-rounded", VoiceGender.MALE),
        ElevenLabsVoice("2EiwWnXFnvU5JabPnv8n", "Clyde", "Deep & strong", VoiceGender.MALE),
        ElevenLabsVoice("5Q0t7uMcjvnagumLfvZi", "Paul", "Ground news", VoiceGender.MALE),
        ElevenLabsVoice("AZnzlk1XvdvUeBnXmlld", "Domi", "Assertive", VoiceGender.FEMALE),
        ElevenLabsVoice("CYw3kZ02Hs0563khs1Fj", "Dave", "British conversational", VoiceGender.MALE),
        ElevenLabsVoice("D38z5RcWu1voky8WS1ja", "Fin", "Irish", VoiceGender.MALE),
        ElevenLabsVoice("EXAVITQu4vr4xnSDxMaL", "Sarah", "Soft & young", VoiceGender.FEMALE),
        ElevenLabsVoice("ErXwobaYiN019PkySvjV", "Antoni", "Well-rounded", VoiceGender.MALE),
        ElevenLabsVoice("MF3mGyEYCl7XYWbV9V6O", "Elli", "Young & emotional", VoiceGender.FEMALE),
    )

    /** iOS `ElevenLabsVoice.voice(for:)`: an unknown id falls back to the default. */
    fun byId(id: String): ElevenLabsVoice = all.firstOrNull { it.id == id } ?: all.first { it.id == DEFAULT_ID }
}

// ---------------------------------------------------------------------------------------------
// Speech languages (PARITY E9)
// ---------------------------------------------------------------------------------------------

/** How the recognizer can handle a language on this phone. */
enum class OnDeviceStatus {
    /** The on-device model is installed: offline and private. */
    INSTALLED,

    /** A download was requested and is in progress. */
    PENDING,

    /** On-device is supported; the model can be downloaded. */
    DOWNLOADABLE,

    /** No on-device model for this language. */
    NONE,
}

/** What the recognizers report through `checkRecognitionSupport()` (API 33+). Tags are normalized. */
data class RecognitionLanguages(
    val installedOnDevice: Set<String> = emptySet(),
    val pendingOnDevice: Set<String> = emptySet(),
    val supportedOnDevice: Set<String> = emptySet(),
    val online: Set<String> = emptySet(),
    /**
     * Every recognizer on the phone listed its languages. When false (Google's default
     * recognizer on the API 36 emulator answers `ERROR_CANNOT_CHECK_SUPPORT`), a language
     * missing here may still work, so it is shown as unknown rather than unsupported.
     */
    val complete: Boolean = true,
) {
    fun onDeviceStatus(tag: String): OnDeviceStatus = when (SpeechLanguages.normalize(tag)) {
        in installedOnDevice -> OnDeviceStatus.INSTALLED
        in pendingOnDevice -> OnDeviceStatus.PENDING
        in supportedOnDevice -> OnDeviceStatus.DOWNLOADABLE
        else -> OnDeviceStatus.NONE
    }

    fun isOnline(tag: String): Boolean = SpeechLanguages.normalize(tag) in online

    val all: Set<String> get() = installedOnDevice + pendingOnDevice + supportedOnDevice + online
}

/**
 * One entry of the speech-language picker. [onDevice] and [online] are null when the
 * phone cannot tell (API < 33, or the check failed): the language is offered and tried.
 */
data class SpeechLanguageOption(val tag: String, val onDevice: OnDeviceStatus?, val online: Boolean?)

object SpeechLanguages {
    const val DEFAULT = "en-US"
    const val FRENCH = "fr-FR"

    /** Offered when the recognizer cannot list its Arabic locales (API < 33). */
    const val ARABIC_FALLBACK = "ar"

    /** `ar_SA`, `AR-sa` → `ar-SA`; null for a blank or invalid tag. */
    fun normalize(tag: String): String? {
        val cleaned = tag.trim().replace('_', '-')
        if (cleaned.isEmpty()) return null
        val normalized = Locale.forLanguageTag(cleaned).toLanguageTag()
        return normalized.takeUnless { it == "und" }
    }

    fun isArabic(tag: String): Boolean = normalize(tag)?.substringBefore('-') == "ar"

    /**
     * The picker (decided 2026-12-04): en-US and fr-FR always, then every Arabic locale
     * a recognizer reports (not hard-coded), sorted. If none is reported and a recognizer
     * could not list its languages, plain `ar` is offered and tried. A saved choice that
     * is no longer reported stays in the list so it can still be seen and changed.
     */
    fun options(support: RecognitionLanguages?, selected: String): List<SpeechLanguageOption> {
        val reported = support?.all?.filter(::isArabic)?.sorted().orEmpty()
        val arabic = if (reported.isEmpty() && support?.complete != true) listOf(ARABIC_FALLBACK) else reported
        val tags = (listOf(DEFAULT, FRENCH) + arabic).toMutableList()
        normalize(selected)?.takeIf { it !in tags }?.let(tags::add)
        return tags.map { tag ->
            val known = support != null && (support.complete || tag in support.all)
            if (known) SpeechLanguageOption(tag, support.onDeviceStatus(tag), support.isOnline(tag)) else SpeechLanguageOption(tag, null, null)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Speech-to-text (PARITY E1-E8, ARCHITECTURE.md §6.3)
// ---------------------------------------------------------------------------------------------

/** Why listening ended without text, mapped from `SpeechRecognizer` error codes (PARITY E7). */
enum class SttError {
    /** Nothing was said (no match / speech timeout). Not shown to the user. */
    NO_SPEECH,
    NO_PERMISSION,
    AUDIO,
    NETWORK,
    BUSY,

    /** The recognizer cannot handle the chosen language. */
    LANGUAGE_UNAVAILABLE,
    SERVER,
    OTHER,
}

sealed interface SttEvent {
    /** The recognizer is listening. */
    data object Ready : SttEvent

    /** The recognizer hears speech; its words follow as [Partial]s a moment later. */
    data object SpeechBegan : SttEvent

    /** The words of the current part so far (cumulative). */
    data class Partial(val text: String) : SttEvent

    /** A finished part; the recognizer keeps listening (segmented session, API 33+). */
    data class Segment(val text: String) : SttEvent

    /** A segmented session ended: after the requested silence, or after stop(). Its parts came as [Segment]s. */
    data object End : SttEvent

    /**
     * The recognizer ended its session with this last part (possibly empty). Without segmented
     * sessions this can happen at any short pause, so it does not have to end the utterance.
     */
    data class Final(val text: String) : SttEvent

    /** Listening ended with an error. */
    data class Error(val error: SttError) : SttEvent
}

interface SpeechToText {
    /** False when the phone has no speech recognizer: the mic is disabled, text still works. */
    fun isAvailable(): Boolean

    /** Events of the current listening session only. */
    val events: Flow<SttEvent>

    /**
     * Starts listening in [languageTag]. Ends any earlier session first. [endSilenceMs] asks the
     * recognizer to wait that long in silence before it ends the utterance itself; recognizers may
     * ignore it, so the session also runs its own silence timer (PARITY E4).
     *
     * A new utterance hears the mic from now on, or from [audioSinceMs] (`SystemClock.elapsedRealtime`)
     * when the mic was already recording for the wake word: the words said right after "Hey Claude"
     * are then not lost. A later session of the same utterance ignores it.
     */
    fun start(languageTag: String, endSilenceMs: Long, audioSinceMs: Long? = null)

    /** Stops listening; the recognizer still delivers a [SttEvent.Final] for what it heard. */
    fun stop()

    /** Stops listening without a result. */
    fun cancel()

    /** Languages the recognizers report (API 33+), or null when the phone cannot tell. */
    suspend fun supportedLanguages(): RecognitionLanguages?

    /** Asks the system to download the on-device model for [languageTag] (API 33+). */
    fun downloadModel(languageTag: String)
}

// ---------------------------------------------------------------------------------------------
// Speech output (PARITY F1-F9, B11, ARCHITECTURE.md §6.4)
// ---------------------------------------------------------------------------------------------

sealed interface SpeechItem {
    /** The server's MP3 (`audio_url`). If it cannot be played, [text] is spoken instead. */
    data class RemoteAudio(val url: String, val text: String) : SpeechItem

    /** Spoken with ElevenLabs when the app has a key, otherwise with the system voice. */
    data class Text(val text: String) : SpeechItem
}

/** Something about the voice the user should know. */
sealed interface SpeechNotice {
    /** The system voice has no data for [languageTag], so it speaks en-US (PARITY F6). */
    data class SystemVoiceFallback(val languageTag: String) : SpeechNotice

    /** ElevenLabs failed (HTTP [httpCode], or no answer when null); the system voice spoke instead (F5). */
    data class ElevenLabsFailed(val httpCode: Int?) : SpeechNotice

    /** No speech engine could play the reply. */
    data object NoVoice : SpeechNotice
}

interface SpeechOutput {
    /** True from the first queued item until the queue has been played or stopped. */
    val speaking: StateFlow<Boolean>

    val notices: Flow<SpeechNotice>

    /** Plays after everything already queued (ordered queue, B11). */
    fun enqueue(item: SpeechItem)

    /** A reply is coming soon (the user is speaking): a voice that takes a moment to load can start now. */
    fun prepare() = Unit

    /** Stops playback at once and clears the queue (tap-to-interrupt, F7). */
    fun stopAll()
}

// ---------------------------------------------------------------------------------------------
// Audio routing and focus (PARITY G1 phone path, G4, ARCHITECTURE.md §6.5)
// ---------------------------------------------------------------------------------------------

enum class AudioInterruption {
    /** Another app took audio focus (a call ringing, an alarm, another media app). */
    FOCUS_LOST,

    /** A phone or VoIP call started. */
    CALL,
}

/**
 * Audio focus, and the glasses' Bluetooth mic (PARITY G1–G3, G6). Interruptions end listening
 * and speaking (iOS `audioInterruptionBegan`).
 */
interface AudioRouter {
    val interruptions: Flow<AudioInterruption>

    /**
     * Glasses mode: the mic is the glasses' (Bluetooth hands-free) whenever one is connected, and
     * the route is set at once, so it is settled before the glasses' video starts (Meta's rule).
     * Off: the phone mic.
     */
    fun setPreferBluetoothMic(prefer: Boolean)

    /** Holds exclusive transient focus while the mic is open. */
    fun enterListening()

    /** Holds transient focus that ducks other audio while a reply plays (iOS `.duckOthers`). */
    fun enterSpeaking()

    /** Gives focus back. */
    fun release()
}
