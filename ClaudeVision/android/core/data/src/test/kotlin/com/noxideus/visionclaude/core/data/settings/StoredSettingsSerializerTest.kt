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
