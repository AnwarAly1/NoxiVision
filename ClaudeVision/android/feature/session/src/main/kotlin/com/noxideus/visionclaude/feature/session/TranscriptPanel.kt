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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxideus.visionclaude.core.model.Role
import com.noxideus.visionclaude.core.model.TranscriptEntry
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.StatusColors

/**
 * The conversation (iOS TranscriptView, PARITY B7): user bubbles on the right,
 * Claude on the left, newest at the bottom. Reply edits change a bubble in place.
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
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.3f)),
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
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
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
                .background(if (isUser) StatusColors.Blue.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.1f))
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
                        tint = StatusColors.Blue,
                        modifier = Modifier.size(11.dp),
                    )
                }
                Text(
                    text = stringResource(if (isUser) R.string.session_role_you else R.string.session_role_claude).uppercase(),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUser) StatusColors.Blue else StatusColors.Amber,
                )
            }
            SelectionContainer {
                Text(
                    text = entry.text,
                    fontSize = 14.sp,
                    color = Color.White,
                    textAlign = if (isUser) TextAlign.End else TextAlign.Start,
                )
            }
            if (entry.notSent) {
                Text(
                    text = stringResource(R.string.session_not_sent),
                    fontSize = 11.sp,
                    color = StatusColors.Red,
                )
            }
        }
    }
}
