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
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.media.camera.CameraPreviewHost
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

    data class Unavailable(val error: FrameError) : CameraNotice
}

data class SessionUiState(
    val connection: ConnectionState = ConnectionState.Idle,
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
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val controller: SessionController,
    /** Where the camera preview is shown; the camera itself is started by [SessionController]. */
    val previewHost: CameraPreviewHost,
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

        fun toUiState(state: SessionState): SessionUiState {
            val connection = state.connection
            val disconnected = connection == ConnectionState.Idle || connection == ConnectionState.AuthFailed
            val frameStatus = state.frameStatus
            return SessionUiState(
                connection = connection,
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
                showCameraPreview = state.cameraAccess == PermissionAccess.GRANTED,
                frameStatus = frameStatus,
                // While not connected the middle of the screen shows the connection instead.
                cameraNotice = when {
                    connection != ConnectionState.Connected -> null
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
            )
        }
    }
}
