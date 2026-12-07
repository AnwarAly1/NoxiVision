package com.noxideus.noxivision.core.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/** A toast's words, action and glyph. Undo toasts stay up 10 s: time to notice a mistake. */
class NoxiToastVisuals(
    override val message: String,
    override val actionLabel: String? = null,
    @DrawableRes val icon: Int = NoxiIcons.CheckCircle,
    override val duration: SnackbarDuration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
) : SnackbarVisuals {
    override val withDismissAction: Boolean = true
}

/** A [SnackbarHost] that draws NoxForge's toast. */
@Composable
fun NoxiSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data -> NoxiToast(data) }
}

/**
 * NoxForge's toast (index.css `.toast`): it floats, so it is the one card with a hairline and a
 * shadow. The glyph in a round surface step, the message, one action pill, close, and a hairline
 * along its foot that counts the time left.
 */
@Composable
fun NoxiToast(data: SnackbarData, modifier: Modifier = Modifier) {
    val visuals = data.visuals
    val icon = (visuals as? NoxiToastVisuals)?.icon ?: NoxiIcons.CheckCircle
    val shape = RoundedCornerShape(Radius.Card)
    val remaining = remember(data) { Animatable(1f) }
    val millis = toastMillis(visuals)
    LaunchedEffect(data, millis) {
        if (millis != null) remaining.animateTo(0f, tween(millis.toInt(), easing = LinearEasing))
    }
    Box(
        modifier = modifier
            .padding(horizontal = Spacing.Gutter, vertical = 8.dp)
            .fillMaxWidth()
            .shadow(TOAST_SHADOW, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(Graphite.Surface)
            .border(1.dp, Graphite.Line, shape)
            .drawBehind {
                if (millis != null) {
                    val y = size.height - HAIRLINE.toPx() / 2
                    drawLine(Graphite.Label3, Offset(0f, y), Offset(size.width * remaining.value, y), HAIRLINE.toPx())
                }
            },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Graphite.Surface2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = Graphite.Label2, modifier = Modifier.size(18.dp))
            }
            Text(
                text = visuals.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Graphite.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            visuals.actionLabel?.let { label ->
                NoxiButton(text = label, onClick = { data.performAction() }, small = true)
            }
            RoundIconButton(
                icon = NoxiIcons.Close,
                contentDescription = stringResource(R.string.noxi_action_dismiss),
                onClick = { data.dismiss() },
                container = Color.Transparent,
                pressedContainer = Graphite.Surface2,
                tint = Graphite.Label2,
                iconSize = 18.dp,
            )
        }
    }
}

/** How long the host keeps [visuals] up, as [SnackbarHost] works it out; null when it stays. */
@Composable
private fun toastMillis(visuals: SnackbarVisuals): Long? {
    val base = when (visuals.duration) {
        SnackbarDuration.Short -> SHORT_MS
        SnackbarDuration.Long -> LONG_MS
        SnackbarDuration.Indefinite -> return null
    }
    val accessibility = LocalAccessibilityManager.current ?: return base
    return accessibility.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = base,
        containsIcons = true,
        containsText = true,
        containsControls = visuals.actionLabel != null,
    )
}

/** [SnackbarHost]'s own durations. */
private const val SHORT_MS = 4_000L
private const val LONG_MS = 10_000L

private val HAIRLINE = 2.dp
private val TOAST_SHADOW = 16.dp
