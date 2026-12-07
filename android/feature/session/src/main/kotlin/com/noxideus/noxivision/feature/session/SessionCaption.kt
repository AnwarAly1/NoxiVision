package com.noxideus.noxivision.feature.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.ui.component.StatusDot
import com.noxideus.noxivision.core.ui.component.color
import com.noxideus.noxivision.core.ui.component.connectionDetail
import com.noxideus.noxivision.core.ui.component.connectionHeadline
import com.noxideus.noxivision.core.ui.component.label
import com.noxideus.noxivision.core.ui.component.statusColor
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/**
 * The status capsule (android/design/DESIGN.md §9): one word with its dot, top left over the
 * camera. While the connection is down it says so; once it is up, it says what Claude is doing.
 * It replaces iOS's two pills (PARITY A6 Δ, L2 Δ). A tap opens Settings.
 */
@Composable
internal fun StatusCapsule(state: SessionUiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val connected = state.connection == ConnectionState.Connected
    val (dot, text) = when {
        !state.configured -> Graphite.Label3 to stringResource(R.string.session_status_not_set_up)
        connected -> state.turn.color() to state.turn.label()
        else -> state.connection.statusColor() to connectionHeadline(state.connection)
    }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Graphite.Bar)
            .clickable(onClickLabel = stringResource(R.string.session_action_open_settings), role = SemanticsRole.Button, onClick = onClick)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 44.dp)
            .padding(start = 14.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(dot)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Graphite.Ink, maxLines = 1)
    }
}

/** What the caption shows, most urgent first. */
internal sealed interface CaptionContent {
    /** The words heard so far (PARITY E5). */
    data class Listening(val words: String) : CaptionContent

    /** A reply is on its way: the question, and the server's hint when it sent one (PARITY B5). */
    data class Thinking(val question: String?, val hint: String?) : CaptionContent

    /** The last exchange: the question in one line, the answer under it (PARITY B7 Δ). */
    data class Exchange(val question: String?, val answer: TranscriptEntry?) : CaptionContent

    /** Not connected: why, and where to (PARITY A7); the capsule says the state itself. */
    data class Connection(val state: ConnectionState, val host: String?) : CaptionContent

    /** Wake mode between conversations (Phase 8). */
    data class Wake(val hint: WakeHint) : CaptionContent
}

internal fun captionContent(state: SessionUiState): CaptionContent? {
    state.liveTranscript?.let { return CaptionContent.Listening(it) }
    val connected = state.connection == ConnectionState.Connected
    if (!connected && state.configured) return CaptionContent.Connection(state.connection, state.host)
    val lastQuestion = state.transcript.lastOrNull { it.role == Role.USER }?.text
    if (state.awaitingReply || state.thinking != null) return CaptionContent.Thinking(lastQuestion, state.thinking)
    val last = state.transcript.lastOrNull()
    if (last != null) {
        val answer = last.takeIf { it.role == Role.ASSISTANT }
        val question = if (answer != null) state.transcript.dropLast(1).lastOrNull { it.role == Role.USER }?.text else last.text
        return CaptionContent.Exchange(question, answer)
    }
    return state.wakeHint?.let { CaptionContent.Wake(it) }
}

/**
 * The caption: over the camera, above the deck, on the bar colour so it reads over any picture.
 * A tap opens the whole conversation when there is one.
 */
@Composable
internal fun SessionCaption(content: CaptionContent, onOpenConversation: () -> Unit, modifier: Modifier = Modifier) {
    val opens = content is CaptionContent.Exchange || content is CaptionContent.Thinking
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(Graphite.Bar)
            .then(
                if (opens) {
                    Modifier.clickable(onClickLabel = stringResource(R.string.session_caption_open), onClick = onOpenConversation)
                } else {
                    Modifier
                },
            )
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (content) {
            is CaptionContent.Listening -> {
                CaptionHeader(stringResource(R.string.session_caption_listening), icon = NoxiIcons.GraphicEq, iconTint = Graphite.Danger)
                Text(
                    text = content.words.ifBlank { "…" },
                    style = MaterialTheme.typography.titleMedium,
                    color = Graphite.Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            is CaptionContent.Thinking -> {
                content.question?.let { CaptionHeader(stringResource(R.string.session_caption_you, it), trailing = NoxiIcons.Forum) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(
                        color = Graphite.Label2,
                        trackColor = Graphite.Label4,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = content.hint ?: stringResource(R.string.session_caption_thinking),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Graphite.Label2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            is CaptionContent.Exchange -> {
                content.question?.let { CaptionHeader(stringResource(R.string.session_caption_you, it), trailing = NoxiIcons.Forum) }
                content.answer?.let { answer ->
                    Text(
                        text = answer.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Graphite.Ink,
                        maxLines = CAPTION_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (answer.toolNames.isNotEmpty()) ToolBadges(answer.toolNames)
                }
            }
            is CaptionContent.Connection -> {
                // The capsule already says the state; the caption says why, and where to.
                connectionDetail(content.state)?.let {
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = Graphite.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                content.host?.let {
                    Text(
                        text = stringResource(R.string.session_server, it),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Graphite.Label3,
                    )
                }
            }
            is CaptionContent.Wake -> {
                val (title, body) = when (content.hint) {
                    WakeHint.LISTENING -> R.string.session_wake_title to R.string.session_wake_body
                    WakeHint.MIC_NEEDED -> R.string.session_wake_mic_title to R.string.session_wake_mic_body
                    WakeHint.HEY_META -> R.string.session_hey_meta_title to R.string.session_hey_meta_body
                    WakeHint.TAP -> R.string.session_rest_title to R.string.session_rest_body
                }
                val icon = when (content.hint) {
                    WakeHint.LISTENING -> NoxiIcons.GraphicEq
                    WakeHint.MIC_NEEDED -> NoxiIcons.MicOff
                    WakeHint.HEY_META -> NoxiIcons.Eyeglasses
                    WakeHint.TAP -> NoxiIcons.Mic
                }
                CaptionHeader(
                    stringResource(title),
                    icon = icon,
                    iconTint = if (content.hint == WakeHint.MIC_NEEDED) Graphite.Label2 else Graphite.Accent,
                    strong = true,
                )
                Text(text = stringResource(body), style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
            }
        }
    }
}

/** The caption's first line: what it is about, in caption type, with an optional glyph each side. */
@Composable
private fun CaptionHeader(
    text: String,
    icon: Int? = null,
    iconTint: Color = Graphite.Label3,
    trailing: Int? = null,
    strong: Boolean = false,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp)) }
        Text(
            text = text,
            style = if (strong) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            color = if (strong) Graphite.Ink else Graphite.Label3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.let { Icon(painterResource(it), contentDescription = null, tint = Graphite.Label3, modifier = Modifier.size(16.dp)) }
    }
}

/** The answer's first four lines are enough to know what it said; the sheet has the rest. */
private const val CAPTION_LINES = 4
