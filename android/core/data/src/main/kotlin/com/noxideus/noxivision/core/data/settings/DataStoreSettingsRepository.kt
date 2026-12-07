package com.noxideus.noxivision.core.data.settings

import androidx.datastore.core.DataStore
import com.noxideus.noxivision.core.data.SecretCipher
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ElevenLabsSettings
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.SpeechSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class DataStoreSettingsRepository(
    private val dataStore: DataStore<StoredSettings>,
    private val cipher: SecretCipher,
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data.map(::toModel).distinctUntilChanged()

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun updateServer(server: ServerSettings) {
        val tokenCipher = encryptOrNull(server.token)
        val gatewayKeyCipher = encryptOrNull(server.gatewayKey)
        dataStore.updateData { stored ->
            stored.copy(
                server = StoredServer(
                    host = server.host.trim(),
                    port = server.port,
                    tokenCipher = tokenCipher,
                    mode = server.mode.stored(),
                    gatewayKeyCipher = gatewayKeyCipher,
                    secure = server.secure,
                ),
            )
        }
    }

    private fun encryptOrNull(secret: String): String? = secret.trim().takeIf { it.isNotEmpty() }?.let(cipher::encrypt)

    override suspend fun updateCamera(camera: FrameConfig) {
        val valid = camera.coerced()
        dataStore.updateData { stored ->
            stored.copy(camera = stored.camera.copy(frameIntervalMs = valid.frameIntervalMs, jpegQuality = valid.jpegQuality))
        }
    }

    override suspend fun updateSource(source: FrameSourceType) {
        val wire = if (source == FrameSourceType.GLASSES) SOURCE_GLASSES else SOURCE_PHONE
        dataStore.updateData { stored -> if (stored.camera.source == wire) stored else stored.copy(camera = stored.camera.copy(source = wire)) }
    }

    override suspend fun updateSpeech(speech: SpeechSettings) {
        val valid = speech.coerced()
        dataStore.updateData { stored ->
            stored.copy(
                speech = StoredSpeech(
                    languageTag = valid.languageTag,
                    pauseThresholdMs = valid.pauseThresholdMs,
                    wakeWord = valid.wakeWord,
                    phoneVoice = valid.phoneVoice,
                    heyMeta = valid.heyMeta,
                    listenOnOpen = valid.listenOnOpen,
                ),
            )
        }
    }

    override suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings) {
        val key = elevenLabs.apiKey.trim()
        val keyCipher = if (key.isEmpty()) null else cipher.encrypt(key)
        val voiceId = ElevenLabsVoices.byId(elevenLabs.voiceId).id
        dataStore.updateData { stored -> stored.copy(elevenLabs = StoredElevenLabs(keyCipher = keyCipher, voiceId = voiceId)) }
    }

    override suspend fun updateLocation(location: LocationSettings) {
        dataStore.updateData { stored ->
            stored.copy(location = StoredLocation(shareWithClaude = location.shareWithClaude, permissionAsked = location.permissionAsked))
        }
    }

    override suspend fun updateAssistant(assistant: AssistantSettings) {
        dataStore.updateData { stored ->
            stored.copy(
                assistant = StoredAssistant(
                    announceMessages = assistant.announceMessages,
                    mutedApps = assistant.mutedApps.sorted(),
                    alwaysAllowed = assistant.alwaysAllowed.sorted(),
                    memory = assistant.memory,
                ),
            )
        }
    }

    private fun toModel(stored: StoredSettings): AppSettings {
        val blob = stored.server.tokenCipher
        val token = blob?.let(cipher::decrypt)
        val gatewayBlob = stored.server.gatewayKeyCipher
        val gatewayKey = gatewayBlob?.let(cipher::decrypt)
        val keyBlob = stored.elevenLabs.keyCipher
        val key = keyBlob?.let(cipher::decrypt)
        return AppSettings(
            server = ServerSettings(
                host = stored.server.host,
                port = stored.server.port,
                token = token.orEmpty(),
                mode = connectionMode(stored.server.mode),
                gatewayKey = gatewayKey.orEmpty(),
                secure = stored.server.secure,
            ),
            camera = FrameConfig(stored.camera.frameIntervalMs, stored.camera.jpegQuality).coerced(),
            source = if (stored.camera.source == SOURCE_GLASSES) FrameSourceType.GLASSES else FrameSourceType.PHONE,
            speech = SpeechSettings(
                stored.speech.languageTag,
                stored.speech.pauseThresholdMs,
                stored.speech.wakeWord,
                stored.speech.phoneVoice,
                stored.speech.heyMeta,
                stored.speech.listenOnOpen,
            ).coerced(),
            elevenLabs = ElevenLabsSettings(apiKey = key.orEmpty(), voiceId = ElevenLabsVoices.byId(stored.elevenLabs.voiceId).id),
            location = LocationSettings(stored.location.shareWithClaude, stored.location.permissionAsked),
            assistant = AssistantSettings(
                announceMessages = stored.assistant.announceMessages,
                mutedApps = stored.assistant.mutedApps.toSet(),
                alwaysAllowed = stored.assistant.alwaysAllowed.toSet(),
                memory = stored.assistant.memory,
            ),
            secretsUnreadable = (blob != null && token == null) ||
                (gatewayBlob != null && gatewayKey == null) ||
                (keyBlob != null && key == null),
        )
    }

    private fun ConnectionMode.stored(): String = when (this) {
        ConnectionMode.AUTO -> StoredServer.MODE_AUTO
        ConnectionMode.CHANNEL -> StoredServer.MODE_CHANNEL
        ConnectionMode.GATEWAY -> StoredServer.MODE_GATEWAY
    }

    /** Anything unknown (a newer version's value) reads as Auto. */
    private fun connectionMode(stored: String): ConnectionMode = when (stored) {
        StoredServer.MODE_CHANNEL -> ConnectionMode.CHANNEL
        StoredServer.MODE_GATEWAY -> ConnectionMode.GATEWAY
        else -> ConnectionMode.AUTO
    }

    private companion object {
        const val SOURCE_PHONE = "phone"
        const val SOURCE_GLASSES = "glasses"
    }
}
