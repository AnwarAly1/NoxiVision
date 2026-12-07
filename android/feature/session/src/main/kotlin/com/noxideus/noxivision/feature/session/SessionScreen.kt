package com.noxideus.noxivision.feature.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.SttError
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.ErrorBanner
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiLogo
import com.noxideus.noxivision.core.ui.component.RoundIconButton
import com.noxideus.noxivision.core.ui.component.frameErrorText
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
                onOpenGlassesUpdate = viewModel::openGlassesUpdate,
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
    val onOpenGlassesUpdate: (FrameError) -> Unit,
)

@Composable
internal fun SessionContent(state: SessionUiState, draft: String, actions: SessionActions) {
    val haptics = LocalHapticFeedback.current

    // iOS shows the active mode's quick actions for 4 s after a mode change (PARITY I3); here after a wheel tap.
    var quickActionTaps by remember { mutableIntStateOf(0) }
    var recentModeChange by remember { mutableStateOf(false) }
    LaunchedEffect(quickActionTaps) {
        if (quickActionTaps == 0) return@LaunchedEffect
        recentModeChange = true
        delay(QUICK_ACTIONS_MS)
        recentModeChange = false
    }

    // iOS buzzes on every code the camera reads (CameraManager.swift:218, PARITY D2).
    var codesFelt by rememberSaveable { mutableIntStateOf(state.codesRead) }
    LaunchedEffect(state.codesRead) {
        if (state.codesRead != codesFelt) {
            codesFelt = state.codesRead
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    }

    // The conversation sheet, and whether it opened to type.
    var conversationOpen by rememberSaveable { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }

    val setup = state.mainButton == MainButton.SETUP
    val onCamera = state.showCameraPreview || state.showGlassesPreview
    val connected = state.connection == ConnectionState.Connected
    val idle = connected && state.liveTranscript == null && !state.awaitingReply && state.thinking == null
    val quickActionsShown = state.activeMode.quickActions.isNotEmpty() &&
        (recentModeChange || (idle && state.transcript.isEmpty()))

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusCapsule(state, onClick = actions.onOpenSettings)
            Spacer(Modifier.weight(1f))
            RoundIconButton(
                icon = NoxiIcons.Settings,
                contentDescription = stringResource(R.string.session_open_settings),
                onClick = actions.onOpenSettings,
                container = if (onCamera) Graphite.Bar else Graphite.Surface2,
                pressedContainer = Graphite.Surface3,
            )
        }

        AnimatedVisibility(visible = state.banner != null) {
            state.banner?.let { banner ->
                SessionBannerView(banner, actions, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp))
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            when {
                setup -> EmptyState { WelcomeContent(actions) }
                connected && state.cameraNotice != null -> EmptyState { CameraNoticeContent(state.cameraNotice, actions) }
            }
        }

        if (!setup) {
            Column(
                modifier = Modifier.padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedVisibility(visible = state.codeToast != null) {
                    state.codeToast?.let { toast ->
                        CodeBanner(
                            toast = toast,
                            canSend = state.canSendCode,
                            onCopied = actions.onCodeCopied,
                            onSend = actions.onSendCode,
                            onDismiss = actions.onDismissCode,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = quickActionsShown,
                    enter = fadeIn(tween(QUICK_ACTIONS_FADE_IN_MS)),
                    exit = fadeOut(tween(QUICK_ACTIONS_FADE_OUT_MS)),
                ) {
                    QuickActionBar(
                        mode = state.activeMode,
                        onAction = { action ->
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            actions.onQuickAction(action)
                        },
                    )
                }
                captionContent(state)?.let { content ->
                    SessionCaption(
                        content = content,
                        onOpenConversation = {
                            typing = false
                            conversationOpen = true
                        },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            SessionDeck(
                modes = state.modes,
                activeMode = state.activeMode,
                onSelectMode = { mode ->
                    if (mode.id != state.activeMode.id) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        actions.onSelectMode(mode.id)
                    }
                    quickActionTaps++
                },
                mainButton = state.mainButton,
                micAvailable = state.micAvailable,
                source = state.source,
                sourceStatus = state.frameStatus,
                onType = {
                    typing = true
                    conversationOpen = true
                },
                onToggleSource = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    actions.onToggleSource()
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
                        MainButton.TALK, MainButton.LISTENING, MainButton.SPEAKING -> actions.onMicTap()
                        MainButton.CANCEL -> actions.onCancelReply()
                    }
                },
                onHoldStart = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    actions.onHoldStart()
                },
                onHoldEnd = {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                    actions.onHoldEnd()
                },
            )
        }
    }

    if (conversationOpen) {
        ConversationSheet(
            entries = state.transcript,
            draft = draft,
            onDraftChange = actions.onDraftChange,
            sendEnabled = !state.awaitingReply,
            onSend = actions.onSend,
            onNewConversation = actions.onReset,
            focusInput = typing,
            onDismiss = {
                conversationOpen = false
                typing = false
            },
        )
    }
}

/** An empty state in the middle of the screen: on a card over the camera, plain on the ground. */
@Composable
private fun EmptyState(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .clip(RoundedCornerShape(Radius.Card))
            .background(Graphite.Bar)
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
    }
}

/** Not set up: the logo, what the app needs, one action (DESIGN.md §9, empty state). */
@Composable
private fun WelcomeContent(actions: SessionActions) {
    NoxiLogo(width = 176.dp, modifier = Modifier.padding(bottom = 4.dp))
    Text(
        text = stringResource(R.string.session_welcome_title),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(R.string.session_welcome_body),
        style = MaterialTheme.typography.bodyLarge,
        color = Graphite.Label2,
        textAlign = TextAlign.Center,
    )
    NoxiButton(
        stringResource(R.string.session_action_open_settings),
        onClick = actions.onOpenSettings,
        style = ButtonStyle.PRIMARY,
        modifier = Modifier.padding(top = 8.dp),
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
                NoticeAction.UPDATE_IN_META_AI -> NoxiButton(
                    stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_update_in_meta_ai),
                    onClick = { actions.onOpenGlassesUpdate(notice.error) },
                    style = ButtonStyle.PRIMARY,
                    small = true,
                )
                null -> Unit
            }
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
        SessionBanner.MapsUnavailable -> stringResource(R.string.session_banner_maps_unavailable) to null
        SessionBanner.DirectionsBlocked -> stringResource(R.string.session_banner_directions_blocked) to openSettings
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

/** iOS quick actions: visible 4 s, fading in over 0.2 s and out over 0.5 s. */
private const val QUICK_ACTIONS_MS = 4_000L
private const val QUICK_ACTIONS_FADE_IN_MS = 200
private const val QUICK_ACTIONS_FADE_OUT_MS = 500
