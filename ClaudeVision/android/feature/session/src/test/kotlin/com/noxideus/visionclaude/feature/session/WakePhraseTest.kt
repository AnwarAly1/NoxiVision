package com.noxideus.visionclaude.feature.session

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Phase 8: what the recognizer heard of the wake phrase is taken off the question. */
class WakePhraseTest {

    @Test
    fun `the phrase and its punctuation go, and the rest starts with a capital`() {
        assertThat(stripWakePhrase("Hey Claude, what is this?")).isEqualTo("What is this?")
        assertThat(stripWakePhrase("hi claude what is this")).isEqualTo("What is this")
        assertThat(stripWakePhrase("Claude. Read the sign")).isEqualTo("Read the sign")
    }

    @Test
    fun `common mishearings of Claude go too`() {
        assertThat(stripWakePhrase("Cloud what's on the menu")).isEqualTo("What's on the menu")
        assertThat(stripWakePhrase("hey clod, translate this")).isEqualTo("Translate this")
        assertThat(stripWakePhrase("high cloud what is this")).isEqualTo("What is this")
        assertThat(stripWakePhrase("Hey claw, read it")).isEqualTo("Read it")
    }

    @Test
    fun `French and Arabic`() {
        assertThat(stripWakePhrase("Claude, c'est quoi ?")).isEqualTo("C'est quoi ?")
        assertThat(stripWakePhrase("Eh Claude, regarde ça")).isEqualTo("Regarde ça")
        assertThat(stripWakePhrase("هاي كلود، ما هذا؟")).isEqualTo("ما هذا؟")
    }

    @Test
    fun `the phrase alone leaves nothing`() {
        assertThat(stripWakePhrase("Hey Claude")).isEmpty()
        assertThat(stripWakePhrase("Claude.")).isEmpty()
    }

    @Test
    fun `words that only start like Claude stay, and so does a text without the phrase`() {
        assertThat(stripWakePhrase("Cloudy today?")).isEqualTo("Cloudy today?")
        assertThat(stripWakePhrase("Claudette is here")).isEqualTo("Claudette is here")
        assertThat(stripWakePhrase("what is this")).isEqualTo("what is this")
        assertThat(stripWakePhrase("Hey, what is this?")).isEqualTo("Hey, what is this?")
    }
}
