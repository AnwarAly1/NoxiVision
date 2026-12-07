package com.noxideus.noxivision.core.network.health

import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.EndpointUrls
import com.noxideus.noxivision.core.network.FailureClassifier
import com.noxideus.noxivision.core.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What `/health` says about the server (PROTOCOL.md §1.6, §2.4, §3). */
sealed interface ServerKind {
    /**
     * [features]: what the server does beyond messages (`confirm`, `actions`, `notices`, `devices`;
     * PROTOCOL.md §1.6); empty for a server older than the assistant. [deviceKeys]: `required` when
     * only paired phones may connect (PROTOCOL.md §1.9), `off`, or null when the server does not say.
     */
    data class Channel(
        val clients: Int?,
        val tts: Boolean?,
        val authRequired: Boolean,
        val features: Set<String> = emptySet(),
        val deviceKeys: String? = null,
    ) : ServerKind

    data class Gateway(val uptimeSeconds: Double) : ServerKind

    data object Unknown : ServerKind
}

sealed interface HealthResult {
    data class Ok(val kind: ServerKind) : HealthResult

    data class HttpError(val code: Int) : HealthResult

    data class Unreachable(val reason: UnreachableReason) : HealthResult

    data object InvalidAddress : HealthResult
}

object HealthParser {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class HealthDto(
        val status: String? = null,
        val mode: String? = null,
        val clients: Int? = null,
        val tts: Boolean? = null,
        val auth: String? = null,
        val uptime: Double? = null,
        val features: List<String> = emptyList(),
        @SerialName("device_keys") val deviceKeys: String? = null,
    )

    /** Channel: `"mode":"channel"`. Gateway: no `mode`, numeric `uptime`. Else unknown. */
    fun parse(body: String): ServerKind {
        val dto = try {
            json.decodeFromString(HealthDto.serializer(), body)
        } catch (e: SerializationException) {
            return ServerKind.Unknown
        } catch (e: IllegalArgumentException) {
            return ServerKind.Unknown
        }
        return when {
            dto.mode == "channel" -> ServerKind.Channel(
                dto.clients,
                dto.tts,
                authRequired = dto.auth == "required",
                features = dto.features.toSet(),
                deviceKeys = dto.deviceKeys,
            )
            dto.mode == null && dto.uptime != null -> ServerKind.Gateway(dto.uptime)
            else -> ServerKind.Unknown
        }
    }
}

fun interface HealthChecker {
    suspend fun check(endpoint: ServerEndpoint): HealthResult
}

/** `GET /health` (no auth). Used on connect (PARITY A5) and by Test Connection. */
class HealthProbe(
    private val client: OkHttpClient,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : HealthChecker {
    override suspend fun check(endpoint: ServerEndpoint): HealthResult {
        val base = EndpointUrls.httpBase(endpoint) ?: return HealthResult.InvalidAddress
        val call = client.newCall(Request.Builder().url(EndpointUrls.health(base)).get().build())
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        return try {
            call.await().use { response ->
                if (!response.isSuccessful) {
                    HealthResult.HttpError(response.code)
                } else {
                    val body = withContext(Dispatchers.IO) { response.body.string() }
                    HealthResult.Ok(HealthParser.parse(body))
                }
            }
        } catch (e: IOException) {
            HealthResult.Unreachable(FailureClassifier.unreachableReason(e))
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}
