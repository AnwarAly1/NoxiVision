package com.noxideus.visionclaude.feature.session

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.ui.component.RoundIconButton
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.Graphite
import com.noxideus.visionclaude.core.ui.theme.Radius
import kotlinx.coroutines.launch

/**
 * iOS code toast (ContentView.swift:385-435, PARITY D4): the type and value of a code the
 * camera read, with Copy and Send to Claude. After a copy the copy button shows a check until
 * the banner closes 1.5 s later. Shaped as NoxForge's toast: the glyph in a round surface step,
 * the type in sentence case over the value, then the actions.
 */
@Composable
internal fun CodeBanner(
    toast: CodeToast,
    canSend: Boolean,
    onCopied: () -> Unit,
    onSend: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.session_code_clip_label, toast.code.type.label)
    val shape = RoundedCornerShape(Radius.Card)
    Row(
        // A tap on the banner closes it.
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Graphite.Surface)
            .border(1.dp, Graphite.Line, shape)
            .clickable(onClickLabel = stringResource(R.string.session_code_dismiss), onClick = onDismiss)
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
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
            Icon(painterResource(VcIcons.QrCode), contentDescription = null, tint = Graphite.Success, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = toast.code.type.label,
                style = MaterialTheme.typography.labelMedium,
                color = Graphite.Label2,
            )
            Text(
                text = toast.code.value,
                style = MaterialTheme.typography.bodyLarge,
                color = Graphite.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CopyButton(
            copied = toast.copied,
            onCopy = {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, toast.code.value)))
                    onCopied()
                }
            },
        )
        RoundIconButton(
            icon = VcIcons.ArrowUpward,
            contentDescription = stringResource(R.string.session_code_send),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onSend()
            },
            enabled = canSend && !toast.copied,
            size = 40.dp,
            container = Graphite.Accent,
            pressedContainer = Graphite.AccentPressed,
            tint = Graphite.OnAccent,
        )
    }
}

/** Copy, then a check in success until the banner closes; disabled once copied, as on iOS. */
@Composable
private fun CopyButton(copied: Boolean, onCopy: () -> Unit) {
    val description = stringResource(if (copied) R.string.session_code_copied else R.string.session_code_copy)
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (copied) Graphite.Success.copy(alpha = 0.16f) else Graphite.Surface2)
            .clickable(enabled = !copied, role = Role.Button, onClick = onCopy)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (copied) VcIcons.Check else VcIcons.ContentCopy),
            contentDescription = null,
            tint = if (copied) Graphite.Success else Graphite.Ink,
            modifier = Modifier.size(18.dp),
        )
    }
}
