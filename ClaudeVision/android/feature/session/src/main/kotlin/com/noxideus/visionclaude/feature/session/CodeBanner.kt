package com.noxideus.visionclaude.feature.session

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.StatusColors
import kotlinx.coroutines.launch

/**
 * iOS code toast (ContentView.swift:385-435, PARITY D4): the type and value of a code the
 * camera read, with Copy and Send to Claude. After a copy the copy button shows a check until
 * the banner closes 1.5 s later.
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
    val shape = RoundedCornerShape(14.dp)
    Surface(
        // A tap on the banner closes it.
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = stringResource(R.string.session_code_dismiss), onClick = onDismiss),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, StatusColors.Green.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painter = painterResource(VcIcons.QrCode),
                contentDescription = null,
                tint = StatusColors.Green,
                modifier = Modifier.size(20.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = toast.code.type.label.uppercase(),
                    color = StatusColors.Green.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = toast.code.value,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, toast.code.value)))
                        onCopied()
                    }
                },
                enabled = !toast.copied,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.15f),
                    contentColor = Color.White.copy(alpha = 0.7f),
                    disabledContainerColor = StatusColors.Green.copy(alpha = 0.25f),
                    disabledContentColor = StatusColors.Green,
                ),
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    painter = painterResource(if (toast.copied) VcIcons.Check else VcIcons.ContentCopy),
                    contentDescription = stringResource(if (toast.copied) R.string.session_code_copied else R.string.session_code_copy),
                    modifier = Modifier.size(18.dp),
                )
            }
            FilledIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onSend()
                },
                enabled = canSend && !toast.copied,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = StatusColors.Green,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = Color.White.copy(alpha = 0.3f),
                ),
            ) {
                Icon(
                    painter = painterResource(VcIcons.ArrowCircleUp),
                    contentDescription = stringResource(R.string.session_code_send),
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}
