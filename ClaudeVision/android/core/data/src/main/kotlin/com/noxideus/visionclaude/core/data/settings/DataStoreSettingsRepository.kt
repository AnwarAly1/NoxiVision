package com.noxideus.visionclaude.core.data.settings

import androidx.datastore.core.DataStore
import com.noxideus.visionclaude.core.data.SecretCipher
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.ElevenLabsSettings
import com.noxideus.visionclaude.core.model.ElevenLabsVoices
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.ServerSettings
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.model.SpeechSettings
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
        val token = server.token.trim()
        val tokenCipher = if (token.isEmpty()) null else cipher.encrypt(token)
        dataStore.updateData { stored ->
            stored.copy(
                server = StoredServer(
                    host = server.host.trim(),
                    port = server.port,
                    tokenCipher = tokenCipher,
                ),
            )
        }
    }

    override suspend fun updateCamera(camera: FrameConfig) {
        val valid = camera.coerced()
        dataStore.updateData { stored ->
            stored.copy(camera = StoredCamera(frameIntervalMs = valid.frameIntervalMs, jpegQuality = valid.jpegQuality))
        }
    }

    override suspend fun updateSpeech(speech: SpeechSettings) {
        val valid = speech.coerced()
        dataStore.updateData { stored ->
            stored.copy(speech = StoredSpeech(languageTag = valid.languageTag, pauseThresholdMs = valid.pauseThresholdMs))
        }
    }

    override suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings) {
        val key = elevenLabs.apiKey.trim()
        val keyCipher = if (key.isEmpty()) null else cipher.encrypt(key)
        val voiceId = ElevenLabsVoices.byId(elevenLabs.voiceId).id
        dataStore.updateData { stored -> stored.copy(elevenLabs = StoredElevenLabs(keyCipher = keyCipher, voiceId = voiceId)) }
    }

    private fun toModel(stored: StoredSettings): AppSettings {
        val blob = stored.server.tokenCipher
        val token = blob?.let(cipher::decrypt)
        val keyBlob = stored.elevenLabs.keyCipher
        val key = keyBlob?.let(cipher::decrypt)
        return AppSettings(
            server = ServerSettings(
                host = stored.server.host,
                port = stored.server.port,
                token = token.orEmpty(),
            ),
            camera = FrameConfig(stored.camera.frameIntervalMs, stored.camera.jpegQuality).coerced(),
            speech = SpeechSettings(stored.speech.languageTag, stored.speech.pauseThresholdMs).coerced(),
            elevenLabs = ElevenLabsSettings(apiKey = key.orEmpty(), voiceId = ElevenLabsVoices.byId(stored.elevenLabs.voiceId).id),
            secretsUnreadable = (blob != null && token == null) || (keyBlob != null && key == null),
        )
    }
}
