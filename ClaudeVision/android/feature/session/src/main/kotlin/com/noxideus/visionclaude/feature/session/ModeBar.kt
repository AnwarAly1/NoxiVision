package com.noxideus.visionclaude.feature.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.ui.component.PressDepth
import com.noxideus.visionclaude.core.ui.component.VcChip
import com.noxideus.visionclaude.core.ui.component.rememberPressScale
import com.noxideus.visionclaude.core.ui.icon.iconRes
import com.noxideus.visionclaude.core.ui.icon.uiColor
import com.noxideus.visionclaude.core.ui.theme.Graphite

/**
 * iOS mode selector (ContentView.swift:194-245, PARITY I2): one pill per visible mode in a
 * horizontal row, scrolled so the active one sits in the middle. NoxForge chips: the active
 * mode takes the accent; the others sit on the camera's bar with the glyph in the mode's own
 * colour, which the person chose for it.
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
    val description = stringResource(R.string.session_mode_pill, mode.name)
    val source = remember { MutableInteractionSource() }
    val scale by rememberPressScale(source, PressDepth.SMALL)
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (isActive) Graphite.Accent else Graphite.Bar)
            .clickable(interactionSource = source, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isActive
                contentDescription = description
            }
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painterResource(mode.iconRes),
            contentDescription = null,
            tint = if (isActive) Graphite.OnAccent else mode.uiColor,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = mode.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isActive) Graphite.OnAccent else Graphite.Ink,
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
            VcChip(text = action, onClick = { onAction(action) }, container = Graphite.Bar)
        }
    }
}
