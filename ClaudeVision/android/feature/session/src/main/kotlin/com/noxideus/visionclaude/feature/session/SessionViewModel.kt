package com.noxideus.visionclaude.feature.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.model.WakeWordState
import com.noxideus.visionclaude.core.model.isActive
import com.noxideus.visionclaude.core.network.health.ServerKind
import com.noxideus.visionclaude.media.camera.CameraPreviewHost
import com.noxideus.visionclaude.wearables.GlassesPreviewHost
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** What the big round button in the bottom bar does (iOS mic button, PARITY L3/L4). */
enum class MainButton {
    /** Not configured: open Settings. */
    SETUP,

    /** Disconnected or token rejected: connect. */
    CONNECT,

    /** Connecting: spinner, no action. */
    CONNECTING,

    /** Waiting to reconnect: retry now. */
    RETRY,

    /** Connected and ready: tap to talk, or hold to talk until release (PARITY E3). */
    TALK,

    /** The mic is open: red with a pulse ring; a tap stops listening (PARITY L3). */
    LISTENING,

    /** Waiting for Claude: spinner; a tap stops waiting (PARITY B6). */
    CANCEL,

    /** A reply is read aloud: blue stop; a tap interrupts and listens again (PARITY F7). */
    SPEAKING,
}

/** Why Claude cannot see right now, shown in the middle of the screen when connected (PARITY C7, C8). */
sealed interface CameraNotice {
    /** Camera permission is missing; [permanently] means only app settings can grant it. */
    data class AccessNeeded(val permanently: Boolean) : CameraNotice

    /** [action]: what the notice offers, if anything (the glasses can be retried or registered). */
    data class Unavailable(val error: FrameError, val action: NoticeAction? = null) : CameraNotice
}

/** Wake mode between conversations (Phase 8): what the middle of the screen says. */
enum class WakeHint {
    /** The wake word is listening. */
    LISTENING,

    /** The wake word can't listen without the microphone. */
    MIC_NEEDED,
}

enum class NoticeAction {
    /** Start the glasses again (PARITY H11). */
    RETRY,

    /** Register the glasses in Settings. */
    OPEN_SETTINGS,
}

data class SessionUiState(
    val connection: ConnectionState = ConnectionState.Idle,
    /** The server last found at the address; null until one answers (PARITY A6). */
    val serverType: ServerType? = null,
    val turn: TurnState = TurnState.DISCONNECTED,
    val banner: SessionBanner? = null,
    val configured: Boolean = false,
    val host: String? = null,
    val transcript: List<TranscriptEntry> = emptyList(),
    val thinking: String? = null,
    val awaitingReply: Boolean = false,
    val mainButton: MainButton = MainButton.SETUP,
    /** Show a Connect action next to the status. */
    val canConnect: Boolean = false,
    val canRetryNow: Boolean = false,
    /** Show the live camera behind the UI (otherwise black, as on iOS without a camera session). */
    val showCameraPreview: Boolean = false,
    /** Show the glasses' video behind the UI instead. */
    val showGlassesPreview: Boolean = false,
    /** Where frames come from (the bottom-bar toggle, PARITY H12). */
    val source: FrameSourceType = FrameSourceType.PHONE,
    val frameStatus: FrameSourceStatus = FrameSourceStatus.Disconnected,
    val cameraNotice: CameraNotice? = null,
    /** Words heard so far while listening (PARITY E5); null otherwise. */
    val liveTranscript: String? = null,
    /** False when the phone has no speech recognizer: the mic button shows the mic as off. */
    val micAvailable: Boolean = true,
    /** The mode pills, in order (PARITY I2, I5). */
    val modes: List<VisionMode> = emptyList(),
    val activeMode: VisionMode = BuiltInModes.General,
    /** A code the camera read, offered to send or copy (PARITY D4). */
    val codeToast: CodeToast? = null,
    /** The banner's Send works: connected and not waiting for a reply. */
    val canSendCode: Boolean = false,
    /** Goes up with every code read; the screen buzzes on each (iOS haptic). */
    val codesRead: Int = 0,
    /** Wake mode between conversations; null otherwise. */
    val wakeHint: WakeHint? = null,
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val controller: SessionController,
    /** Where the camera preview is shown; the camera itself is started by [SessionController]. */
    val previewHost: CameraPreviewHost,
    /** The same for the glasses' video. */
    val glassesPreviewHost: GlassesPreviewHost,
) : ViewModel() {

    val uiState: StateFlow<SessionUiState> = controller.state
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), toUiState(controller.state.value))

    /** The message being typed. Snapshot state, so the text field never lags behind the keyboard. */
    var draft by mutableStateOf("")
        private set

    init {
        controller.onAppStart()
    }

    fun onDraftChange(text: String) {
        draft = text
    }

    /** Sends the draft; it is cleared only when the message was accepted. */
    fun send() {
        if (controller.sendText(draft) == SendOutcome.SENT) draft = ""
    }

    fun cancelAwaitingReply() = controller.cancelAwaitingReply()

    fun reset() = controller.reset()

    fun connect() = controller.connect()

    fun disconnect() = controller.disconnect()

    fun retryNow() = controller.retryNow()

    fun dismissBanner() = controller.dismissBanner()

    fun requestCameraAccess() = controller.requestCameraAccess()

    /** The bottom-bar toggle: phone ↔ glasses (PARITY H12). */
    fun toggleSource() = controller.selectFrameSource(
        if (controller.frameSource.value == FrameSourceType.PHONE) FrameSourceType.GLASSES else FrameSourceType.PHONE,
    )

    fun retryFrameSource() = controller.retryFrameSource()

    fun onMicTap() = controller.onMicTap()

    fun startHoldToTalk() = controller.startHoldToTalk()

    fun endHoldToTalk() = controller.endHoldToTalk()

    fun selectMode(id: String) = controller.selectMode(id)

    /** PARITY I3: a quick action is sent as typed text; the draft is left as it was. */
    fun sendQuickAction(text: String) {
        controller.sendText(text)
    }

    fun sendScannedCode() = controller.sendScannedCode()

    fun onCodeCopied() = controller.onCodeCopied()

    fun dismissCodeToast() = controller.dismissCodeToast()

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** Unregistered glasses are fixed in Settings; any other glasses problem can be retried. */
        fun glassesNotice(error: FrameError) = CameraNotice.Unavailable(
            error = error,
            action = if (error == FrameError.GLASSES_NOT_REGISTERED) NoticeAction.OPEN_SETTINGS else NoticeAction.RETRY,
        )

        fun toUiState(state: SessionState): SessionUiState {
            val connection = state.connection
            // Idle, or stopped on a setting (token, gateway key, wrong server): Connect starts again.
            val disconnected = !connection.isActive
            val frameStatus = state.frameStatus
            val glasses = state.source == FrameSourceType.GLASSES
            return SessionUiState(
                connection = connection,
                serverType = when (state.serverKind) {
                    is ServerKind.Channel -> ServerType.CHANNEL
                    is ServerKind.Gateway -> ServerType.GATEWAY
                    ServerKind.Unknown, null -> null
                },
                turn = state.turn,
                banner = state.banner,
                configured = state.configured,
                host = state.host,
                transcript = state.transcript,
                thinking = state.thinking,
                awaitingReply = state.awaitingReply,
                mainButton = when {
                    !state.configured && disconnected -> MainButton.SETUP
                    disconnected -> MainButton.CONNECT
                    connection is ConnectionState.Connecting -> MainButton.CONNECTING
                    connection is ConnectionState.Reconnecting -> MainButton.RETRY
                    state.listening -> MainButton.LISTENING
                    state.awaitingReply -> MainButton.CANCEL
                    state.speaking -> MainButton.SPEAKING
                    else -> MainButton.TALK
                },
                canConnect = state.configured && disconnected,
                canRetryNow = connection is ConnectionState.Reconnecting,
                showCameraPreview = !glasses && state.cameraAccess == PermissionAccess.GRANTED,
                showGlassesPreview = glasses,
                source = state.source,
                frameStatus = frameStatus,
                // While not connected the middle of the screen shows the connection instead.
                cameraNotice = when {
                    connection != ConnectionState.Connected -> null
                    glasses -> (frameStatus as? FrameSourceStatus.Error)?.let { glassesNotice(it.error) }
                    state.cameraAccess != PermissionAccess.GRANTED ->
                        CameraNotice.AccessNeeded(permanently = state.cameraAccess == PermissionAccess.DENIED_PERMANENTLY)
                    frameStatus is FrameSourceStatus.Error -> CameraNotice.Unavailable(frameStatus.error)
                    else -> null
                },
                // iOS shows the banner once there are words (PARITY E5).
                liveTranscript = state.partial.takeIf { state.listening && it.isNotBlank() },
                micAvailable = state.speechAvailable,
                modes = state.modes.visible,
                activeMode = state.modes.active,
                codeToast = state.codeToast,
                canSendCode = connection == ConnectionState.Connected && !state.awaitingReply,
                codesRead = state.codesRead,
                wakeHint = when {
                    !state.wakeMode || connection != ConnectionState.Connected || state.conversation -> null
                    state.micAccess != PermissionAccess.GRANTED -> WakeHint.MIC_NEEDED
                    state.wakeWord == WakeWordState.LISTENING -> WakeHint.LISTENING
                    else -> null
                },
            )
        }
    }
}
