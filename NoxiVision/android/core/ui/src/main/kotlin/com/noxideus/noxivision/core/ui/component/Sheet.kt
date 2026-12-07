package com.noxideus.noxivision.core.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius
import kotlinx.coroutines.launch

/** What a sheet's content can do: close the sheet with its slide, then run [then]. */
fun interface SheetCloser {
    fun close(then: () -> Unit)
}

/**
 * A NoxForge sheet (android/design/DESIGN.md §9): the elevated ground, top corners 22, a grabber,
 * the title at 20 / 600, then the content. It rises over the page with a scrim, and a swipe down,
 * a tap outside or Back closes it. [content] gets a [SheetCloser] so a choice can slide it away
 * before acting; a sheet never opens another sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoxiSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.(SheetCloser) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val closer = SheetCloser { then ->
        scope.launch { state.hide() }.invokeOnCompletion {
            if (!state.isVisible) {
                onDismissRequest()
                then()
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = state,
        shape = RoundedCornerShape(topStart = Radius.Card, topEnd = Radius.Card),
        containerColor = Graphite.Elevated,
        contentColor = Graphite.Ink,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = SCRIM_ALPHA),
        dragHandle = { Grabber() },
    ) {
        title?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)
                    .semantics { heading() },
            )
        }
        content(closer)
    }
}

/** The sheet's handle: 36 × 5 dp in label 4, as iOS draws it. */
@Composable
private fun Grabber() {
    Box(
        Modifier
            .padding(top = 8.dp, bottom = 8.dp)
            .size(width = 36.dp, height = 5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Graphite.Label4),
    )
}

/**
 * A single choice in a sheet: one grouped card of rows, the current one checked, a tap picks and
 * closes. [footer] says what the choice does; it scrolls with the rows when they are many.
 */
@Composable
fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    onDismissRequest: () -> Unit,
    footer: String? = null,
    trailing: (@Composable RowScope.(T) -> Unit)? = null,
    row: @Composable RowScope.(T) -> Unit,
) {
    NoxiSheet(onDismissRequest = onDismissRequest, title = title) { closer ->
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.Gutter, end = Spacing.Gutter, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NoxiCard(modifier = Modifier.selectableGroup()) {
                options.forEachIndexed { index, option ->
                    if (index > 0) RowDivider()
                    val isSelected = selected(option)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = isSelected, role = Role.RadioButton) { closer.close { onSelect(option) } }
                            .heightIn(min = 54.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // The option takes the free width, so trailing and the check sit at the end.
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { row(option) }
                        trailing?.invoke(this, option)
                        if (isSelected) {
                            Icon(painterResource(NoxiIcons.Check), contentDescription = null, tint = Graphite.Accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            footer?.let { SectionFooter(it) }
        }
    }
}

/**
 * Explains a permission before the system asks (ARCHITECTURE.md §9), as a sheet: the glyph on a
 * tile, the title, why, then Continue and Not now. A swipe away is Not now.
 */
@Composable
fun PermissionRationaleSheet(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    continueLabel: String,
    notNowLabel: String,
    onContinue: () -> Unit,
    onNotNow: () -> Unit,
) {
    NoxiSheet(onDismissRequest = onNotNow) { closer ->
        Column(
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(icon, tint = Graphite.Ink, size = 56.dp, iconSize = 28.dp, radius = Radius.Tile)
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(body, style = MaterialTheme.typography.bodyLarge, color = Graphite.Label2)
            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NoxiButton(text = continueLabel, onClick = onContinue, style = ButtonStyle.PRIMARY, modifier = Modifier.fillMaxWidth())
                NoxiButton(
                    text = notNowLabel,
                    onClick = { closer.close {} },
                    style = ButtonStyle.GHOST,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A row that does something, inside a sheet's card: its glyph, its words, nothing else. */
@Composable
fun SheetActionRow(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Graphite.Ink,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

private const val SCRIM_ALPHA = 0.45f
