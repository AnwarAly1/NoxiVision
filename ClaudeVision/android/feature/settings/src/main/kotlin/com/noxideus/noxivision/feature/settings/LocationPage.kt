package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.openOverlaySettings
import com.noxideus.noxivision.core.ui.theme.Graphite

internal class LocationActions(
    val onShareChange: (Boolean) -> Unit,
    val onRequestAccess: () -> Unit,
)

/**
 * Location (ARCHITECTURE.md §6.7): whether each message tells Claude where the phone is, and its
 * access; then Directions: Google Maps, and whether Android lets the app start it from the
 * background ("Appear on top"), linked to its system page.
 */
@Composable
internal fun LocationContent(state: SettingsUiState, actions: LocationActions) {
    val context = LocalContext.current
    val share = state.location.shareWithClaude
    Section(title = null, footer = stringResource(R.string.settings_location_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_location_share),
                subtitle = stringResource(R.string.settings_location_share_short),
                // The row handles the tap, so TalkBack reads one switch with its name.
                trailing = { NoxiSwitch(checked = share, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = share, role = Role.Switch, onValueChange = actions.onShareChange),
            )
            if (share) {
                RowDivider()
                val permanentlyDenied = state.locationDenied?.permanently == true
                ListRow(
                    title = stringResource(R.string.settings_location_access),
                    subtitle = if (state.locationGranted) null else stringResource(R.string.settings_location_access_needed),
                    trailing = {
                        StatusValue(
                            if (state.locationGranted) Graphite.Success else Graphite.Warning,
                            stringResource(if (state.locationGranted) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                        )
                    },
                    chevron = !state.locationGranted,
                    chevronIcon = if (permanentlyDenied) NoxiIcons.OpenInNew else NoxiIcons.ChevronRight,
                    onClick = when {
                        state.locationGranted -> null
                        permanentlyDenied -> ({ context.openAppSettings() })
                        else -> actions.onRequestAccess
                    },
                    onClickLabel = stringResource(if (permanentlyDenied) R.string.settings_battery_open else R.string.settings_location_allow),
                )
            }
        }
        state.locationDenied?.let { denied -> LocationDeniedNotice(denied.permanently) }
    }
    Section(title = stringResource(R.string.settings_section_directions), footer = stringResource(R.string.settings_directions_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_directions_maps),
                trailing = {
                    StatusValue(
                        if (state.mapsAvailable) Graphite.Success else Graphite.Warning,
                        stringResource(if (state.mapsAvailable) R.string.settings_directions_maps_installed else R.string.settings_directions_maps_missing),
                    )
                },
            )
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_directions_background),
                subtitle = stringResource(
                    if (state.mapsFromBackground) R.string.settings_directions_background_on_help else R.string.settings_directions_background_off_help,
                ),
                trailing = {
                    StatusValue(
                        if (state.mapsFromBackground) Graphite.Success else Graphite.Label3,
                        stringResource(if (state.mapsFromBackground) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                    )
                },
                chevron = true,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = { context.openOverlaySettings() },
                onClickLabel = stringResource(R.string.settings_directions_background_open),
            )
        }
    }
}

@Composable
private fun LocationDeniedNotice(permanently: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        SectionFooter(
            stringResource(if (permanently) R.string.settings_location_denied_settings else R.string.settings_location_denied),
            color = Graphite.Danger,
        )
        if (permanently) {
            NoxiButton(text = stringResource(R.string.settings_open_android_settings), onClick = { context.openAppSettings() }, small = true)
        }
    }
}
