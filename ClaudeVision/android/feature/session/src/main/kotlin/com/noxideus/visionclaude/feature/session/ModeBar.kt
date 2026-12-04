package com.noxideus.visionclaude.feature.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.ui.icon.iconRes
import com.noxideus.visionclaude.core.ui.icon.uiColor

/**
 * iOS mode selector (ContentView.swift:194-245, PARITY I2): one pill per visible mode in a
 * horizontal row; the active one is filled with its color and scrolled to the middle.
 */
@Composable
internal fun ModeSelector(
    modes: List<VisionMode>,
    active: VisionMode,
    onSelect: (VisionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(active.id, modes) {
        val index = modes.indexOfFirst { it.id == active.id }
        if (index < 0) return@LaunchedEffect
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) {
            listState.animateScrollToItem(index)
        } else {
            // iOS `scrollTo(id, anchor: .center)`.
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            listState.animateScrollBy((item.offset + item.size / 2 - viewportCenter).toFloat())
        }
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(modes, key = { it.id }) { mode ->
            ModePill(mode, isActive = mode.id == active.id, onClick = { onSelect(mode) })
        }
    }
}

@Composable
private fun ModePill(mode: VisionMode, isActive: Boolean, onClick: () -> Unit) {
    val color = mode.uiColor
    val description = stringResource(R.string.session_mode_pill, mode.name)
    Row(
        modifier = Modifier
            .then(if (isActive) Modifier.shadow(6.dp, CircleShape, ambientColor = color, spotColor = color) else Modifier)
            .clip(CircleShape)
            .background(if (isActive) color.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.1f))
            .then(if (isActive) Modifier.border(BorderStroke(1.5.dp, color), CircleShape) else Modifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isActive
                contentDescription = description
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val content = if (isActive) Color.White else Color.White.copy(alpha = 0.75f)
        Icon(painterResource(mode.iconRes), contentDescription = null, tint = content, modifier = Modifier.size(13.dp))
        Text(
            text = mode.name,
            color = content,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** iOS quick actions (ContentView.swift:249-292, PARITY I3): shown for a while after a mode change. */
@Composable
internal fun QuickActionBar(
    mode: VisionMode,
    onAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(mode.quickActions) { action ->
            Surface(
                onClick = { onAction(action) },
                shape = CircleShape,
                color = mode.uiColor.copy(alpha = 0.3f),
                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.15f)),
            ) {
                Text(
                    text = action,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
