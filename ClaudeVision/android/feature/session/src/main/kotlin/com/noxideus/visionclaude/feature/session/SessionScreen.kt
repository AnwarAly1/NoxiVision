package com.noxideus.visionclaude.feature.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.SttError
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
import com.noxideus.visionclaude.wearables.GlassesPreview
import kotlinx.coroutines.delay
import java.util.Locale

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
        if (state.showGlassesPreview) {
            GlassesPreview(host = viewModel.glassesPreviewHost, modifier = Modifier.fillMaxSize())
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
                onMicTap = viewModel::onMicTap,
                onHoldStart = viewModel::startHoldToTalk,
                onHoldEnd = viewModel::endHoldToTalk,
                onSelectMode = viewModel::selectMode,
                onQuickAction = viewModel::sendQuickAction,
                onSendCode = viewModel::sendScannedCode,
                onCodeCopied = viewModel::onCodeCopied,
                onDismissCode = viewModel::dismissCodeToast,
                onToggleSource = viewModel::toggleSource,
                onRetrySource = viewModel::retryFrameSource,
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
    val onMicTap: () -> Unit,
    val onHoldStart: () -> Unit,
    val onHoldEnd: () -> Unit,
    val onSelectMode: (String) -> Unit,
    val onQuickAction: (String) -> Unit,
    val onSendCode: () -> Unit,
    val onCodeCopied: () -> Unit,
    val onDismissCode: () -> Unit,
    val onToggleSource: () -> Unit,
    val onRetrySource: () -> Unit,
)

@Composable
internal fun SessionContent(state: SessionUiState, draft: String, actions: SessionActions) {
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val inputFocus = remember { FocusRequester() }

    // iOS shows the active mode's quick actions for 4 s after a mode change (PARITY I3); here after a pill tap.
    var quickActionTaps by remember { mutableIntStateOf(0) }
    var showQuickActions by remember { mutableStateOf(false) }
    LaunchedEffect(quickActionTaps) {
        if (quickActionTaps == 0) return@LaunchedEffect
        showQuickActions = true
        delay(QUICK_ACTIONS_MS)
        showQuickActions = false
    }

    // iOS buzzes on every code the camera reads (CameraManager.swift:218, PARITY D2).
    var codesFelt by rememberSaveable { mutableIntStateOf(state.codesRead) }
    LaunchedEffect(state.codesRead) {
        if (state.codesRead != codesFelt) {
            codesFelt = state.codesRead
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }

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

            ModeSelector(
                modes = state.modes,
                active = state.activeMode,
                onSelect = { mode ->
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    actions.onSelectMode(mode.id)
                    quickActionTaps++
                },
                modifier = Modifier
                    .fullBleed(16.dp)
                    .padding(top = 6.dp),
            )

            AnimatedVisibility(
                visible = showQuickActions && state.activeMode.quickActions.isNotEmpty(),
                enter = fadeIn(tween(QUICK_ACTIONS_FADE_IN_MS)),
                exit = fadeOut(tween(QUICK_ACTIONS_FADE_OUT_MS)),
            ) {
                QuickActionBar(
                    mode = state.activeMode,
                    onAction = { action ->
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        focusManager.clearFocus()
                        actions.onQuickAction(action)
                    },
                    modifier = Modifier
                        .fullBleed(16.dp)
                        .padding(top = 6.dp),
                )
            }

            AnimatedVisibility(visible = state.thinking != null) {
                ThinkingHint(state.thinking.orEmpty(), Modifier.padding(top = 8.dp))
            }

            AnimatedVisibility(visible = state.banner != null) {
                state.banner?.let { banner ->
                    SessionBannerView(banner, actions, Modifier.padding(top = 12.dp))
                }
            }

            AnimatedVisibility(
                visible = state.liveTranscript != null,
                enter = fadeIn() + scaleIn(initialScale = 0.95f),
                exit = fadeOut() + scaleOut(targetScale = 0.95f),
            ) {
                LiveTranscript(state.liveTranscript.orEmpty(), Modifier.padding(top = 8.dp))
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

            AnimatedVisibility(visible = state.codeToast != null) {
                state.codeToast?.let { toast ->
                    CodeBanner(
                        toast = toast,
                        canSend = state.canSendCode,
                        onCopied = actions.onCodeCopied,
                        onSend = actions.onSendCode,
                        onDismiss = actions.onDismissCode,
                        modifier = Modifier.padding(bottom = 10.dp),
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
                micAvailable = state.micAvailable,
                source = state.source,
                onToggleSource = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    actions.onToggleSource()
                },
                onReset = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    actions.onReset()
                },
                onMainButton = { button ->
                    // iOS: a firmer tap when it interrupts a reply.
                    haptics.performHapticFeedback(
                        if (button == MainButton.SPEAKING) HapticFeedbackType.Reject else HapticFeedbackType.ContextClick,
                    )
                    when (button) {
                        MainButton.SETUP -> actions.onOpenSettings()
                        MainButton.CONNECT -> actions.onConnect()
                        MainButton.CONNECTING -> Unit
                        MainButton.RETRY -> actions.onRetryNow()
                        MainButton.TALK, MainButton.LISTENING, MainButton.SPEAKING -> {
                            focusManager.clearFocus()
                            actions.onMicTap()
                        }
                        MainButton.CANCEL -> actions.onCancelReply()
                    }
                },
                onHoldStart = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    focusManager.clearFocus()
                    actions.onHoldStart()
                },
                onHoldEnd = {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    actions.onHoldEnd()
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
                val glasses = state.source == FrameSourceType.GLASSES
                Icon(
                    painter = painterResource(if (glasses) VcIcons.Eyeglasses else VcIcons.PhotoCamera),
                    contentDescription = stringResource(
                        if (glasses) R.string.session_glasses_status else R.string.session_camera_status,
                        frameStatusLabel(state.frameStatus),
                    ),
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
        is CameraNotice.Unavailable -> {
            Text(
                text = stringResource(R.string.session_camera_unavailable, stringResource(frameErrorText(notice.error))),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            when (notice.action) {
                NoticeAction.RETRY -> Button(onClick = actions.onRetrySource) { Text(stringResource(R.string.session_banner_action_try_again)) }
                NoticeAction.OPEN_SETTINGS -> Button(onClick = actions.onOpenSettings) { Text(stringResource(R.string.session_action_open_settings)) }
                null -> Unit
            }
        }
    }
}

/** PARITY E5: the words heard so far, with the waveform icon. */
@Composable
private fun LiveTranscript(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(VcIcons.GraphicEq),
                contentDescription = null,
                tint = AnthropicOrange,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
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

/** PARITY L4, H12: Reset, the main round button, and the phone / glasses toggle. */
@Composable
private fun BottomBar(
    mainButton: MainButton,
    micAvailable: Boolean,
    source: FrameSourceType,
    onToggleSource: () -> Unit,
    onReset: () -> Unit,
    onMainButton: (MainButton) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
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
            BarButton(
                icon = VcIcons.RestartAlt,
                label = stringResource(R.string.session_action_reset),
                onClick = onReset,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                MainRoundButton(mainButton, micAvailable, onMainButton, onHoldStart, onHoldEnd)
            }
            // iOS: the current source's icon and name; a tap switches to the other one.
            val glasses = source == FrameSourceType.GLASSES
            BarButton(
                icon = if (glasses) VcIcons.Eyeglasses else VcIcons.Smartphone,
                label = stringResource(if (glasses) R.string.session_source_glasses else R.string.session_source_phone),
                onClick = onToggleSource,
                onClickLabel = stringResource(if (glasses) R.string.session_source_use_phone else R.string.session_source_use_glasses),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A small icon-over-label button of the bottom bar (Reset, the source toggle). */
@Composable
private fun BarButton(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.65f),
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.65f),
        )
    }
}

/**
 * iOS mic button (PARITY L3): orange when connected, red with a pulse ring while listening,
 * blue stop while speaking, spinner while waiting, gray otherwise. A tap does what the state
 * says; holding it while connected talks until release (PARITY E3).
 */
@Composable
private fun MainRoundButton(
    button: MainButton,
    micAvailable: Boolean,
    onClick: (MainButton) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val color = when (button) {
        MainButton.TALK, MainButton.CANCEL -> AnthropicOrange
        MainButton.LISTENING -> StatusColors.Red
        MainButton.SPEAKING -> StatusColors.Blue
        else -> IOS_GRAY
    }
    val description = stringResource(
        when (button) {
            MainButton.SETUP -> R.string.session_action_open_settings
            MainButton.CONNECT -> R.string.session_action_connect
            MainButton.CONNECTING -> R.string.session_main_connecting
            MainButton.RETRY -> R.string.session_action_retry_now
            MainButton.TALK -> if (micAvailable) R.string.session_main_talk else R.string.session_main_mic_unavailable
            MainButton.LISTENING -> R.string.session_main_listening
            MainButton.CANCEL -> R.string.session_main_cancel
            MainButton.SPEAKING -> R.string.session_main_speaking
        },
    )
    // The gesture outlives state changes (TALK becomes LISTENING while held), so it reads the latest values.
    val currentButton by rememberUpdatedState(button)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldEnd by rememberUpdatedState(onHoldEnd)
    Box(contentAlignment = Alignment.Center) {
        if (button == MainButton.LISTENING) PulseRing(StatusColors.Red)
        Box(
            modifier = Modifier
                .size(72.dp)
                .shadow(12.dp, CircleShape, ambientColor = color, spotColor = color)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.8f))))
                .pointerInput(Unit) {
                    var holding = false
                    detectTapGestures(
                        onPress = {
                            tryAwaitRelease()
                            if (holding) {
                                holding = false
                                currentOnHoldEnd()
                            }
                        },
                        onLongPress = {
                            when (currentButton) {
                                MainButton.TALK, MainButton.LISTENING, MainButton.SPEAKING -> {
                                    holding = true
                                    currentOnHoldStart()
                                }
                                MainButton.CONNECTING -> Unit
                                else -> currentOnClick(currentButton)
                            }
                        },
                        onTap = { if (currentButton != MainButton.CONNECTING) currentOnClick(currentButton) },
                    )
                }
                .semantics {
                    role = Role.Button
                    contentDescription = description
                    onClick {
                        currentOnClick(currentButton)
                        true
                    }
                },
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
                            MainButton.LISTENING -> VcIcons.MicFilled
                            MainButton.SPEAKING -> VcIcons.Stop
                            else -> if (micAvailable) VcIcons.Mic else VcIcons.MicOff
                        },
                    ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

/** iOS: a red ring that grows by 15 % and fades out every 1.2 s while listening. */
@Composable
private fun PulseRing(color: Color) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS, easing = LinearOutSlowInEasing), RepeatMode.Restart),
        label = "pulse",
    )
    Canvas(Modifier.size(72.dp)) {
        drawCircle(
            color = color.copy(alpha = 0.3f * (1f - progress)),
            radius = PULSE_RING_RADIUS.toPx() * (1f + 0.15f * progress),
            style = Stroke(width = 3.dp.toPx()),
        )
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
        is SessionBanner.MicDenied ->
            if (banner.permanently) {
                stringResource(R.string.session_banner_mic_denied_settings) to
                    (stringResource(R.string.session_banner_action_app_settings) to { context.openAppSettings() })
            } else {
                stringResource(R.string.session_banner_mic_denied) to
                    (stringResource(R.string.session_banner_action_try_again) to actions.onMicTap)
            }
        SessionBanner.SpeechUnavailable -> stringResource(R.string.session_banner_speech_unavailable) to null
        is SessionBanner.SpeechError ->
            stringResource(R.string.session_banner_speech_error, stringResource(sttErrorText(banner.error))) to
                openSettings.takeIf { banner.error == SttError.LANGUAGE_UNAVAILABLE }
        is SessionBanner.SystemVoiceFallback ->
            stringResource(R.string.session_banner_voice_fallback, Locale.forLanguageTag(banner.languageTag).displayName) to null
        is SessionBanner.ElevenLabsFailed -> when (banner.httpCode) {
            401 -> stringResource(R.string.session_banner_elevenlabs_key) to openSettings
            null -> stringResource(R.string.session_banner_elevenlabs_no_answer) to null
            else -> stringResource(R.string.session_banner_elevenlabs_failed, banner.httpCode) to null
        }
        SessionBanner.NoVoice -> stringResource(R.string.session_banner_no_voice) to null
        is SessionBanner.BluetoothDenied ->
            if (banner.permanently) {
                stringResource(R.string.session_banner_bluetooth_denied_settings) to
                    (stringResource(R.string.session_banner_action_app_settings) to { context.openAppSettings() })
            } else {
                stringResource(R.string.session_banner_bluetooth_denied) to
                    (stringResource(R.string.session_banner_action_try_again) to actions.onToggleSource)
            }
    }
    ErrorBanner(
        message = message,
        onDismiss = actions.onDismissBanner,
        actionLabel = action?.first,
        onAction = action?.second,
        modifier = modifier,
    )
}

/** PARITY E7: the end of "Mic: …". */
private fun sttErrorText(error: SttError): Int = when (error) {
    SttError.NO_SPEECH -> R.string.session_stt_no_speech
    SttError.NO_PERMISSION -> R.string.session_stt_no_permission
    SttError.AUDIO -> R.string.session_stt_audio
    SttError.NETWORK -> R.string.session_stt_network
    SttError.BUSY -> R.string.session_stt_busy
    SttError.LANGUAGE_UNAVAILABLE -> R.string.session_stt_language
    SttError.SERVER -> R.string.session_stt_server
    SttError.OTHER -> R.string.session_stt_other
}

/** Lets a row scroll under the screen's side padding, to the edges, as on iOS. */
private fun Modifier.fullBleed(sidePadding: Dp): Modifier = layout { measurable, constraints ->
    val extra = sidePadding.roundToPx() * 2
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxWidth))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** iOS quick actions: visible 4 s, fading in over 0.2 s and out over 0.5 s. */
private const val QUICK_ACTIONS_MS = 4_000L
private const val QUICK_ACTIONS_FADE_IN_MS = 200
private const val QUICK_ACTIONS_FADE_OUT_MS = 500

/** Share of the screen height the transcript may use, as on iOS (PARITY B7). */
private const val TRANSCRIPT_MAX_FRACTION = 0.35f

/** iOS gradients: 55 % of the screen at the bottom, 140 pt at the top. */
private const val BOTTOM_GRADIENT_FRACTION = 0.55f
private val TOP_GRADIENT_HEIGHT = 140.dp

/** iOS: an 82 pt ring around the 72 pt button. */
private val PULSE_RING_RADIUS = 41.dp
private const val PULSE_MS = 1_200

/** iOS `Color.gray`. */
private val IOS_GRAY = Color(0xFF8E8E93)
