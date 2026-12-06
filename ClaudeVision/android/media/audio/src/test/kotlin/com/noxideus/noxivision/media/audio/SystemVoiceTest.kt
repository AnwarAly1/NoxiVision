package com.noxideus.noxivision.media.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Locale

class SystemVoiceTest {

    private fun voice(name: String, tag: String, quality: Int = 300, network: Boolean = false, notInstalled: Boolean = false) =
        VoiceInfo(name, Locale.forLanguageTag(tag), quality, network, notInstalled)

    @Test
    fun `English takes the deepest British male voice the phone has`() {
        val google = listOf(
            voice("en-gb-x-gba-local", "en-GB"),
            voice("en-gb-x-gbb-local", "en-GB"),
            voice("en-gb-x-gbd-local", "en-GB"),
            voice("en-gb-x-rjs-local", "en-GB"),
            voice("en-gb-x-gbd-network", "en-GB", network = true),
            voice("en-us-x-iom-local", "en-US"),
        )
        assertThat(SystemVoice.britishMale(google)?.name).isEqualTo("en-gb-x-gbd-local")
        // One that is downloaded beats a deeper one that is not.
        val partly = google.map { if (it.name == "en-gb-x-gbd-local") it.copy(notInstalled = true) else it }
        assertThat(SystemVoice.britishMale(partly)?.name).isEqualTo("en-gb-x-rjs-local")
    }

    @Test
    fun `British voices listed but not downloaded are asked for, deepest first`() {
        val voices = listOf(voice("en-gb-x-rjs-local", "en-GB", notInstalled = true), voice("en-gb-x-gbd-local", "en-GB", notInstalled = true))
        assertThat(SystemVoice.britishMale(voices)?.name).isEqualTo("en-gb-x-gbd-local")
    }

    @Test
    fun `an engine without Google's British voices has none to offer`() {
        val samsung = listOf(voice("en-GB-SMTf00", "en-GB", quality = 400), voice("en-US-SMTl03", "en-US", quality = 400))
        assertThat(SystemVoice.britishMale(samsung)).isNull()
        assertThat(SystemVoice.britishMale(emptyList())).isNull()
    }

    @Test
    fun `the best voice prefers the country, then quality, then offline`() {
        val voices = listOf(
            voice("en-gb-x-high", "en-GB", quality = 500),
            voice("en-us-x-normal", "en-US", quality = 300),
            voice("en-us-x-high-net", "en-US", quality = 400, network = true),
            voice("en-us-x-high-local", "en-US", quality = 400),
        )
        assertThat(SystemVoice.best(voices, Locale.US)?.name).isEqualTo("en-us-x-high-local")
    }

    @Test
    fun `a language without a country takes the best voice of that language`() {
        val voices = listOf(voice("ar-xa-low", "ar-XA", quality = 200), voice("ar-xa-high", "ar-XA", quality = 400))
        assertThat(SystemVoice.best(voices, Locale.forLanguageTag("ar"))?.name).isEqualTo("ar-xa-high")
        // Moroccan Arabic asked for, only another country installed: still Arabic.
        assertThat(SystemVoice.best(voices, Locale.forLanguageTag("ar-MA"))?.name).isEqualTo("ar-xa-high")
    }

    @Test
    fun `voices whose data is missing are skipped`() {
        val voices = listOf(voice("fr-fr-x-high", "fr-FR", quality = 500, notInstalled = true), voice("fr-fr-x-low", "fr-FR", quality = 200))
        assertThat(SystemVoice.best(voices, Locale.FRANCE)?.name).isEqualTo("fr-fr-x-low")
    }

    @Test
    fun `no voice in the language gives null`() {
        assertThat(SystemVoice.best(listOf(voice("en", "en-US")), Locale.forLanguageTag("ar-SA"))).isNull()
    }

    @Test
    fun `short text is one chunk`() {
        assertThat(SystemVoice.chunks("  Hello there.  ", 100)).containsExactly("Hello there.")
        assertThat(SystemVoice.chunks("   ", 100)).isEmpty()
    }

    @Test
    fun `long text splits at sentence ends, then spaces`() {
        val text = "One two three. Four five six! Seven eight nine"
        assertThat(SystemVoice.chunks(text, 20)).containsExactly("One two three.", "Four five six!", "Seven eight nine").inOrder()
        assertThat(SystemVoice.chunks("aaaa bbbb cccc", 8)).containsExactly("aaaa", "bbbb", "cccc").inOrder()
        assertThat(SystemVoice.chunks("abcdefghij", 4)).containsExactly("abcd", "efgh", "ij").inOrder()
    }

    @Test
    fun `an Arabic question mark ends a sentence`() {
        assertThat(SystemVoice.chunks("كيف حالك؟ أنا بخير", 12)).containsExactly("كيف حالك؟", "أنا بخير").inOrder()
    }
}
