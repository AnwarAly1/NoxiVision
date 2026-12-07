package com.noxideus.noxivision.media.audio

import java.io.InputStream
import java.text.Normalizer

/**
 * Kokoro's British lexicon (`lexicon-gb-en.txt`, then the app's `lexicon-extra.txt`): a lowercase word
 * to its phonemes, one character each (the model's tokens), joined. A later file wins.
 */
internal class KokoroLexicon private constructor(private val words: HashMap<String, String>) {

    fun phonemes(word: String): String? = words[word]

    val size: Int get() = words.size

    companion object {
        fun read(vararg files: InputStream): KokoroLexicon {
            val words = HashMap<String, String>(1 shl 18)
            for (file in files) {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        val space = line.indexOf(' ')
                        if (space <= 0) continue
                        val phonemes = StringBuilder(line.length - space)
                        for (i in space + 1 until line.length) if (line[i] != ' ') phonemes.append(line[i])
                        if (phonemes.isNotEmpty()) words[line.substring(0, space)] = phonemes.toString()
                    }
                }
            }
            return KokoroLexicon(words)
        }

        fun of(words: Map<String, String>) = KokoroLexicon(HashMap(words))
    }
}

/**
 * A reply as Kokoro's tokens (ARCHITECTURE.md §6.4). The library's own reading looks each word up in
 * the lexicon and drops any it lacks, and the lexicon lacks many plurals ("cameras", "items"), every
 * possessive ("George's") and many names. So the app reads the words itself and hands Kokoro tokens:
 *
 * - the lexicon, the British one with the app's own names on top;
 * - a word it lacks built from one it has: plurals, possessives and contractions, -ing, -ed and -ly,
 *   with the ending's sound chosen by the last sound ("laptops" s, "cameras" z, "boxes" ɪz);
 * - an abbreviation in capitals spelled out ("BBC"), but words in capitals read as words when a run
 *   of them is a sign ("NO PARKING");
 * - "MacBook" read as its parts, and a long word the lexicon lacks found as two or three it has
 *   ("smartwatch");
 * - a name it lacks sounded out from short words it has ("Ahmed": "ah", "med"), or else from its
 *   letters' usual sounds ("Sidi");
 * - letters it can't sound out spelled, rather than nothing.
 *
 * A chunk is one sentence (the model reads up to 510 tokens at a time). A long first sentence is cut
 * at a comma, so the voice starts sooner.
 */
internal class KokoroPhonemes(private val lexicon: KokoroLexicon) {

    /** The reply as chunks of tokens, each about a sentence. */
    fun chunks(text: String): List<List<String>> {
        val pieces = PIECE.findAll(KokoroText.normalize(text)).map { it.value }.toList()
        val sentences = mutableListOf<MutableList<Spoken>>()
        var current = mutableListOf<Spoken>()
        for ((i, piece) in pieces.withIndex()) {
            if (piece[0] in PUNCTUATION) {
                if (current.isNotEmpty()) current += Spoken(piece, isWord = false)
                if (piece[0] in SENTENCE_END && current.isNotEmpty()) {
                    sentences += current
                    current = mutableListOf()
                }
                continue
            }
            val phonemes = word(piece, inCapitalsRun = isCapitals(piece) && (isCapitals(pieces.getOrNull(i - 1)) || isCapitals(pieces.getOrNull(i + 1))))
            if (!phonemes.isNullOrEmpty()) current += Spoken(phonemes, isWord = true)
        }
        // The last sentence ends as a sentence, as the library ends one, so the voice falls.
        if (current.isNotEmpty()) sentences += current.apply { if (last().isWord || last().text[0] !in SENTENCE_END) add(Spoken(".", isWord = false)) }
        return sentences.flatMapIndexed { index, sentence -> split(sentence, first = index == 0) }.map(::tokens).filter { it.isNotEmpty() }
    }

    /**
     * Whether Kokoro should read [text]: only English (French and Arabic replies keep the system
     * voice). Latin letters only, and most words in the lexicon as they are.
     */
    fun isEnglish(text: String): Boolean {
        if (text.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }) return false
        val words = PIECE.findAll(KokoroText.normalize(text))
            .map { it.value.lowercase() }
            .filter { w -> w.length >= 2 && w.all { it.isLetter() } }
            .toList()
        if (words.isEmpty()) return true
        val accented = words.count { w -> w.any { it in FOREIGN_LETTERS } }
        val known = words.count { lexicon.phonemes(it) != null }
        return accented * 10 < words.size && known * 10 >= words.size * 7
    }

    /** One word's phonemes, or null for none (it is left out). */
    internal fun word(raw: String, inCapitalsRun: Boolean = false): String? {
        val w = raw.trim('\'', '-')
        if (w.isEmpty()) return null
        val lower = w.lowercase()
        if (isCapitals(w) && !inCapitalsRun && lower !in CAPITALS_READ_AS_WORDS) {
            if (w.length <= 3) return spell(w)
            lexicon.phonemes(lower)?.let { return it }
            if (w.length <= 5) return spell(w)
        }
        lexicon.phonemes(lower)?.let { return it }
        if ('-' in w) {
            val sign = inCapitalsRun || isCapitals(w.replace("-", ""))
            val parts = w.split('-').filter { it.isNotEmpty() }.mapNotNull { word(it, inCapitalsRun = sign) }
            return parts.joinToString(" ").ifEmpty { null }
        }
        // MacBook, YouTube: the parts.
        if (w.length > 2 && (1 until w.length).any { w[it].isUpperCase() && w[it - 1].isLowerCase() }) {
            val parts = w.split(Regex("(?<=\\p{Ll})(?=\\p{Lu})")).mapNotNull { word(it) }
            if (parts.isNotEmpty()) return compound(parts)
        }
        built(lower)?.let { return it }
        val plain = stripAccents(lower)
        if (plain != lower) {
            (lexicon.phonemes(plain) ?: built(plain))?.let { return it }
        }
        return sounded(plain) ?: letterSounds(plain) ?: spell(plain)
    }

    /** A word the lexicon lacks, from one it has: an ending, or two or three words joined. */
    private fun built(w: String): String? = suffixed(w) ?: joined(w)

    private fun known(w: String): String? = lexicon.phonemes(w) ?: joined(w)

    private fun suffixed(w: String): String? {
        fun base(stem: String) = if (stem.length >= 2) known(stem) else null
        when {
            w.endsWith("'s") -> return base(w.dropLast(2))?.let { it + sibilant(it) }
            w.endsWith("'ll") -> return base(w.dropLast(3))?.let { it + if (endsInVowel(it)) "l" else "ᵊl" }
            w.endsWith("'d") -> return base(w.dropLast(2))?.let { it + if (endsInVowel(it)) "d" else "ᵊd" }
            w.endsWith("'ve") -> return base(w.dropLast(3))?.let { it + if (endsInVowel(it)) "v" else "əv" }
            w.endsWith("'re") -> return base(w.dropLast(3))?.let { it + if (endsInVowel(it)) "ɹə" else "ə" }
            w.endsWith("n't") -> return base(w.dropLast(3))?.let { it + "ᵊnt" }
            '\'' in w -> return base(w.replace("'", ""))
        }
        if (w.length >= 4 && w.endsWith("ies")) base(w.dropLast(3) + "y")?.let { return it + "z" }
        if (w.length >= 4 && w.endsWith("es") && SIBILANT_SPELLING.any { w.dropLast(2).endsWith(it) }) base(w.dropLast(2))?.let { return it + "ɪz" }
        if (w.length >= 3 && w.endsWith('s') && !w.endsWith("ss")) base(w.dropLast(1))?.let { return it + sibilant(it) }
        if (w.length >= 6 && w.endsWith("ing")) {
            val stem = w.dropLast(3)
            (base(stem) ?: base(stem + "e") ?: doubled(stem)?.let(::base))?.let { return it + "ɪŋ" }
        }
        if (w.length >= 5 && w.endsWith("ed")) {
            val stem = w.dropLast(2)
            (base(stem) ?: base(w.dropLast(1)) ?: doubled(stem)?.let(::base))?.let { return it + past(it) }
        }
        if (w.length >= 5 && w.endsWith("ly")) base(w.dropLast(2))?.let { return it + "li" }
        return null
    }

    /** "running" → "run". */
    private fun doubled(stem: String): String? =
        if (stem.length >= 3 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou") stem.dropLast(1) else null

    /** A long word the lexicon lacks as two or three it has, each at least 3 letters: fewest parts, longest first. */
    private fun joined(w: String): String? {
        if (w.length < 6 || !w.all { it in 'a'..'z' }) return null
        fun from(start: Int, partsLeft: Int): List<String>? {
            if (start == w.length) return emptyList()
            if (partsLeft == 0) return null
            for (end in w.length downTo start + 3) {
                if (start == 0 && end == w.length) continue
                val part = lexicon.phonemes(w.substring(start, end)) ?: continue
                from(end, partsLeft - 1)?.let { return listOf(part) + it }
            }
            return null
        }
        for (parts in 2..3) {
            from(0, parts)?.let { return compound(it) }
        }
        return null
    }

    /**
     * A name the lexicon lacks ("Ahmed"), sounded out from short words it has ("ah", "med"): fewest
     * pieces of 2 letters or more. A piece that says much more than its letters ("dr", doctor) is not
     * used. Closer than its letters, though not always right.
     */
    private fun sounded(w: String): String? {
        if (w.length < 4 || !w.all { it in 'a'..'z' }) return null
        val n = w.length
        val best = arrayOfNulls<List<String>>(n + 1)
        best[0] = emptyList()
        for (end in 2..n) {
            for (start in maxOf(0, end - 8)..end - 2) {
                val before = best[start] ?: continue
                val piece = w.substring(start, end)
                val phonemes = lexicon.phonemes(piece) ?: continue
                if (phonemes.count { it !in MARKS } > piece.length + 1) continue
                val parts = before + phonemes
                if (best[end].let { it == null || parts.size < it.size }) best[end] = parts
            }
        }
        return best[n]?.takeIf { it.size <= (n + 1) / 2 }?.let(::compound)
    }

    /**
     * The last guess for a name ("Sidi"): each letter's usual sound, as in Moroccan and French names
     * ("ou" is uː, "ch" is ʃ), the stress on the first vowel. Rough, but a name, not its letters.
     */
    private fun letterSounds(w: String): String? {
        if (w.length < 2 || !w.all { it in 'a'..'z' } || w.none { it in "aeiouy" }) return null
        val out = StringBuilder()
        var stressed = false
        var i = 0
        fun vowel(sound: String) {
            if (!stressed) {
                out.append(PRIMARY)
                stressed = true
            }
            out.append(sound)
        }
        while (i < w.length) {
            val pair = w.substring(i, minOf(i + 2, w.length))
            val next = w.getOrNull(i + 1)
            val consumed = when {
                pair in DIGRAPH_VOWELS -> { vowel(DIGRAPH_VOWELS.getValue(pair)); 2 }
                pair in DIGRAPH_CONSONANTS -> { out.append(DIGRAPH_CONSONANTS.getValue(pair)); 2 }
                // A double consonant sounds once: the first is silent.
                next == w[i] && w[i] !in "aeiou" -> 1
                w[i] == 'e' && i == w.lastIndex && w.length > 3 -> 1
                w[i] == 'y' && (i == 0 || next?.let { it in "aeiou" } == true) -> { out.append('j'); 1 }
                w[i] in LETTER_VOWELS -> { vowel(LETTER_VOWELS.getValue(w[i])); 1 }
                w[i] == 'c' -> { out.append(if (next != null && next in "eiy") "s" else "k"); 1 }
                else -> { out.append(LETTER_CONSONANTS.getValue(w[i])); 1 }
            }
            i += consumed
        }
        return out.toString().takeIf { stressed }
    }

    /** Words joined into one: the first keeps its stress, the others' main stress becomes secondary. */
    private fun compound(parts: List<String>): String =
        parts.first() + parts.drop(1).joinToString("") { it.replace(PRIMARY, SECONDARY) }

    /** Letter by letter, as an abbreviation: the main stress on the last letter. */
    private fun spell(w: String): String? {
        val letters = stripAccents(w.lowercase()).filter { it in 'a'..'z' }.mapNotNull { lexicon.phonemes(it.toString()) }
        if (letters.isEmpty()) return null
        return letters.dropLast(1).joinToString("") { it.replace(PRIMARY, SECONDARY) } + letters.last()
    }

    /** s after a voiceless sound, ɪz after a hissing one, z after the rest. */
    private fun sibilant(phonemes: String): String = when (lastSound(phonemes)) {
        in HISSING -> "ɪz"
        in VOICELESS -> "s"
        else -> "z"
    }

    private fun past(phonemes: String): String = when (lastSound(phonemes)) {
        't', 'd' -> "ɪd"
        in VOICELESS, 's', 'ʃ', 'ʧ' -> "t"
        else -> "d"
    }

    private fun endsInVowel(phonemes: String) = lastSound(phonemes) in VOWELS

    private fun lastSound(phonemes: String): Char = phonemes.lastOrNull { it !in MARKS } ?: ' '

    /**
     * Sentences, a long one cut at its commas (or its spaces) to fit; a long first one cut at its first
     * pause (a comma, a colon or a semicolon), so the voice starts sooner.
     */
    private fun split(sentence: List<Spoken>, first: Boolean): List<List<Spoken>> {
        val chunks = mutableListOf<List<Spoken>>()
        var rest = sentence
        if (first && rest.count { it.isWord } > QUICK_START_WORDS) {
            val comma = rest.indices.firstOrNull { i ->
                rest[i].text in QUICK_START_PAUSES && rest.take(i).count { it.isWord } >= QUICK_START_MIN_WORDS && rest.drop(i).count { it.isWord } >= 4
            }
            if (comma != null) {
                chunks += rest.take(comma + 1)
                rest = rest.drop(comma + 1)
            }
        }
        while (size(rest) > MAX_TOKENS) {
            var tokens = 0
            var lastPause = -1
            var lastWord = -1
            for ((i, piece) in rest.withIndex()) {
                tokens += piece.text.length + 1
                if (tokens > MAX_TOKENS) break
                if (!piece.isWord) lastPause = i
                lastWord = i
            }
            val cut = if (lastPause > 0) lastPause + 1 else maxOf(lastWord, 1)
            chunks += rest.take(cut)
            rest = rest.drop(cut)
        }
        if (rest.isNotEmpty()) chunks += rest
        return chunks
    }

    private fun size(pieces: List<Spoken>) = pieces.sumOf { it.text.length + 1 }

    /** Words apart by the space token, punctuation right after its word, as the library does. */
    private fun tokens(pieces: List<Spoken>): List<String> {
        val tokens = mutableListOf<String>()
        for (piece in pieces) {
            if (piece.isWord && tokens.isNotEmpty()) tokens += " "
            piece.text.forEach { tokens += it.toString() }
        }
        return tokens
    }

    private data class Spoken(val text: String, val isWord: Boolean)

    /** An abbreviation's or a sign's capitals: letters only, two or more. */
    private fun isCapitals(w: String?): Boolean = w != null && w.length >= 2 && w.all { it.isLetter() && it.isUpperCase() }

    private fun stripAccents(w: String): String =
        Normalizer.normalize(w, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private companion object {
        val PIECE = Regex("[\\p{L}\\p{M}'-]+|[,.!?;:]")
        const val PUNCTUATION = ",.!?;:"
        const val SENTENCE_END = ".!?"

        /** Capitals that are a word, not an abbreviation, even alone. */
        val CAPITALS_READ_AS_WORDS = setOf("ok", "okay")

        const val PRIMARY = "ˈ"
        const val SECONDARY = "ˌ"
        const val MARKS = "ˈˌːʰʲ"
        const val VOWELS = "aeiouæɑɒɔəɚɛɜɪʊʌɐɨAIOQWYᵊᵻ"
        const val HISSING = "szʃʒʧʤ"
        const val VOICELESS = "ptkfθ"
        val SIBILANT_SPELLING = listOf("s", "x", "z", "ch", "sh")
        const val FOREIGN_LETTERS = "àâäçéèêëîïôöùûüÿñœ"

        val DIGRAPH_VOWELS = mapOf("ou" to "uː", "oo" to "uː", "ee" to "iː", "ai" to "A", "ay" to "A", "ei" to "A", "au" to "ɔː", "ea" to "iː")
        val DIGRAPH_CONSONANTS = mapOf("sh" to "ʃ", "ch" to "ʃ", "th" to "θ", "ph" to "f", "kh" to "k", "gh" to "ɡ", "qu" to "k", "ck" to "k")
        val LETTER_VOWELS = mapOf('a' to "a", 'e' to "ɛ", 'i' to "i", 'o' to "ɒ", 'u' to "ʊ", 'y' to "i")
        val LETTER_CONSONANTS = mapOf(
            'b' to "b", 'd' to "d", 'f' to "f", 'g' to "ɡ", 'h' to "h", 'j' to "ʤ", 'k' to "k", 'l' to "l", 'm' to "m",
            'n' to "n", 'p' to "p", 'q' to "k", 'r' to "ɹ", 's' to "s", 't' to "t", 'v' to "v", 'w' to "w", 'x' to "ks", 'z' to "z",
        )

        /** Kokoro reads up to 510 tokens; a chunk stays well inside. */
        const val MAX_TOKENS = 400

        /** A first sentence longer than this (in words) starts at its first pause. */
        const val QUICK_START_WORDS = 8

        /** The first piece: at least this many words, so it does not sound clipped. */
        const val QUICK_START_MIN_WORDS = 3
        val QUICK_START_PAUSES = setOf(",", ":", ";")
    }
}
