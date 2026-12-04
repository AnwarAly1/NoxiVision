package com.noxideus.visionclaude.feature.session

import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.Clock
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.NetworkMonitor
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.core.model.PermissionRequester
import com.noxideus.visionclaude.core.model.PermissionResult
import com.noxideus.visionclaude.core.model.Role
import com.noxideus.visionclaude.core.model.SessionConnection
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.model.isActive
import com.noxideus.visionclaude.core.model.upsertReply
import com.noxideus.visionclaude.core.model.wireText
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.MessageIdFactory
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    /** A message could not be sent because there is no confirmed connection. */
    data object NotSent : SessionBanner

    /** No reply within [SessionController.REPLY_TIMEOUT_MS]; input is unlocked (PARITY B6). */
    data object ReplyTimeout : SessionBanner
}

enum class SendOutcome {
    /** Accepted: the message is in the transcript and on its way. */
    SENT,

    /** Blank text; nothing happens. */
    EMPTY,

    /** Still waiting for the reply to the previous message (PARITY B6). */
    BUSY,

    NOT_CONNECTED,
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
    val transcript: List<TranscriptEntry> = emptyList(),
    /** A message was sent and no new reply has arrived yet (iOS `isProcessing`). */
    val awaitingReply: Boolean = false,
    /** Latest `thinking` text from the server, until the next reply (PARITY B5). */
    val thinking: String? = null,
)

/**
 * Owns the session for the whole process (ARCHITECTURE.md §5).
 * Phase 1: connection lifecycle, permission gate, status and banners.
 * Phase 2: text messages, transcript, replies and edits, awaiting-reply lock, reset.
 */
@Singleton
class SessionController @Inject constructor(
    private val transport: ClaudeTransport,
    private val settings: SettingsRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val networkMonitor: NetworkMonitor,
    private val healthChecker: HealthChecker,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope,
) : SessionConnection {

    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    override val connection: StateFlow<ConnectionState> get() = transport.connection

    private val messageIds = MessageIdFactory(clock)

    /** The mode picker arrives in Phase 5; until then every message uses General. */
    private val activeMode: VisionMode = BuiltInModes.General

    /** The camera arrives in Phase 3 and the glasses in Phase 6; text goes out as the phone. */
    private val activeSource = FrameSourceType.PHONE

    private var started = false
    private var connectJob: Job? = null
    private var replyTimeoutJob: Job? = null

    init {
        scope.launch {
            transport.connection.collect { connection ->
                // Replies broadcast while disconnected are lost, so stop waiting for one.
                if (connection != ConnectionState.Connected) replyTimeoutJob?.cancel()
                _state.update { it.withConnection(connection).normalized() }
            }
        }
        scope.launch {
            transport.events.collect(::onServerEvent)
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

    /**
     * Sends a typed message with the active mode's prefix (PARITY B1–B3). The user
     * bubble appears at once and input stays locked until a new reply, a cancel,
     * the timeout, or a lost connection.
     */
    fun sendText(raw: String): SendOutcome {
        val text = raw.trim()
        if (text.isEmpty()) return SendOutcome.EMPTY
        val current = _state.value
        if (current.awaitingReply) return SendOutcome.BUSY
        if (current.connection != ConnectionState.Connected) {
            showBanner(SessionBanner.NotSent)
            return SendOutcome.NOT_CONNECTED
        }

        val id = messageIds.next()
        val entry = TranscriptEntry(id, Role.USER, text, clock.nowMs())
        _state.update {
            it.copy(transcript = it.transcript + entry, awaitingReply = true, banner = null).normalized()
        }
        startReplyTimeout()

        scope.launch {
            val result = transport.send(OutgoingMessage(id, activeMode.wireText(text), activeSource))
            if (result != SendResult.SENT) {
                replyTimeoutJob?.cancel()
                _state.update { s ->
                    s.copy(
                        transcript = s.transcript.map { if (it.id == id && it.role == Role.USER) it.copy(notSent = true) else it },
                        awaitingReply = false,
                        banner = SessionBanner.NotSent,
                    ).normalized()
                }
            }
        }
        return SendOutcome.SENT
    }

    /** Stops waiting for a reply (tap on the busy button, PARITY B6). A late reply still shows. */
    fun cancelAwaitingReply() {
        replyTimeoutJob?.cancel()
        _state.update { it.copy(awaitingReply = false, thinking = null).normalized() }
    }

    /**
     * Clears the transcript and any error (PARITY B9). In Channel mode Claude's
     * context lives in the Claude Code session and is not reset, as on iOS.
     */
    fun reset() {
        replyTimeoutJob?.cancel()
        transport.resetConversation()
        _state.update {
            it.copy(transcript = emptyList(), awaitingReply = false, thinking = null, banner = null).normalized()
        }
    }

    private fun onServerEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.Reply -> {
                val now = clock.nowMs()
                var isEdit = false
                _state.update { s ->
                    val upsert = s.transcript.upsertReply(event.id, event.text, now)
                    isEdit = upsert.isEdit
                    // An edit changes an earlier answer; only a new reply ends the wait (PARITY B4, B6).
                    s.copy(
                        transcript = upsert.entries,
                        awaitingReply = s.awaitingReply && upsert.isEdit,
                        thinking = if (upsert.isEdit) s.thinking else null,
                    ).normalized()
                }
                if (!isEdit) replyTimeoutJob?.cancel()
            }
            is ServerEvent.Thinking -> _state.update { it.copy(thinking = event.text) }
        }
    }

    private fun startReplyTimeout() {
        replyTimeoutJob?.cancel()
        replyTimeoutJob = scope.launch {
            delay(REPLY_TIMEOUT_MS)
            _state.update {
                if (it.awaitingReply) {
                    it.copy(awaitingReply = false, thinking = null, banner = SessionBanner.ReplyTimeout).normalized()
                } else {
                    it
                }
            }
        }
    }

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
        awaitingReply = awaitingReply && connection == ConnectionState.Connected,
        thinking = thinking.takeIf { connection == ConnectionState.Connected },
        banner = when {
            connection == ConnectionState.AuthFailed -> SessionBanner.TokenRejected
            connection == ConnectionState.Connected && banner == SessionBanner.TokenRejected -> null
            else -> banner
        },
    )

    /** The turn state follows from the connection and the wait (Phase 4 adds listening and speaking). */
    private fun SessionState.normalized(): SessionState = copy(
        turn = when {
            connection != ConnectionState.Connected -> TurnState.DISCONNECTED
            awaitingReply -> TurnState.THINKING
            else -> TurnState.READY
        },
    )

    companion object {
        /** Soft timeout that unlocks input when no reply comes (PARITY B6). */
        const val REPLY_TIMEOUT_MS = 120_000L
    }
}
