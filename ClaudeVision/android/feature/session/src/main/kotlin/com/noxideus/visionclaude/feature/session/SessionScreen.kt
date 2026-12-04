package com.noxideus.visionclaude.feature.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.ui.component.ConnectionStatus
import com.noxideus.visionclaude.core.ui.component.ErrorBanner
import com.noxideus.visionclaude.core.ui.component.TurnStatePill
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.openAppSettings

@Composable
fun SessionScreen(
    onOpenSettings: () -> Unit,
    viewModel: SessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SessionContent(
        state = state,
        onOpenSettings = onOpenSettings,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
        onRetryNow = viewModel::retryNow,
        onDismissBanner = viewModel::dismissBanner,
    )
}

@Composable
internal fun SessionContent(
    state: SessionUiState,
    onOpenSettings: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRetryNow: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TopBar(state, onOpenSettings)

        AnimatedVisibility(visible = state.banner != null) {
            state.banner?.let { banner ->
                SessionBannerView(
                    banner = banner,
                    onDismiss = onDismissBanner,
                    onOpenSettings = onOpenSettings,
                    onConnect = onConnect,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        Spacer(Modifier.weight(1f))
        CenterContent(state)
        Spacer(Modifier.weight(1f))

        BottomActions(
            state = state,
            onOpenSettings = onOpenSettings,
            onConnect = onConnect,
            onDisconnect = onDisconnect,
            onRetryNow = onRetryNow,
        )
    }
}

@Composable
private fun TopBar(state: SessionUiState, onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ConnectionStatus(state.connection, showDetail = false)
                Icon(
                    painter = painterResource(VcIcons.Bolt),
                    contentDescription = stringResource(R.string.session_mode_channel),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        TurnStatePill(state.turn)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onOpenSettings) {
            Icon(painterResource(VcIcons.Settings), contentDescription = stringResource(R.string.session_open_settings))
        }
    }
}

@Composable
private fun CenterContent(state: SessionUiState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!state.configured && state.connection == ConnectionState.Idle) {
            Text(
                text = stringResource(R.string.session_welcome_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.session_welcome_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            state.host?.let {
                Text(
                    text = stringResource(R.string.session_server, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ConnectionStatus(state.connection, showDetail = true)
        }
    }
}

@Composable
private fun BottomActions(
    state: SessionUiState,
    onOpenSettings: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRetryNow: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.canRetryNow) {
            TextButton(onClick = onRetryNow) { Text(stringResource(R.string.session_action_retry_now)) }
        }
        when (state.primaryAction) {
            PrimaryAction.OPEN_SETTINGS -> Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.session_action_open_settings))
            }
            PrimaryAction.CONNECT -> Button(onClick = onConnect, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(painterResource(VcIcons.Link), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.session_action_connect))
            }
            PrimaryAction.DISCONNECT -> OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(painterResource(VcIcons.LinkOff), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.session_action_disconnect))
            }
        }
    }
}

@Composable
private fun SessionBannerView(
    banner: SessionBanner,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val (message, action) = when (banner) {
        SessionBanner.SetupNeeded ->
            stringResource(R.string.session_banner_setup) to
                (stringResource(R.string.session_action_open_settings) to onOpenSettings)
        SessionBanner.LocalNetworkNeeded ->
            stringResource(R.string.session_banner_lan_needed) to
                (stringResource(R.string.session_banner_action_allow) to onConnect)
        is SessionBanner.LocalNetworkDenied ->
            stringResource(R.string.session_banner_lan_denied) to
                if (banner.permanently) {
                    stringResource(R.string.session_banner_action_app_settings) to { context.openAppSettings() }
                } else {
                    stringResource(R.string.session_banner_action_try_again) to onConnect
                }
        SessionBanner.TokenRejected ->
            stringResource(R.string.session_banner_token) to
                (stringResource(R.string.session_action_open_settings) to onOpenSettings)
        SessionBanner.GatewayServer ->
            stringResource(R.string.session_banner_gateway) to
                (stringResource(R.string.session_action_open_settings) to onOpenSettings)
    }
    ErrorBanner(
        message = message,
        onDismiss = onDismiss,
        actionLabel = action.first,
        onAction = action.second,
        modifier = modifier,
    )
}
