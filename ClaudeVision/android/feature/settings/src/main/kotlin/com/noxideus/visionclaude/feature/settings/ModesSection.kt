package com.noxideus.visionclaude.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.ui.component.IconTile
import com.noxideus.visionclaude.core.ui.component.ListRow
import com.noxideus.visionclaude.core.ui.component.RowDivider
import com.noxideus.visionclaude.core.ui.component.RowInsetTile
import com.noxideus.visionclaude.core.ui.component.Section
import com.noxideus.visionclaude.core.ui.component.VcCard
import com.noxideus.visionclaude.core.ui.component.VcSwitch
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.icon.iconRes
import com.noxideus.visionclaude.core.ui.icon.uiColor
import com.noxideus.visionclaude.core.ui.theme.Graphite
import com.noxideus.visionclaude.core.ui.theme.Radius

/**
 * iOS Vision Modes section (SettingsView.swift:189-290, PARITY I5–I8): the active mode, a
 * switch per built-in mode, the custom modes (tap to edit, swipe left to delete, with Undo),
 * and Add Custom Mode.
 */
@Composable
internal fun ModesSection(
    viewModel: ModesViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenEditor: (modeId: String?) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()

    val deletedMessage = deleted?.let { stringResource(R.string.settings_modes_deleted, it.mode.name) }
    val undo = stringResource(R.string.settings_modes_undo)
    LaunchedEffect(deleted) {
        val mode = deleted?.mode ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = deletedMessage.orEmpty(),
            actionLabel = undo,
            // Long (10 s): time to notice a swipe made by mistake.
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete() else viewModel.deletionSettled(mode)
    }

    Section(title = stringResource(R.string.settings_section_modes), footer = stringResource(R.string.settings_modes_help)) {
        VcCard {
            ActiveModeRow(state.active)
            state.builtIn.forEach { row ->
                RowDivider(RowInsetTile)
                BuiltInModeRowView(row, onShownChange = { viewModel.setShown(row.mode.id, it) })
            }
            state.custom.forEach { mode ->
                RowDivider(RowInsetTile)
                CustomModeRow(
                    mode = mode,
                    onEdit = { onOpenEditor(mode.id) },
                    onDelete = { viewModel.delete(mode) },
                )
            }
            RowDivider(RowInsetTile)
            ListRow(
                title = stringResource(R.string.settings_modes_add),
                leading = { IconTile(VcIcons.AddCircle, tint = Graphite.Ink) },
                chevron = true,
                onClick = { onOpenEditor(null) },
                enabled = state.loaded,
            )
        }
    }
}

/**
 * A mode's glyph on a neutral tile (NoxForge's settings tiles are never tinted). The glyph keeps
 * the colour the person chose for the mode, the one place that colour shows.
 */
@Composable
internal fun ModeIconTile(mode: VisionMode, size: Dp = 32.dp, iconSize: Dp = 18.dp) {
    ModeIconTile(mode.iconRes, mode.uiColor, size, iconSize)
}

@Composable
internal fun ModeIconTile(icon: Int, color: Color, size: Dp = 32.dp, iconSize: Dp = 18.dp) {
    IconTile(icon = icon, tint = color, size = size, iconSize = iconSize, radius = if (size > 32.dp) Radius.Tile else Radius.Sm)
}

@Composable
private fun ActiveModeRow(active: VisionMode) {
    ListRow(
        title = stringResource(R.string.settings_modes_active, active.name),
        subtitle = active.systemPrompt,
        subtitleMaxLines = 1,
        leading = { ModeIconTile(active) },
    )
}

@Composable
private fun BuiltInModeRowView(row: BuiltInModeRow, onShownChange: (Boolean) -> Unit) {
    ListRow(
        title = row.mode.name,
        leading = { ModeIconTile(row.mode) },
        // The row handles the tap, so TalkBack reads one switch with the mode's name.
        trailing = { VcSwitch(checked = row.shown, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = row.shown, role = Role.Switch, onValueChange = onShownChange),
    )
}

@Composable
private fun CustomModeRow(mode: VisionMode, onEdit: () -> Unit, onDelete: () -> Unit) {
    val dismissState = rememberSwipeToDismissBoxState()
    val deleteLabel = stringResource(R.string.settings_modes_delete)
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        onDismiss = { onDelete() },
        backgroundContent = {
            // ← Delete, NoxForge's swipe meaning: danger behind the row, the glyph on it.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Graphite.Danger)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(painterResource(VcIcons.Delete), contentDescription = null, tint = Graphite.OnAccent)
            }
        },
    ) {
        ListRow(
            title = mode.name,
            subtitle = stringResource(R.string.settings_modes_custom),
            leading = { ModeIconTile(mode) },
            chevron = true,
            onClick = onEdit,
            onClickLabel = stringResource(R.string.settings_modes_edit),
            modifier = Modifier
                .background(Graphite.Surface)
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(deleteLabel) {
                            onDelete()
                            true
                        },
                    )
                },
        )
    }
}
