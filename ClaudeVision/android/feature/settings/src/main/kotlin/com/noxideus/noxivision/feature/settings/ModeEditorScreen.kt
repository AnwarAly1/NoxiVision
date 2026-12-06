package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.noxideus.noxivision.core.model.CustomModeChoices
import com.noxideus.noxivision.core.model.ModeDraft
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.RoundIconButton
import com.noxideus.noxivision.core.ui.component.ScreenHeader
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiDialog
import com.noxideus.noxivision.core.ui.component.NoxiTextField
import com.noxideus.noxivision.core.ui.icon.ModeIcons
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.icon.modeColor
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/** iOS `AddCustomModeView` (SettingsView.swift:587-770, PARITY I6), also used to edit a custom mode (I8 Δ). */
@Composable
fun ModeEditorScreen(
    onClose: () -> Unit,
    viewModel: ModeEditorViewModel = hiltViewModel(),
) {
    LaunchedEffect(viewModel.closed) { if (viewModel.closed) onClose() }
    ModeEditorContent(
        isNew = viewModel.isNew,
        loaded = viewModel.loaded,
        draft = viewModel.draft,
        actions = ModeEditorActions(
            onCancel = onClose,
            onSave = viewModel::save,
            onDelete = viewModel::delete,
            onNameChange = viewModel::onNameChange,
            onIconSelected = viewModel::onIconSelected,
            onColorSelected = viewModel::onColorSelected,
            onPromptChange = viewModel::onPromptChange,
            onQuickActionsChange = viewModel::onQuickActionsChange,
        ),
    )
}

internal class ModeEditorActions(
    val onCancel: () -> Unit,
    val onSave: () -> Unit,
    val onDelete: () -> Unit,
    val onNameChange: (String) -> Unit,
    val onIconSelected: (String) -> Unit,
    val onColorSelected: (String) -> Unit,
    val onPromptChange: (String) -> Unit,
    val onQuickActionsChange: (String) -> Unit,
)

@Composable
internal fun ModeEditorContent(isNew: Boolean, loaded: Boolean, draft: ModeDraft, actions: ModeEditorActions) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = Graphite.Ground,
        topBar = {
            ScreenHeader(
                title = stringResource(if (isNew) R.string.mode_editor_title_new else R.string.mode_editor_title_edit),
                onBack = actions.onCancel,
                backDescription = stringResource(R.string.mode_editor_cancel),
                backIcon = NoxiIcons.Close,
                compactTitle = true,
            ) {
                if (!isNew) {
                    RoundIconButton(
                        icon = NoxiIcons.Delete,
                        contentDescription = stringResource(R.string.mode_editor_delete),
                        onClick = { confirmDelete = true },
                        enabled = loaded,
                        tint = Graphite.Danger,
                    )
                }
                NoxiButton(
                    text = stringResource(R.string.mode_editor_save),
                    onClick = actions.onSave,
                    style = ButtonStyle.PRIMARY,
                    small = true,
                    enabled = loaded && draft.canSave,
                )
            }
        },
    ) { padding ->
        SettingsColumn(Modifier.padding(padding)) {
            Section(stringResource(R.string.mode_editor_name)) {
                NoxiTextField(
                    value = draft.name,
                    onValueChange = actions.onNameChange,
                    placeholder = stringResource(R.string.mode_editor_name_placeholder),
                    singleLine = true,
                    enabled = loaded,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Section(stringResource(R.string.mode_editor_icon)) {
                IconGrid(selected = draft.icon, color = modeColor(draft.color), onSelect = actions.onIconSelected)
            }
            Section(stringResource(R.string.mode_editor_color)) {
                ColorGrid(selected = draft.color, onSelect = actions.onColorSelected)
            }
            Section(stringResource(R.string.mode_editor_prompt), footer = stringResource(R.string.mode_editor_prompt_help)) {
                NoxiTextField(
                    value = draft.systemPrompt,
                    onValueChange = actions.onPromptChange,
                    minLines = 4,
                    enabled = loaded,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Section(stringResource(R.string.mode_editor_actions), footer = stringResource(R.string.mode_editor_actions_help)) {
                NoxiTextField(
                    value = draft.quickActions,
                    onValueChange = actions.onQuickActionsChange,
                    placeholder = stringResource(R.string.mode_editor_actions_placeholder),
                    enabled = loaded,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Section(stringResource(R.string.mode_editor_preview)) {
                Preview(draft)
            }
        }
    }
    if (confirmDelete) {
        NoxiDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.mode_editor_delete_title, draft.name.trim()),
            body = stringResource(R.string.mode_editor_delete_body),
        ) {
            NoxiButton(
                text = stringResource(R.string.mode_editor_delete),
                onClick = {
                    confirmDelete = false
                    actions.onDelete()
                },
                style = ButtonStyle.DANGER,
                modifier = Modifier.fillMaxWidth(),
            )
            NoxiButton(
                text = stringResource(R.string.mode_editor_cancel),
                onClick = { confirmDelete = false },
                style = ButtonStyle.GHOST,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * iOS: 8 columns. NoxForge icon tiles (radius 14, surface 2, the glyph in label 2); the chosen
 * one steps up a surface, takes an ink ring and shows its glyph in the chosen colour.
 */
@Composable
private fun IconGrid(selected: String, color: Color, onSelect: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Grid(items = CustomModeChoices.icons, columns = ICON_COLUMNS) { icon ->
        val isSelected = icon == selected
        val label = iconLabel(icon)
        val shape = RoundedCornerShape(Radius.Tile)
        Box(
            modifier = Modifier
                .aspectRatio(1f)
                .clip(shape)
                .background(if (isSelected) Graphite.Surface3 else Graphite.Surface2)
                .then(if (isSelected) Modifier.border(1.5.dp, Graphite.Ink, shape) else Modifier)
                .selectable(selected = isSelected, role = Role.RadioButton) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(icon)
                }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(ModeIcons.drawable(icon)),
                contentDescription = null,
                tint = if (isSelected) color else Graphite.Label2,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** iOS: 6 columns of circles, the mode colours themselves; the chosen one has an ink ring and a check. */
@Composable
private fun ColorGrid(selected: String, onSelect: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Grid(items = CustomModeChoices.colors, columns = COLOR_COLUMNS) { hex ->
        val isSelected = hex == selected
        val label = COLOR_NAMES[hex]?.let { stringResource(it) } ?: hex
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(modeColor(hex))
                    .then(if (isSelected) Modifier.border(2.5.dp, Graphite.Ink, CircleShape) else Modifier)
                    .selectable(selected = isSelected, role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(hex)
                    }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(painterResource(NoxiIcons.Check), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun <T> Grid(items: List<T>, columns: Int, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item -> Box(Modifier.weight(1f)) { cell(item) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Preview(draft: ModeDraft) {
    val color = modeColor(draft.color)
    NoxiCard {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ModeIconTile(ModeIcons.drawable(draft.icon), color, size = 40.dp, iconSize = 22.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    draft.name.ifBlank { stringResource(R.string.mode_editor_untitled) },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    draft.systemPrompt.ifBlank { stringResource(R.string.mode_editor_no_prompt) },
                    style = MaterialTheme.typography.bodySmall,
                    color = Graphite.Label3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** TalkBack name for an SF Symbol name: "birthday.cake.fill" reads "birthday cake". */
private fun iconLabel(sfName: String): String =
    sfName.removeSuffix(".fill").replace('.', ' ')

/** TalkBack names for [CustomModeChoices.colors]. */
private val COLOR_NAMES = mapOf(
    "#E87B35" to R.string.mode_color_orange,
    "#EF4444" to R.string.mode_color_red,
    "#F59E0B" to R.string.mode_color_amber,
    "#EAB308" to R.string.mode_color_yellow,
    "#22C55E" to R.string.mode_color_green,
    "#06B6D4" to R.string.mode_color_cyan,
    "#3B82F6" to R.string.mode_color_blue,
    "#6366F1" to R.string.mode_color_indigo,
    "#A855F7" to R.string.mode_color_purple,
    "#EC4899" to R.string.mode_color_pink,
    "#F43F5E" to R.string.mode_color_rose,
    "#84CC16" to R.string.mode_color_lime,
)

private const val ICON_COLUMNS = 8
private const val COLOR_COLUMNS = 6
