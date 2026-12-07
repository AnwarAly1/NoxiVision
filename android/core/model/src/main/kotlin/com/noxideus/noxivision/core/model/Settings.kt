package com.noxideus.noxivision.core.model

import kotlinx.coroutines.flow.Flow

/**
 * Which server the app talks to (PROTOCOL.md §3, PARITY J10). [AUTO] asks `/health` on every
 * Connect; the other two skip the question.
 */
enum class ConnectionMode { AUTO, CHANNEL, GATEWAY }

/** The two Noxi Vision servers: `channel/server.ts` and the `server/` Gateway. */
enum class ServerType { CHANNEL, GATEWAY }

/**
 * Where the server is and how to authenticate (PARITY J1, J10). [token] is the Channel token;
 * [gatewayKey] the optional `X-Gateway-Key` (PROTOCOL.md §2.1). [secure]: `https` and `wss`, for
 * a server behind a TLS proxy or tunnel (`docs/hosting.md`); off, plain `http` and `ws` on the LAN.
 */
data class ServerSettings(
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    val token: String = "",
    val mode: ConnectionMode = ConnectionMode.AUTO,
    val gatewayKey: String = "",
    val secure: Boolean = false,
) {
    /** Host and port are set; a token too when only the Channel server will do (a Gateway needs none). */
    val isComplete: Boolean
        get() = host.isNotBlank() && port in PORT_RANGE && (mode != ConnectionMode.CHANNEL || token.isNotBlank())

    fun toEndpoint(): ServerEndpoint = ServerEndpoint(host.trim(), port, token.trim(), mode, gatewayKey.trim(), secure)

    override fun toString(): String =
        "ServerSettings(host=$host, port=$port, token=${token.redacted()}, mode=$mode, gatewayKey=${gatewayKey.redacted()}, secure=$secure)"

    companion object {
        const val DEFAULT_PORT = 18790

        /** The HTTPS port, which a public address such as a Cloudflare Tunnel uses. */
        const val DEFAULT_SECURE_PORT = 443
        val PORT_RANGE = 1..65535
    }
}

/** A resolved server address plus credentials and mode. [toString] never prints a secret. */
data class ServerEndpoint(
    val host: String,
    val port: Int,
    val token: String,
    val mode: ConnectionMode = ConnectionMode.AUTO,
    val gatewayKey: String = "",
    /** `https` and `wss` instead of `http` and `ws` ([ServerSettings.secure]). */
    val secure: Boolean = false,
) {
    override fun toString(): String =
        "ServerEndpoint(host=$host, port=$port, token=<redacted>, mode=$mode, gatewayKey=${gatewayKey.redacted()}, secure=$secure)"
}

private fun String.redacted(): String = if (isEmpty()) "<empty>" else "<redacted>"

data class AppSettings(
    val server: ServerSettings = ServerSettings(),
    val camera: FrameConfig = FrameConfig(),
    val speech: SpeechSettings = SpeechSettings(),
    val elevenLabs: ElevenLabsSettings = ElevenLabsSettings(),
    val location: LocationSettings = LocationSettings(),
    val assistant: AssistantSettings = AssistantSettings(),
    /** Where pictures come from: the last source picked, kept across starts. */
    val source: FrameSourceType = FrameSourceType.PHONE,
    /**
     * A stored secret could not be decrypted (for example, the Keystore key was
     * reset). The affected secret reads as empty and must be entered again.
     */
    val secretsUnreadable: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    /** The token and the gateway key are stored encrypted; an empty one removes it. */
    suspend fun updateServer(server: ServerSettings)
    suspend fun updateCamera(camera: FrameConfig)
    suspend fun updateSpeech(speech: SpeechSettings)

    /** The key is stored encrypted; an empty key removes it. */
    suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings)

    suspend fun updateLocation(location: LocationSettings)

    suspend fun updateAssistant(assistant: AssistantSettings)

    suspend fun updateSource(source: FrameSourceType)
}
