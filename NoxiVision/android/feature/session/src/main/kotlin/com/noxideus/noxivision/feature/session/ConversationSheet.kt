package com.noxideus.noxivision.feature.session

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.ui.component.NoxiSheet
import com.noxideus.noxivision.core.ui.component.RoundIconButton
import com.noxideus.noxivision.core.ui.component.fieldColors
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite

/**
 * The conversation, as a sheet over the camera (android/design/DESIGN.md §9): every message,
 * newest at the foot, the field to type (PARITY B1), and New conversation (PARITY L4 Δ: iOS's
 * Reset, moved here so it is never one stray tap away). [focusInput] opens it ready to type.
 */
@Composable
internal fun ConversationSheet(
    entries: List<TranscriptEntry>,
    draft: String,
    onDraftChange: (String) -> Unit,
    sendEnabled: Boolean,
    onSend: () -> Unit,
    onNewConversation: () -> Unit,
    focusInput: Boolean,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    NoxiSheet(onDismissRequest = onDismiss) { closer ->
        Column(Modifier.fillMaxHeight(SHEET_HEIGHT)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.session_conversation_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                RoundIconButton(
                    icon = NoxiIcons.EditSquare,
                    contentDescription = stringResource(R.string.session_new_conversation),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onNewConversation()
                    },
                    enabled = entries.isNotEmpty(),
                )
                RoundIconButton(
                    icon = NoxiIcons.Close,
                    contentDescription = stringResource(R.string.session_conversation_close),
                    onClick = { closer.close {} },
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (entries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.session_conversation_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Graphite.Label3,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 40.dp),
                    )
                } else {
                    // Fills the space, so the newest message rests on the field, as in a chat.
                    ConversationList(entries = entries, modifier = Modifier.fillMaxSize())
                }
            }
            MessageInput(
                draft = draft,
                onDraftChange = onDraftChange,
                sendEnabled = sendEnabled,
                onSend = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onSend()
                },
                focusInput = focusInput,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            )
        }
    }
}

/** PARITY B1: one to four lines, a send button once there is text, Enter sends. */
@Composable
private fun MessageInput(
    draft: String,
    onDraftChange: (String) -> Unit,
    sendEnabled: Boolean,
    onSend: () -> Unit,
    focusInput: Boolean,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusInput) { if (focusInput) focus.requestFocus() }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FIELD_RADIUS),
        color = Graphite.Surface2,
        border = if (focused) BorderStroke(1.5.dp, Graphite.Ink) else null,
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
                    .focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge,
                placeholder = { Text(stringResource(R.string.session_input_placeholder), style = MaterialTheme.typography.bodyLarge) },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (sendEnabled && draft.isNotBlank()) onSend() }),
                interactionSource = interactions,
                colors = fieldColors(Color.Transparent),
            )
            AnimatedVisibility(visible = draft.isNotBlank(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                RoundIconButton(
                    icon = NoxiIcons.ArrowUpward,
                    contentDescription = stringResource(R.string.session_action_send),
                    onClick = onSend,
                    enabled = sendEnabled,
                    container = Graphite.Accent,
                    pressedContainer = Graphite.AccentPressed,
                    tint = Graphite.OnAccent,
                )
            }
        }
    }
}

/** Most of the screen, with the camera still showing above it. */
private const val SHEET_HEIGHT = 0.88f

/** Half a one-line field's height: a pill until it grows. */
private val FIELD_RADIUS = 28.dp
