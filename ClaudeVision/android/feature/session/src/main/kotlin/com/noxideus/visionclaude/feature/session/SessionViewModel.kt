package com.noxideus.visionclaude.feature.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.model.TurnState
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

    /** Connected and ready. Until voice arrives (Phase 4) it opens the keyboard. */
    TALK,

    /** Waiting for Claude: spinner; a tap stops waiting (PARITY B6). */
    CANCEL,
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
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val controller: SessionController,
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

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        fun toUiState(state: SessionState): SessionUiState {
            val connection = state.connection
            val disconnected = connection == ConnectionState.Idle || connection == ConnectionState.AuthFailed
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
                    state.awaitingReply -> MainButton.CANCEL
                    else -> MainButton.TALK
                },
                canConnect = state.configured && disconnected,
                canRetryNow = connection is ConnectionState.Reconnecting,
            )
        }
    }
}
