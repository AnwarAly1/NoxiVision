package com.noxideus.noxivision.feature.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.ui.component.NoxiChip
import com.noxideus.noxivision.core.ui.component.PressDepth
import com.noxideus.noxivision.core.ui.component.rememberPressScale
import com.noxideus.noxivision.core.ui.theme.Graphite
import kotlinx.coroutines.flow.first

/**
 * The mode wheel (android/design/DESIGN.md §9; iOS mode selector, PARITY I2 Δ): the modes as
 * words in a row, as a camera app lists its modes, the active one on a tinted thumb and scrolled
 * to the middle. The thumb lands on the new mode; it does not slide. The row can scroll any mode,
 * the first and the last too, to the centre.
 */
@Composable
internal fun ModeWheel(
    modes: List<VisionMode>,
    active: VisionMode,
    onSelect: (VisionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(active.id, modes) {
        val index = modes.indexOfFirst { it.id == active.id }
        if (index < 0) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
        snapshotFlow { listState.layoutInfo.visibleItemsInfo }.first { items -> items.any { it.index == index } }
        // The first time the wheel opens on its mode; after that it moves there.
        listState.centre(index, animate = placed)
        placed = true
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        LazyRow(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            // Half the width on each side, so the first and the last mode can sit in the middle too.
            contentPadding = PaddingValues(horizontal = maxWidth / 2 - WHEEL_EDGE_ALLOWANCE),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(modes, key = { it.id }) { mode ->
                WheelItem(mode, isActive = mode.id == active.id, onClick = { onSelect(mode) })
            }
        }
    }
}

/** Scrolls item [index] to the middle of the row. */
private suspend fun LazyListState.centre(index: Int, animate: Boolean) {
    val layout = layoutInfo
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val viewportCentre = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    val distance = (item.offset + item.size / 2 - viewportCentre).toFloat()
    if (animate) animateScrollBy(distance) else scrollBy(distance)
}

@Composable
private fun WheelItem(mode: VisionMode, isActive: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.session_mode_pill, mode.name)
    val source = remember { MutableInteractionSource() }
    val scale by rememberPressScale(source, PressDepth.SMALL)
    // A 48 dp target around a 40 dp pill.
    Box(
        modifier = Modifier
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isActive
                contentDescription = description
            }
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = mode.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isActive) Graphite.Ink else Graphite.Label2,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .then(
                    if (isActive) {
                        Modifier
                            .background(Graphite.AccentSoft)
                            .border(1.dp, Graphite.AccentLine, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .heightIn(min = 40.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/**
 * iOS quick actions (ContentView.swift:249-292, PARITY I3): the active mode's suggestions, on the
 * camera's bar. They show while the conversation is empty, and for a while after a mode change.
 */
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
            NoxiChip(text = action, onClick = { onAction(action) }, container = Graphite.Bar)
        }
    }
}

/** How far an item may stick out past the half-width padding: about half the shortest mode. */
private val WHEEL_EDGE_ALLOWANCE = 32.dp
