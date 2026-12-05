package com.noxideus.visionclaude.core.data.settings

import androidx.datastore.core.CorruptionException
import com.google.common.truth.Truth.assertThat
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
        assertThat(defaults.elevenLabs.voiceId).isEqualTo("21m00Tcm4TlvDq8ikWAM")
    }

    @Test
    fun `a Phase 7 file without the Hey Claude switch loads it off`() = runTest {
        val json = """{"version":1,"server":{"host":"mac.local"},"speech":{"languageTag":"fr-FR","pauseThresholdMs":2000}}"""
        val value = StoredSettingsSerializer.readFrom(ByteArrayInputStream(json.toByteArray()))
        assertThat(value.speech).isEqualTo(StoredSpeech(languageTag = "fr-FR", pauseThresholdMs = 2_000, wakeWord = false))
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
