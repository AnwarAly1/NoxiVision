package com.noxideus.noxivision.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class SpeechTest {

    @Test
    fun `the Swift picker (NoxiCore) has the same voices in the same order, Eldrin first`() {
        val swift = File(SWIFT_SPEECH).readText()
        val pattern = Regex(
            """ElevenLabsVoice\(id: "([^"]+)", name: "([^"]+)", description: "([^"]+)", gender: \.(male|female)\)""",
        )
        val ios = pattern.findAll(swift).map { m ->
            val (id, name, description, gender) = m.destructured
            ElevenLabsVoice(id, name, description, if (gender == "female") VoiceGender.FEMALE else VoiceGender.MALE)
        }.toList()

        assertThat(ios).hasSize(11)
        assertThat(ElevenLabsVoices.all).containsExactlyElementsIn(ios).inOrder()
        assertThat(swift).contains("""public static let defaultId = "${ElevenLabsVoices.DEFAULT_ID}"""")
        assertThat(swift).contains("""public static let iosDefaultId = "${ElevenLabsVoices.IOS_DEFAULT_ID}"""")
    }

    @Test
    fun `the default is Eldrin, a British man`() {
        val default = ElevenLabsVoices.all.first()
        assertThat(default.id).isEqualTo(ElevenLabsVoices.DEFAULT_ID)
        assertThat(default.name).isEqualTo("Eldrin")
        assertThat(default.gender).isEqualTo(VoiceGender.MALE)
        assertThat(default.description).contains("British")
    }

    @Test
    fun `an unknown voice id falls back to Eldrin`() {
        assertThat(ElevenLabsVoices.byId("nope").name).isEqualTo("Eldrin")
        assertThat(ElevenLabsVoices.byId(ElevenLabsVoices.IOS_DEFAULT_ID).name).isEqualTo("Rachel")
        assertThat(ElevenLabsVoices.byId("CYw3kZ02Hs0563khs1Fj").name).isEqualTo("Dave")
    }

    @Test
    fun `the phone voices are Kokoro's four British men, George by default`() {
        assertThat(PhoneVoices.all.map { it.name }).containsExactly("George", "Daniel", "Fable", "Lewis").inOrder()
        assertThat(PhoneVoices.all.map { it.id }).containsExactly("bm_george", "bm_daniel", "bm_fable", "bm_lewis").inOrder()
        assertThat(PhoneVoices.byId(PhoneVoices.DEFAULT_ID).name).isEqualTo("George")
        assertThat(PhoneVoices.byId("af_heart").name).isEqualTo("George")
        assertThat(SpeechSettings().phoneVoice).isEqualTo("bm_george")
        assertThat(SpeechSettings(phoneVoice = "bm_lewis").coerced().phoneVoice).isEqualTo("bm_lewis")
        assertThat(SpeechSettings(phoneVoice = "nope").coerced().phoneVoice).isEqualTo("bm_george")
    }

    @Test
    fun `language tags are normalized`() {
        assertThat(SpeechLanguages.normalize("ar_SA")).isEqualTo("ar-SA")
        assertThat(SpeechLanguages.normalize(" AR-sa ")).isEqualTo("ar-SA")
        assertThat(SpeechLanguages.normalize("fr-FR")).isEqualTo("fr-FR")
        assertThat(SpeechLanguages.normalize("")).isNull()
        assertThat(SpeechLanguages.isArabic("ar-MA")).isTrue()
        assertThat(SpeechLanguages.isArabic("arn-CL")).isFalse()
    }

    @Test
    fun `the picker offers English, French and every reported Arabic locale`() {
        val support = RecognitionLanguages(
            installedOnDevice = setOf("en-US", "ar-SA"),
            pendingOnDevice = setOf("ar-EG"),
            supportedOnDevice = setOf("en-US", "fr-FR", "ar-SA", "ar-EG", "ar-AE"),
            online = setOf("en-US", "fr-FR", "ar-MA", "ar-SA", "de-DE"),
        )
        val options = SpeechLanguages.options(support, selected = "en-US")

        assertThat(options.map { it.tag }).containsExactly("en-US", "fr-FR", "ar-AE", "ar-EG", "ar-MA", "ar-SA").inOrder()
        assertThat(options.first { it.tag == "ar-SA" }).isEqualTo(SpeechLanguageOption("ar-SA", OnDeviceStatus.INSTALLED, true))
        assertThat(options.first { it.tag == "ar-EG" }.onDevice).isEqualTo(OnDeviceStatus.PENDING)
        assertThat(options.first { it.tag == "ar-AE" }).isEqualTo(SpeechLanguageOption("ar-AE", OnDeviceStatus.DOWNLOADABLE, false))
        assertThat(options.first { it.tag == "ar-MA" }).isEqualTo(SpeechLanguageOption("ar-MA", OnDeviceStatus.NONE, true))
    }

    @Test
    fun `without support information the picker still offers Arabic, and keeps the saved choice`() {
        val options = SpeechLanguages.options(support = null, selected = "ar-DZ")
        assertThat(options.map { it.tag }).containsExactly("en-US", "fr-FR", "ar", "ar-DZ").inOrder()
        assertThat(options.all { it.onDevice == null && it.online == null }).isTrue()
    }

    @Test
    fun `a recognizer that cannot list its languages leaves Arabic offered and unknown`() {
        // The API 36 emulator: the on-device recognizer lists its languages, Google's default one cannot.
        val support = RecognitionLanguages(installedOnDevice = setOf("en-US"), supportedOnDevice = setOf("fr-FR", "de-DE"), complete = false)
        assertThat(SpeechLanguages.options(support, selected = "en-US")).containsExactly(
            SpeechLanguageOption("en-US", OnDeviceStatus.INSTALLED, false),
            SpeechLanguageOption("fr-FR", OnDeviceStatus.DOWNLOADABLE, false),
            SpeechLanguageOption("ar", null, null),
        ).inOrder()
        // Every recognizer answered and none has Arabic: nothing is invented.
        assertThat(SpeechLanguages.options(support.copy(complete = true), selected = "en-US").map { it.tag })
            .containsExactly("en-US", "fr-FR").inOrder()
    }

    @Test
    fun `speech settings are clamped and normalized`() {
        assertThat(SpeechSettings("ar_MA", 100).coerced()).isEqualTo(SpeechSettings("ar-MA", 500))
        assertThat(SpeechSettings("", 9_000).coerced()).isEqualTo(SpeechSettings("en-US", 3_000))
    }

    @Test
    fun `the ElevenLabs key never appears in logs`() {
        assertThat(ElevenLabsSettings(apiKey = "sk_secret").toString()).doesNotContain("sk_secret")
        assertThat(ElevenLabsSettings(apiKey = " ").enabled).isFalse()
    }

    private companion object {
        const val SWIFT_SPEECH = "../../../ios/NoxiCore/Sources/NoxiCore/Speech.swift"
    }
}
