package com.noxideus.noxivision.feature.settings

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.OnDeviceStatus
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.SpeechLanguageOption
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.isActive
import com.noxideus.noxivision.core.network.ConnectionTestResult
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.ConnectionStatus
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowInsetGlyph
import com.noxideus.noxivision.core.ui.component.ScreenHeader
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.component.SectionLabel
import com.noxideus.noxivision.core.ui.component.SegmentedControl
import com.noxideus.noxivision.core.ui.component.Spacing
import com.noxideus.noxivision.core.ui.component.StatusDot
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiLogo
import com.noxideus.noxivision.core.ui.component.NoxiDialog
import com.noxideus.noxivision.core.ui.component.NoxiSlider
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.NoxiTextField
import com.noxideus.noxivision.core.ui.component.frameStatusLabel
import com.noxideus.noxivision.core.ui.component.rememberAppVersion
import com.noxideus.noxivision.core.ui.component.statusColor
import com.noxideus.noxivision.core.ui.component.unreachableText
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenModeEditor: (modeId: String?) -> Unit,
    onOpenGlassesSetup: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    modesViewModel: ModesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // Back from system settings: battery and notification access may have changed.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshBackground()
        onPauseOrDispose { }
    }
    SettingsContent(
        state = state,
        snackbarHostState = snackbarHostState,
        modesSection = { ModesSection(modesViewModel, snackbarHostState, onOpenModeEditor) },
        onBack = onBack,
        onHostChange = viewModel::onHostChange,
        onPortChange = viewModel::onPortChange,
        onTokenChange = viewModel::onTokenChange,
        onToggleTokenVisible = viewModel::onToggleTokenVisible,
        gateway = GatewayActions(
            onModeChange = viewModel::onModeChange,
            onKeyChange = viewModel::onGatewayKeyChange,
            onToggleKeyVisible = viewModel::onToggleGatewayKeyVisible,
        ),
        onSave = viewModel::save,
        onTest = viewModel::testConnection,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
        camera = CameraActions(
            onFrameIntervalChange = viewModel::onFrameIntervalChange,
            onJpegQualityChange = viewModel::onJpegQualityChange,
            onChangeFinished = viewModel::saveCamera,
            onSourceSelected = viewModel::onSourceSelected,
        ),
        glasses = GlassesActions(
            onConnect = viewModel::connectGlasses,
            onDisconnect = viewModel::disconnectGlasses,
            onOpenSetup = onOpenGlassesSetup,
            onSimulatedChange = viewModel::onSimulatedGlassesChange,
        ),
        voice = VoiceActions(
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
        ),
    )
}

/** Connection mode and gateway key (PARITY J10). */
internal class GatewayActions(
    val onModeChange: (ConnectionMode) -> Unit,
    val onKeyChange: (String) -> Unit,
    val onToggleKeyVisible: () -> Unit,
)

internal class CameraActions(
    val onFrameIntervalChange: (Long) -> Unit,
    val onJpegQualityChange: (Int) -> Unit,
    val onChangeFinished: () -> Unit,
    val onSourceSelected: (FrameSourceType) -> Unit,
)

internal class VoiceActions(
    val onOpenLanguages: () -> Unit,
    val onLanguageSelected: (String) -> Unit,
    val onDownloadLanguage: (String) -> Unit,
    val onPauseChange: (Long) -> Unit,
    val onPauseChangeFinished: () -> Unit,
    val onKeyChange: (String) -> Unit,
    val onToggleKeyVisible: () -> Unit,
    val onSaveKey: () -> Unit,
    val onRemoveKey: () -> Unit,
    val onVoiceSelected: (String) -> Unit,
    val onWakeWordChange: (Boolean) -> Unit,
)

@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    /** PARITY I5–I8, after the server settings as on iOS. */
    modesSection: @Composable () -> Unit,
    onBack: () -> Unit,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisible: () -> Unit,
    gateway: GatewayActions,
    onSave: () -> Unit,
    onTest: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    camera: CameraActions,
    glasses: GlassesActions,
    voice: VoiceActions,
) {
    Scaffold(
        containerColor = Graphite.Ground,
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.settings_title),
                onBack = onBack,
                backDescription = stringResource(R.string.settings_back),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        SettingsColumn(Modifier.padding(padding)) {
            ConnectionSection(state, onConnect, onDisconnect)
            ServerSection(state, onHostChange, onPortChange, onTokenChange, onToggleTokenVisible, gateway, onSave, onTest)
            modesSection()
            CameraSection(state, camera)
            GlassesSection(state, glasses)
            VoiceSection(state, voice)
            ElevenLabsSection(state, voice)
            BackgroundSection(state)
            AboutFooter()
        }
    }
}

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
        NoxiLogo(width = 44.dp, tint = Graphite.Label3, decorative = true)
        Text(
            text = stringResource(R.string.settings_about_name),
            style = MaterialTheme.typography.labelMedium,
            color = Graphite.Label2,
            modifier = Modifier.padding(top = 4.dp),
        )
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

/** A settings page's scrolling column: the 16 dp gutter, 24 dp between sections. */
@Composable
internal fun SettingsColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.Gutter, end = Spacing.Gutter, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.Section),
        content = content,
    )
}

@Composable
private fun ConnectionSection(state: SettingsUiState, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    Section(title = stringResource(R.string.settings_section_connection)) {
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
}

@Composable
private fun ServerSection(
    state: SettingsUiState,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisible: () -> Unit,
    gateway: GatewayActions,
    onSave: () -> Unit,
    onTest: () -> Unit,
) {
    val context = LocalContext.current
    val paste: ((String) -> Unit) -> Unit = { onText ->
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)
        if (!text.isNullOrBlank()) onText(text.toString().trim())
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(stringResource(R.string.settings_section_server))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoxiTextField(
                value = state.host,
                onValueChange = onHostChange,
                label = stringResource(R.string.settings_host),
                placeholder = stringResource(R.string.settings_host_placeholder),
                error = state.hostError?.let { errorText(it, R.string.settings_error_host_invalid) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                modifier = Modifier.weight(1f),
            )
            NoxiTextField(
                value = state.port,
                onValueChange = onPortChange,
                label = stringResource(R.string.settings_port),
                error = state.portError?.let { errorText(it, R.string.settings_error_port_invalid) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(0.45f),
            )
        }
        SegmentedControl(
            options = ConnectionMode.entries,
            selected = state.mode,
            onSelect = gateway.onModeChange,
            label = { stringResource(modeLabel(it)) },
        )
        SectionFooter(stringResource(modeHelp(state.mode)))
        if (state.mode != ConnectionMode.GATEWAY) TokenField(state, onTokenChange, onToggleTokenVisible, paste)
        if (state.mode != ConnectionMode.CHANNEL) {
            NoxiTextField(
                value = state.gatewayKey,
                onValueChange = gateway.onKeyChange,
                label = stringResource(R.string.settings_gateway_key),
                singleLine = true,
                visualTransformation = if (state.gatewayKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                trailingIcon = {
                    SecretFieldActions(
                        visible = state.gatewayKeyVisible,
                        pasteDescription = stringResource(R.string.settings_gateway_key_paste),
                        showDescription = stringResource(R.string.settings_gateway_key_show),
                        hideDescription = stringResource(R.string.settings_gateway_key_hide),
                        onPaste = { paste(gateway.onKeyChange) },
                        onToggleVisible = gateway.onToggleKeyVisible,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SectionFooter(stringResource(R.string.settings_gateway_key_help))
        }
        if (state.secretsUnreadable) {
            SectionFooter(stringResource(R.string.settings_secrets_unreadable), color = Graphite.Danger)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoxiButton(
                text = stringResource(if (state.dirty || !state.loaded) R.string.settings_save else R.string.settings_saved),
                onClick = onSave,
                style = ButtonStyle.PRIMARY,
                enabled = state.loaded && state.dirty,
                modifier = Modifier.weight(1f),
            )
            NoxiButton(
                text = stringResource(if (state.test == TestState.Running) R.string.settings_testing else R.string.settings_test),
                onClick = onTest,
                enabled = state.loaded && state.test != TestState.Running,
                modifier = Modifier.weight(1f),
            )
        }
        TestResultView(state.test)
    }
}

/** The channel token (PARITY J1), with paste and show / hide. */
@Composable
private fun TokenField(
    state: SettingsUiState,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisible: () -> Unit,
    paste: ((String) -> Unit) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoxiTextField(
            value = state.token,
            onValueChange = onTokenChange,
            label = stringResource(R.string.settings_token),
            error = state.tokenError?.let { errorText(it, R.string.settings_error_required) },
            singleLine = true,
            visualTransformation = if (state.tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            trailingIcon = {
                SecretFieldActions(
                    visible = state.tokenVisible,
                    pasteDescription = stringResource(R.string.settings_token_paste),
                    showDescription = stringResource(R.string.settings_token_show),
                    hideDescription = stringResource(R.string.settings_token_hide),
                    onPaste = { paste(onTokenChange) },
                    onToggleVisible = onToggleTokenVisible,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        SectionFooter(stringResource(R.string.settings_token_help))
    }
}

private fun modeLabel(mode: ConnectionMode): Int = when (mode) {
    ConnectionMode.AUTO -> R.string.settings_mode_auto
    ConnectionMode.CHANNEL -> R.string.settings_mode_channel
    ConnectionMode.GATEWAY -> R.string.settings_mode_gateway
}

private fun modeHelp(mode: ConnectionMode): Int = when (mode) {
    ConnectionMode.AUTO -> R.string.settings_mode_auto_help
    ConnectionMode.CHANNEL -> R.string.settings_mode_channel_help
    ConnectionMode.GATEWAY -> R.string.settings_mode_gateway_help
}

/**
 * ARCHITECTURE.md §8, PARITY L7: the session goes on with the screen off under a notification.
 * Battery optimization can still stop it; the app explains and links to its system page, where
 * Battery can be set to Unrestricted. It never asks for the exemption itself.
 */
@Composable
private fun BackgroundSection(state: SettingsUiState) {
    val context = LocalContext.current
    Section(title = stringResource(R.string.settings_section_background), footer = stringResource(R.string.settings_background_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_battery),
                subtitle = stringResource(
                    if (state.batteryOptimized) R.string.settings_battery_optimized_help else R.string.settings_battery_unrestricted_help,
                ),
                icon = NoxiIcons.Bolt,
                trailing = {
                    StatusValue(
                        if (state.batteryOptimized) Graphite.Warning else Graphite.Success,
                        stringResource(if (state.batteryOptimized) R.string.settings_battery_optimized else R.string.settings_battery_unrestricted),
                    )
                },
                chevron = state.batteryOptimized,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = if (state.batteryOptimized) ({ context.openAppSettings() }) else null,
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
            if (!state.notificationsAllowed) {
                RowDivider()
                ListRow(
                    title = stringResource(R.string.settings_notifications),
                    subtitle = stringResource(R.string.settings_notifications_off_help),
                    icon = NoxiIcons.Error,
                    trailing = { StatusValue(Graphite.Warning, stringResource(R.string.settings_notifications_off)) },
                    chevron = true,
                    chevronIcon = NoxiIcons.OpenInNew,
                    onClick = { context.openAppSettings() },
                    onClickLabel = stringResource(R.string.settings_battery_open),
                )
            }
        }
    }
}

/** Paste and show / hide, at the end of a secret field. */
@Composable
private fun SecretFieldActions(
    visible: Boolean,
    pasteDescription: String,
    showDescription: String,
    hideDescription: String,
    onPaste: () -> Unit,
    onToggleVisible: () -> Unit,
) {
    Row {
        IconButton(onClick = onPaste) {
            Icon(painterResource(NoxiIcons.ContentPaste), contentDescription = pasteDescription)
        }
        IconButton(onClick = onToggleVisible) {
            Icon(
                painterResource(if (visible) NoxiIcons.VisibilityOff else NoxiIcons.Visibility),
                contentDescription = if (visible) hideDescription else showDescription,
            )
        }
    }
}

/**
 * PARITY H12, J4: source picker, the active source's status, frame interval 0.5–5.0 s (step 0.5),
 * JPEG quality 10–100 % (step 5). Both sources use the same interval and quality.
 */
@Composable
private fun CameraSection(state: SettingsUiState, actions: CameraActions) {
    val camera = state.camera
    val glassesActive = state.source == FrameSourceType.GLASSES
    Section(title = stringResource(R.string.settings_section_camera), footer = stringResource(R.string.settings_camera_help)) {
        SegmentedControl(
            options = FrameSourceType.entries,
            selected = state.source,
            onSelect = actions.onSourceSelected,
            label = { stringResource(if (it == FrameSourceType.GLASSES) R.string.settings_source_glasses else R.string.settings_source_phone) },
            icon = { if (it == FrameSourceType.GLASSES) NoxiIcons.Eyeglasses else NoxiIcons.Smartphone },
        )
        NoxiCard {
            ListRow(
                title = stringResource(if (glassesActive) R.string.settings_camera_glasses else R.string.settings_camera_phone),
                icon = if (glassesActive) NoxiIcons.Eyeglasses else NoxiIcons.PhotoCamera,
                trailing = { StatusValue(state.cameraStatus.statusColor(), frameStatusLabel(state.cameraStatus)) },
            )
            RowDivider()
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SliderSetting(
                    label = stringResource(R.string.settings_camera_interval),
                    value = stringResource(R.string.settings_camera_interval_value, camera.frameIntervalMs / 1000.0),
                    position = camera.frameIntervalMs.toFloat(),
                    range = FrameConfig.FRAME_INTERVAL_RANGE_MS.let { it.first.toFloat()..it.last.toFloat() },
                    steps = stepsBetween(FrameConfig.FRAME_INTERVAL_RANGE_MS.first, FrameConfig.FRAME_INTERVAL_RANGE_MS.last, FrameConfig.FRAME_INTERVAL_STEP_MS),
                    onChange = { actions.onFrameIntervalChange(it.roundToLong()) },
                    onChangeFinished = actions.onChangeFinished,
                )
                SliderSetting(
                    label = stringResource(R.string.settings_camera_quality),
                    value = stringResource(R.string.settings_camera_quality_value, camera.jpegQuality),
                    position = camera.jpegQuality.toFloat(),
                    range = FrameConfig.JPEG_QUALITY_RANGE.let { it.first.toFloat()..it.last.toFloat() },
                    steps = stepsBetween(
                        FrameConfig.JPEG_QUALITY_RANGE.first.toLong(),
                        FrameConfig.JPEG_QUALITY_RANGE.last.toLong(),
                        FrameConfig.JPEG_QUALITY_STEP.toLong(),
                    ),
                    onChange = { actions.onJpegQualityChange(it.roundToInt()) },
                    onChangeFinished = actions.onChangeFinished,
                )
            }
        }
    }
}

/** A status at the end of a row: its dot in the semantic colour, then the word in label 2. */
@Composable
private fun StatusValue(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(color)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
    }
}

/** PARITY J5, E9, F8, F9: speech language, pause before sending, which voice reads replies. */
@Composable
private fun VoiceSection(state: SettingsUiState, actions: VoiceActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val selected = state.languages.firstOrNull { it.tag == state.speech.languageTag }
    Section(title = stringResource(R.string.settings_section_voice)) {
        NoxiCard {
            if (!state.speechAvailable) {
                Text(
                    stringResource(R.string.settings_speech_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Graphite.Danger,
                    modifier = Modifier.padding(16.dp),
                )
                RowDivider()
            }
            ListRow(
                title = stringResource(R.string.settings_wake_word),
                subtitle = stringResource(R.string.settings_wake_word_help),
                icon = NoxiIcons.GraphicEq,
                // The row handles the tap, so TalkBack reads one switch with its name.
                trailing = { NoxiSwitch(checked = state.speech.wakeWord, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.speech.wakeWord,
                    role = Role.Switch,
                    onValueChange = actions.onWakeWordChange,
                ),
            )
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_speech_language),
                subtitle = selected?.let { languageStatus(it) },
                icon = NoxiIcons.Mic,
                value = languageName(state.speech.languageTag),
                chevron = true,
                onClick = {
                    actions.onOpenLanguages()
                    picking = true
                },
            )
            if (selected?.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                NoxiButton(
                    text = stringResource(R.string.settings_language_download),
                    onClick = { actions.onDownloadLanguage(selected.tag) },
                    icon = NoxiIcons.Download,
                    small = true,
                    modifier = Modifier.padding(start = RowInsetGlyph, bottom = 12.dp),
                )
            }
            RowDivider()
            Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                SliderSetting(
                    label = stringResource(R.string.settings_pause),
                    value = stringResource(R.string.settings_pause_value, state.speech.pauseThresholdMs / 1000.0),
                    position = state.speech.pauseThresholdMs.toFloat(),
                    range = SpeechSettings.PAUSE_THRESHOLD_RANGE_MS.let { it.first.toFloat()..it.last.toFloat() },
                    steps = stepsBetween(
                        SpeechSettings.PAUSE_THRESHOLD_RANGE_MS.first,
                        SpeechSettings.PAUSE_THRESHOLD_RANGE_MS.last,
                        SpeechSettings.PAUSE_THRESHOLD_STEP_MS,
                    ),
                    onChange = { actions.onPauseChange(it.roundToLong()) },
                    onChangeFinished = actions.onPauseChangeFinished,
                )
            }
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_reply_voice),
                icon = NoxiIcons.VolumeUp,
                value = stringResource(if (state.elevenLabsEnabled) R.string.settings_reply_voice_elevenlabs else R.string.settings_reply_voice_system),
            )
        }
        state.wakeMicDenied?.let { denied -> WakeMicDeniedNotice(denied.permanently) }
        SectionFooter(stringResource(R.string.settings_voice_help))
        SectionFooter(stringResource(R.string.settings_voice_server_note))
    }
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.settings_speech_language),
            options = state.languages,
            selected = { it.tag == state.speech.languageTag },
            onSelect = {
                actions.onLanguageSelected(it.tag)
                picking = false
            },
            onDismiss = { picking = false },
            footer = if (state.languagesLoading) stringResource(R.string.settings_language_checking) else stringResource(R.string.settings_speech_language_help),
        ) { option ->
            Column(Modifier.weight(1f)) {
                Text(languageName(option.tag), style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(option.tag, languageStatus(option)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Graphite.Label3,
                )
            }
            if (option.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                IconButton(onClick = { actions.onDownloadLanguage(option.tag) }) {
                    Icon(
                        painterResource(NoxiIcons.Download),
                        contentDescription = stringResource(R.string.settings_language_download),
                        tint = Graphite.Label2,
                    )
                }
            }
        }
    }
}

/** "Hey Claude" stayed off because the microphone was refused; app settings when it can't be asked again. */
@Composable
private fun WakeMicDeniedNotice(permanently: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionFooter(
            stringResource(if (permanently) R.string.settings_wake_word_mic_denied_settings else R.string.settings_wake_word_mic_denied),
            color = Graphite.Danger,
        )
        if (permanently) {
            NoxiButton(
                text = stringResource(R.string.settings_open_android_settings),
                onClick = { context.openAppSettings() },
                small = true,
            )
        }
    }
}

/** PARITY J6: the app's own key (encrypted) and, once a key is saved, the voice picker. */
@Composable
private fun ElevenLabsSection(state: SettingsUiState, actions: VoiceActions) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(stringResource(R.string.settings_section_elevenlabs))
        NoxiTextField(
            value = state.elevenLabsKey,
            onValueChange = actions.onKeyChange,
            label = stringResource(R.string.settings_elevenlabs_key),
            singleLine = true,
            visualTransformation = if (state.elevenLabsKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            trailingIcon = {
                SecretFieldActions(
                    visible = state.elevenLabsKeyVisible,
                    pasteDescription = stringResource(R.string.settings_elevenlabs_key_paste),
                    showDescription = stringResource(R.string.settings_elevenlabs_key_show),
                    hideDescription = stringResource(R.string.settings_elevenlabs_key_hide),
                    onPaste = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)
                        if (!text.isNullOrBlank()) actions.onKeyChange(text.toString().trim())
                    },
                    onToggleVisible = actions.onToggleKeyVisible,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoxiButton(
                text = stringResource(if (state.elevenLabsDirty || !state.elevenLabsEnabled) R.string.settings_save else R.string.settings_saved),
                onClick = actions.onSaveKey,
                style = ButtonStyle.PRIMARY,
                enabled = state.loaded && state.elevenLabsDirty,
                modifier = Modifier.weight(1f),
            )
            NoxiButton(
                text = stringResource(R.string.settings_elevenlabs_remove),
                onClick = actions.onRemoveKey,
                style = ButtonStyle.DANGER,
                enabled = state.elevenLabsEnabled,
                modifier = Modifier.weight(1f),
            )
        }
        if (state.elevenLabsEnabled) {
            val voice = ElevenLabsVoices.byId(state.elevenLabsVoiceId)
            NoxiCard {
                ListRow(
                    title = stringResource(R.string.settings_elevenlabs_voice),
                    icon = NoxiIcons.GraphicEq,
                    value = voice.name,
                    chevron = true,
                    onClick = { picking = true },
                )
            }
        }
        SectionFooter(stringResource(R.string.settings_elevenlabs_help))
    }
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.settings_elevenlabs_voice_title),
            options = ElevenLabsVoices.all,
            selected = { it.id == state.elevenLabsVoiceId },
            onSelect = {
                actions.onVoiceSelected(it.id)
                picking = false
            },
            onDismiss = { picking = false },
        ) { voice ->
            Column(Modifier.weight(1f)) {
                Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                Text(voice.description, style = MaterialTheme.typography.bodySmall, color = Graphite.Label3)
            }
        }
    }
}

/** A scrollable single-choice list in a dialog; a tap on a row picks it, a check marks the choice. */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    footer: String? = null,
    row: @Composable RowScope.(T) -> Unit,
) {
    NoxiDialog(
        onDismissRequest = onDismiss,
        title = title,
        content = {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
            ) {
                options.forEach { option ->
                    val isSelected = selected(option)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(option) }
                            .padding(vertical = 8.dp),
                    ) {
                        row(option)
                        if (isSelected) {
                            Icon(painterResource(NoxiIcons.Check), contentDescription = null, tint = Graphite.Accent, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                footer?.let { SectionFooter(it, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
    ) {
        NoxiButton(stringResource(R.string.settings_dialog_close), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

/** "Arabic (Morocco)" in the phone's language. */
private fun languageName(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(Locale.getDefault()).ifBlank { tag } }

/** How this phone's recognizer handles the language; null when the phone can't tell (API < 33). */
@Composable
private fun languageStatus(option: SpeechLanguageOption): String? = when (option.onDevice) {
    OnDeviceStatus.INSTALLED -> stringResource(R.string.settings_language_installed)
    OnDeviceStatus.PENDING -> stringResource(R.string.settings_language_pending)
    OnDeviceStatus.DOWNLOADABLE -> stringResource(R.string.settings_language_downloadable)
    OnDeviceStatus.NONE -> stringResource(if (option.online == true) R.string.settings_language_online else R.string.settings_language_unsupported)
    null -> null
}

@Composable
private fun SliderSetting(
    label: String,
    value: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyLarge, color = Graphite.Label2)
        }
        NoxiSlider(value = position, onValueChange = onChange, valueRange = range, steps = steps, onValueChangeFinished = onChangeFinished)
    }
}

/** Material slider `steps`: the positions strictly between the two ends. */
private fun stepsBetween(first: Long, last: Long, step: Long): Int = ((last - first) / step - 1).toInt()

@Composable
private fun errorText(error: FieldError, invalidRes: Int): String = when (error) {
    FieldError.REQUIRED -> stringResource(R.string.settings_error_required)
    FieldError.INVALID -> stringResource(invalidRes)
}

@Composable
private fun TestResultView(test: TestState) {
    val context = LocalContext.current
    when (test) {
        TestState.Idle -> Unit
        TestState.Running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Graphite.Ink)
            Text(stringResource(R.string.settings_testing), style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
        }
        is TestState.PermissionDenied -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultLine(ok = false, text = stringResource(R.string.settings_test_permission))
            if (test.permanently) {
                NoxiButton(stringResource(R.string.settings_test_permission_open), onClick = { context.openAppSettings() }, small = true)
            }
        }
        is TestState.Done -> {
            val result = test.result
            ResultLine(ok = result is ConnectionTestResult.ChannelOk || result == ConnectionTestResult.GatewayOk, text = testResultText(result))
        }
    }
}

@Composable
private fun testResultText(result: ConnectionTestResult): String = when (result) {
    is ConnectionTestResult.ChannelOk -> stringResource(
        R.string.settings_test_ok,
        stringResource(
            when (result.serverTts) {
                true -> R.string.settings_test_tts_on
                false -> R.string.settings_test_tts_off
                null -> R.string.settings_test_tts_unknown
            },
        ),
    )
    ConnectionTestResult.TokenRejected -> stringResource(R.string.settings_test_token)
    is ConnectionTestResult.Unreachable -> stringResource(R.string.settings_test_unreachable, stringResource(unreachableText(result.reason)))
    is ConnectionTestResult.HttpError -> stringResource(R.string.settings_test_http, result.code)
    ConnectionTestResult.GatewayOk -> stringResource(R.string.settings_test_gateway_ok)
    ConnectionTestResult.GatewayKeyRejected -> stringResource(R.string.settings_test_gateway_key)
    is ConnectionTestResult.WrongServer -> stringResource(
        if (result.found == ServerType.GATEWAY) R.string.settings_test_wrong_gateway else R.string.settings_test_wrong_channel,
    )
    ConnectionTestResult.UnknownServer -> stringResource(R.string.settings_test_unknown)
    ConnectionTestResult.NoHandshake -> stringResource(R.string.settings_test_no_handshake)
    ConnectionTestResult.InvalidAddress -> stringResource(R.string.settings_test_invalid)
}

@Composable
private fun ResultLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painter = painterResource(if (ok) NoxiIcons.CheckCircle else NoxiIcons.Error),
            contentDescription = null,
            tint = if (ok) Graphite.Success else Graphite.Danger,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Graphite.Ink)
    }
}
