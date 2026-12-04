package com.noxideus.visionclaude.core.model

import kotlinx.coroutines.flow.Flow

/** Where the server is and how to authenticate (PARITY J1). */
data class ServerSettings(
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    val token: String = "",
) {
    val isComplete: Boolean
        get() = host.isNotBlank() && token.isNotBlank() && port in PORT_RANGE

    fun toEndpoint(): ServerEndpoint = ServerEndpoint(host.trim(), port, token.trim())

    override fun toString(): String =
        "ServerSettings(host=$host, port=$port, token=${if (token.isEmpty()) "<empty>" else "<redacted>"})"

    companion object {
        const val DEFAULT_PORT = 18790
        val PORT_RANGE = 1..65535
    }
}

/** A resolved server address plus credentials. [toString] never prints the token. */
data class ServerEndpoint(val host: String, val port: Int, val token: String) {
    override fun toString(): String = "ServerEndpoint(host=$host, port=$port, token=<redacted>)"
}

data class AppSettings(
    val server: ServerSettings = ServerSettings(),
    val camera: FrameConfig = FrameConfig(),
    val speech: SpeechSettings = SpeechSettings(),
    val elevenLabs: ElevenLabsSettings = ElevenLabsSettings(),
    /**
     * A stored secret could not be decrypted (for example, the Keystore key was
     * reset). The affected secret reads as empty and must be entered again.
     */
    val secretsUnreadable: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun updateServer(server: ServerSettings)
    suspend fun updateCamera(camera: FrameConfig)
    suspend fun updateSpeech(speech: SpeechSettings)

    /** The key is stored encrypted; an empty key removes it. */
    suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings)
}
