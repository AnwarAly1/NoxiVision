package com.noxideus.visionclaude.feature.session

import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.Clock
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.FrameSource
import com.noxideus.visionclaude.core.model.FrameSourceStatus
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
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

/** Camera permission as far as the session knows it (PARITY C7). */
enum class CameraAccess {
    GRANTED,

    /** Not granted and not asked in this process yet. */
    NOT_REQUESTED,

    DENIED,

    /** The system will not ask again; only app settings can grant it. */
    DENIED_PERMANENTLY,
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
    val cameraAccess: CameraAccess = CameraAccess.NOT_REQUESTED,
    /** Status of the active frame source (PARITY C8). */
    val frameStatus: FrameSourceStatus = FrameSourceStatus.Disconnected,
)

/**
 * Owns the session for the whole process (ARCHITECTURE.md §5).
 * Phase 1: connection lifecycle, permission gate, status and banners.
 * Phase 2: text messages, transcript, replies and edits, awaiting-reply lock, reset.
 * Phase 3: phone camera: permission, runs while the app is in the foreground, latest frame sent with each message.
 *
 * Everything here runs on the main thread ([ApplicationScope] is `Dispatchers.Main.immediate`).
 */
@Singleton
class SessionController @Inject constructor(
    private val transport: ClaudeTransport,
    private val settings: SettingsRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val networkMonitor: NetworkMonitor,
    private val healthChecker: HealthChecker,
    private val frameSource: FrameSource,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope,
) : SessionConnection {

    private val _state = MutableStateFlow(
        SessionState(
            cameraAccess = if (permissions.isGranted(AppPermission.CAMERA)) CameraAccess.GRANTED else CameraAccess.NOT_REQUESTED,
        ),
    )
    val state: StateFlow<SessionState> = _state.asStateFlow()

    override val connection: StateFlow<ConnectionState> get() = transport.connection

    private val messageIds = MessageIdFactory(clock)

    /** The mode picker arrives in Phase 5; until then every message uses General. */
    private val activeMode: VisionMode = BuiltInModes.General

    /** The glasses arrive in Phase 6; until then frames and text go out as the phone. */
    private val activeSource = FrameSourceType.PHONE

    private var started = false
    private var connectJob: Job? = null
    private var replyTimeoutJob: Job? = null

    /** The app's UI is in the foreground (activity started). The camera runs only then until Phase 7. */
    private val uiVisible = MutableStateFlow(false)

    /** Started UIs: a new one can start before the old one stops, so a flag alone is not enough. */
    private var startedUis = 0
    private var cameraAutoAsked = false
    private var cameraRequestJob: Job? = null

    init {
        scope.launch {
            transport.connection.collect { connection ->
                // Replies broadcast while disconnected are lost, so stop waiting for one.
                if (connection != ConnectionState.Connected) replyTimeoutJob?.cancel()
                _state.update { it.withConnection(connection).normalized() }
                // iOS starts the camera after the first connection (PARITY C7), so that is when it is asked for.
                if (connection == ConnectionState.Connected) maybeAskForCamera()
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
        scope.launch {
            frameSource.status.collect { status -> _state.update { it.copy(frameStatus = status) } }
        }
        // The camera runs while the UI is visible and access is granted; new capture settings apply live.
        scope.launch {
            combine(
                uiVisible,
                _state.map { it.cameraAccess == CameraAccess.GRANTED }.distinctUntilChanged(),
                settings.settings.map { it.camera }.distinctUntilChanged(),
            ) { visible, granted, camera -> camera.takeIf { visible && granted } }
                .distinctUntilChanged()
                .collectLatest { camera: FrameConfig? ->
                    if (camera != null) frameSource.start(camera) else frameSource.stop()
                }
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

    /**
     * The app came to the foreground: the camera may run (and access may have been granted in
     * system settings). A pending reconnect runs now: in the background Android blocks the
     * network, so the backoff may have grown while nothing could get through.
     */
    fun onUiStarted() {
        startedUis++
        refreshCameraAccess()
        uiVisible.value = true
        when (transport.connection.value) {
            ConnectionState.Connected -> maybeAskForCamera()
            is ConnectionState.Reconnecting -> transport.retryNow()
            else -> Unit
        }
    }

    /** The app went to the background: the camera stops and its last frame is dropped. */
    fun onUiStopped() {
        startedUis = (startedUis - 1).coerceAtLeast(0)
        uiVisible.value = startedUis > 0
    }

    /** Asks for the camera (rationale, then the system prompt). From the camera notice, or once after connecting. */
    fun requestCameraAccess() {
        cameraAutoAsked = true
        if (cameraRequestJob?.isActive == true) return
        cameraRequestJob = scope.launch {
            val access = when (permissionRequester.request(AppPermission.CAMERA)) {
                PermissionResult.GRANTED -> CameraAccess.GRANTED
                PermissionResult.DENIED -> CameraAccess.DENIED
                PermissionResult.DENIED_PERMANENTLY -> CameraAccess.DENIED_PERMANENTLY
            }
            _state.update { it.copy(cameraAccess = access) }
        }
    }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    /**
     * Sends a typed message with the active mode's prefix (PARITY B1–B3). The user
     * bubble appears at once and input stays locked until a reply or an edit, a
     * cancel, the timeout, or a lost connection.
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
        // The latest frame goes with every message (PARITY C6), but only from a running camera, never a stale one.
        val jpeg = if (current.frameStatus == FrameSourceStatus.Connected) frameSource.latestJpeg() else null
        val entry = TranscriptEntry(id, Role.USER, text, clock.nowMs(), withImage = jpeg != null)
        _state.update {
            it.copy(transcript = it.transcript + entry, awaitingReply = true, banner = null).normalized()
        }
        startReplyTimeout()

        scope.launch {
            val result = transport.send(OutgoingMessage(id, activeMode.wireText(text), activeSource, jpeg))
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
                // Any reply ends the wait, an edit included, as on iOS: when the user asks
                // for a correction, the edit is Claude's whole answer (PARITY B4, B6).
                replyTimeoutJob?.cancel()
                val now = clock.nowMs()
                _state.update { s ->
                    val upsert = s.transcript.upsertReply(event.id, event.text, now)
                    s.copy(transcript = upsert.entries, awaitingReply = false, thinking = null).normalized()
                }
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

    /** Asks once per process, while the UI is visible, if the camera is not granted yet. */
    private fun maybeAskForCamera() {
        if (!uiVisible.value || cameraAutoAsked) return
        refreshCameraAccess()
        if (_state.value.cameraAccess == CameraAccess.GRANTED) return
        requestCameraAccess()
    }

    private fun refreshCameraAccess() {
        val granted = permissions.isGranted(AppPermission.CAMERA)
        _state.update { s ->
            s.copy(
                cameraAccess = when {
                    granted -> CameraAccess.GRANTED
                    s.cameraAccess == CameraAccess.GRANTED -> CameraAccess.NOT_REQUESTED
                    else -> s.cameraAccess
                },
            )
        }
    }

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
