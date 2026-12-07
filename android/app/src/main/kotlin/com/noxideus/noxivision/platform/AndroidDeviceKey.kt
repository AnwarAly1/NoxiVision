package com.noxideus.noxivision.platform

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.noxideus.noxivision.core.model.DeviceKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.ProviderException
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's key for the Channel server (PROTOCOL.md §1.9): an EC P-256 pair made once in the
 * Android Keystore, whose private half never leaves it. Uninstalling the app or clearing its data
 * deletes it; the phone is then paired again (`noxivision.sh pair`).
 */
@Singleton
class AndroidDeviceKey @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : DeviceKey {

    private val lock = Any()

    @Volatile
    private var pair: KeyPair? = null

    /** "Galaxy S26 Ultra" as the phone's settings name it; the model otherwise. */
    override val name: String
        get() = Settings.Global.getString(context.contentResolver, DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    override fun publicKey(): ByteArray? = keyPair()?.public?.encoded

    override fun sign(data: ByteArray): ByteArray? {
        val key = keyPair()?.private ?: return null
        return try {
            Signature.getInstance(SIGNATURE).run {
                initSign(key)
                update(data)
                sign()
            }
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "device key: signing failed (${e.javaClass.simpleName})")
            null
        } catch (e: ProviderException) {
            Log.w(TAG, "device key: signing failed (${e.javaClass.simpleName})")
            null
        }
    }

    private fun keyPair(): KeyPair? = pair ?: synchronized(lock) {
        pair ?: load()?.also { pair = it }
    }

    private fun load(): KeyPair? = try {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val entry = store.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
        entry?.let { KeyPair(it.certificate.publicKey, it.privateKey) } ?: generate()
    } catch (e: GeneralSecurityException) {
        Log.w(TAG, "device key: unavailable (${e.javaClass.simpleName})")
        null
    } catch (e: IOException) {
        Log.w(TAG, "device key: unavailable (${e.javaClass.simpleName})")
        null
    } catch (e: ProviderException) {
        Log.w(TAG, "device key: unavailable (${e.javaClass.simpleName})")
        null
    }

    private fun generate(): KeyPair {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec(CURVE))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build(),
        )
        Log.d(TAG, "device key: made")
        return generator.generateKeyPair()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "noxivision-device-v1"
        const val CURVE = "secp256r1"
        const val SIGNATURE = "SHA256withECDSA"
        const val DEVICE_NAME = "device_name"
        const val TAG = "NoxiVision"
    }
}
