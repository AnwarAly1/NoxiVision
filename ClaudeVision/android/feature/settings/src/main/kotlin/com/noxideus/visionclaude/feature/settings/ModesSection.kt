package com.noxideus.visionclaude.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.VisionMode
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.icon.iconRes
import com.noxideus.visionclaude.core.ui.icon.uiColor
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange
import com.noxideus.visionclaude.core.ui.theme.StatusColors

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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.settings_section_modes),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ActiveModeRow(state.active)
            state.builtIn.forEach { row ->
                ModeDivider()
                BuiltInModeRowView(row, onShownChange = { viewModel.setShown(row.mode.id, it) })
            }
            state.custom.forEach { mode ->
                ModeDivider()
                CustomModeRow(
                    mode = mode,
                    onEdit = { onOpenEditor(mode.id) },
                    onDelete = { viewModel.delete(mode) },
                )
            }
            ModeDivider()
            AddModeRow(onClick = { onOpenEditor(null) }, enabled = state.loaded)
        }
        Text(
            stringResource(R.string.settings_modes_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModeDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
}

/** iOS: the mode's icon on a tile of its color at 15 %. */
@Composable
internal fun ModeIconTile(mode: VisionMode, size: Dp, iconSize: Dp, cornerRadius: Dp) {
    ModeIconTile(mode.iconRes, mode.uiColor, size, iconSize, cornerRadius)
}

@Composable
internal fun ModeIconTile(icon: Int, color: Color, size: Dp, iconSize: Dp, cornerRadius: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(color.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun ActiveModeRow(active: VisionMode) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ModeIconTile(active, size = 36.dp, iconSize = 20.dp, cornerRadius = 8.dp)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_modes_active, active.name), style = MaterialTheme.typography.titleMedium)
            Text(
                active.systemPrompt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BuiltInModeRowView(row: BuiltInModeRow, onShownChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onShownChange(!row.shown) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ModeIconTile(row.mode, size = 30.dp, iconSize = 16.dp, cornerRadius = 6.dp)
        Text(row.mode.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        // The row handles the tap, so TalkBack reads one switch with the mode's name.
        Switch(checked = row.shown, onCheckedChange = null)
    }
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StatusColors.Red)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(painterResource(VcIcons.Delete), contentDescription = null, tint = Color.White)
            }
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClickLabel = stringResource(R.string.settings_modes_edit), onClick = onEdit)
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(deleteLabel) {
                            onDelete()
                            true
                        },
                    )
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ModeIconTile(mode, size = 30.dp, iconSize = 16.dp, cornerRadius = 6.dp)
            Column(Modifier.weight(1f)) {
                Text(mode.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_modes_custom),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                painterResource(VcIcons.ChevronRight),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun AddModeRow(onClick: () -> Unit, enabled: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ModeIconTile(VcIcons.AddCircle, AnthropicOrange, size = 30.dp, iconSize = 18.dp, cornerRadius = 6.dp)
        Text(stringResource(R.string.settings_modes_add), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(
            painterResource(VcIcons.ChevronRight),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
