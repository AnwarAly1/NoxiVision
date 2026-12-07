package com.noxideus.noxivision.core.network.channel

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.DeviceKey
import com.noxideus.noxivision.core.model.DeviceSignature
import org.junit.Test
import java.util.Base64

class DeviceAuthTest {

    @Test
    fun `the upgrade carries the key and the name, and the signature covers method and path`() {
        val key = JvmDeviceKey("Galaxy S26 Ultra")
        val auth = DeviceAuth(key, Clock { 1_765_000_000_000 })
        val headers = auth.headers("GET", "/ws", withKey = true)
        val id = DeviceSignature.deviceId(key.publicKey())
        assertThat(headers["X-Noxi-Device"]).isEqualTo(id)
        assertThat(auth.deviceId).isEqualTo(id)
        assertThat(headers["X-Noxi-Time"]).isEqualTo("1765000000000")
        assertThat(headers["X-Noxi-Key"]).isEqualTo(Base64.getEncoder().encodeToString(key.publicKey()))
        assertThat(headers["X-Noxi-Name"]).isEqualTo("Galaxy S26 Ultra")
        val signature = Base64.getDecoder().decode(headers["X-Noxi-Signature"])
        assertThat(key.verify(DeviceSignature.text(id, 1_765_000_000_000, "GET", "/ws").toByteArray(), signature)).isTrue()
        assertThat(key.verify(DeviceSignature.text(id, 1_765_000_000_000, "POST", "/ws").toByteArray(), signature)).isFalse()
    }

    @Test
    fun `other requests carry no key, and a name is made plain ASCII`() {
        val headers = DeviceAuth(JvmDeviceKey("Téléphone — Sara"), Clock { 1 }).headers("POST", "/upload", withKey = false)
        assertThat(headers.keys).containsExactly("X-Noxi-Device", "X-Noxi-Time", "X-Noxi-Signature")
        assertThat(DeviceAuth(JvmDeviceKey("Téléphone — Sara"), Clock { 1 }).headers("GET", "/ws", withKey = true)["X-Noxi-Name"])
            .isEqualTo("Tlphone  Sara")
    }

    @Test
    fun `a phone without a key sends nothing`() {
        val none = object : DeviceKey {
            override fun publicKey(): ByteArray? = null
            override fun sign(data: ByteArray): ByteArray? = null
            override val name = "Phone"
        }
        assertThat(DeviceAuth(none, Clock { 1 }).headers("GET", "/ws", withKey = true)).isEmpty()
        assertThat(DeviceAuth(none, Clock { 1 }).deviceId).isNull()
    }
}
