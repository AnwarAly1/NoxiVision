package com.noxideus.visionclaude.feature.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.ui.component.ConnectionStatus
import com.noxideus.visionclaude.core.ui.component.ErrorBanner
import com.noxideus.visionclaude.core.ui.component.TurnStatePill
import com.noxideus.visionclaude.core.ui.component.frameErrorText
import com.noxideus.visionclaude.core.ui.component.frameStatusLabel
import com.noxideus.visionclaude.core.ui.component.statusColor
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.openAppSettings
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange
import com.noxideus.visionclaude.core.ui.theme.StatusColors
import com.noxideus.visionclaude.media.camera.CameraPreview

@Composable
fun SessionScreen(
    onOpenSettings: () -> Unit,
    viewModel: SessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // PARITY C2: edge-to-edge camera under the UI; black without camera access, as on iOS.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (state.showCameraPreview) {
            CameraPreview(host = viewModel.previewHost, modifier = Modifier.fillMaxSize())
        }
        SessionContent(
            state = state,
            draft = viewModel.draft,
            actions = SessionActions(
                onOpenSettings = onOpenSettings,
                onConnect = viewModel::connect,
                onRetryNow = viewModel::retryNow,
                onDismissBanner = viewModel::dismissBanner,
                onDraftChange = viewModel::onDraftChange,
                onSend = viewModel::send,
                onCancelReply = viewModel::cancelAwaitingReply,
                onReset = viewModel::reset,
                onRequestCamera = viewModel::requestCameraAccess,
            ),
        )
    }
}

internal class SessionActions(
    val onOpenSettings: () -> Unit,
    val onConnect: () -> Unit,
    val onRetryNow: () -> Unit,
    val onDismissBanner: () -> Unit,
    val onDraftChange: (String) -> Unit,
    val onSend: () -> Unit,
    val onCancelReply: () -> Unit,
    val onReset: () -> Unit,
    val onRequestCamera: () -> Unit,
)

@Composable
internal fun SessionContent(state: SessionUiState, draft: String, actions: SessionActions) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val haptics = LocalHapticFeedback.current
    val inputFocus = remember { FocusRequester() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // PARITY L8: a tap on the background hides the keyboard.
            .pointerInput(Unit) { detectTapGestures(onTap = { focusManager.clearFocus() }) },
    ) {
        val transcriptMaxHeight = maxHeight * TRANSCRIPT_MAX_FRACTION
        // iOS: a soft bottom gradient under the transcript and controls, a top one behind the status bar.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(maxHeight * BOTTOM_GRADIENT_FRACTION)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.85f)))),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(TOP_GRADIENT_HEIGHT)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent))),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            TopBar(state, actions.onOpenSettings)

            AnimatedVisibility(visible = state.thinking != null) {
                ThinkingHint(state.thinking.orEmpty(), Modifier.padding(top = 8.dp))
            }

            AnimatedVisibility(visible = state.banner != null) {
                state.banner?.let { banner ->
                    SessionBannerView(banner, actions, Modifier.padding(top = 12.dp))
                }
            }

            // Weighted, so the input and bottom bar above the keyboard are measured first and never pushed
            // off screen. Inside, the transcript comes before the status, which only gets what is left.
            Column(Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    CenterContent(state, actions)
                }
                AnimatedVisibility(visible = state.transcript.isNotEmpty()) {
                    TranscriptPanel(
                        entries = state.transcript,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = transcriptMaxHeight)
                            .padding(bottom = 10.dp),
                    )
                }
            }

            MessageInput(
                draft = draft,
                onDraftChange = actions.onDraftChange,
                sendEnabled = !state.awaitingReply,
                onSend = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    actions.onSend()
                },
                focusRequester = inputFocus,
            )

            BottomBar(
                mainButton = state.mainButton,
                onReset = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    actions.onReset()
                },
                onMainButton = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    when (state.mainButton) {
                        MainButton.SETUP -> actions.onOpenSettings()
                        MainButton.CONNECT -> actions.onConnect()
                        MainButton.CONNECTING -> Unit
                        MainButton.RETRY -> actions.onRetryNow()
                        MainButton.TALK -> {
                            inputFocus.requestFocus()
                            keyboard?.show()
                        }
                        MainButton.CANCEL -> actions.onCancelReply()
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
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
                // iOS: the frame source icon, colored by its status (PARITY C8).
                Icon(
                    painter = painterResource(VcIcons.PhotoCamera),
                    contentDescription = stringResource(R.string.session_camera_status, frameStatusLabel(state.frameStatus)),
                    tint = state.frameStatus.statusColor(),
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

/** PARITY B5: transient hint from a `thinking` frame. */
@Composable
private fun ThinkingHint(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(VcIcons.Psychology),
            contentDescription = null,
            tint = StatusColors.Yellow,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CenterContent(state: SessionUiState, actions: SessionActions) {
    // Connected with a working camera: nothing covers the preview.
    val connected = state.connection == ConnectionState.Connected
    if (connected && state.cameraNotice == null) return
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                state.mainButton == MainButton.SETUP -> WelcomeContent(actions)
                connected -> state.cameraNotice?.let { CameraNoticeContent(it, actions) }
                else -> ConnectionContent(state, actions)
            }
        }
    }
}

@Composable
private fun WelcomeContent(actions: SessionActions) {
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
    Button(onClick = actions.onOpenSettings) { Text(stringResource(R.string.session_action_open_settings)) }
}

@Composable
private fun ConnectionContent(state: SessionUiState, actions: SessionActions) {
    state.host?.let {
        Text(
            text = stringResource(R.string.session_server, it),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    ConnectionStatus(state.connection, showDetail = true)
    if (state.canConnect) {
        TextButton(onClick = actions.onConnect) { Text(stringResource(R.string.session_action_connect)) }
    }
    if (state.canRetryNow) {
        TextButton(onClick = actions.onRetryNow) { Text(stringResource(R.string.session_action_retry_now)) }
    }
}

/** PARITY C7, C8: why Claude cannot see, with the way to fix it when there is one. */
@Composable
private fun CameraNoticeContent(notice: CameraNotice, actions: SessionActions) {
    val context = LocalContext.current
    Icon(
        painter = painterResource(VcIcons.NoPhotography),
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.7f),
        modifier = Modifier.size(36.dp),
    )
    when (notice) {
        is CameraNotice.AccessNeeded -> {
            Text(
                text = stringResource(R.string.session_camera_off_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(if (notice.permanently) R.string.session_camera_off_body_settings else R.string.session_camera_off_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (notice.permanently) {
                Button(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.session_banner_action_app_settings)) }
            } else {
                Button(onClick = actions.onRequestCamera) { Text(stringResource(R.string.session_camera_allow)) }
            }
        }
        is CameraNotice.Unavailable -> Text(
            text = stringResource(R.string.session_camera_unavailable, stringResource(frameErrorText(notice.error))),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** PARITY B1: one to four lines, send button when there is text, Enter sends. */
@Composable
private fun MessageInput(
    draft: String,
    onDraftChange: (String) -> Unit,
    sendEnabled: Boolean,
    onSend: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = Color.White.copy(alpha = 0.10f),
    ) {
        Row(
            modifier = Modifier.padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                placeholder = { Text(stringResource(R.string.session_input_placeholder)) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { if (sendEnabled && draft.isNotBlank()) onSend() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    cursorColor = AnthropicOrange,
                ),
            )
            AnimatedVisibility(
                visible = draft.isNotBlank(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
            ) {
                FilledIconButton(
                    onClick = onSend,
                    enabled = sendEnabled,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AnthropicOrange,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(painterResource(VcIcons.ArrowUpward), contentDescription = stringResource(R.string.session_action_send))
                }
            }
        }
    }
}

/** PARITY L4: Reset, the main round button, and the source toggle slot (Phase 6). */
@Composable
private fun BottomBar(
    mainButton: MainButton,
    onReset: () -> Unit,
    onMainButton: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = Color.White.copy(alpha = 0.08f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onReset)
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(VcIcons.RestartAlt),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = stringResource(R.string.session_action_reset),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.65f),
                )
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                MainRoundButton(mainButton, onMainButton)
            }
            // The phone / glasses source toggle goes here in Phase 6.
            Spacer(Modifier.weight(1f))
        }
    }
}

/** iOS mic button: orange when connected, gray otherwise, spinner while waiting. */
@Composable
private fun MainRoundButton(button: MainButton, onClick: () -> Unit) {
    val color = when (button) {
        MainButton.TALK, MainButton.CANCEL -> AnthropicOrange
        else -> IOS_GRAY
    }
    val description = stringResource(
        when (button) {
            MainButton.SETUP -> R.string.session_action_open_settings
            MainButton.CONNECT -> R.string.session_action_connect
            MainButton.CONNECTING -> R.string.session_main_connecting
            MainButton.RETRY -> R.string.session_action_retry_now
            MainButton.TALK -> R.string.session_main_type
            MainButton.CANCEL -> R.string.session_main_cancel
        },
    )
    Box(
        modifier = Modifier
            .size(72.dp)
            .shadow(12.dp, CircleShape, ambientColor = color, spotColor = color)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.8f))))
            .clickable(enabled = button != MainButton.CONNECTING, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        when (button) {
            MainButton.CONNECTING, MainButton.CANCEL -> CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(28.dp),
            )
            else -> Icon(
                painter = painterResource(
                    when (button) {
                        MainButton.SETUP -> VcIcons.Settings
                        MainButton.CONNECT -> VcIcons.WifiOff
                        MainButton.RETRY -> VcIcons.Sync
                        else -> VcIcons.Mic
                    },
                ),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun SessionBannerView(banner: SessionBanner, actions: SessionActions, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val openSettings = stringResource(R.string.session_action_open_settings) to actions.onOpenSettings
    val (message, action) = when (banner) {
        SessionBanner.SetupNeeded -> stringResource(R.string.session_banner_setup) to openSettings
        SessionBanner.LocalNetworkNeeded ->
            stringResource(R.string.session_banner_lan_needed) to
                (stringResource(R.string.session_banner_action_allow) to actions.onConnect)
        is SessionBanner.LocalNetworkDenied ->
            stringResource(R.string.session_banner_lan_denied) to
                if (banner.permanently) {
                    stringResource(R.string.session_banner_action_app_settings) to { context.openAppSettings() }
                } else {
                    stringResource(R.string.session_banner_action_try_again) to actions.onConnect
                }
        SessionBanner.TokenRejected -> stringResource(R.string.session_banner_token) to openSettings
        SessionBanner.GatewayServer -> stringResource(R.string.session_banner_gateway) to openSettings
        SessionBanner.NotSent -> stringResource(R.string.session_banner_not_sent) to null
        SessionBanner.ReplyTimeout -> stringResource(R.string.session_banner_reply_timeout) to null
    }
    ErrorBanner(
        message = message,
        onDismiss = actions.onDismissBanner,
        actionLabel = action?.first,
        onAction = action?.second,
        modifier = modifier,
    )
}

/** Share of the screen height the transcript may use, as on iOS (PARITY B7). */
private const val TRANSCRIPT_MAX_FRACTION = 0.35f

/** iOS gradients: 55 % of the screen at the bottom, 140 pt at the top. */
private const val BOTTOM_GRADIENT_FRACTION = 0.55f
private val TOP_GRADIENT_HEIGHT = 140.dp

/** iOS `Color.gray`. */
private val IOS_GRAY = Color(0xFF8E8E93)
