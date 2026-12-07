package com.noxideus.noxivision.media.audio

import java.util.Locale

/** What the speech output needs to know about one `android.speech.tts.Voice`. */
internal data class VoiceInfo(
    val name: String,
    val locale: Locale,
    /** `Voice.QUALITY_*`: higher is better. */
    val quality: Int,
    val needsNetwork: Boolean,
    /** The engine lists the voice, but its data is not on the phone (`KEY_FEATURE_NOT_INSTALLED`). */
    val notInstalled: Boolean,
)

internal object SystemVoice {

    /** Google's speech engine (`com.google.android.tts`), which has British voices. */
    const val GOOGLE_ENGINE = "com.google.android.tts"

    /**
     * Google's British male voices, deepest first: English replies speak in the first one the phone
     * has (design/DECISIONS.md, 2026-12-06). Google does not say which voice is which; each one read the same
     * line on the S26 and its pitch was measured: gbd 109 Hz, rjs 128 Hz, gbb 137 Hz (male); gba, gbc
     * and gbg 200-237 Hz (female).
     */
    val BRITISH_MALE = listOf("en-gb-x-gbd-local", "en-gb-x-rjs-local", "en-gb-x-gbb-local")

    /**
     * The British male voice for English: the first of [BRITISH_MALE] that is installed, else the first
     * the engine lists (asking for it makes Google's engine download it), else null.
     */
    fun britishMale(voices: Collection<VoiceInfo>): VoiceInfo? {
        val listed = BRITISH_MALE.mapNotNull { name -> voices.firstOrNull { it.name == name } }
        return listed.firstOrNull { !it.notInstalled } ?: listed.firstOrNull()
    }

    /**
     * The best installed voice for [locale] (PARITY F6: iOS picks the enhanced en-US voice):
     * same language, the same country first when one is asked for, then quality, then
     * a voice that works offline. Null when the engine has no voice in that language.
     */
    fun best(voices: Collection<VoiceInfo>, locale: Locale): VoiceInfo? = voices
        .filter { !it.notInstalled && it.locale.language == locale.language }
        .maxWithOrNull(
            compareBy<VoiceInfo>(
                { locale.country.isNotEmpty() && it.locale.country == locale.country },
                { it.quality },
                { !it.needsNetwork },
            ).thenByDescending { it.name },
        )

    /**
     * Splits [text] so every part fits the engine's input limit
     * (`TextToSpeech.getMaxSpeechInputLength()`), at a sentence end if there is one,
     * else at a space, else anywhere.
     */
    fun chunks(text: String, maxLength: Int): List<String> {
        require(maxLength > 0)
        val parts = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > maxLength) {
            val window = rest.substring(0, maxLength)
            val cut = SENTENCE_END.findAll(window).lastOrNull()?.range?.last?.plus(1)
                ?: window.lastIndexOf(' ').takeIf { it > 0 }
                ?: maxLength
            parts += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) parts += rest
        return parts.filter { it.isNotEmpty() }
    }

    private val SENTENCE_END = Regex("""[.!?؟。…]\s""")
}
