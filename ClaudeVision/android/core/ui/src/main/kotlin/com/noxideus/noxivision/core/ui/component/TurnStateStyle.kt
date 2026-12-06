package com.noxideus.noxivision.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.theme.Graphite

/**
 * iOS `stateColor` (ContentView.swift) in NoxForge's palette: status in its semantic colour, a
 * live microphone in danger, Claude's own activity in the ink and the accent. The word beside
 * the dot always carries the state too, so colour is never alone.
 */
fun TurnState.color(): Color = when (this) {
    TurnState.DISCONNECTED -> Graphite.Danger
    TurnState.READY -> Graphite.Success
    TurnState.LISTENING -> Graphite.Danger
    TurnState.THINKING -> Graphite.Label2
    TurnState.SPEAKING -> Graphite.Accent
}

@Composable
fun TurnState.label(): String = stringResource(
    when (this) {
        TurnState.DISCONNECTED -> R.string.noxi_turn_disconnected
        TurnState.READY -> R.string.noxi_turn_ready
        TurnState.LISTENING -> R.string.noxi_turn_listening
        TurnState.THINKING -> R.string.noxi_turn_thinking
        TurnState.SPEAKING -> R.string.noxi_turn_speaking
    },
)
