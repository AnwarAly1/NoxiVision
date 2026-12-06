package com.noxideus.noxivision.feature.session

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.SttError
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.ConnectionStatus
import com.noxideus.noxivision.core.ui.component.ErrorBanner
import com.noxideus.noxivision.core.ui.component.RoundIconButton
import com.noxideus.noxivision.core.ui.component.TurnStatePill
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiLogo
import com.noxideus.noxivision.core.ui.component.fieldColors
import com.noxideus.noxivision.core.ui.component.frameErrorText
import com.noxideus.noxivision.core.ui.component.frameStatusLabel
import com.noxideus.noxivision.core.ui.component.statusColor
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius
import com.noxideus.noxivision.media.camera.CameraPreview
import com.noxideus.noxivision.wearables.GlassesPreview
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun SessionScreen(
    onOpenSettings: () -> Unit,
    viewModel: SessionViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // PARITY C2: edge-to-edge camera under the UI; the Graphite ground without camera access.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Graphite.Ground),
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
        // No gradient scrims (NoxForge bans them): everything over the camera sits on its own bar.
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
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = Graphite.Bar,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConnectionStatus(state.connection, showDetail = false, headlineStyle = MaterialTheme.typography.labelMedium)
                // iOS: a bolt for the channel server, a globe for the Gateway (PARITY A6).
                val gateway = state.serverType == ServerType.GATEWAY
                Icon(
                    painter = painterResource(if (gateway) NoxiIcons.Globe else NoxiIcons.Bolt),
                    contentDescription = stringResource(if (gateway) R.string.session_mode_gateway else R.string.session_mode_channel),
                    tint = Graphite.Label2,
                    modifier = Modifier.size(14.dp),
                )
                // iOS: the frame source icon, colored by its status (PARITY C8).
                val glasses = state.source == FrameSourceType.GLASSES
                Icon(
                    painter = painterResource(if (glasses) NoxiIcons.Eyeglasses else NoxiIcons.PhotoCamera),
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
        RoundIconButton(
            icon = NoxiIcons.Settings,
            contentDescription = stringResource(R.string.session_open_settings),
            onClick = onOpenSettings,
            container = Graphite.Bar,
            pressedContainer = Graphite.Surface2,
        )
    }
}

/** PARITY B5: transient hint from a `thinking` frame. */
@Composable
private fun ThinkingHint(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Graphite.Bar)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(NoxiIcons.Psychology),
            contentDescription = null,
            tint = Graphite.Label2,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Graphite.Label2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CenterContent(state: SessionUiState, actions: SessionActions) {
    // Connected with a working camera: nothing covers the preview.
    val connected = state.connection == ConnectionState.Connected
    if (connected && state.cameraNotice == null && state.wakeHint == null) return
    Surface(
        shape = RoundedCornerShape(Radius.Card),
        color = Graphite.Bar,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                state.mainButton == MainButton.SETUP -> WelcomeContent(actions)
                connected -> state.cameraNotice?.let { CameraNoticeContent(it, actions) } ?: state.wakeHint?.let { WakeHintContent(it) }
                else -> ConnectionContent(state, actions)
            }
        }
    }
}

@Composable
private fun WelcomeContent(actions: SessionActions) {
    NoxiLogo(width = 64.dp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
    Text(
        text = stringResource(R.string.session_welcome_title),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(R.string.session_welcome_body),
        style = MaterialTheme.typography.bodyMedium,
        color = Graphite.Label2,
        textAlign = TextAlign.Center,
    )
    NoxiButton(stringResource(R.string.session_action_open_settings), onClick = actions.onOpenSettings, style = ButtonStyle.PRIMARY, small = true)
}

@Composable
private fun ConnectionContent(state: SessionUiState, actions: SessionActions) {
    state.host?.let {
        Text(
            text = stringResource(R.string.session_server, it),
            style = MaterialTheme.typography.bodyMedium,
            color = Graphite.Label2,
        )
    }
    ConnectionStatus(state.connection, showDetail = true)
    if (state.canConnect) {
        NoxiButton(stringResource(R.string.session_action_connect), onClick = actions.onConnect, style = ButtonStyle.PRIMARY, small = true)
    }
    if (state.canRetryNow) {
        NoxiButton(stringResource(R.string.session_action_retry_now), onClick = actions.onRetryNow, small = true)
    }
}

/** Wake mode between conversations (Phase 8): how to call Claude, or what it needs. */
@Composable
private fun WakeHintContent(hint: WakeHint) {
    Icon(
        painter = painterResource(NoxiIcons.Mic),
        contentDescription = null,
        tint = if (hint == WakeHint.LISTENING) Graphite.Accent else Graphite.Label2,
        modifier = Modifier.size(36.dp),
    )
    Text(
        text = stringResource(if (hint == WakeHint.LISTENING) R.string.session_wake_title else R.string.session_wake_mic_title),
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(if (hint == WakeHint.LISTENING) R.string.session_wake_body else R.string.session_wake_mic_body),
        style = MaterialTheme.typography.bodyMedium,
        color = Graphite.Label2,
        textAlign = TextAlign.Center,
    )
}

/** PARITY C7, C8: why Claude cannot see, with the way to fix it when there is one. */
@Composable
private fun CameraNoticeContent(notice: CameraNotice, actions: SessionActions) {
    val context = LocalContext.current
    Icon(
        painter = painterResource(NoxiIcons.NoPhotography),
        contentDescription = null,
        tint = Graphite.Label2,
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
                color = Graphite.Label2,
                textAlign = TextAlign.Center,
            )
            if (notice.permanently) {
                NoxiButton(
                    stringResource(R.string.session_banner_action_app_settings),
                    onClick = { context.openAppSettings() },
                    style = ButtonStyle.PRIMARY,
                    small = true,
                )
            } else {
                NoxiButton(stringResource(R.string.session_camera_allow), onClick = actions.onRequestCamera, style = ButtonStyle.PRIMARY, small = true)
            }
        }
        is CameraNotice.Unavailable -> {
            Text(
                text = stringResource(R.string.session_camera_unavailable, stringResource(frameErrorText(notice.error))),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            when (notice.action) {
                NoticeAction.RETRY -> NoxiButton(
                    stringResource(R.string.session_banner_action_try_again),
                    onClick = actions.onRetrySource,
                    style = ButtonStyle.PRIMARY,
                    small = true,
                )
                NoticeAction.OPEN_SETTINGS -> NoxiButton(
                    stringResource(R.string.session_action_open_settings),
                    onClick = actions.onOpenSettings,
                    style = ButtonStyle.PRIMARY,
                    small = true,
                )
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
        shape = RoundedCornerShape(Radius.Card),
        color = Graphite.Bar,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(NoxiIcons.GraphicEq),
                contentDescription = null,
                tint = Graphite.Danger,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = Graphite.Ink,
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
    // `.field` over the camera: a surface step, a pill on one line, an ink ring while typing.
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val shape = RoundedCornerShape(MESSAGE_FIELD_RADIUS)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Graphite.Surface2.copy(alpha = 0.94f),
        border = if (focused) BorderStroke(1.5.dp, Graphite.Ink) else null,
    ) {
        Row(
            modifier = Modifier.padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                textStyle = MaterialTheme.typography.bodyLarge,
                placeholder = { Text(stringResource(R.string.session_input_placeholder), style = MaterialTheme.typography.bodyLarge) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { if (sendEnabled && draft.isNotBlank()) onSend() }),
                interactionSource = interactions,
                colors = fieldColors(Color.Transparent),
            )
            AnimatedVisibility(
                visible = draft.isNotBlank(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
            ) {
                RoundIconButton(
                    icon = NoxiIcons.ArrowUpward,
                    contentDescription = stringResource(R.string.session_action_send),
                    onClick = onSend,
                    enabled = sendEnabled,
                    size = 40.dp,
                    container = Graphite.Accent,
                    pressedContainer = Graphite.AccentPressed,
                    tint = Graphite.OnAccent,
                )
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
    // NoxForge's floating tab bar: the ground at .88, a hairline, the round main button in the middle.
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(BOTTOM_BAR_RADIUS),
        color = Graphite.Bar,
        border = BorderStroke(1.dp, Graphite.Line),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarButton(
                icon = NoxiIcons.RestartAlt,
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
                icon = if (glasses) NoxiIcons.Eyeglasses else NoxiIcons.Smartphone,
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
            .clip(RoundedCornerShape(Radius.Md))
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = Graphite.Label2,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Graphite.Label2,
        )
    }
}

/**
 * iOS mic button (PARITY L3 Δ), in NoxForge's terms: the accent when it starts something (talk,
 * connect, retry, set up), danger with a pulse ring while the mic is live, a surface step with
 * a stop or a spinner while Claude speaks or is awaited. A tap does what the state says; holding
 * it while connected talks until release (PARITY E3).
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
        MainButton.TALK, MainButton.SETUP, MainButton.CONNECT, MainButton.RETRY -> Graphite.Accent
        MainButton.LISTENING -> Graphite.Danger
        MainButton.SPEAKING, MainButton.CANCEL, MainButton.CONNECTING -> Graphite.Surface3
    }
    val content = if (color == Graphite.Surface3) Graphite.Ink else Graphite.OnAccent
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
        if (button == MainButton.LISTENING) PulseRing(Graphite.Danger)
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(color)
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
                    color = content,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(28.dp),
                )
                else -> Icon(
                    painter = painterResource(
                        when (button) {
                            MainButton.SETUP -> NoxiIcons.Settings
                            MainButton.CONNECT -> NoxiIcons.WifiOff
                            MainButton.RETRY -> NoxiIcons.Sync
                            MainButton.LISTENING -> NoxiIcons.MicFilled
                            MainButton.SPEAKING -> NoxiIcons.Stop
                            else -> if (micAvailable) NoxiIcons.Mic else NoxiIcons.MicOff
                        },
                    ),
                    contentDescription = null,
                    tint = content,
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
        SessionBanner.GatewayKeyRejected -> stringResource(R.string.session_banner_gateway_key) to openSettings
        is SessionBanner.WrongServer -> stringResource(
            when (banner.found) {
                ServerType.CHANNEL -> R.string.session_banner_wrong_server_channel
                ServerType.GATEWAY -> R.string.session_banner_wrong_server_gateway
                null -> R.string.session_banner_wrong_server_other
            },
        ) to openSettings
        SessionBanner.NotSent -> stringResource(R.string.session_banner_not_sent) to null
        is SessionBanner.RateLimited -> {
            val seconds = rememberSecondsUntil(banner.untilMs)
            if (seconds > 0) {
                pluralStringResource(R.plurals.session_banner_rate_limited, seconds, seconds)
            } else {
                stringResource(R.string.session_banner_rate_limit_over)
            } to null
        }
        is SessionBanner.GatewayError -> when {
            banner.code == null -> stringResource(R.string.session_banner_gateway_invalid)
            banner.message != null ->
                stringResource(R.string.session_banner_gateway_error_message, banner.code, banner.message.take(GATEWAY_ERROR_CHARS))
            else -> stringResource(R.string.session_banner_gateway_error, banner.code)
        } to null
        SessionBanner.GatewayUnreachable -> stringResource(R.string.session_banner_gateway_unreachable) to null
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
        SessionBanner.WakeWordUnavailable -> stringResource(R.string.session_banner_wake_word_unavailable) to null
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

/** Whole seconds left until [untilMs], counting down once per second. */
@Composable
private fun rememberSecondsUntil(untilMs: Long): Int {
    fun left() = ((untilMs - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)
    var seconds by remember(untilMs) { mutableIntStateOf(left()) }
    LaunchedEffect(untilMs) {
        while (seconds > 0) {
            delay(1_000)
            seconds = left()
        }
    }
    return seconds
}

/** A Gateway error text can be a whole stack trace; the banner keeps the start. */
private const val GATEWAY_ERROR_CHARS = 160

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

/** Half the height of a one-line message field: a pill until it grows. */
private val MESSAGE_FIELD_RADIUS = 28.dp

/** NoxForge's floating tab bar corner. */
private val BOTTOM_BAR_RADIUS = 32.dp

/** iOS: an 82 pt ring around the 72 pt button. */
private val PULSE_RING_RADIUS = 41.dp
private const val PULSE_MS = 1_200

