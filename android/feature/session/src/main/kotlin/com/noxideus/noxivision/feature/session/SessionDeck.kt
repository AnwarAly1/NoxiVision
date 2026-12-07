package com.noxideus.noxivision.feature.session

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.ui.component.PressDepth
import com.noxideus.noxivision.core.ui.component.RoundIconButton
import com.noxideus.noxivision.core.ui.component.rememberPressScale
import com.noxideus.noxivision.core.ui.component.statusColor
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import kotlinx.coroutines.launch

/**
 * The deck (android/design/DESIGN.md §9): the camera's own band at the bottom, opaque on the
 * ground, where every control lives. The mode wheel, then the shutter between Type and the camera source.
 * It reaches under the navigation bar, so the band meets the screen's edge.
 */
@Composable
internal fun SessionDeck(
    modes: List<VisionMode>,
    activeMode: VisionMode,
    onSelectMode: (VisionMode) -> Unit,
    mainButton: MainButton,
    micAvailable: Boolean,
    source: FrameSourceType,
    sourceStatus: FrameSourceStatus,
    onType: () -> Unit,
    onToggleSource: () -> Unit,
    onMainButton: (MainButton) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Graphite.Ground)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (modes.size > 1) ModeWheel(modes = modes, active = activeMode, onSelect = onSelectMode)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                SideButton(icon = NoxiIcons.Keyboard, contentDescription = stringResource(R.string.session_type), onClick = onType)
            }
            Shutter(mainButton, micAvailable, onMainButton, onHoldStart, onHoldEnd)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                val glasses = source == FrameSourceType.GLASSES
                SideButton(
                    icon = if (glasses) NoxiIcons.Eyeglasses else NoxiIcons.Smartphone,
                    contentDescription = stringResource(if (glasses) R.string.session_source_glasses else R.string.session_source_phone),
                    onClickLabel = stringResource(if (glasses) R.string.session_source_use_phone else R.string.session_source_use_glasses),
                    onClick = onToggleSource,
                    // The source's own state, where it is not simply working (iOS: the icon's colour, PARITY C8).
                    badge = sourceStatus.takeIf { it is FrameSourceStatus.Connecting || it is FrameSourceStatus.Error }?.statusColor(),
                )
            }
        }
    }
}

/** A 52 dp round button beside the shutter, with an optional status dot on its shoulder. */
@Composable
private fun SideButton(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    onClickLabel: String? = null,
    badge: Color? = null,
) {
    Box {
        RoundIconButton(
            icon = icon,
            contentDescription = contentDescription,
            onClick = onClick,
            onClickLabel = onClickLabel,
            size = 52.dp,
            iconSize = 24.dp,
        )
        if (badge != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Graphite.Ground)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(badge),
            )
        }
    }
}

/**
 * The shutter (iOS mic button, PARITY L3 Δ): a 3 dp ring around a 64 dp disc that says what a tap
 * does. The accent to start something (talk, connect, retry), danger with one growing ring while
 * the microphone is live, a surface step with Stop or a spinner while Claude speaks or is awaited.
 * A tap does what it says; holding it while connected talks until release (PARITY E3).
 */
@Composable
private fun Shutter(
    button: MainButton,
    micAvailable: Boolean,
    onClick: (MainButton) -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val disc = when (button) {
        MainButton.TALK, MainButton.SETUP, MainButton.CONNECT, MainButton.RETRY -> Graphite.Accent
        MainButton.LISTENING -> Graphite.Danger
        MainButton.SPEAKING, MainButton.CANCEL, MainButton.CONNECTING -> Graphite.Surface3
    }
    val content = if (disc == Graphite.Surface3) Graphite.Ink else Graphite.OnAccent
    val ring = if (button == MainButton.LISTENING) Graphite.Danger else Graphite.Ink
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
    val presses = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    val scale by rememberPressScale(presses, PressDepth.SMALL)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(SHUTTER_SIZE)) {
        if (button == MainButton.LISTENING) PulseRing(Graphite.Danger)
        Box(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .size(SHUTTER_SIZE)
                .border(SHUTTER_RING, ring, CircleShape)
                .padding(SHUTTER_RING + SHUTTER_GAP)
                .clip(CircleShape)
                .background(disc)
                .pointerInput(Unit) {
                    var holding = false
                    detectTapGestures(
                        onPress = { offset ->
                            val press = PressInteraction.Press(offset)
                            scope.launch { presses.emit(press) }
                            tryAwaitRelease()
                            scope.launch { presses.emit(PressInteraction.Release(press)) }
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
                    trackColor = Graphite.Label4,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(28.dp),
                )
                MainButton.SPEAKING -> Box(
                    Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(content),
                )
                else -> Icon(
                    painter = painterResource(
                        when (button) {
                            MainButton.SETUP -> NoxiIcons.Settings
                            MainButton.CONNECT -> NoxiIcons.Power
                            MainButton.RETRY -> NoxiIcons.Sync
                            MainButton.LISTENING -> NoxiIcons.MicFilled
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

/** iOS: one ring that grows by 15 % and fades out every 1.2 s while listening. */
@Composable
private fun PulseRing(color: Color) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS, easing = LinearOutSlowInEasing), RepeatMode.Restart),
        label = "pulse",
    )
    Canvas(Modifier.size(SHUTTER_SIZE)) {
        drawCircle(
            color = color.copy(alpha = 0.3f * (1f - progress)),
            radius = (SHUTTER_SIZE / 2).toPx() * (1f + 0.15f * progress),
            style = Stroke(width = 3.dp.toPx()),
        )
    }
}

private val SHUTTER_SIZE = 80.dp
private val SHUTTER_RING = 3.dp

/** Between the ring and the disc: 80 − 2 × (3 + 5) leaves the 64 dp disc. */
private val SHUTTER_GAP = 5.dp
private const val PULSE_MS = 1_200
