package com.noxideus.noxivision.core.ui.component

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.theme.Graphite
import kotlinx.coroutines.delay

/** NoxForge semantic colours: success when up, warning while trying, danger when down. */
fun ConnectionState.statusColor(): Color = when (this) {
    ConnectionState.Connected -> Graphite.Success
    is ConnectionState.Connecting, is ConnectionState.Reconnecting -> Graphite.Warning
    ConnectionState.Idle, ConnectionState.AuthFailed, ConnectionState.KeyRejected, is ConnectionState.WrongServer -> Graphite.Danger
}

/** Seconds left before the next attempt, counting down once per second. */
@Composable
fun rememberRetryCountdown(state: ConnectionState.Reconnecting): Int {
    var seconds by remember(state) { mutableIntStateOf(((state.delayMs + 999) / 1000).toInt()) }
    LaunchedEffect(state) {
        while (seconds > 0) {
            delay(1_000)
            seconds--
        }
    }
    return seconds
}

@Composable
fun connectionHeadline(state: ConnectionState): String = when (state) {
    ConnectionState.Idle -> stringResource(R.string.noxi_status_idle)
    is ConnectionState.Connecting -> stringResource(R.string.noxi_status_connecting)
    ConnectionState.Connected -> stringResource(R.string.noxi_status_connected)
    ConnectionState.AuthFailed -> stringResource(R.string.noxi_status_token_rejected)
    ConnectionState.KeyRejected -> stringResource(R.string.noxi_status_key_rejected)
    is ConnectionState.WrongServer -> stringResource(R.string.noxi_status_wrong_server)
    is ConnectionState.Reconnecting -> {
        val seconds = rememberRetryCountdown(state)
        if (seconds > 0) {
            stringResource(R.string.noxi_status_reconnecting_in, seconds)
        } else {
            stringResource(R.string.noxi_status_reconnecting_now)
        }
    }
}

/** Why the connection is not up, or null when there is nothing to explain. */
@Composable
fun connectionDetail(state: ConnectionState): String? = when (state) {
    is ConnectionState.Reconnecting -> failureText(state.cause)
    ConnectionState.AuthFailed -> stringResource(R.string.noxi_cause_token)
    ConnectionState.KeyRejected -> stringResource(R.string.noxi_cause_key)
    is ConnectionState.WrongServer -> stringResource(
        when (state.found) {
            ServerType.CHANNEL -> R.string.noxi_cause_wrong_server_channel
            ServerType.GATEWAY -> R.string.noxi_cause_wrong_server_gateway
            null -> R.string.noxi_cause_wrong_server_other
        },
    )
    else -> null
}

@Composable
fun failureText(failure: ConnectionFailure): String = when (failure) {
    is ConnectionFailure.Unreachable -> stringResource(unreachableText(failure.reason))
    is ConnectionFailure.HttpError -> stringResource(R.string.noxi_cause_http, failure.code)
    ConnectionFailure.HandshakeTimeout -> stringResource(R.string.noxi_cause_handshake)
    ConnectionFailure.Dropped -> stringResource(R.string.noxi_cause_dropped)
    ConnectionFailure.NotPaired -> stringResource(R.string.noxi_cause_not_paired)
}

@StringRes
fun unreachableText(reason: UnreachableReason): Int = when (reason) {
    UnreachableReason.TIMEOUT -> R.string.noxi_cause_timeout
    UnreachableReason.REFUSED -> R.string.noxi_cause_refused
    UnreachableReason.DNS -> R.string.noxi_cause_dns
    UnreachableReason.NO_ROUTE -> R.string.noxi_cause_no_route
    UnreachableReason.OTHER -> R.string.noxi_cause_unreachable
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

/** Dot + headline (+ optional detail line), on Settings' connection card. */
@Composable
fun ConnectionStatus(
    state: ConnectionState,
    modifier: Modifier = Modifier,
    showDetail: Boolean = true,
    headlineStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(state.statusColor())
        Column {
            Text(
                text = connectionHeadline(state),
                style = headlineStyle,
                color = Graphite.Ink,
                maxLines = 1,
            )
            val detail = if (showDetail) connectionDetail(state) else null
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = Graphite.Label3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
