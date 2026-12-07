package com.noxideus.noxivision.core.data.settings

import androidx.datastore.core.CorruptionException
import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class StoredSettingsSerializerTest {

    private suspend fun roundTrip(value: StoredSettings): StoredSettings {
        val out = ByteArrayOutputStream()
        StoredSettingsSerializer.writeTo(value, out)
        return StoredSettingsSerializer.readFrom(ByteArrayInputStream(out.toByteArray()))
    }

    @Test
    fun `round trip`() = runTest {
        val value = StoredSettings(server = StoredServer(host = "192.168.1.20", port = 18791, tokenCipher = "blob"))
        assertThat(roundTrip(value)).isEqualTo(value)
    }

    @Test
    fun `defaults match the iOS defaults where they apply`() {
        val defaults = StoredSettingsSerializer.defaultValue
        assertThat(defaults.server.port).isEqualTo(18790)
        assertThat(defaults.server.host).isEmpty()
        assertThat(defaults.server.tokenCipher).isNull()
        assertThat(defaults.camera.frameIntervalMs).isEqualTo(1_000)
        assertThat(defaults.camera.jpegQuality).isEqualTo(85)
        assertThat(defaults.speech.pauseThresholdMs).isEqualTo(1_500)
        assertThat(defaults.speech.languageTag).isEqualTo("en-US")
        assertThat(defaults.elevenLabs.keyCipher).isNull()
        // Not iOS's Rachel: Android speaks as a British man (design/DECISIONS.md, 2026-12-06).
        assertThat(defaults.elevenLabs.voiceId).isEqualTo(ElevenLabsVoices.DEFAULT_ID)
        assertThat(defaults.version).isEqualTo(StoredSettings.CURRENT_VERSION)
    }

    @Test
    fun `a version 1 file without an ElevenLabs key moves from Rachel to the new default voice`() = runTest {
        val json = """{"version":1,"elevenLabs":{"keyCipher":null,"voiceId":"${ElevenLabsVoices.IOS_DEFAULT_ID}"}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.elevenLabs.voiceId).isEqualTo(ElevenLabsVoices.DEFAULT_ID)
        assertThat(value.version).isEqualTo(StoredSettings.CURRENT_VERSION)
    }

    @Test
    fun `a voice picked with a key stays, even Rachel`() = runTest {
        val rachel = """{"version":1,"elevenLabs":{"keyCipher":"blob","voiceId":"${ElevenLabsVoices.IOS_DEFAULT_ID}"}}"""
        assertThat(StoredSettingsSerializer.readFrom(ByteArrayInputStream(rachel.toByteArray())).elevenLabs.voiceId)
            .isEqualTo(ElevenLabsVoices.IOS_DEFAULT_ID)
        // Without a key, a voice other than the old default was picked once with a key; it stays too.
        val dave = """{"version":1,"elevenLabs":{"keyCipher":null,"voiceId":"CYw3kZ02Hs0563khs1Fj"}}"""
        assertThat(StoredSettingsSerializer.readFrom(ByteArrayInputStream(dave.toByteArray())).elevenLabs.voiceId)
            .isEqualTo("CYw3kZ02Hs0563khs1Fj")
        // A version 2 file is read as it is.
        val v2 = """{"version":2,"elevenLabs":{"keyCipher":null,"voiceId":"${ElevenLabsVoices.IOS_DEFAULT_ID}"}}"""
        assertThat(StoredSettingsSerializer.readFrom(ByteArrayInputStream(v2.toByteArray())).elevenLabs.voiceId)
            .isEqualTo(ElevenLabsVoices.IOS_DEFAULT_ID)
    }

    @Test
    fun `a Phase 7 file without the Hey Claude switch loads it off`() = runTest {
        val json = """{"version":1,"server":{"host":"mac.local"},"speech":{"languageTag":"fr-FR","pauseThresholdMs":2000}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.speech).isEqualTo(StoredSpeech(languageTag = "fr-FR", pauseThresholdMs = 2_000, wakeWord = false))
    }

    @Test
    fun `a file from before the phone voice loads George`() = runTest {
        val json = """{"version":3,"speech":{"languageTag":"en-US","pauseThresholdMs":1500,"wakeWord":true}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.speech.phoneVoice).isEqualTo("bm_george")
        assertThat(value.speech.wakeWord).isTrue()
    }

    @Test
    fun `a version 2 file turns Hey Claude off and Hey Meta on`() = runTest {
        val json = """{"version":2,"speech":{"languageTag":"fr-FR","pauseThresholdMs":1500,"wakeWord":true}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.version).isEqualTo(StoredSettings.CURRENT_VERSION)
        assertThat(value.speech.wakeWord).isFalse()
        assertThat(value.speech.heyMeta).isTrue()
        assertThat(value.speech.languageTag).isEqualTo("fr-FR")
    }

    @Test
    fun `Hey Claude chosen again in version 3 stays on`() = runTest {
        val json = """{"version":3,"speech":{"wakeWord":true,"heyMeta":false}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.speech.wakeWord).isTrue()
        assertThat(value.speech.heyMeta).isFalse()
    }

    @Test
    fun `a file from before location shares it and has not asked yet`() = runTest {
        val json = """{"version":2,"speech":{"languageTag":"en-US"}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.location).isEqualTo(StoredLocation(shareWithClaude = true, permissionAsked = false))
    }

    @Test
    fun `a Phase 3 file without speech settings loads the speech defaults`() = runTest {
        val json = """{"version":1,"server":{"host":"mac.local"},"camera":{"frameIntervalMs":2000,"jpegQuality":50}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.speech).isEqualTo(StoredSpeech())
        assertThat(value.elevenLabs).isEqualTo(StoredElevenLabs())
        assertThat(value.camera).isEqualTo(StoredCamera(2_000, 50))
    }

    @Test
    fun `a Phase 1 file without camera settings loads the camera defaults`() = runTest {
        val json = """{"version":1,"server":{"host":"mac.local","port":18790,"tokenCipher":"x"}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.camera).isEqualTo(StoredCamera())
        assertThat(value.server.host).isEqualTo("mac.local")
    }

    @Test
    fun `missing keys take defaults and unknown keys are ignored`() = runTest {
        val json = """{"server":{"host":"mac.local"},"fromTheFuture":{"x":1}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value).isEqualTo(StoredSettings(server = StoredServer(host = "mac.local")))
        // A file from before HTTPS existed reads as plain http.
        assertThat(value.server.secure).isFalse()
    }

    @Test
    fun `corrupt content is reported as corruption`() {
        assertThrows(CorruptionException::class.java) {
            kotlinx.coroutines.runBlocking {
                StoredSettingsSerializer.readFrom(ByteArrayInputStream("{not json".toByteArray()))
            }
        }
        assertThrows(CorruptionException::class.java) {
            kotlinx.coroutines.runBlocking {
                StoredSettingsSerializer.readFrom(ByteArrayInputStream(ByteArray(0)))
            }
        }
    }
}
