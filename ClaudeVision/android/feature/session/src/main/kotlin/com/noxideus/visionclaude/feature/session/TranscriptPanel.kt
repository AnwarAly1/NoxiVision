package com.noxideus.visionclaude.feature.session

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.model.Role
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.Graphite
import com.noxideus.visionclaude.core.ui.theme.Radius

/**
 * The conversation (iOS TranscriptView, PARITY B7): user bubbles on the right,
 * Claude on the left, newest at the bottom. Reply edits change a bubble in place.
 * NoxForge: one bar over the camera, bubbles as surface steps (yours one step higher),
 * names in sentence case.
 */
@Composable
internal fun TranscriptPanel(entries: List<TranscriptEntry>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    // Reversed layout keeps the newest bubble anchored at the bottom, also while an edit grows it.
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = modifier
            .clip(RoundedCornerShape(Radius.Card))
            .background(Graphite.Bar),
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        items(entries.asReversed(), key = { "${it.role}:${it.id}" }) { MessageBubble(it) }
    }
}

@Composable
private fun MessageBubble(entry: TranscriptEntry) {
    val isUser = entry.role == Role.USER
    val shape = if (isUser) {
        RoundedCornerShape(topStart = Radius.Md, topEnd = Radius.Md, bottomStart = Radius.Md, bottomEnd = Radius.Xs)
    } else {
        RoundedCornerShape(topStart = Radius.Md, topEnd = Radius.Md, bottomStart = Radius.Xs, bottomEnd = Radius.Md)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier
                .padding(start = if (isUser) 60.dp else 0.dp, end = if (isUser) 0.dp else 60.dp)
                .clip(shape)
                .background(if (isUser) Graphite.Surface3 else Graphite.Surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // Not on iOS: shows that Claude got a camera frame with this message.
                if (entry.withImage) {
                    Icon(
                        painter = painterResource(VcIcons.PhotoCamera),
                        contentDescription = stringResource(R.string.session_with_image),
                        tint = Graphite.Label2,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = stringResource(if (isUser) R.string.session_role_you else R.string.session_role_claude),
                    style = MaterialTheme.typography.labelMedium,
                    color = Graphite.Label2,
                )
            }
            SelectionContainer {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Graphite.Ink,
                    textAlign = if (isUser) TextAlign.End else TextAlign.Start,
                )
            }
            if (entry.notSent) {
                Text(
                    text = stringResource(R.string.session_not_sent),
                    style = MaterialTheme.typography.labelMedium,
                    color = Graphite.Danger,
                )
            }
            if (entry.toolNames.isNotEmpty()) ToolBadges(entry.toolNames)
        }
    }
}

/** iOS TranscriptView (PARITY B8): a wrench, the first two tool names, then "+N" for the rest. */
@Composable
private fun ToolBadges(names: List<String>) {
    val shown = names.take(SHOWN_TOOLS)
    val more = names.size - shown.size
    val description = stringResource(R.string.session_tools_used, names.joinToString())
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(VcIcons.Tool),
            contentDescription = null,
            tint = Graphite.AccentText,
            modifier = Modifier.size(12.dp),
        )
        shown.forEach { name ->
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                color = Graphite.AccentText,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.Xs))
                    .background(Graphite.AccentSoft)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (more > 0) {
            Text(text = "+$more", style = MaterialTheme.typography.labelSmall, color = Graphite.Label3)
        }
    }
}

private const val SHOWN_TOOLS = 2
