package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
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
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.ui.component.IconTile
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowInsetTile
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.NoxiToastVisuals
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.icon.iconRes
import com.noxideus.noxivision.core.ui.icon.uiColor
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius

/**
 * Modes (iOS SettingsView.swift:189-290, PARITY I5–I8): the active mode, a switch per built-in
 * mode, then the custom modes (tap to edit, swipe left to delete) and Add custom mode. A deletion,
 * here or in the editor, is followed by an Undo toast, never a confirm (DESIGN.md §11).
 */
@Composable
internal fun ModesContent(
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
            NoxiToastVisuals(message = deletedMessage.orEmpty(), actionLabel = undo, icon = NoxiIcons.Delete),
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete() else viewModel.deletionSettled(mode)
    }

    NoxiCard { ActiveModeRow(state.active) }
    Section(title = stringResource(R.string.settings_modes_built_in), footer = stringResource(R.string.settings_modes_built_in_help)) {
        NoxiCard {
            state.builtIn.forEachIndexed { index, row ->
                if (index > 0) RowDivider(RowInsetTile)
                BuiltInModeRowView(row, onShownChange = { viewModel.setShown(row.mode.id, it) })
            }
        }
    }
    Section(title = stringResource(R.string.settings_modes_custom_title), footer = stringResource(R.string.settings_modes_custom_help)) {
        NoxiCard {
            state.custom.forEach { mode ->
                CustomModeRow(
                    mode = mode,
                    onEdit = { onOpenEditor(mode.id) },
                    onDelete = { viewModel.delete(mode.id) },
                )
                RowDivider(RowInsetTile)
            }
            ListRow(
                title = stringResource(R.string.settings_modes_add),
                leading = { IconTile(NoxiIcons.AddCircle, tint = Graphite.Ink) },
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
        trailing = { NoxiSwitch(checked = row.shown, onCheckedChange = null) },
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
                Icon(painterResource(NoxiIcons.Delete), contentDescription = null, tint = Graphite.OnAccent)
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
