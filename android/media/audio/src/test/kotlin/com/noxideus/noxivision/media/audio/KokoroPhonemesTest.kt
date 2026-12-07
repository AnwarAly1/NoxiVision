package com.noxideus.noxivision.media.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class KokoroPhonemesTest {

    private val lexicon = KokoroLexicon.of(
        mapOf(
            "laptop" to "lˈaptɒp", "camera" to "kˈamɹə", "box" to "bˈɒks", "george" to "ʤˈɔːʤ", "that" to "ðat",
            "smart" to "smˈɑːt", "phone" to "fˈQn", "mac" to "mˈak", "book" to "bˈʊk", "ah" to "ˈɑː", "med" to "mˈɛd",
            "run" to "ɹˈʌn", "google" to "ɡˈuːɡᵊl", "jump" to "ʤˈʌmp", "no" to "nˈQ", "parking" to "pˈɑːkɪŋ",
            "nasa" to "nˈasə", "hello" to "həlˈQ", "sir" to "sˌɜː", "good" to "ɡˈʊd", "evening" to "ˈiːvnɪŋ",
            "i" to "ˈI", "ok" to "ˌQkˈA", "b" to "bˈiː", "c" to "sˈiː", "dr" to "dˈɒktə", "they" to "ðA",
            "should" to "ʃˌʊd", "you" to "juː", "cafe" to "kˈafA", "a" to "A", "one" to "wˈʌn", "two" to "tˈuː",
            "three" to "θɹˈiː", "four" to "fˈɔː", "five" to "fˈIv", "and" to "and", "the" to "ðə", "is" to "ɪz",
            "on" to "ɒn", "desk" to "dˈɛsk", "table" to "tˈAbᵊl", "n" to "ˈɛn", "o" to "ˈQ", "d" to "dˈiː",
            "forty" to "fˈɔːti",
        ),
    )
    private val reader = KokoroPhonemes(lexicon)

    private fun said(word: String) = reader.word(word)

    @Test
    fun `words the lexicon lacks are built from words it has, with the right ending`() {
        assertThat(said("laptops")).isEqualTo("lˈaptɒps")
        assertThat(said("cameras")).isEqualTo("kˈamɹəz")
        assertThat(said("boxes")).isEqualTo("bˈɒksɪz")
        assertThat(said("George's")).isEqualTo("ʤˈɔːʤɪz")
        assertThat(said("that's")).isEqualTo("ðats")
        assertThat(said("they'll")).isEqualTo("ðAl")
        assertThat(said("should've")).isEqualTo("ʃˌʊdəv")
        assertThat(said("running")).isEqualTo("ɹˈʌnɪŋ")
        assertThat(said("googling")).isEqualTo("ɡˈuːɡᵊlɪŋ")
        assertThat(said("jumped")).isEqualTo("ʤˈʌmpt")
        assertThat(said("cameras'")).isEqualTo("kˈamɹəz")
    }

    @Test
    fun `joined words and inner capitals read as their parts, the first stressed`() {
        assertThat(said("smartphone")).isEqualTo("smˈɑːtfˌQn")
        assertThat(said("smartphones")).isEqualTo("smˈɑːtfˌQnz")
        assertThat(said("MacBook")).isEqualTo("mˈakbˌʊk")
    }

    @Test
    fun `abbreviations are spelled, signs and known capitals are read`() {
        assertThat(said("BBC")).isEqualTo("bˌiːbˌiːsˈiː")
        assertThat(said("NASA")).isEqualTo("nˈasə")
        assertThat(said("OK")).isEqualTo("ˌQkˈA")
        assertThat(said("NO")).isEqualTo("ˌɛnˈQ")
        assertThat(reader.word("NO", inCapitalsRun = true)).isEqualTo("nˈQ")
        assertThat(said("NO-PARKING")).isEqualTo("nˈQ pˈɑːkɪŋ")
        assertThat(reader.chunks("NO PARKING.").single().joinToString("")).isEqualTo("nˈQ pˈɑːkɪŋ.")
    }

    @Test
    fun `a name is sounded out from short words, never from one that says more`() {
        assertThat(said("Ahmed")).isEqualTo("ˈɑːmˌɛd")
        // "dr" is "doctor": never a piece of a name. Nothing else fits, so the letters' sounds.
        assertThat(said("drmed")).isEqualTo("dɹmˈɛd")
        assertThat(said("Sidi")).isEqualTo("sˈidi")
        assertThat(said("Bennani")).isEqualTo("bˈɛnani")
        assertThat(said("Youssra")).isEqualTo("jˈuːsɹa")
        assertThat(said("café")).isEqualTo("kˈafA")
        assertThat(said("xq")).isNull()
    }

    @Test
    fun `chunks are sentences of tokens, words apart, punctuation after its word`() {
        val chunks = reader.chunks("Good evening, sir. Hello!")
        assertThat(chunks.map { it.joinToString("") }).containsExactly("ɡˈʊd ˈiːvnɪŋ, sˌɜː.", "həlˈQ!").inOrder()
        assertThat(chunks[0]).contains(" ")
        assertThat(chunks[0].all { it.length == 1 }).isTrue()
    }

    @Test
    fun `a long first sentence starts at its first comma, later ones stay whole`() {
        val long = "one two three four five, one two three four five one two three four five."
        val chunks = reader.chunks("$long $long").map { it.joinToString("") }
        assertThat(chunks).hasSize(3)
        assertThat(chunks[0]).endsWith(",")
        assertThat(chunks[2]).contains(",")
    }

    @Test
    fun `a first sentence starts at a colon too, after three words`() {
        val chunks = reader.chunks("In principle yes, sir: there is a memory folder on the server that carries over.").map { it.joinToString("") }
        assertThat(chunks).hasSize(2)
        assertThat(chunks[0]).endsWith(",")
    }

    @Test
    fun `a sentence too long for the model is cut, at a pause if it has one`() {
        val words = (1..120).joinToString(" ") { if (it % 30 == 0) "table," else "table" }
        val chunks = reader.chunks("Hello. $words.")
        assertThat(chunks.size).isGreaterThan(2)
        assertThat(chunks.all { it.size <= 400 }).isTrue()
        assertThat(chunks[1].last()).isEqualTo(",")
    }

    @Test
    fun `only English goes to Kokoro`() {
        assertThat(reader.isEnglish("Good evening, sir. The laptop is on the desk.")).isTrue()
        assertThat(reader.isEnglish("Bonjour monsieur, je vois une table et un ordinateur.")).isFalse()
        assertThat(reader.isEnglish("مرحبا سيدي")).isFalse()
        assertThat(reader.isEnglish("Hello, sir. مرحبا")).isFalse()
        assertThat(reader.isEnglish("Le café est là, à côté.")).isFalse()
        assertThat(reader.isEnglish("42")).isTrue()
    }

    // ---------------------------------------------------------------------------------------
    // With Kokoro's own British lexicon (extracted by the build) and the app's names
    // ---------------------------------------------------------------------------------------

    private val real: KokoroPhonemes? by lazy {
        val dir = System.getProperty("kokoro.assets")?.let { File(it, "kokoro") } ?: return@lazy null
        val main = File(dir, "lexicon-gb-en.txt").takeIf { it.exists() } ?: return@lazy null
        val extra = File("src/main/assets/kokoro/lexicon-extra.txt")
        KokoroPhonemes(main.inputStream().use { m -> extra.inputStream().use { e -> KokoroLexicon.read(m, e) } })
    }

    @Test
    fun `with the real lexicon, a typical reply is English and every word is said`() {
        val reader = real
        assumeTrue("the build extracts Kokoro's lexicon", reader != null)
        reader!!
        val reply = "Certainly, sir. That's a silver MacBook Pro on your desk, just to the left of George's two " +
            "smartphones and your AirPods. The receipt says £12.50 at 3:05 pm, and Noxi Vision is running on your iPhone 15."
        assertThat(reader.isEnglish(reply)).isTrue()
        for (word in Regex("[\\p{L}'-]+").findAll(KokoroText.normalize(reply)).map { it.value }) {
            assertThat(reader.word(word)).isNotEmpty()
        }
        assertThat(reader.word("cameras")).isEqualTo(reader.word("camera") + "z")
        assertThat(reader.word("restaurants")).isEqualTo(reader.word("restaurant") + "s")
        assertThat(reader.chunks(reply)).hasSize(3)
    }

    @Test
    fun `with the real lexicon, French and Spanish replies keep the system voice`() {
        val reader = real
        assumeTrue("the build extracts Kokoro's lexicon", reader != null)
        reader!!
        assertThat(reader.isEnglish("Bien sûr, monsieur. C'est un ordinateur portable posé sur votre bureau, à gauche du café.")).isFalse()
        assertThat(reader.isEnglish("Je vois une table en bois et deux chaises.")).isFalse()
        assertThat(reader.isEnglish("Claro, señor. Es una mesa de madera con dos sillas.")).isFalse()
        assertThat(reader.isEnglish("Of course, sir. I see a wooden table with two chairs.")).isTrue()
    }
}
