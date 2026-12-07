package com.noxideus.noxivision.core.network

import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.channel.ChannelCodec
import com.noxideus.noxivision.core.network.channel.DeviceAuth
import com.noxideus.noxivision.core.network.channel.ServerFrame
import com.noxideus.noxivision.core.network.gateway.GatewayKeyCheck
import com.noxideus.noxivision.core.network.gateway.KeyCheckResult
import com.noxideus.noxivision.core.network.health.HealthChecker
import com.noxideus.noxivision.core.network.health.HealthResult
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface ConnectionTestResult {
    /** Server reachable and the token accepted. */
    data class ChannelOk(val clients: Int?, val serverTts: Boolean?) : ConnectionTestResult

    data object TokenRejected : ConnectionTestResult

    data class Unreachable(val reason: UnreachableReason) : ConnectionTestResult

    data class HttpError(val code: Int) : ConnectionTestResult

    /** The Gateway answers and accepts the key (or has none set). */
    data object GatewayOk : ConnectionTestResult

    /** The Gateway refused the key: 401 on `GET /tools` (PROTOCOL.md §2.1). */
    data object GatewayKeyRejected : ConnectionTestResult

    /** [found] answers, but the connection mode asks for the other server. */
    data class WrongServer(val found: ServerType) : ConnectionTestResult

    /** Something answers `/health`, but it is neither Noxi Vision server. */
    data object UnknownServer : ConnectionTestResult

    /** `/health` is fine, but the WebSocket never confirmed the connection. */
    data object NoHandshake : ConnectionTestResult

    /** The server takes only paired phones (403), and this one is not paired (PROTOCOL.md §1.9). */
    data object NotPaired : ConnectionTestResult

    data object InvalidAddress : ConnectionTestResult
}

fun interface ServerTester {
    suspend fun test(endpoint: ServerEndpoint): ConnectionTestResult
}

/**
 * Test Connection (PARITY J2, J10), in the endpoint's mode: `/health` alone checks
 * neither the token nor the gateway key (PROTOCOL.md §1.6, §2.1), so a Channel server
 * also gets a short WebSocket probe and a Gateway a `GET /tools` ([GatewayKeyCheck]).
 */
class ConnectionTester(
    private val client: OkHttpClient,
    private val healthProbe: HealthChecker,
    private val handshakeTimeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS,
    /** Signs the probe as the session's connection does, so a server that is pairing pairs this phone. */
    private val device: DeviceAuth? = null,
) : ServerTester {
    override suspend fun test(endpoint: ServerEndpoint): ConnectionTestResult {
        val base = EndpointUrls.httpBase(endpoint) ?: return ConnectionTestResult.InvalidAddress
        return when (val health = healthProbe.check(endpoint)) {
            HealthResult.InvalidAddress -> ConnectionTestResult.InvalidAddress
            is HealthResult.Unreachable -> ConnectionTestResult.Unreachable(health.reason)
            is HealthResult.HttpError -> ConnectionTestResult.HttpError(health.code)
            is HealthResult.Ok -> when (val kind = health.kind) {
                is ServerKind.Channel -> if (endpoint.mode == ConnectionMode.GATEWAY) {
                    ConnectionTestResult.WrongServer(ServerType.CHANNEL)
                } else {
                    val url = EndpointUrls.webSocket(base)
                    probeWebSocket(
                        request = Request.Builder()
                            .url(url)
                            .header("Authorization", "Bearer ${endpoint.token}")
                            .apply { device?.headers("GET", url.encodedPath, withKey = true)?.forEach { (name, value) -> header(name, value) } }
                            .build(),
                        onConnected = ConnectionTestResult.ChannelOk(kind.clients, kind.tts),
                    )
                }
                is ServerKind.Gateway -> if (endpoint.mode == ConnectionMode.CHANNEL) {
                    ConnectionTestResult.WrongServer(ServerType.GATEWAY)
                } else {
                    when (val key = GatewayKeyCheck.check(client, base, endpoint.gatewayKey)) {
                        KeyCheckResult.Accepted -> ConnectionTestResult.GatewayOk
                        KeyCheckResult.Rejected -> ConnectionTestResult.GatewayKeyRejected
                        is KeyCheckResult.HttpError -> ConnectionTestResult.HttpError(key.code)
                        is KeyCheckResult.Unreachable -> ConnectionTestResult.Unreachable(key.reason)
                    }
                }
                ServerKind.Unknown -> ConnectionTestResult.UnknownServer
            }
        }
    }

    private suspend fun probeWebSocket(
        request: Request,
        onConnected: ConnectionTestResult,
    ): ConnectionTestResult {
        val result = CompletableDeferred<ConnectionTestResult>()
        val socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val frame = ChannelCodec.decode(text)
                    if (frame is ServerFrame.Status && frame.status == "connected") result.complete(onConnected)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val outcome = if (response?.code == 401) {
                        ConnectionTestResult.TokenRejected
                    } else if (response?.code == 403) {
                        ConnectionTestResult.NotPaired
                    } else {
                        when (val failure = FailureClassifier.classify(t, response, opened = false)) {
                            is ConnectionFailure.Unreachable -> ConnectionTestResult.Unreachable(failure.reason)
                            is ConnectionFailure.HttpError -> ConnectionTestResult.HttpError(failure.code)
                            else -> ConnectionTestResult.NoHandshake
                        }
                    }
                    result.complete(outcome)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    result.complete(ConnectionTestResult.NoHandshake)
                }
            },
        )
        val outcome = try {
            withTimeoutOrNull(handshakeTimeoutMs) { result.await() } ?: ConnectionTestResult.NoHandshake
        } catch (e: Throwable) {
            socket.cancel()
            throw e
        }
        if (outcome is ConnectionTestResult.ChannelOk) socket.close(1000, "connection test") else socket.cancel()
        return outcome
    }

    companion object {
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 5_000L
    }
}
