package com.noxideus.visionclaude.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.TurnState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class PrimaryAction { OPEN_SETTINGS, CONNECT, DISCONNECT }

data class SessionUiState(
    val connection: ConnectionState = ConnectionState.Idle,
    val turn: TurnState = TurnState.DISCONNECTED,
    val banner: SessionBanner? = null,
    val configured: Boolean = false,
    val host: String? = null,
    val primaryAction: PrimaryAction = PrimaryAction.OPEN_SETTINGS,
    val canRetryNow: Boolean = false,
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val controller: SessionController,
) : ViewModel() {

    val uiState: StateFlow<SessionUiState> = controller.state
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), toUiState(controller.state.value))

    init {
        controller.onAppStart()
    }

    fun connect() = controller.connect()

    fun disconnect() = controller.disconnect()

    fun retryNow() = controller.retryNow()

    fun dismissBanner() = controller.dismissBanner()

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        fun toUiState(state: SessionState) = SessionUiState(
            connection = state.connection,
            turn = state.turn,
            banner = state.banner,
            configured = state.configured,
            host = state.host,
            primaryAction = when {
                !state.configured && state.connection == ConnectionState.Idle -> PrimaryAction.OPEN_SETTINGS
                state.connection == ConnectionState.Idle || state.connection == ConnectionState.AuthFailed -> PrimaryAction.CONNECT
                else -> PrimaryAction.DISCONNECT
            },
            canRetryNow = state.connection is ConnectionState.Reconnecting,
        )
    }
}
