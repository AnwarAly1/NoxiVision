package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.GlassesRegistrationProblem
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowInsetGlyph
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.component.StatusChip
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.frameStatusLabel
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite

internal class GlassesActions(
    val onConnect: () -> Unit,
    val onDisconnect: () -> Unit,
    val onOpenSetup: () -> Unit,
    val onSimulatedChange: (Boolean) -> Unit,
    /** Opens Meta AI's page for an update error (firmware, or App connections). */
    val onOpenUpdate: (FrameError) -> Unit,
)

/** Links shared by the glasses section and the setup screen (verified 2026-12-04). */
internal object GlassesLinks {
    /** Meta AI on Google Play (Meta's DAT docs link this package). */
    const val META_AI_PLAY = "https://play.google.com/store/apps/details?id=com.facebook.stella"
    const val DAT_DOCS = "https://wearables.developer.meta.com/docs/develop/"
    const val DAT_FORUM = "https://github.com/meta/meta-wearables-dat-android/discussions"
}

/**
 * Glasses (PARITY J7, H8): the glasses Meta AI knows, this app's registration, connect / remove,
 * the setup instructions and a footer that says what to do next. Debug builds add the simulated
 * glasses.
 */
@Composable
internal fun GlassesContent(state: SettingsUiState, actions: GlassesActions) {
    val glasses = state.glasses
    val registration = glasses.registration
    val glassesActive = state.source == FrameSourceType.GLASSES
    Section(title = null) {
        NoxiCard {
            val stream = if (glassesActive) state.cameraStatus else null
            ListRow(
                title = glasses.deviceName ?: stringResource(R.string.settings_glasses_no_device),
                icon = NoxiIcons.Eyeglasses,
                subtitle = stream?.let { stringResource(R.string.settings_glasses_stream, frameStatusLabel(it)) },
                subtitleColor = if (stream == FrameSourceStatus.Connected) Graphite.Success else Graphite.Label3,
                trailing = {
                    if (glasses.deviceConnected) {
                        StatusChip(stringResource(R.string.settings_glasses_paired), Graphite.Success, icon = NoxiIcons.CheckCircle)
                    }
                },
            )
            val update = (stream as? FrameSourceStatus.Error)?.error
                ?.takeIf { it == FrameError.GLASSES_UPDATE_REQUIRED || it == FrameError.GLASSES_APP_UPDATE_REQUIRED }
            if (update != null) {
                RowDivider(RowInsetGlyph)
                ListRow(
                    title = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_update_in_meta_ai),
                    icon = NoxiIcons.Download,
                    chevron = true,
                    chevronIcon = NoxiIcons.OpenInNew,
                    onClick = { actions.onOpenUpdate(update) },
                )
            }
            RowDivider(RowInsetGlyph)
            ListRow(
                title = stringResource(R.string.settings_glasses_registration),
                icon = NoxiIcons.Link,
                value = stringResource(registrationLabel(registration)),
                valueColor = if (registration == GlassesRegistration.REGISTERED) Graphite.Success else Graphite.Warning,
            )
            when (registration) {
                GlassesRegistration.UNAVAILABLE, GlassesRegistration.NOT_REGISTERED -> {
                    RowDivider(RowInsetGlyph)
                    ListRow(
                        title = stringResource(R.string.settings_glasses_connect),
                        icon = NoxiIcons.OpenInNew,
                        chevron = true,
                        chevronIcon = NoxiIcons.OpenInNew,
                        onClick = actions.onConnect,
                    )
                }
                GlassesRegistration.REGISTERED -> {
                    RowDivider(RowInsetGlyph)
                    ListRow(
                        title = stringResource(R.string.settings_glasses_disconnect),
                        icon = NoxiIcons.LinkOff,
                        chevron = true,
                        chevronIcon = NoxiIcons.OpenInNew,
                        onClick = actions.onDisconnect,
                    )
                }
                else -> Unit
            }
            RowDivider(RowInsetGlyph)
            ListRow(
                title = stringResource(R.string.settings_glasses_setup),
                icon = NoxiIcons.MenuBook,
                chevron = true,
                onClick = actions.onOpenSetup,
            )
            if (state.simulatedGlassesAvailable) {
                RowDivider(RowInsetGlyph)
                ListRow(
                    title = stringResource(R.string.settings_glasses_simulated),
                    subtitle = stringResource(R.string.settings_glasses_simulated_help),
                    icon = NoxiIcons.Bolt,
                    // The row handles the tap, so TalkBack reads one switch with its name.
                    trailing = { NoxiSwitch(checked = state.simulatedGlassesEnabled, onCheckedChange = null) },
                    modifier = Modifier.toggleable(
                        value = state.simulatedGlassesEnabled,
                        role = Role.Switch,
                        onValueChange = actions.onSimulatedChange,
                    ),
                )
            }
        }
        state.bluetoothDenied?.let { denied -> BluetoothDeniedNotice(denied.permanently) }
        GlassesFooter(state)
    }
}

@Composable
private fun BluetoothDeniedNotice(permanently: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionFooter(
            stringResource(if (permanently) R.string.settings_glasses_bluetooth_denied_settings else R.string.settings_glasses_bluetooth_denied),
            color = Graphite.Danger,
        )
        if (permanently) {
            NoxiButton(stringResource(R.string.settings_open_android_settings), onClick = { context.openAppSettings() }, small = true)
        }
    }
}

/** What to do next (iOS footer, plus the registration problem when there is one). */
@Composable
private fun GlassesFooter(state: SettingsUiState) {
    val glasses = state.glasses
    val problem = glasses.problem
    if (problem != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.Start) {
            SectionFooter(
                stringResource(
                    when (problem) {
                        GlassesRegistrationProblem.META_AI_MISSING -> R.string.settings_glasses_problem_meta_ai
                        GlassesRegistrationProblem.UNAUTHORIZED -> R.string.settings_glasses_problem_unauthorized
                        GlassesRegistrationProblem.FAILED -> R.string.settings_glasses_problem_failed
                    },
                ),
                color = Graphite.Danger,
            )
            if (problem == GlassesRegistrationProblem.META_AI_MISSING) {
                val uriHandler = LocalUriHandler.current
                NoxiButton(
                    stringResource(R.string.settings_glasses_get_meta_ai),
                    onClick = { uriHandler.openUri(GlassesLinks.META_AI_PLAY) },
                    icon = NoxiIcons.OpenInNew,
                    small = true,
                )
            }
        }
        return
    }
    val streaming = state.source == FrameSourceType.GLASSES && state.cameraStatus == FrameSourceStatus.Connected
    val footer = when {
        glasses.registration == GlassesRegistration.UNAVAILABLE -> R.string.settings_glasses_footer_unavailable
        state.source != FrameSourceType.GLASSES || streaming -> R.string.settings_glasses_footer_default
        glasses.registration == GlassesRegistration.REGISTERED -> R.string.settings_glasses_footer_not_streaming
        else -> R.string.settings_glasses_footer_register
    }
    SectionFooter(stringResource(footer))
}

internal fun registrationLabel(registration: GlassesRegistration): Int = when (registration) {
    // DAT: not registered, and no glasses available to register yet. iOS also says "Not Registered".
    GlassesRegistration.UNAVAILABLE, GlassesRegistration.NOT_REGISTERED -> R.string.settings_glasses_not_registered
    GlassesRegistration.REGISTERING -> R.string.settings_glasses_registering
    GlassesRegistration.REGISTERED -> R.string.settings_glasses_registered
    GlassesRegistration.UNREGISTERING -> R.string.settings_glasses_unregistering
}
