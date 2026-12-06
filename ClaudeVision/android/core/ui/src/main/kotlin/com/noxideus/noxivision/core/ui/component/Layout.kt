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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius
import kotlin.math.roundToInt

/** NoxForge spacing (DESIGN.md §5). */
object Spacing {
    /** The side gutter and the gap between cards. */
    val Gutter = 16.dp

    /** Between sections. */
    val Section = 24.dp
}

/** `.card`: a filled surface one step off the ground, radius 22, no border, no shadow. */
@Composable
fun NoxiCard(
    modifier: Modifier = Modifier,
    color: Color = Graphite.Surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(color),
        content = content,
    )
}

/** `.sect-t`: a section's name above its card, sentence case, 13 / 500 in label 3. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = Graphite.Label3,
        modifier = modifier
            .padding(horizontal = 2.dp)
            .semantics { heading() },
    )
}

/** `.sect-f`: what a section's card does, under it. */
@Composable
fun SectionFooter(text: String, modifier: Modifier = Modifier, color: Color = Graphite.Label3) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.5.sp),
        color = color,
        modifier = modifier.padding(horizontal = 2.dp),
    )
}

/** `.sect`: a label, the content (usually one card) and an optional footer, 8 dp apart. */
@Composable
fun Section(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let { SectionLabel(it) }
        content()
        footer?.let { SectionFooter(it) }
    }
}

/** Where a row's text starts: after the 16 dp inset, a 22 dp glyph rail and a 12 dp gap. */
val RowInsetGlyph = 50.dp

/** Where a row's text starts after a 32 dp [IconTile]. */
val RowInsetTile = 60.dp

/** `.lrow + .lrow::before`: the hairline between two rows, flush with the text. */
@Composable
fun RowDivider(inset: Dp = 16.dp) {
    HorizontalDivider(modifier = Modifier.padding(start = inset), thickness = 1.dp, color = Graphite.Separator)
}

/**
 * `.lrow`: a glyph in a 22 dp rail (or a [leading] tile), the title and an optional subtitle,
 * a value in label 2, a trailing control, a chevron in label 4. At least 54 dp tall.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Graphite.Label3,
    @DrawableRes icon: Int? = null,
    iconTint: Color = Graphite.Label2,
    leading: (@Composable () -> Unit)? = null,
    value: String? = null,
    valueColor: Color = Graphite.Label2,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    chevron: Boolean = false,
    @DrawableRes chevronIcon: Int = NoxiIcons.ChevronRight,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    role: Role = Role.Button,
    titleColor: Color = Graphite.Ink,
    subtitleMaxLines: Int = Int.MAX_VALUE,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = subtitleMaxLines, overflow = TextOverflow.Ellipsis)
            }
        }
        value?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyLarge,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.maxWidthFraction(VALUE_MAX_FRACTION),
            )
        }
        trailing?.invoke(this)
        if (chevron) {
            Icon(painterResource(chevronIcon), contentDescription = null, tint = Graphite.Label4, modifier = Modifier.size(20.dp))
        }
    }
}

/** `.lrow-v`: a long value wraps on the right instead of squeezing the title. */
private const val VALUE_MAX_FRACTION = 0.45f

/** At most [fraction] of the width offered, and no wider than the content. */
private fun Modifier.maxWidthFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val max = if (constraints.hasBoundedWidth) (constraints.maxWidth * fraction).roundToInt() else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = max))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** A settings glyph on a neutral tile (`.set-cats .lrow-i`): 32 dp, radius 10, surface 2. */
@Composable
fun IconTile(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tint: Color = Graphite.Label2,
    container: Color = Graphite.Surface2,
    size: Dp = 32.dp,
    iconSize: Dp = 18.dp,
    radius: Dp = Radius.Sm,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** A status chip: the status word in its semantic colour on a tint of it, radius 6. */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Radius.Xs))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon?.let { Icon(painterResource(it), contentDescription = null, tint = color, modifier = Modifier.size(14.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/**
 * `.hdr` on a sub-page: the round back button first, then the title at 24 / 600 centred on it,
 * then the page's own actions. Draws below the status bar. [compactTitle] is `h1.h-compact`:
 * 20 / 600, for a header that also carries buttons.
 */
@Composable
fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    backDescription: String,
    modifier: Modifier = Modifier,
    @DrawableRes backIcon: Int = NoxiIcons.ChevronLeft,
    subtitle: String? = null,
    compactTitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Graphite.Ground)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = Spacing.Gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RoundIconButton(icon = backIcon, contentDescription = backDescription, onClick = onBack)
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = if (compactTitle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Graphite.Label3) }
        }
        actions()
    }
}

/**
 * A NoxForge sheet as a dialog: the elevated ground, radius 22, the title at 24 / 600, the body
 * in label 2, and full-width pill buttons stacked at the foot (the primary one first).
 */
@Composable
fun NoxiDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    body: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.Card))
                .background(Graphite.Elevated)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            icon?.let { IconTile(it, tint = Graphite.Ink, size = 48.dp, iconSize = 24.dp, radius = Radius.Tile) }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            body?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Graphite.Label2) }
            content?.invoke(this)
            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
        }
    }
}
