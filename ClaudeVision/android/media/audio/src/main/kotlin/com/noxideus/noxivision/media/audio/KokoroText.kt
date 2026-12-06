package com.noxideus.noxivision.media.audio

import java.text.Normalizer

/**
 * A reply's text as words Kokoro can say (ARCHITECTURE.md §6.4). Kokoro reads only words: it has no
 * rules for numbers or symbols, and a word it can't say is dropped. So this spells out what a
 * British speaker would say: "£12.50" is "twelve pounds fifty", "3:05 pm" is "three oh five p m",
 * "1984" is "nineteen eighty four", "21°C" is "twenty one degrees Celsius". Markdown, links and
 * emoji go; brackets and dashes become pauses.
 *
 * The result holds only letters, apostrophes, hyphens, spaces and `, . ! ? ; :`.
 */
internal object KokoroText {

    fun normalize(text: String): String {
        var s = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace('’', '\'').replace('‘', '\'').replace('ʼ', '\'')
            .replace('\u00A0', ' ').replace('\u202F', ' ')
        s = markdown(s)
        s = lines(s)
        s = links(s)
        s = abbreviations(s)
        s = regnal(s)
        s = s.replace(Regex("[~≈](?=\\s?\\d)"), "about ").replace(Regex("#\\s?(?=\\d)"), "number ")
        s = numbers(s)
        s = symbols(s)
        return tidy(s)
    }

    // ---------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------

    private fun markdown(text: String): String = text
        .replace(Regex("```[^\\n]*"), "")
        .replace("`", "")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s+"), "")
        .replace(Regex("(?m)^\\s*>\\s?"), "")
        .replace(Regex("(?m)^\\s*(?:[-*+•]|\\d{1,2}[.)])\\s+"), "")
        .replace(Regex("(\\*\\*|__|\\*|~~)(?=\\S)(.+?)(?<=\\S)\\1"), "$2")
        .replace(Regex("(?m)^\\s*(?:[-*_]\\s*){3,}$"), "")

    /** Each line is a sentence: one without an ending, before another line, gets a full stop, so the voice pauses. */
    private fun lines(text: String): String {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return lines.mapIndexed { i, line -> if (i == lines.lastIndex || line.last() in ".!?:;,") line else "$line." }.joinToString(" ")
    }

    private fun links(text: String): String = text
        .replace(Regex("[\\w.+-]+@([\\w-]+\\.)+[a-zA-Z]{2,}")) { m -> m.value.replace("@", " at ").dotted() }
        .replace(Regex("\\b(?:https?://|www\\.)[^\\s,;!?)]+", RegexOption.IGNORE_CASE)) { m ->
            m.value.replace(Regex("^(?:https?://)?(?:www\\.)?", RegexOption.IGNORE_CASE), "")
                .substringBefore('/').substringBefore('?').dotted()
        }
        .replace(DOMAIN) { m -> m.value.substringBefore('/').dotted() }

    private fun String.dotted() = trimEnd('.').replace(".", " dot ")

    private val DOMAIN = Regex("\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|org|net|io|ai|co|uk|ma|fr|de|dev|app|gov|edu)\\b(?:/[^\\s,;!?)]*)?", RegexOption.IGNORE_CASE)

    private fun abbreviations(text: String): String = text
        .replace(Regex("\\be\\.g\\.", RegexOption.IGNORE_CASE), "for example")
        .replace(Regex("\\bi\\.e\\.", RegexOption.IGNORE_CASE), "that is")
        .replace(Regex("\\betc\\.(?=\\s+\\p{Ll})"), "et cetera")
        .replace(Regex("\\betc\\."), "et cetera.")
        .replace(Regex("\\bvs\\.?(?=\\s)"), "versus")
        .replace(Regex("\\bapprox\\.?(?=\\s)"), "approximately")
        .replace(Regex("\\b(Mr|Mrs|Dr)\\.(?=\\s)")) { m -> if (m.groupValues[1] == "Dr") "Doctor" else m.groupValues[1] }
        .replace(Regex("\\bMs\\.?(?=\\s+\\p{Lu})"), "Miz")
        .replace(Regex("\\bSt\\.(?=\\s+\\p{Lu})"), "Saint")
        .replace(Regex("\\bNo\\.\\s?(?=\\d)"), "number ")
        // U.S., U.K., A.I.: letters, spelled out.
        .replace(Regex("\\b(?:\\p{L}\\.){2,}")) { m -> m.value.replace(".", " ").uppercase() }

    /** Hassan II is "Hassan the Second"; World War II and Part IV are "Two" and "Four". */
    private fun regnal(text: String): String =
        text.replace(Regex("\\b(\\p{Lu}\\p{Ll}+) (II|III|IV|VI|VII|VIII|IX|XI|XII|XIII|XIV|XV|XVI)\\b")) { m ->
            val n = ROMAN.getValue(m.groupValues[2])
            if (m.groupValues[1] in COUNTED) "${m.groupValues[1]} ${EnglishNumbers.cardinal(n)}" else "${m.groupValues[1]} the ${EnglishNumbers.ordinal(n)}"
        }

    private val ROMAN = mapOf(
        "II" to 2L, "III" to 3L, "IV" to 4L, "VI" to 6L, "VII" to 7L, "VIII" to 8L, "IX" to 9L,
        "XI" to 11L, "XII" to 12L, "XIII" to 13L, "XIV" to 14L, "XV" to 15L, "XVI" to 16L,
    )
    private val COUNTED = setOf("War", "Part", "Chapter", "Volume", "Phase", "Series", "Season", "Book", "Act", "Mark", "Type", "Class", "Level")

    // ---------------------------------------------------------------------------------------
    // Numbers
    // ---------------------------------------------------------------------------------------

    private fun numbers(text: String): String {
        var s = text
        // 1,234,567: the commas go (they would read as pauses), and a mark after the number says it is
        // a count, so 1,984 is "one thousand nine hundred and eighty four", not a year.
        s = s.replace(Regex("(?<![\\d.,])(\\d{1,3}(?:,\\d{3})+)(\\.\\d+)?(?!,?\\d)")) { m ->
            m.groupValues[1].replace(",", "") + m.groupValues[2] + COUNT
        }
        s = currencies(s)
        s = s.replace(Regex("(\\d+(?:\\.\\d+)?)$COUNT?\\s?%")) { m -> amount(m.groupValues[1]) + " per cent" }
        s = s.replace(Regex("(-|−)?(\\d+(?:\\.\\d+)?)$COUNT?\\s?°\\s?([CF])\\b")) { m ->
            (if (m.groupValues[1].isNotEmpty()) "minus " else "") + amount(m.groupValues[2]) +
                (if (m.groupValues[2] == "1") " degree " else " degrees ") +
                (if (m.groupValues[3] == "C") "Celsius" else "Fahrenheit")
        }
        s = s.replace(Regex("(\\d+(?:\\.\\d+)?)$COUNT?\\s?°")) { m -> amount(m.groupValues[1]) + if (m.groupValues[1] == "1") " degree" else " degrees" }
        s = s.replace(Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b")) { m -> isoDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) ?: m.value }
        s = times(s)
        s = s.replace(Regex("\\b(\\d+)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE)) { m ->
            m.groupValues[1].toLongOrNull()?.let { EnglishNumbers.ordinal(it) } ?: m.value
        }
        s = units(s)
        s = s.replace(Regex("(\\d)$COUNT?\\s?x\\b")) { m -> m.groupValues[1] + " times" }
        // Ranges and negatives: 10-20 is "ten to twenty", -5 is "minus five".
        s = s.replace(Regex("(\\d)$COUNT?\\s?[-–]\\s?(?=\\d)"), "$1 to ")
        s = s.replace(Regex("(^|[\\s(])[-−](?=\\d)"), "$1minus ")
        // iPhone15, 5G, A4: letters and digits apart.
        s = s.replace(Regex("(\\p{L})(?=\\d)"), "$1 ").replace(Regex("(\\d)(?=\\p{L})"), "$1 ")
        s = s.replace(Regex("(\\d+)\\.(\\d+)")) { m -> decimal(m.groupValues[1], m.groupValues[2]) }
        s = s.replace(Regex("(\\d+)($COUNT?)")) { m -> integer(m.groupValues[1], grouped = m.groupValues[2].isNotEmpty()) }
        return s.replace(COUNT, "")
    }

    /** Marks a number written with thousands separators, until [integer] reads it. */
    private const val COUNT = "\uE000"

    private val CURRENCY_SYMBOL = mapOf('£' to Money.POUNDS, '$' to Money.DOLLARS, '€' to Money.EUROS)
    private val CURRENCY_WORD = mapOf(
        "mad" to Money.DIRHAMS, "dh" to Money.DIRHAMS, "dhs" to Money.DIRHAMS, "dirham" to Money.DIRHAMS, "dirhams" to Money.DIRHAMS,
        "usd" to Money.DOLLARS, "eur" to Money.EUROS, "gbp" to Money.POUNDS, "€" to Money.EUROS,
        "euros" to Money.EUROS, "euro" to Money.EUROS, "dollars" to Money.DOLLARS, "pounds" to Money.POUNDS,
    )
    private val SCALE = mapOf(
        "k" to "thousand", "m" to "million", "bn" to "billion", "b" to "billion",
        "thousand" to "thousand", "million" to "million", "billion" to "billion",
    )

    private enum class Money(val one: String, val many: String, val subOne: String, val subMany: String) {
        POUNDS("pound", "pounds", "penny", "pence"),
        DOLLARS("dollar", "dollars", "cent", "cents"),
        EUROS("euro", "euros", "cent", "cents"),
        DIRHAMS("dirham", "dirhams", "centime", "centimes"),
    }

    private fun currencies(text: String): String {
        var s = text.replace(Regex("([£$€])\\s?(\\d+(?:\\.\\d+)?)$COUNT?(?:\\s?(k|m|bn|b|thousand|million|billion)\\b)?", RegexOption.IGNORE_CASE)) { m ->
            money(CURRENCY_SYMBOL.getValue(m.groupValues[1][0]), m.groupValues[2], m.groupValues[3])
        }
        s = s.replace(
            Regex("(\\d+(?:\\.\\d+)?)$COUNT?\\s?(?:(k|m|bn|thousand|million|billion)\\s)?(MAD|DHS?|Dhs?|dhs?|dirhams?|USD|EUR|GBP|€|euros?|dollars|pounds)(?![\\p{L}])"),
        ) { m ->
            val unit = CURRENCY_WORD.getValue(m.groupValues[3].lowercase())
            money(unit, m.groupValues[1], m.groupValues[2])
        }
        return s
    }

    private fun money(unit: Money, number: String, scale: String): String {
        val scaleWord = SCALE[scale.lowercase()]
        if (scaleWord != null) return "${amount(number)} $scaleWord ${unit.many}"
        val whole = number.substringBefore('.').toLongOrNull() ?: return number
        val fraction = number.substringAfter('.', "")
        if (fraction.length > 2) return "${amount(number)} ${unit.many}"
        val sub = if (fraction.isEmpty()) 0 else fraction.padEnd(2, '0').toInt()
        val wholeWords = "${EnglishNumbers.cardinal(whole)} ${if (whole == 1L) unit.one else unit.many}"
        return when {
            sub == 0 -> wholeWords
            whole == 0L -> "${EnglishNumbers.cardinal(sub.toLong())} ${if (sub == 1) unit.subOne else unit.subMany}"
            else -> "$wholeWords ${EnglishNumbers.cardinal(sub.toLong())}"
        }
    }

    private fun times(text: String): String {
        val meridiem = "(?:\\s?([ap])\\.?\\s?m\\.?(?![\\p{L}]))?"
        // 8AM-6PM: "eight a m to six p m".
        var s = text.replace(Regex("(\\d\\s?[ap])\\.?\\s?m\\.?\\s?[-–]\\s?(?=\\d)", RegexOption.IGNORE_CASE), "$1m to ")
        s = s.replace(Regex("\\b(\\d{1,2}):(\\d{2})(?::\\d{2})?$meridiem", RegexOption.IGNORE_CASE)) { m ->
            val hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].toInt()
            val suffix = m.groupValues[3].lowercase()
            if (hour > 24 || minute > 59) return@replace m.value
            val hourWords = EnglishNumbers.cardinal(hour.toLong())
            val minuteWords = when {
                minute == 0 && suffix.isEmpty() && hour in 1..12 -> "o'clock"
                minute == 0 && suffix.isEmpty() -> "hundred"
                minute == 0 -> ""
                minute < 10 -> "oh ${EnglishNumbers.cardinal(minute.toLong())}"
                else -> EnglishNumbers.cardinal(minute.toLong())
            }
            listOf(hourWords, minuteWords, if (suffix.isEmpty()) "" else "$suffix m").filter { it.isNotEmpty() }.joinToString(" ")
        }
        s = s.replace(Regex("\\b(\\d{1,2})\\s?([ap])\\.?\\s?m\\.?(?![\\p{L}])", RegexOption.IGNORE_CASE)) { m ->
            val hour = m.groupValues[1].toInt()
            if (hour > 12) m.value else "${EnglishNumbers.cardinal(hour.toLong())} ${m.groupValues[2].lowercase()} m"
        }
        return s
    }

    private fun isoDate(year: Int, month: Int, day: Int): String? {
        if (month !in 1..12 || day !in 1..31) return null
        return "the ${EnglishNumbers.ordinal(day.toLong())} of ${MONTHS[month - 1]} ${EnglishNumbers.year(year)}"
    }

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    )

    /** Unit abbreviations after a number, as words; the plural from the number. */
    private val UNITS: List<Pair<String, Pair<String, String>>> = listOf(
        "km/h" to ("kilometre per hour" to "kilometres per hour"),
        "kmh" to ("kilometre per hour" to "kilometres per hour"),
        "kph" to ("kilometre per hour" to "kilometres per hour"),
        "mph" to ("mile per hour" to "miles per hour"),
        "km" to ("kilometre" to "kilometres"),
        "cm" to ("centimetre" to "centimetres"),
        "mm" to ("millimetre" to "millimetres"),
        "kg" to ("kilogram" to "kilograms"),
        "mg" to ("milligram" to "milligrams"),
        "ml" to ("millilitre" to "millilitres"),
        "mL" to ("millilitre" to "millilitres"),
        "TB" to ("terabyte" to "terabytes"),
        "GB" to ("gigabyte" to "gigabytes"),
        "MB" to ("megabyte" to "megabytes"),
        "KB" to ("kilobyte" to "kilobytes"),
        "kB" to ("kilobyte" to "kilobytes"),
        "GHz" to ("gigahertz" to "gigahertz"),
        "MHz" to ("megahertz" to "megahertz"),
        "Hz" to ("hertz" to "hertz"),
        "mAh" to ("milliamp hour" to "milliamp hours"),
        "kWh" to ("kilowatt hour" to "kilowatt hours"),
        "kW" to ("kilowatt" to "kilowatts"),
        "W" to ("watt" to "watts"),
        "V" to ("volt" to "volts"),
        "ft" to ("foot" to "feet"),
        "hrs" to ("hour" to "hours"),
        "hr" to ("hour" to "hours"),
        "h" to ("hour" to "hours"),
        "mins" to ("minute" to "minutes"),
        "min" to ("minute" to "minutes"),
        "ms" to ("millisecond" to "milliseconds"),
        "sec" to ("second" to "seconds"),
        "secs" to ("second" to "seconds"),
    )

    private fun units(text: String): String {
        val names = UNITS.joinToString("|") { Regex.escape(it.first) }
        val byName = UNITS.toMap()
        return text.replace(Regex("(\\d+(?:\\.\\d+)?)($COUNT?)\\s?($names)(?![\\p{L}\\d])")) { m ->
            val (one, many) = byName.getValue(m.groupValues[3])
            m.groupValues[1] + m.groupValues[2] + " " + if (m.groupValues[1] == "1") one else many
        }
    }

    /** A number that may have a fraction: "3.5" is "three point five". */
    private fun amount(number: String): String =
        if ('.' in number) decimal(number.substringBefore('.'), number.substringAfter('.')) else integer(number, grouped = false)

    private fun decimal(whole: String, fraction: String): String {
        val wholeWords = if (whole.trimStart('0').isEmpty()) "nought" else integer(whole, grouped = false)
        return "$wholeWords point ${EnglishNumbers.digits(fraction)}"
    }

    /**
     * Digits on their own: a long run or one starting with 0 is read digit by digit (a phone number),
     * 1100 to 2099 as a year ("nineteen eighty four"), the rest as a count. [grouped]: it was written
     * with thousands separators, so it is a count.
     */
    private fun integer(digits: String, grouped: Boolean): String {
        if (digits.length > 1 && digits.startsWith('0')) return EnglishNumbers.digits(digits)
        if (digits.length > 12) return EnglishNumbers.digits(digits)
        val n = digits.toLong()
        if (!grouped && digits.length >= 7) return EnglishNumbers.digits(digits)
        if (!grouped && digits.length == 4 && n in 1100..2099) return EnglishNumbers.year(n.toInt())
        return EnglishNumbers.cardinal(n)
    }

    // ---------------------------------------------------------------------------------------
    // Symbols and punctuation
    // ---------------------------------------------------------------------------------------

    private fun symbols(text: String): String = text
        .replace("&", " and ")
        .replace(Regex("\\s\\+\\s"), " plus ")
        .replace(Regex("\\s=\\s"), " equals ")
        .replace(Regex("[~≈]"), " about ")
        .replace(Regex("\\s[×x]\\s"), " by ")
        .replace("→", ", ")
        .replace("@", " at ")
        .replace(Regex("#(?=\\p{L})"), "")
        .replace("#", " number ")
        .replace(Regex("(?<=\\p{L})/(?=\\p{L})"), " or ")
        .replace(Regex("\\.{2,}|…"), ".")
        // Brackets and dashes are pauses.
        .replace(Regex("[(){}\\[\\]]"), ", ")
        .replace(Regex("\\s[-–—]+\\s|—|–|--"), ", ")
        // Quotes and anything else Kokoro has no word for go.
        .replace(Regex("[^\\p{L}\\p{M}'\\-\\s,.!?;:]"), " ")

    private fun tidy(text: String): String = text
        .replace(Regex("(?<![\\p{L}])['-]+|['-]+(?![\\p{L}])"), " ")
        .replace(Regex("\\s+"), " ")
        .replace(Regex("\\s+([,.!?;:])"), "$1")
        .replace(Regex("([,;:])[,;:]+"), "$1")
        .replace(Regex("[,;:]+([.!?])"), "$1")
        .replace(Regex("([.!?])[,;:.]+"), "$1")
        .replace(Regex("([,.!?;:])(?=[\\p{L}])"), "$1 ")
        .replace(Regex("^[\\s,.!?;:]+"), "")
        .trim()
}

/** British English number words. */
internal object EnglishNumbers {
    private val ONES = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val SCALES = listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1_000L to "thousand")

    /** "one hundred and five", "two thousand and twenty six", "one million two hundred thousand". */
    fun cardinal(n: Long): String {
        if (n < 0) return "minus ${cardinal(-n)}"
        if (n >= 1_000_000_000_000L) return digits(n.toString())
        if (n < 1000) return belowThousand(n.toInt())
        val parts = mutableListOf<String>()
        var rest = n
        for ((size, name) in SCALES) {
            if (rest >= size) {
                parts += "${belowThousand((rest / size).toInt())} $name"
                rest %= size
            }
        }
        if (rest > 0) parts += if (rest < 100) "and ${belowThousand(rest.toInt())}" else belowThousand(rest.toInt())
        return parts.joinToString(" ")
    }

    private fun belowThousand(n: Int): String = when {
        n < 20 -> ONES[n]
        n < 100 -> TENS[n / 10] + if (n % 10 != 0) " ${ONES[n % 10]}" else ""
        else -> "${ONES[n / 100]} hundred" + if (n % 100 != 0) " and ${belowThousand(n % 100)}" else ""
    }

    /** 1984 "nineteen eighty four", 1905 "nineteen oh five", 2005 "two thousand and five", 2026 "twenty twenty six". */
    fun year(n: Int): String {
        if (n !in 1100..2099 || n in 2000..2009) return cardinal(n.toLong())
        val high = n / 100
        val low = n % 100
        return when {
            low == 0 -> "${cardinal(high.toLong())} hundred"
            low < 10 -> "${cardinal(high.toLong())} oh ${ONES[low]}"
            else -> "${cardinal(high.toLong())} ${cardinal(low.toLong())}"
        }
    }

    /** "first", "twenty second", "one hundred and third". */
    fun ordinal(n: Long): String {
        val words = cardinal(n)
        val last = words.substringAfterLast(' ')
        val ordinal = when (last) {
            "one" -> "first"
            "two" -> "second"
            "three" -> "third"
            "five" -> "fifth"
            "eight" -> "eighth"
            "nine" -> "ninth"
            "twelve" -> "twelfth"
            else -> if (last.endsWith('y')) last.dropLast(1) + "ieth" else last + "th"
        }
        return words.dropLast(last.length) + ordinal
    }

    /** Digit by digit, 0 as "oh": a phone number or the digits after a decimal point. */
    fun digits(digits: String): String = digits.filter(Char::isDigit).map { if (it == '0') "oh" else ONES[it - '0'] }.joinToString(" ")
}
