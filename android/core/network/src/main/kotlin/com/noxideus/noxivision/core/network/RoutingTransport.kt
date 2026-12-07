package com.noxideus.noxivision.core.network

import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.health.HealthChecker
import com.noxideus.noxivision.core.network.health.HealthResult
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Picks the Channel or the Gateway transport on each [connect] (PROTOCOL.md §3, PARITY J10, K2).
 *
 * - **Auto** asks `/health` first and connects to whatever answers. While nothing answers it
 *   retries with backoff, like a dropped connection. A 4xx, or a body that is neither server,
 *   stops with [ConnectionState.WrongServer]`(null)`.
 * - **Channel** and **Gateway** connect at once; `/health` is asked alongside (PARITY A5). A
 *   Gateway at a Channel-mode address stops with [ConnectionState.WrongServer] (the Gateway
 *   transport checks the other way round itself).
 *
 * Once a transport runs, it handles its own reconnects. A server swapped behind the same
 * address is found at the next Connect.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutingTransport(
    private val channel: ClaudeTransport,
    private val gateway: ClaudeTransport,
    private val health: HealthChecker,
    private val scope: CoroutineScope,
    private val backoff: Backoff = Backoff(),
    private val log: (String) -> Unit = {},
) : SessionTransport {

    private enum class Route { NONE, CHANNEL, GATEWAY }

    private val lock = Any()
    private val route = MutableStateFlow(Route.NONE)

    /** The state while neither transport runs: idle, detecting, or stopped on a wrong server. */
    private val own = MutableStateFlow<ConnectionState>(ConnectionState.Idle)

    override val connection: StateFlow<ConnectionState> = route
        .flatMapLatest { current ->
            when (current) {
                Route.NONE -> own
                Route.CHANNEL -> channel.connection
                Route.GATEWAY -> gateway.connection
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, ConnectionState.Idle)

    override val events: Flow<ServerEvent> = merge(channel.events, gateway.events)

    private val _serverKind = MutableStateFlow<ServerKind?>(null)
    override val serverKind: StateFlow<ServerKind?> = _serverKind.asStateFlow()

    // All guarded by lock.
    private var endpoint: ServerEndpoint? = null
    private var generation = 0L
    private var job: Job? = null
    private var detectFailures = 0

    override fun connect(endpoint: ServerEndpoint) {
        synchronized(lock) {
            val gen = resetLocked()
            this.endpoint = endpoint
            log("connect to ${endpoint.host}:${endpoint.port}, mode ${endpoint.mode}")
            when (endpoint.mode) {
                ConnectionMode.AUTO -> {
                    own.value = ConnectionState.Connecting(attempt = 0)
                    detectLocked(endpoint, gen)
                }
                ConnectionMode.CHANNEL -> {
                    startLocked(Route.CHANNEL, endpoint)
                    probeAlongsideLocked(endpoint, gen)
                }
                ConnectionMode.GATEWAY -> {
                    startLocked(Route.GATEWAY, endpoint)
                    probeAlongsideLocked(endpoint, gen)
                }
            }
        }
    }

    override fun disconnect() {
        synchronized(lock) {
            resetLocked()
            own.value = ConnectionState.Idle
        }
    }

    override fun retryNow() {
        synchronized(lock) {
            when (route.value) {
                Route.CHANNEL -> channel.retryNow()
                Route.GATEWAY -> gateway.retryNow()
                Route.NONE -> {
                    val ep = endpoint
                    if (ep != null && own.value is ConnectionState.Reconnecting) {
                        log("auto: retry now")
                        job?.cancel()
                        own.value = ConnectionState.Connecting(detectFailures)
                        detectLocked(ep, generation)
                    }
                }
            }
        }
    }

    override suspend fun send(message: OutgoingMessage): SendResult = when (route.value) {
        Route.CHANNEL -> channel.send(message)
        Route.GATEWAY -> gateway.send(message)
        Route.NONE -> SendResult.NOT_CONNECTED
    }

    /** The assistant's frames go over the Channel server only (PROTOCOL.md §1.8). */
    override fun answerConfirm(id: String, allow: Boolean): Boolean = route.value == Route.CHANNEL && channel.answerConfirm(id, allow)

    override fun sendActionResult(id: String, ok: Boolean, text: String): Boolean =
        route.value == Route.CHANNEL && channel.sendActionResult(id, ok, text)

    override fun sendNotice(notice: Notice): Boolean = route.value == Route.CHANNEL && channel.sendNotice(notice)

    /** Kept by the Channel transport for its next connect, whichever route is in use now. */
    override fun setProfile(profile: PhoneProfile) = channel.setProfile(profile)

    /** Both: a later Gateway session must not pick up a conversation the user reset. */
    override fun resetConversation() {
        channel.resetConversation()
        gateway.resetConversation()
    }

    /** Stops whatever runs; returns the new generation. */
    private fun resetLocked(): Long {
        val gen = ++generation
        job?.cancel()
        job = null
        endpoint = null
        detectFailures = 0
        _serverKind.value = null
        when (route.value) {
            Route.CHANNEL -> channel.disconnect()
            Route.GATEWAY -> gateway.disconnect()
            Route.NONE -> Unit
        }
        route.value = Route.NONE
        return gen
    }

    private fun startLocked(target: Route, endpoint: ServerEndpoint) {
        when (target) {
            Route.CHANNEL -> channel.connect(endpoint)
            Route.GATEWAY -> gateway.connect(endpoint)
            Route.NONE -> return
        }
        route.value = target
    }

    /** Auto: `/health` until it answers, then the matching transport. */
    private fun detectLocked(endpoint: ServerEndpoint, gen: Long) {
        job = scope.launch {
            while (true) {
                val result = health.check(endpoint)
                val wait = synchronized(lock) {
                    if (gen != generation) return@launch
                    val failure = when (result) {
                        is HealthResult.Ok -> {
                            onDetectedLocked(endpoint, result.kind)
                            return@launch
                        }
                        is HealthResult.HttpError -> if (result.code in CLIENT_ERRORS) {
                            log("auto: /health got HTTP ${result.code}; not a Noxi Vision server")
                            _serverKind.value = ServerKind.Unknown
                            own.value = ConnectionState.WrongServer(found = null)
                            return@launch
                        } else {
                            ConnectionFailure.HttpError(result.code)
                        }
                        is HealthResult.Unreachable -> ConnectionFailure.Unreachable(result.reason)
                        HealthResult.InvalidAddress -> ConnectionFailure.Unreachable(UnreachableReason.DNS)
                    }
                    detectFailures++
                    val delayMs = backoff.delayFor(detectFailures)
                    log("auto: /health failed ($failure); retry $detectFailures in $delayMs ms")
                    own.value = ConnectionState.Reconnecting(detectFailures, delayMs, failure)
                    delayMs
                }
                delay(wait)
                synchronized(lock) {
                    if (gen != generation) return@launch
                    own.value = ConnectionState.Connecting(detectFailures)
                }
            }
        }
    }

    private fun onDetectedLocked(endpoint: ServerEndpoint, kind: ServerKind) {
        _serverKind.value = kind
        when (kind) {
            is ServerKind.Channel -> {
                log("auto: Channel server")
                startLocked(Route.CHANNEL, endpoint)
            }
            is ServerKind.Gateway -> {
                log("auto: Gateway server")
                startLocked(Route.GATEWAY, endpoint)
            }
            ServerKind.Unknown -> {
                log("auto: /health answers, but not as a Noxi Vision server")
                own.value = ConnectionState.WrongServer(found = null)
            }
        }
    }

    /** PARITY A5 in a fixed mode: `/health` is asked once, for the record, while the transport connects. */
    private fun probeAlongsideLocked(endpoint: ServerEndpoint, gen: Long) {
        job = scope.launch {
            val result = health.check(endpoint)
            synchronized(lock) {
                if (gen != generation) return@launch
                log("/health: $result")
                if (result !is HealthResult.Ok) return@launch
                _serverKind.value = result.kind
                if (route.value == Route.CHANNEL && result.kind is ServerKind.Gateway) {
                    log("the Gateway answers at this Channel-mode address; stopping")
                    own.value = ConnectionState.WrongServer(ServerType.GATEWAY)
                    route.value = Route.NONE
                    channel.disconnect()
                }
            }
        }
    }

    private companion object {
        /** A client error on `/health`: neither server has one, so something else answers there. */
        val CLIENT_ERRORS = 400..499
    }
}
