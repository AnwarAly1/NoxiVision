package com.noxideus.visionclaude.feature.session

import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.NetworkMonitor
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.core.model.PermissionRequester
import com.noxideus.visionclaude.core.model.PermissionResult
import com.noxideus.visionclaude.core.model.SessionConnection
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.model.isActive
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Something the user should know or act on, shown as a banner (PARITY B10). */
sealed interface SessionBanner {
    /** Host or token missing. */
    data object SetupNeeded : SessionBanner

    /** Auto-connect at launch skipped because the permission is missing (no surprise prompt). */
    data object LocalNetworkNeeded : SessionBanner

    data class LocalNetworkDenied(val permanently: Boolean) : SessionBanner

    /** HTTP 401 on connect (PARITY A9). */
    data object TokenRejected : SessionBanner

    /** The address answers as the Gateway server, which arrives in Phase 7. */
    data object GatewayServer : SessionBanner
}

data class SessionState(
    val configured: Boolean = false,
    val connection: ConnectionState = ConnectionState.Idle,
    val turn: TurnState = TurnState.DISCONNECTED,
    val banner: SessionBanner? = null,
    /** Host of the current or last connection attempt. */
    val host: String? = null,
    /** What `/health` reported for the current connection (PARITY A5). */
    val serverKind: ServerKind? = null,
)

/**
 * Owns the session for the whole process (ARCHITECTURE.md §5). Phase 1:
 * connection lifecycle, permission gate, status and banners.
 */
@Singleton
class SessionController @Inject constructor(
    private val transport: ClaudeTransport,
    private val settings: SettingsRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val networkMonitor: NetworkMonitor,
    private val healthChecker: HealthChecker,
    @param:ApplicationScope private val scope: CoroutineScope,
) : SessionConnection {

    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    override val connection: StateFlow<ConnectionState> get() = transport.connection

    private var started = false
    private var connectJob: Job? = null

    init {
        scope.launch {
            transport.connection.collect { connection ->
                _state.update { it.withConnection(connection) }
            }
        }
        scope.launch {
            settings.settings.collect { appSettings ->
                _state.update { it.copy(configured = appSettings.server.isComplete) }
            }
        }
        // Network came back or changed: skip the remaining backoff (PARITY A4).
        scope.launch {
            networkMonitor.isOnline.filter { it }.collect { transport.retryNow() }
        }
    }

    /** Auto-connect once per process if the server is configured (PARITY A8). Never prompts. */
    fun onAppStart() {
        if (started) return
        started = true
        connectJob = scope.launch { connectWithSettings(userInitiated = false) }
    }

    override fun connect() {
        connectJob?.cancel()
        connectJob = scope.launch { connectWithSettings(userInitiated = true) }
    }

    override fun disconnect() {
        connectJob?.cancel()
        transport.disconnect()
        _state.update { it.copy(serverKind = null) }
    }

    override fun reconnectIfActive() {
        val current = transport.connection.value
        if (current.isActive || current == ConnectionState.AuthFailed) connect()
    }

    fun retryNow() = transport.retryNow()

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    private suspend fun connectWithSettings(userInitiated: Boolean) {
        val server = settings.current().server
        if (!server.isComplete) {
            if (userInitiated) showBanner(SessionBanner.SetupNeeded)
            return
        }
        if (!permissions.isGranted(AppPermission.LOCAL_NETWORK)) {
            if (!userInitiated) {
                showBanner(SessionBanner.LocalNetworkNeeded)
                return
            }
            when (permissionRequester.request(AppPermission.LOCAL_NETWORK)) {
                PermissionResult.GRANTED -> Unit
                PermissionResult.DENIED -> {
                    showBanner(SessionBanner.LocalNetworkDenied(permanently = false))
                    return
                }
                PermissionResult.DENIED_PERMANENTLY -> {
                    showBanner(SessionBanner.LocalNetworkDenied(permanently = true))
                    return
                }
            }
        }

        val endpoint = server.toEndpoint()
        _state.update { it.copy(banner = null, host = endpoint.host, serverKind = null) }
        transport.connect(endpoint)

        // PARITY A5: /health on connect. Also catches a Gateway server on this address.
        val health = healthChecker.check(endpoint)
        if (health is HealthResult.Ok) {
            _state.update { it.copy(serverKind = health.kind) }
            if (health.kind is ServerKind.Gateway) {
                transport.disconnect()
                showBanner(SessionBanner.GatewayServer)
            }
        }
    }

    private fun showBanner(banner: SessionBanner) = _state.update { it.copy(banner = banner) }

    private fun SessionState.withConnection(connection: ConnectionState): SessionState = copy(
        connection = connection,
        turn = if (connection == ConnectionState.Connected) TurnState.READY else TurnState.DISCONNECTED,
        banner = when {
            connection == ConnectionState.AuthFailed -> SessionBanner.TokenRejected
            connection == ConnectionState.Connected && banner == SessionBanner.TokenRejected -> null
            else -> banner
        },
    )
}
