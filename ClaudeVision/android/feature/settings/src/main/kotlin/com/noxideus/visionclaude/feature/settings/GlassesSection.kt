package com.noxideus.visionclaude.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.GlassesRegistration
import com.noxideus.visionclaude.core.model.GlassesRegistrationProblem
import com.noxideus.visionclaude.core.ui.component.frameStatusLabel
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.openAppSettings
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange
import com.noxideus.visionclaude.core.ui.theme.StatusColors

internal class GlassesActions(
    val onConnect: () -> Unit,
    val onDisconnect: () -> Unit,
    val onOpenSetup: () -> Unit,
    val onSimulatedChange: (Boolean) -> Unit,
)

/** Links shared by the glasses section and the setup screen (verified 2026-12-04). */
internal object GlassesLinks {
    /** Meta AI on Google Play (Meta's DAT docs link this package). */
    const val META_AI_PLAY = "https://play.google.com/store/apps/details?id=com.facebook.stella"
    const val DAT_DOCS = "https://wearables.developer.meta.com/docs/develop/"
    const val DAT_FORUM = "https://github.com/meta/meta-wearables-dat-android/discussions"
}

/**
 * PARITY J7, H8: the glasses Meta AI knows, this app's registration, connect / remove, the setup
 * instructions and a footer that says what to do next. Debug builds add the simulated glasses.
 */
@Composable
internal fun GlassesSection(state: SettingsUiState, actions: GlassesActions) {
    val glasses = state.glasses
    val registration = glasses.registration
    val glassesActive = state.source == FrameSourceType.GLASSES
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_glasses))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                DeviceRow(
                    name = glasses.deviceName ?: stringResource(R.string.settings_glasses_no_device),
                    stream = if (glassesActive) state.cameraStatus else null,
                    paired = glasses.deviceConnected,
                )
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                    Icon(painterResource(VcIcons.Link), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.settings_glasses_registration),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    Text(
                        stringResource(registrationLabel(registration)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (registration == GlassesRegistration.REGISTERED) StatusColors.Green else AnthropicOrange,
                    )
                }
                when (registration) {
                    GlassesRegistration.UNAVAILABLE, GlassesRegistration.NOT_REGISTERED -> {
                        HorizontalDivider()
                        LinkRow(VcIcons.OpenInNew, stringResource(R.string.settings_glasses_connect), external = true, onClick = actions.onConnect)
                    }
                    GlassesRegistration.REGISTERED -> {
                        HorizontalDivider()
                        LinkRow(VcIcons.LinkOff, stringResource(R.string.settings_glasses_disconnect), external = true, onClick = actions.onDisconnect)
                    }
                    else -> Unit
                }
                HorizontalDivider()
                LinkRow(VcIcons.MenuBook, stringResource(R.string.settings_glasses_setup), external = false, onClick = actions.onOpenSetup)
                if (state.simulatedGlassesAvailable) {
                    HorizontalDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = state.simulatedGlassesEnabled,
                                role = Role.Switch,
                                onValueChange = actions.onSimulatedChange,
                            )
                            .padding(16.dp),
                    ) {
                        Icon(painterResource(VcIcons.Bolt), contentDescription = null, modifier = Modifier.size(20.dp))
                        Column(
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .weight(1f),
                        ) {
                            Text(stringResource(R.string.settings_glasses_simulated), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.settings_glasses_simulated_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = state.simulatedGlassesEnabled, onCheckedChange = null)
                    }
                }
            }
        }
        state.bluetoothDenied?.let { denied -> BluetoothDeniedNotice(denied.permanently) }
        GlassesFooter(state)
    }
}

@Composable
private fun DeviceRow(name: String, stream: FrameSourceStatus?, paired: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AnthropicOrange.copy(alpha = 0.15f)),
        ) {
            Icon(painterResource(VcIcons.Eyeglasses), contentDescription = null, tint = AnthropicOrange, modifier = Modifier.size(20.dp))
        }
        Column(
            modifier = Modifier
                .padding(start = 12.dp)
                .weight(1f),
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            stream?.let {
                Text(
                    stringResource(R.string.settings_glasses_stream, frameStatusLabel(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it == FrameSourceStatus.Connected) StatusColors.Green else AnthropicOrange,
                )
            }
        }
        if (paired) {
            Icon(painterResource(VcIcons.CheckCircle), contentDescription = null, tint = StatusColors.Green, modifier = Modifier.size(16.dp))
            Text(
                stringResource(R.string.settings_glasses_paired),
                style = MaterialTheme.typography.labelMedium,
                color = StatusColors.Green,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun LinkRow(icon: Int, text: String, external: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = AnthropicOrange, modifier = Modifier.size(20.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(start = 12.dp)
                .weight(1f),
        )
        Icon(
            painterResource(if (external) VcIcons.OpenInNew else VcIcons.ChevronRight),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun BluetoothDeniedNotice(permanently: Boolean) {
    val context = LocalContext.current
    Column {
        Text(
            stringResource(if (permanently) R.string.settings_glasses_bluetooth_denied_settings else R.string.settings_glasses_bluetooth_denied),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        if (permanently) {
            TextButton(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.settings_open_android_settings)) }
        }
    }
}

/** What to do next (iOS footer, plus the registration problem when there is one). */
@Composable
private fun GlassesFooter(state: SettingsUiState) {
    val glasses = state.glasses
    val problem = glasses.problem
    if (problem != null) {
        Column {
            Text(
                stringResource(
                    when (problem) {
                        GlassesRegistrationProblem.META_AI_MISSING -> R.string.settings_glasses_problem_meta_ai
                        GlassesRegistrationProblem.UNAUTHORIZED -> R.string.settings_glasses_problem_unauthorized
                        GlassesRegistrationProblem.FAILED -> R.string.settings_glasses_problem_failed
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            if (problem == GlassesRegistrationProblem.META_AI_MISSING) {
                val uriHandler = LocalUriHandler.current
                TextButton(onClick = { uriHandler.openUri(GlassesLinks.META_AI_PLAY) }) {
                    Text(stringResource(R.string.settings_glasses_get_meta_ai))
                }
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
    HelpText(stringResource(footer))
}

private fun registrationLabel(registration: GlassesRegistration): Int = when (registration) {
    // DAT: not registered, and no glasses available to register yet. iOS also says "Not Registered".
    GlassesRegistration.UNAVAILABLE, GlassesRegistration.NOT_REGISTERED -> R.string.settings_glasses_not_registered
    GlassesRegistration.REGISTERING -> R.string.settings_glasses_registering
    GlassesRegistration.REGISTERED -> R.string.settings_glasses_registered
    GlassesRegistration.UNREGISTERING -> R.string.settings_glasses_unregistering
}
