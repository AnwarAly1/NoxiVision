package com.noxideus.visionclaude.core.network.gateway

import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.EndpointUrls
import com.noxideus.visionclaude.core.network.FailureClassifier
import com.noxideus.visionclaude.core.network.await
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed interface KeyCheckResult {
    /** The key is right, or the Gateway has none set (it then accepts every request). */
    data object Accepted : KeyCheckResult

    data object Rejected : KeyCheckResult

    data class HttpError(val code: Int) : KeyCheckResult

    data class Unreachable(val reason: UnreachableReason) : KeyCheckResult
}

/**
 * `/health` needs no key (PROTOCOL.md §2.1), so it cannot tell whether the key is right.
 * `GET /tools` is the Gateway's cheapest call behind the key check: it lists the tools and
 * calls neither Claude nor a tool. It counts toward the rate limit (30 per minute), so it runs
 * once per Connect and per Test Connection, never in the 15 s health poll.
 */
object GatewayKeyCheck {
    const val HEADER = "X-Gateway-Key"

    suspend fun check(client: OkHttpClient, base: HttpUrl, key: String): KeyCheckResult {
        val request = Request.Builder()
            .url(EndpointUrls.tools(base))
            .apply { if (key.isNotEmpty()) header(HEADER, key) }
            .get()
            .build()
        return try {
            client.newCall(request).await().use { response ->
                when (response.code) {
                    HTTP_OK -> KeyCheckResult.Accepted
                    HTTP_UNAUTHORIZED -> KeyCheckResult.Rejected
                    else -> KeyCheckResult.HttpError(response.code)
                }
            }
        } catch (e: IOException) {
            KeyCheckResult.Unreachable(FailureClassifier.unreachableReason(e))
        }
    }

    private const val HTTP_OK = 200
    private const val HTTP_UNAUTHORIZED = 401
}
