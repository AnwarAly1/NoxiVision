package com.noxideus.noxivision.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.isActive
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.ConnectionStatus
import com.noxideus.noxivision.core.ui.component.IconTile
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiLogo
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowInsetTile
import com.noxideus.noxivision.core.ui.component.frameStatusLabel
import com.noxideus.noxivision.core.ui.component.rememberAppVersion
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite

/** Settings' subjects, in the index's order (android/design/DECISIONS.md, 2026-12-06). */
enum class SettingsPage(@StringRes val title: Int, @DrawableRes val icon: Int) {
    SERVER(R.string.settings_section_server, NoxiIcons.Lan),
    MODES(R.string.settings_section_modes, NoxiIcons.Psychology),
    CAMERA(R.string.settings_section_camera, NoxiIcons.PhotoCamera),
    GLASSES(R.string.settings_section_glasses, NoxiIcons.Eyeglasses),
    VOICE(R.string.settings_section_voice, NoxiIcons.Mic),
    LOCATION(R.string.settings_section_location, NoxiIcons.NearMe),
    ASSISTANT(R.string.settings_section_assistant, NoxiIcons.Assistant),
    BACKGROUND(R.string.settings_section_background, NoxiIcons.Bolt),
}

/**
 * Settings as an index of subjects, as NoxForge's Settings is (android/design/DESIGN.md §9): the
 * connection first, the one thing people come here to do, then a row per subject with what it is
 * set to. A problem shows on its row, in its status colour. A row opens the subject's page.
 *
 * [viewModel] and [modesViewModel] belong to the settings graph, so every page shares them.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    modesViewModel: ModesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val modes by modesViewModel.state.collectAsStateWithLifecycle()
    RefreshOnResume(viewModel)
    SettingsIndex(
        state = state,
        modes = modes,
        onBack = onBack,
        onOpenPage = onOpenPage,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
    )
}

/** A subject's page. */
@Composable
fun SettingsPageScreen(
    page: SettingsPage,
    onBack: () -> Unit,
    onOpenModeEditor: (modeId: String?) -> Unit,
    onOpenGlassesSetup: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    modesViewModel: ModesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    RefreshOnResume(viewModel)
    SettingsScaffold(
        title = stringResource(page.title),
        onBack = onBack,
        compactTitle = true,
        snackbarHostState = snackbarHostState,
    ) {
        when (page) {
            SettingsPage.SERVER -> ServerContent(
                state = state,
                actions = ServerActions(
                    onHostChange = viewModel::onHostChange,
                    onPortChange = viewModel::onPortChange,
                    onSecureChange = viewModel::onSecureChange,
                    onTokenChange = viewModel::onTokenChange,
                    onToggleTokenVisible = viewModel::onToggleTokenVisible,
                    onModeChange = viewModel::onModeChange,
                    onGatewayKeyChange = viewModel::onGatewayKeyChange,
                    onToggleGatewayKeyVisible = viewModel::onToggleGatewayKeyVisible,
                    onSave = viewModel::save,
                    onTest = viewModel::testConnection,
                ),
            )
            SettingsPage.MODES -> ModesContent(modesViewModel, snackbarHostState, onOpenModeEditor)
            SettingsPage.CAMERA -> CameraContent(
                state = state,
                actions = CameraActions(
                    onFrameIntervalChange = viewModel::onFrameIntervalChange,
                    onJpegQualityChange = viewModel::onJpegQualityChange,
                    onChangeFinished = viewModel::saveCamera,
                    onSourceSelected = viewModel::onSourceSelected,
                ),
            )
            SettingsPage.GLASSES -> GlassesContent(
                state = state,
                actions = GlassesActions(
                    onConnect = viewModel::connectGlasses,
                    onDisconnect = viewModel::disconnectGlasses,
                    onOpenSetup = onOpenGlassesSetup,
                    onSimulatedChange = viewModel::onSimulatedGlassesChange,
                    onOpenUpdate = viewModel::openGlassesUpdate,
                ),
            )
            SettingsPage.VOICE -> VoiceContent(
                state = state,
                actions = VoiceActions(
                    onOpenLanguages = viewModel::refreshLanguages,
                    onLanguageSelected = viewModel::onSpeechLanguageSelected,
                    onDownloadLanguage = viewModel::downloadLanguage,
                    onPauseChange = viewModel::onPauseThresholdChange,
                    onPauseChangeFinished = viewModel::savePauseThreshold,
                    onKeyChange = viewModel::onElevenLabsKeyChange,
                    onToggleKeyVisible = viewModel::onToggleElevenLabsKeyVisible,
                    onSaveKey = viewModel::saveElevenLabsKey,
                    onRemoveKey = viewModel::removeElevenLabsKey,
                    onVoiceSelected = viewModel::onElevenLabsVoiceSelected,
                    onWakeWordChange = viewModel::onWakeWordChange,
                    onPhoneVoiceSelected = viewModel::onPhoneVoiceSelected,
                    onHeyMetaChange = viewModel::onHeyMetaChange,
                    onListenOnOpenChange = viewModel::onListenOnOpenChange,
                ),
            )
            SettingsPage.LOCATION -> LocationContent(
                state = state,
                actions = LocationActions(
                    onShareChange = viewModel::onShareLocationChange,
                    onRequestAccess = viewModel::requestLocationAccess,
                ),
            )
            SettingsPage.ASSISTANT -> AssistantContent(hiltViewModel())
            SettingsPage.BACKGROUND -> BackgroundContent(state)
        }
    }
}

/** Back from system settings: battery, notification, location and "Appear on top" states may have changed. */
@Composable
private fun RefreshOnResume(viewModel: SettingsViewModel) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshBackground()
        onPauseOrDispose { }
    }
}

@Composable
internal fun SettingsIndex(
    state: SettingsUiState,
    modes: ModesUiState,
    onBack: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    SettingsScaffold(title = stringResource(R.string.settings_title), onBack = onBack, compactTitle = false) {
        ConnectionCard(state, onConnect, onDisconnect)
        NoxiCard {
            SettingsPage.entries.forEachIndexed { index, page ->
                if (index > 0) RowDivider(RowInsetTile)
                val summary = summary(page, state, modes)
                ListRow(
                    title = stringResource(page.title),
                    subtitle = summary.text,
                    subtitleColor = summary.color,
                    subtitleMaxLines = 2,
                    leading = { IconTile(page.icon) },
                    chevron = true,
                    onClick = { onOpenPage(page) },
                )
            }
        }
        AboutFooter()
    }
}

/** The state of the connection, and the one action it allows. */
@Composable
private fun ConnectionCard(state: SettingsUiState, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    NoxiCard {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ConnectionStatus(state.connection, showDetail = true)
                // Which server Auto found, or the fixed mode reached (PARITY J10).
                val type = state.serverType
                if (type != null && state.connection.isActive) {
                    Text(
                        text = stringResource(
                            if (type == ServerType.GATEWAY) R.string.settings_server_is_gateway else R.string.settings_server_is_channel,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Graphite.Label3,
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
            }
            if (state.connection.isActive) {
                NoxiButton(stringResource(R.string.settings_disconnect), onClick = onDisconnect, small = true)
            } else {
                NoxiButton(
                    stringResource(R.string.settings_connect),
                    onClick = onConnect,
                    style = ButtonStyle.PRIMARY,
                    small = true,
                    enabled = state.loaded,
                )
            }
        }
    }
}

/** What a subject is set to, in a line under its name; a problem in its status colour. */
private class Summary(val text: String, val color: Color = Graphite.Label3)

@Composable
private fun summary(page: SettingsPage, state: SettingsUiState, modes: ModesUiState): Summary = when (page) {
    SettingsPage.SERVER -> when {
        state.secretsUnreadable -> Summary(stringResource(R.string.settings_summary_server_secret), Graphite.Danger)
        state.host.isBlank() -> Summary(stringResource(R.string.settings_summary_server_none), Graphite.Warning)
        else -> Summary(pair(state.host.trim(), stringResource(modeLabel(state.mode))))
    }
    SettingsPage.MODES -> {
        val shown = modes.builtIn.count { it.shown } + modes.custom.size
        Summary(pluralStringResource(R.plurals.settings_summary_modes, shown, modes.active.name, shown))
    }
    SettingsPage.CAMERA -> {
        val source = stringResource(if (state.source == FrameSourceType.GLASSES) R.string.settings_source_glasses else R.string.settings_source_phone)
        val status = state.cameraStatus
        if (status is FrameSourceStatus.Error) {
            Summary(pair(source, frameStatusLabel(status)), Graphite.Danger)
        } else {
            Summary(stringResource(R.string.settings_summary_camera, source, state.camera.frameIntervalMs / 1000.0))
        }
    }
    SettingsPage.GLASSES -> {
        val glasses = state.glasses
        val registration = stringResource(registrationLabel(glasses.registration))
        Summary(
            text = glasses.deviceName?.let { pair(it, registration) } ?: registration,
            color = if (glasses.problem != null || state.bluetoothDenied != null) Graphite.Warning else Graphite.Label3,
        )
    }
    SettingsPage.VOICE -> when {
        !state.speechAvailable -> Summary(stringResource(R.string.settings_summary_voice_none), Graphite.Danger)
        else -> Summary(
            text = pair(
                stringResource(
                    when {
                        state.speech.wakeWord -> R.string.settings_summary_wake_on
                        state.speech.heyMeta -> R.string.settings_summary_hey_meta_on
                        else -> R.string.settings_summary_wake_off
                    },
                ),
                languageName(state.speech.languageTag),
            ),
            color = if (state.wakeMicDenied != null) Graphite.Warning else Graphite.Label3,
        )
    }
    SettingsPage.LOCATION -> {
        val maps = stringResource(if (state.mapsAvailable) R.string.settings_summary_maps else R.string.settings_summary_no_maps)
        when {
            !state.location.shareWithClaude -> Summary(pair(stringResource(R.string.settings_summary_location_off), maps))
            !state.locationGranted -> Summary(pair(stringResource(R.string.settings_summary_location_needed), maps), Graphite.Warning)
            else -> Summary(pair(stringResource(R.string.settings_summary_location_shared), maps))
        }
    }
    SettingsPage.ASSISTANT -> Summary(
        pair(
            stringResource(R.string.settings_summary_assistant),
            stringResource(
                if (state.assistant.announceMessages) R.string.settings_summary_assistant_messages_on else R.string.settings_summary_assistant_messages_off,
            ),
        ),
    )
    SettingsPage.BACKGROUND -> when {
        state.batteryOptimized -> Summary(stringResource(R.string.settings_summary_battery_optimized), Graphite.Warning)
        !state.notificationsAllowed -> Summary(stringResource(R.string.settings_summary_notifications_off), Graphite.Warning)
        else -> Summary(stringResource(R.string.settings_summary_background_ok))
    }
}

@Composable
private fun pair(first: String, second: String): String = stringResource(R.string.settings_summary_pair, first, second)

/** Who made the app and on what (ARCHITECTURE.md §15): the logo, name, version and notice. */
@Composable
private fun AboutFooter() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The wordmark names the app; TalkBack reads "Noxi Vision".
        NoxiLogo(width = 120.dp, modifier = Modifier.padding(bottom = 4.dp))
        rememberAppVersion()?.let {
            Text(
                text = stringResource(R.string.settings_about_version, it),
                style = MaterialTheme.typography.bodySmall,
                color = Graphite.Label3,
            )
        }
        Text(
            text = stringResource(R.string.settings_about_notice),
            style = MaterialTheme.typography.bodySmall,
            color = Graphite.Label3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 16.dp, end = 16.dp),
        )
    }
}
