package com.noxideus.noxivision.core.network.channel

import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.DeviceKey
import com.noxideus.noxivision.core.model.DeviceSignature
import java.util.Base64

/**
 * Signs the phone's requests to the Channel server with its own key (PROTOCOL.md §1.9,
 * channel/devices.ts). A server with `NOXIVISION_DEVICE_KEYS=required` takes only phones it paired;
 * one with the check off ignores the headers. The token still goes as before.
 */
class DeviceAuth(private val key: DeviceKey, private val clock: Clock) {
    private class Identity(val id: String, val publicKey: String)

    /** Made on first use; tried again later if the phone's key store failed the first time. */
    @Volatile
    private var identity: Identity? = null

    private fun identity(): Identity? = identity ?: key.publicKey()?.let { spki ->
        Identity(DeviceSignature.deviceId(spki), Base64.getEncoder().encodeToString(spki)).also { identity = it }
    }

    /** The phone's id, as `noxivision.sh devices` lists it; null when it has no key. */
    val deviceId: String? get() = identity()?.id

    /**
     * Headers for [method] [path] (the URL's path, without its query). [withKey]: the WebSocket
     * upgrade, which also carries the public key and the phone's name, so a server that is pairing
     * can add it. Empty when the phone cannot sign: the server then refuses it if it needs keys.
     */
    fun headers(method: String, path: String, withKey: Boolean): Map<String, String> {
        val id = identity() ?: return emptyMap()
        val time = clock.nowMs()
        val signature = key.sign(DeviceSignature.text(id.id, time, method, path).toByteArray(Charsets.UTF_8)) ?: return emptyMap()
        return buildMap {
            put("X-Noxi-Device", id.id)
            put("X-Noxi-Time", time.toString())
            put("X-Noxi-Signature", Base64.getEncoder().encodeToString(signature))
            if (withKey) {
                put("X-Noxi-Key", id.publicKey)
                // A header value must be plain ASCII; the server cleans the name again.
                asciiName(key.name)?.let { put("X-Noxi-Name", it) }
            }
        }
    }

    private fun asciiName(name: String): String? =
        name.filter { it in ' '..'~' }.trim().take(MAX_NAME).takeIf(String::isNotEmpty)

    private companion object {
        const val MAX_NAME = 60
    }
}
