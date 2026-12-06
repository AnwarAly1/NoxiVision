package com.noxideus.noxivision.core.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/**
 * An error, shaped as NoxForge's toast (PARITY B10): the glyph in a round surface step, the
 * message, an optional action pill and a close button. It floats, so it is the one card with a
 * hairline around it.
 */
@Composable
fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Radius.Card)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Graphite.Surface)
            .border(1.dp, Graphite.Line, shape)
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
            Icon(painterResource(NoxiIcons.Error), contentDescription = null, tint = Graphite.Danger, modifier = Modifier.size(18.dp))
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Graphite.Ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            NoxiButton(text = actionLabel, onClick = onAction, small = true)
        }
        RoundIconButton(
            icon = NoxiIcons.Close,
            contentDescription = stringResource(R.string.noxi_action_dismiss),
            onClick = onDismiss,
            container = Color.Transparent,
            pressedContainer = Graphite.Surface2,
            tint = Graphite.Label2,
            iconSize = 18.dp,
        )
    }
}

/** Explains why a permission is needed before the system prompt (ARCHITECTURE.md §9). */
@Composable
fun PermissionRationaleDialog(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    onContinue: () -> Unit,
    onNotNow: () -> Unit,
) {
    NoxiDialog(onDismissRequest = onNotNow, title = title, icon = icon, body = body) {
        NoxiButton(
            text = stringResource(R.string.noxi_action_continue),
            onClick = onContinue,
            style = ButtonStyle.PRIMARY,
            modifier = Modifier.fillMaxWidth(),
        )
        NoxiButton(
            text = stringResource(R.string.noxi_action_not_now),
            onClick = onNotNow,
            style = ButtonStyle.GHOST,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
