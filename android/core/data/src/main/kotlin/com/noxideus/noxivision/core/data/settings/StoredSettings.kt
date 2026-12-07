package com.noxideus.noxivision.core.data.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.PhoneVoices
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * On-disk settings (`files/datastore/settings.json`). Secrets are stored only as
 * [com.noxideus.noxivision.core.data.SecretCipher] blobs. Later phases add
 * fields with defaults; unknown keys are ignored, so old and new files both load.
 */
@Serializable
data class StoredSettings(
    val version: Int = CURRENT_VERSION,
    val server: StoredServer = StoredServer(),
    val camera: StoredCamera = StoredCamera(),
    val speech: StoredSpeech = StoredSpeech(),
    val elevenLabs: StoredElevenLabs = StoredElevenLabs(),
    val location: StoredLocation = StoredLocation(),
    val assistant: StoredAssistant = StoredAssistant(),
) {
    /** This file brought up to [CURRENT_VERSION]. */
    fun migrated(): StoredSettings {
        if (version >= CURRENT_VERSION) return this
        var settings = this
        if (version < 2 && elevenLabs.keyCipher == null && elevenLabs.voiceId == ElevenLabsVoices.IOS_DEFAULT_ID) {
            // 2: the default voice became Eldrin. Without a key nobody picked a voice (the picker needs a
            // saved key), so the old default that was written out gives way to the new one.
            settings = settings.copy(elevenLabs = elevenLabs.copy(voiceId = ElevenLabsVoices.DEFAULT_ID))
        }
        if (version < 3) {
            // 3: "Hey Meta" through the glasses calls the app; "Hey Claude" kept the phone's mic open all
            // the time, which drained the battery, so it is off until chosen again.
            settings = settings.copy(speech = settings.speech.copy(wakeWord = false))
        }
        return settings.copy(version = CURRENT_VERSION)
    }

    companion object {
        /** 2 (2026-12-06): the default ElevenLabs voice changed. 3 (2026-12-07): "Hey Claude" off, "Hey Meta" on. */
        const val CURRENT_VERSION = 3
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
    /** 2026-12-06: https and wss. Missing in older files, which then read as plain http. */
    val secure: Boolean = false,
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
    /** "phone" or "glasses": the source picked last. Missing in older files: the phone. */
    val source: String = "phone",
)

/** Phase 4. Missing in older files, which then load the defaults. */
@Serializable
data class StoredSpeech(
    val languageTag: String = "en-US",
    val pauseThresholdMs: Long = 1_500,
    /** Phase 8: "Hey Claude". Missing in older files, which then leave it off. */
    val wakeWord: Boolean = false,
    /** 2026-12-06: the phone's own voice for English (Kokoro). Missing in older files: George. */
    val phoneVoice: String = PhoneVoices.DEFAULT_ID,
    /** 2026-12-07: "Hey Meta" through the glasses. Missing in older files: on. */
    val heyMeta: Boolean = true,
    /** 2026-12-07: opening the app starts a conversation. Missing in older files: on. */
    val listenOnOpen: Boolean = true,
)

/** Phase 4. The app's own ElevenLabs key, encrypted like the channel token. */
@Serializable
data class StoredElevenLabs(
    val keyCipher: String? = null,
    val voiceId: String = ElevenLabsVoices.DEFAULT_ID,
)

/** 2026-12-06: where the phone is goes to Claude. Missing in older files: shared, not asked yet. */
@Serializable
data class StoredLocation(
    val shareWithClaude: Boolean = true,
    val permissionAsked: Boolean = false,
)

/** 2026-12-07: the assistant (ARCHITECTURE.md §6.8). Missing in older files: messages not read out, nothing always allowed. */
@Serializable
data class StoredAssistant(
    val announceMessages: Boolean = false,
    val mutedApps: List<String> = emptyList(),
    val alwaysAllowed: List<String> = emptyList(),
    /** 2026-12-07: what the user asked Claude to remember, oldest first. */
    val memory: List<String> = emptyList(),
)

object StoredSettingsSerializer : Serializer<StoredSettings> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: StoredSettings = StoredSettings()

    override suspend fun readFrom(input: InputStream): StoredSettings = try {
        json.decodeFromString(StoredSettings.serializer(), input.readBytes().decodeToString()).migrated()
    } catch (e: SerializationException) {
        throw CorruptionException("settings.json is not valid", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("settings.json is not valid", e)
    }

    override suspend fun writeTo(t: StoredSettings, output: OutputStream) {
        output.write(json.encodeToString(StoredSettings.serializer(), t).encodeToByteArray())
    }
}
