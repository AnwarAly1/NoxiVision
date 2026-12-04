package com.noxideus.visionclaude.core.network.health

import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.EndpointUrls
import com.noxideus.visionclaude.core.network.FailureClassifier
import com.noxideus.visionclaude.core.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What `/health` says about the server (PROTOCOL.md §1.6, §2.4, §3). */
sealed interface ServerKind {
    data class Channel(val clients: Int?, val tts: Boolean?, val authRequired: Boolean) : ServerKind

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
            dto.mode == "channel" -> ServerKind.Channel(dto.clients, dto.tts, authRequired = dto.auth == "required")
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
