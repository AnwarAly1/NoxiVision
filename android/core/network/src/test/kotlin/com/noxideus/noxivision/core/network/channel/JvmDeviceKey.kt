package com.noxideus.noxivision.core.network.channel

import com.noxideus.noxivision.core.model.DeviceKey
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** A phone key made by the JVM, as the Android Keystore makes it: EC P-256, SHA-256 with ECDSA, DER. */
class JvmDeviceKey(override val name: String = "Test phone") : DeviceKey {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    override fun publicKey(): ByteArray = pair.public.encoded

    override fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(pair.private)
        update(data)
        sign()
    }

    fun verify(data: ByteArray, signature: ByteArray): Boolean = Signature.getInstance("SHA256withECDSA").run {
        initVerify(pair.public)
        update(data)
        verify(signature)
    }
}
