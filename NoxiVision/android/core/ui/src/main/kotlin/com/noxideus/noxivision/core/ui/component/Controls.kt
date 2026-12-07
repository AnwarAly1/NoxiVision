package com.noxideus.noxivision.core.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/** NoxForge's press depths (index.css `--press-*`): by the size of the thing pressed. */
object PressDepth {
    /** A control roughly 28–80 dp across. */
    const val SMALL = 0.93f

    /** A button or tile roughly 80–200 dp. */
    const val MEDIUM = 0.97f

    /** Anything wider: a full-width button, a card. */
    const val LARGE = 0.99f
}

/** The scale a pressed control sinks to, over NoxForge's 140 ms `--answer`. */
@Composable
fun rememberPressScale(source: InteractionSource, depth: Float): State<Float> {
    val pressed by source.collectIsPressedAsState()
    return animateFloatAsState(if (pressed) depth else 1f, tween(PRESS_MS), label = "press")
}

private const val PRESS_MS = 140
private const val DISABLED_ALPHA = 0.3f

/** `.btn` variants. */
enum class ButtonStyle {
    /** The accent: the one main action of a screen. */
    PRIMARY,

    /** A surface step: every other action. */
    TINTED,

    /** No fill: a quiet action beside another. */
    GHOST,

    /** Outlined in danger, never filled, so it can never look like the confirm button. */
    DANGER,
}

/** A NoxForge pill button: 16 / 600, full radius, an icon before the words when it helps. */
@Composable
fun NoxiButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.TINTED,
    small: Boolean = false,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by rememberPressScale(source, if (small) PressDepth.MEDIUM else PressDepth.LARGE)
    val container = when (style) {
        ButtonStyle.PRIMARY -> if (pressed) Graphite.AccentPressed else Graphite.Accent
        ButtonStyle.TINTED -> if (pressed) Graphite.Surface3 else Graphite.Surface2
        ButtonStyle.GHOST -> if (pressed) Graphite.Surface2 else Color.Transparent
        ButtonStyle.DANGER -> if (pressed) Graphite.Danger.copy(alpha = 0.12f) else Color.Transparent
    }
    val content = when (style) {
        ButtonStyle.PRIMARY -> Graphite.OnAccent
        ButtonStyle.TINTED -> Graphite.Ink
        ButtonStyle.GHOST -> if (pressed) Graphite.Ink else Graphite.Label2
        ButtonStyle.DANGER -> Graphite.Danger
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else DISABLED_ALPHA
            }
            .clip(CircleShape)
            .background(container)
            .then(if (style == ButtonStyle.DANGER) Modifier.border(1.5.dp, Graphite.Danger, CircleShape) else Modifier)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (small) 44.dp else 52.dp)
            .padding(horizontal = if (small) 16.dp else 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(painterResource(it), contentDescription = null, tint = content, modifier = Modifier.size(if (small) 18.dp else 20.dp))
        }
        Text(
            text = text,
            style = if (small) MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp) else MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** `.iconbtn`: a round 44 dp button (back, close, settings, header actions). */
@Composable
fun RoundIconButton(
    @DrawableRes icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    container: Color = Graphite.Surface2,
    pressedContainer: Color = Graphite.Surface3,
    tint: Color = Graphite.Ink,
    enabled: Boolean = true,
    onClickLabel: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by rememberPressScale(source, PressDepth.SMALL)
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else DISABLED_ALPHA
            }
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) pressedContainer else container)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                onClickLabel = onClickLabel,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** `.chip`: one line, full radius, 13 / 500. A selected chip takes the accent. */
@Composable
fun NoxiChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    @DrawableRes icon: Int? = null,
    iconTint: Color? = null,
    container: Color = Graphite.Surface2,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by rememberPressScale(source, PressDepth.SMALL)
    val content = if (selected) Graphite.OnAccent else Graphite.Ink
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(
                when {
                    selected -> Graphite.Accent
                    pressed -> Graphite.Surface3
                    else -> container
                },
            )
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(painterResource(it), contentDescription = null, tint = if (selected) content else iconTint ?: content, modifier = Modifier.size(16.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * `.seg`: options on a pill track; the selected one sits on a tinted thumb with a hairline,
 * in full ink at 600. The thumb lands, it does not slide.
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    icon: (T) -> Int? = { null },
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Graphite.Surface2)
            .padding(3.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(Graphite.AccentSoft)
                                .border(1.dp, Graphite.AccentLine, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Label 2, not NoxForge's label 3: label 3 is under 4.5:1 on this track.
                val color = if (isSelected) Graphite.Ink else Graphite.Label2
                icon(option)?.let { Icon(painterResource(it), contentDescription = null, tint = color, modifier = Modifier.size(16.dp)) }
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = color,
                    maxLines = 1,
                )
            }
        }
    }
}

/** `.sw`: the platform's switch, the accent when on with an on-accent knob; one knob size. */
@Composable
fun NoxiSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        // Content makes the off knob as big as the on one, as NoxForge's.
        thumbContent = {},
        colors = SwitchDefaults.colors(
            checkedThumbColor = Graphite.OnAccent,
            checkedTrackColor = Graphite.Accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Graphite.Label3,
            uncheckedTrackColor = Graphite.Surface3,
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/** A slider in the ink ladder: accent fill, a surface-3 track, no tick marks. */
@Composable
fun NoxiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = Graphite.Accent,
            activeTrackColor = Graphite.Accent,
            inactiveTrackColor = Graphite.Surface3,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

/**
 * `.field`: a filled surface step, no border, radius 16; focus draws a 1.5 dp ink ring and an
 * error a danger one. The label sits above the field in 13 / 500, as NoxForge's forms do.
 */
@Composable
fun NoxiTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    container: Color = Graphite.Surface2,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(Radius.Md)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        label?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = Graphite.Label3, modifier = Modifier.padding(horizontal = 2.dp))
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        error != null -> Modifier.border(1.5.dp, Graphite.Danger, shape)
                        focused -> Modifier.border(1.5.dp, Graphite.Ink, shape)
                        else -> Modifier
                    },
                ),
            enabled = enabled,
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = placeholder?.let { { Text(it, style = MaterialTheme.typography.bodyLarge) } },
            trailingIcon = trailingIcon,
            isError = error != null,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            interactionSource = source,
            shape = shape,
            colors = fieldColors(container),
        )
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Graphite.Danger, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/** The colors of [NoxiTextField], also used by the session's message field. */
@Composable
fun fieldColors(container: Color) = TextFieldDefaults.colors(
    focusedTextColor = Graphite.Ink,
    unfocusedTextColor = Graphite.Ink,
    disabledTextColor = Graphite.Label3,
    errorTextColor = Graphite.Ink,
    focusedContainerColor = container,
    unfocusedContainerColor = container,
    disabledContainerColor = container,
    errorContainerColor = container,
    cursorColor = Graphite.Ink,
    errorCursorColor = Graphite.Danger,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = Color.Transparent,
    focusedTrailingIconColor = Graphite.Label2,
    unfocusedTrailingIconColor = Graphite.Label2,
    errorTrailingIconColor = Graphite.Label2,
    focusedPlaceholderColor = Graphite.Label3,
    unfocusedPlaceholderColor = Graphite.Label3,
    disabledPlaceholderColor = Graphite.Label3,
    errorPlaceholderColor = Graphite.Label3,
)

/**
 * A form row (android/design/DESIGN.md §9): the name on the left, the value typed on the right,
 * in the same 54 dp row, as iOS Settings and NoxForge's grouped forms draw them. A tap anywhere
 * on the row puts the cursor in the field. An error turns the name red and says why under it.
 * [trailing] holds the row's own buttons (paste, show).
 */
@Composable
fun FormTextRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    val textStyle = MaterialTheme.typography.bodyLarge
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, enabled = enabled) { focus.requestFocus() }
            .heightIn(min = 54.dp)
            .padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp, top = 6.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 42.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(label, style = textStyle, color = if (error != null) Graphite.Danger else Graphite.Ink, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus)
                    .semantics { contentDescription = label },
                enabled = enabled,
                textStyle = textStyle.copy(color = if (enabled) Graphite.Ink else Graphite.Label3, textAlign = TextAlign.End),
                singleLine = true,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                cursorBrush = SolidColor(Graphite.Ink),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterEnd) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = textStyle, color = Graphite.Label3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        field()
                    }
                },
            )
            trailing?.invoke(this)
        }
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Graphite.Danger, modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}

/** A small round glyph button inside a row (paste, show): 40 dp, no fill until pressed. */
@Composable
fun RowIconButton(@DrawableRes icon: Int, contentDescription: String, onClick: () -> Unit, enabled: Boolean = true) {
    RoundIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        size = 40.dp,
        container = Color.Transparent,
        pressedContainer = Graphite.Surface2,
        tint = Graphite.Label2,
        enabled = enabled,
    )
}
