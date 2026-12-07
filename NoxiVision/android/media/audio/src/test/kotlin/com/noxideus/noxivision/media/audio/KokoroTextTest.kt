package com.noxideus.noxivision.media.audio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class KokoroTextTest {

    private fun said(text: String) = KokoroText.normalize(text)

    @Test
    fun `money is read the British way`() {
        assertThat(said("It costs £12.50.")).isEqualTo("It costs twelve pounds fifty.")
        assertThat(said("£1")).isEqualTo("one pound")
        assertThat(said("£0.99")).isEqualTo("ninety nine pence")
        assertThat(said("$5 and €3.20")).isEqualTo("five dollars and three euros twenty")
        assertThat(said("about $2.5 million")).isEqualTo("about two point five million dollars")
        assertThat(said("$3bn")).isEqualTo("three billion dollars")
        assertThat(said("50 MAD, 20dh or 1 dirham")).isEqualTo("fifty dirhams, twenty dirhams or one dirham")
        assertThat(said("12 €")).isEqualTo("twelve euros")
    }

    @Test
    fun `counts, years, decimals and ordinals`() {
        assertThat(said("125")).isEqualTo("one hundred and twenty five")
        assertThat(said("1005")).isEqualTo("one thousand and five")
        assertThat(said("1,984 people")).isEqualTo("one thousand nine hundred and eighty four people")
        assertThat(said("2,000,100")).isEqualTo("two million one hundred")
        assertThat(said("In 1984")).isEqualTo("In nineteen eighty four")
        assertThat(said("since 1905")).isEqualTo("since nineteen oh five")
        assertThat(said("in 2005 and 2026")).isEqualTo("in two thousand and five and twenty twenty six")
        assertThat(said("3.14")).isEqualTo("three point one four")
        assertThat(said("0.5")).isEqualTo("nought point five")
        assertThat(said("the 21st and the 3rd")).isEqualTo("the twenty first and the third")
        assertThat(said("12th")).isEqualTo("twelfth")
        assertThat(said("the 40th")).isEqualTo("the fortieth")
        assertThat(said("10-20 minutes")).isEqualTo("ten to twenty minutes")
        assertThat(said("It is -5 outside")).isEqualTo("It is minus five outside")
        assertThat(said("Call 0612345678")).isEqualTo("Call oh six one two three four five six seven eight")
        assertThat(said("#1 and ~5")).isEqualTo("number one and about five")
    }

    @Test
    fun `times`() {
        assertThat(said("at 3:05 pm")).isEqualTo("at three oh five p m")
        assertThat(said("at 10:30")).isEqualTo("at ten thirty")
        assertThat(said("at 7 a.m.")).isEqualTo("at seven a m")
        assertThat(said("by 6pm")).isEqualTo("by six p m")
        assertThat(said("at 9:00")).isEqualTo("at nine o'clock")
        assertThat(said("at 18:00")).isEqualTo("at eighteen hundred")
        assertThat(said("on 2026-12-06")).isEqualTo("on the sixth of December twenty twenty six")
        assertThat(said("open 8AM-6PM")).isEqualTo("open eight a m to six p m")
    }

    @Test
    fun `temperatures, per cent and units`() {
        assertThat(said("21°C")).isEqualTo("twenty one degrees Celsius")
        assertThat(said("-5 °C")).isEqualTo("minus five degrees Celsius")
        assertThat(said("70°F")).isEqualTo("seventy degrees Fahrenheit")
        assertThat(said("a 90° turn")).isEqualTo("a ninety degrees turn")
        assertThat(said("15%")).isEqualTo("fifteen per cent")
        assertThat(said("5 km and 1 km")).isEqualTo("five kilometres and one kilometre")
        assertThat(said("100 km/h")).isEqualTo("one hundred kilometres per hour")
        assertThat(said("a 256GB phone with 5000 mAh")).isEqualTo("a two hundred and fifty six gigabytes phone with five thousand milliamp hours")
        assertThat(said("~5 min")).isEqualTo("about five minutes")
        assertThat(said("2x zoom")).isEqualTo("two times zoom")
    }

    @Test
    fun `letters and digits are read apart`() {
        assertThat(said("iPhone15 Pro")).isEqualTo("iPhone fifteen Pro")
        assertThat(said("5G and 4K")).isEqualTo("five G and four K")
    }

    @Test
    fun `markdown, lines and links`() {
        assertThat(said("**Bold** and *italic* and `code`")).isEqualTo("Bold and italic and code")
        assertThat(said("## Title\n- first item\n- second item")).isEqualTo("Title. first item. second item")
        assertThat(said("See [Apple](https://apple.com).")).isEqualTo("See Apple.")
        assertThat(said("Visit https://www.apple.com/uk today")).isEqualTo("Visit apple dot com today")
        assertThat(said("on apple.com, sir")).isEqualTo("on apple dot com, sir")
        assertThat(said("Mail me at sir@example.com")).isEqualTo("Mail me at sir at example dot com")
    }

    @Test
    fun `symbols become words or pauses, and the rest goes`() {
        assertThat(said("Tom & Jerry")).isEqualTo("Tom and Jerry")
        assertThat(said("Hello (there) — friend…")).isEqualTo("Hello, there, friend.")
        assertThat(said("“Quoted” and «guillemets»")).isEqualTo("Quoted and guillemets")
        assertThat(said("😀 Hi, sir!")).isEqualTo("Hi, sir!")
        assertThat(said("black/white")).isEqualTo("black or white")
        assertThat(said("e.g. this, i.e. that")).isEqualTo("for example this, that is that")
        assertThat(said("Dr. Smith and Mr. Jones")).isEqualTo("Doctor Smith and Mr Jones")
        assertThat(said("the U.S. and the U.K.")).isEqualTo("the U S and the U K")
        assertThat(said("the Hassan II Mosque, after World War II")).isEqualTo("the Hassan the second Mosque, after World War two")
        assertThat(said("It's George's o'clock")).isEqualTo("It's George's o'clock")
        assertThat(said("rock 'n' roll -- yes")).isEqualTo("rock n roll, yes")
    }

    @Test
    fun `number words`() {
        assertThat(EnglishNumbers.cardinal(0)).isEqualTo("zero")
        assertThat(EnglishNumbers.cardinal(40)).isEqualTo("forty")
        assertThat(EnglishNumbers.cardinal(1_000_050)).isEqualTo("one million and fifty")
        assertThat(EnglishNumbers.cardinal(-3)).isEqualTo("minus three")
        assertThat(EnglishNumbers.year(1900)).isEqualTo("nineteen hundred")
        assertThat(EnglishNumbers.year(2000)).isEqualTo("two thousand")
        assertThat(EnglishNumbers.ordinal(101)).isEqualTo("one hundred and first")
        assertThat(EnglishNumbers.ordinal(20)).isEqualTo("twentieth")
        assertThat(EnglishNumbers.digits("2050")).isEqualTo("two oh five oh")
    }
}
