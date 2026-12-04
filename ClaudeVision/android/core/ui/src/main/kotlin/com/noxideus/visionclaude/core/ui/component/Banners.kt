package com.noxideus.visionclaude.core.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.ui.R
import com.noxideus.visionclaude.core.ui.icon.VcIcons

/** Red error banner with a dismiss button and an optional action (PARITY B10). */
@Composable
fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(VcIcons.Error), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (actionLabel != null && onAction != null) {
                    TextButton(onClick = onAction) { Text(actionLabel) }
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(painterResource(VcIcons.Close), contentDescription = stringResource(R.string.vc_action_dismiss))
            }
        }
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
    AlertDialog(
        onDismissRequest = onNotNow,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.vc_action_continue)) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.vc_action_not_now)) } },
    )
}
