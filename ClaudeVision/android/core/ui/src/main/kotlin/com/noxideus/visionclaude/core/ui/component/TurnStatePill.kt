package com.noxideus.visionclaude.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.ui.R
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange
import com.noxideus.visionclaude.core.ui.theme.StatusColors

/** iOS `stateColor` (ContentView.swift). */
fun TurnState.color(): Color = when (this) {
    TurnState.DISCONNECTED -> StatusColors.Red
    TurnState.READY -> StatusColors.Green
    TurnState.LISTENING -> AnthropicOrange
    TurnState.THINKING -> StatusColors.Yellow
    TurnState.SPEAKING -> StatusColors.Blue
}

@Composable
fun TurnState.label(): String = stringResource(
    when (this) {
        TurnState.DISCONNECTED -> R.string.vc_turn_disconnected
        TurnState.READY -> R.string.vc_turn_ready
        TurnState.LISTENING -> R.string.vc_turn_listening
        TurnState.THINKING -> R.string.vc_turn_thinking
        TurnState.SPEAKING -> R.string.vc_turn_speaking
    },
)

/** iOS `stateIcon` (wifi.slash, checkmark, waveform, brain, speaker.wave.2.fill) as Material Symbols. */
private fun TurnState.icon(): Int = when (this) {
    TurnState.DISCONNECTED -> VcIcons.WifiOff
    TurnState.READY -> VcIcons.Check
    TurnState.LISTENING -> VcIcons.GraphicEq
    TurnState.THINKING -> VcIcons.Psychology
    TurnState.SPEAKING -> VcIcons.VolumeUp
}

@Composable
fun TurnStatePill(state: TurnState, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                painter = painterResource(state.icon()),
                contentDescription = null,
                tint = state.color(),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = state.label(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}
