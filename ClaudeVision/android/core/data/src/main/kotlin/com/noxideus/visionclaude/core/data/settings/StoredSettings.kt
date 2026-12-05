package com.noxideus.visionclaude.core.data.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * On-disk settings (`files/datastore/settings.json`). Secrets are stored only as
 * [com.noxideus.visionclaude.core.data.SecretCipher] blobs. Later phases add
 * fields with defaults; unknown keys are ignored, so old and new files both load.
 */
@Serializable
data class StoredSettings(
    val version: Int = CURRENT_VERSION,
    val server: StoredServer = StoredServer(),
    val camera: StoredCamera = StoredCamera(),
    val speech: StoredSpeech = StoredSpeech(),
    val elevenLabs: StoredElevenLabs = StoredElevenLabs(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

@Serializable
data class StoredServer(
    val host: String = "",
    val port: Int = 18790,
    /** Encrypted channel token, or null when none is set. */
    val tokenCipher: String? = null,
    /**
     * Phase 7: `auto`, `channel` or `gateway`. A string, not an enum, so a value this version
     * does not know reads as `auto` instead of making the whole file unreadable.
     */
    val mode: String = MODE_AUTO,
    /** Phase 7: the encrypted `X-Gateway-Key`, or null when none is set. */
    val gatewayKeyCipher: String? = null,
) {
    companion object {
        const val MODE_AUTO = "auto"
        const val MODE_CHANNEL = "channel"
        const val MODE_GATEWAY = "gateway"
    }
}

/** Phase 3. Missing in older files, which then load the defaults. */
@Serializable
data class StoredCamera(
    val frameIntervalMs: Long = 1_000,
    val jpegQuality: Int = 85,
)

/** Phase 4. Missing in older files, which then load the defaults. */
@Serializable
data class StoredSpeech(
    val languageTag: String = "en-US",
    val pauseThresholdMs: Long = 1_500,
    /** Phase 8: "Hey Claude". Missing in older files, which then leave it off. */
    val wakeWord: Boolean = false,
)

/** Phase 4. The app's own ElevenLabs key, encrypted like the channel token. */
@Serializable
data class StoredElevenLabs(
    val keyCipher: String? = null,
    val voiceId: String = "21m00Tcm4TlvDq8ikWAM",
)

object StoredSettingsSerializer : Serializer<StoredSettings> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: StoredSettings = StoredSettings()

    override suspend fun readFrom(input: InputStream): StoredSettings = try {
        json.decodeFromString(StoredSettings.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("settings.json is not valid", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("settings.json is not valid", e)
    }

    override suspend fun writeTo(t: StoredSettings, output: OutputStream) {
        output.write(json.encodeToString(StoredSettings.serializer(), t).encodeToByteArray())
    }
}
