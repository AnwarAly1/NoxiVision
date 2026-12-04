package com.noxideus.visionclaude.media.audio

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
