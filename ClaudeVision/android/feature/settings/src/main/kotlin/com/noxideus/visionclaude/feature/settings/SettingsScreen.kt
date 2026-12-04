package com.noxideus.visionclaude.feature.settings

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.visionclaude.core.model.ElevenLabsVoices
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.OnDeviceStatus
import com.noxideus.visionclaude.core.model.SpeechLanguageOption
import com.noxideus.visionclaude.core.model.SpeechSettings
import com.noxideus.visionclaude.core.model.isActive
import com.noxideus.visionclaude.core.network.ConnectionTestResult
import com.noxideus.visionclaude.core.ui.component.ConnectionStatus
import com.noxideus.visionclaude.core.ui.component.frameStatusLabel
import com.noxideus.visionclaude.core.ui.component.statusColor
import com.noxideus.visionclaude.core.ui.component.unreachableText
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.openAppSettings
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange
import com.noxideus.visionclaude.core.ui.theme.StatusColors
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
    SettingsContent(
        state = state,
        snackbarHostState = snackbarHostState,
        modesSection = { ModesSection(modesViewModel, snackbarHostState, onOpenModeEditor) },
        onBack = onBack,
        onHostChange = viewModel::onHostChange,
        onPortChange = viewModel::onPortChange,
        onTokenChange = viewModel::onTokenChange,
        onToggleTokenVisible = viewModel::onToggleTokenVisible,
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
        ),
    )
}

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
)

@OptIn(ExperimentalMaterial3Api::class)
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
    onSave: () -> Unit,
    onTest: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    camera: CameraActions,
    glasses: GlassesActions,
    voice: VoiceActions,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(VcIcons.ArrowBack), contentDescription = stringResource(R.string.settings_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ConnectionCard(state, onConnect, onDisconnect)
            ServerSection(state, onHostChange, onPortChange, onTokenChange, onToggleTokenVisible)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onSave, enabled = state.loaded && state.dirty, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (state.dirty || !state.loaded) R.string.settings_save else R.string.settings_saved))
                }
                OutlinedButton(
                    onClick = onTest,
                    enabled = state.loaded && state.test != TestState.Running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(if (state.test == TestState.Running) R.string.settings_testing else R.string.settings_test))
                }
            }
            TestResultView(state.test)
            modesSection()
            CameraSection(state, camera)
            GlassesSection(state, glasses)
            VoiceSection(state, voice)
            ElevenLabsSection(state, voice)
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ConnectionCard(state: SettingsUiState, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_connection))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConnectionStatus(state.connection, showDetail = true, modifier = Modifier.weight(1f))
                if (state.connection.isActive) {
                    OutlinedButton(onClick = onDisconnect) { Text(stringResource(R.string.settings_disconnect)) }
                } else {
                    Button(onClick = onConnect, enabled = state.loaded) { Text(stringResource(R.string.settings_connect)) }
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
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_server))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.host,
                onValueChange = onHostChange,
                label = { Text(stringResource(R.string.settings_host)) },
                placeholder = { Text(stringResource(R.string.settings_host_placeholder)) },
                isError = state.hostError != null,
                supportingText = state.hostError?.let { { Text(errorText(it, R.string.settings_error_host_invalid)) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.port,
                onValueChange = onPortChange,
                label = { Text(stringResource(R.string.settings_port)) },
                isError = state.portError != null,
                supportingText = state.portError?.let { { Text(errorText(it, R.string.settings_error_port_invalid)) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(0.45f),
            )
        }
        OutlinedTextField(
            value = state.token,
            onValueChange = onTokenChange,
            label = { Text(stringResource(R.string.settings_token)) },
            isError = state.tokenError != null,
            supportingText = state.tokenError?.let { { Text(errorText(it, R.string.settings_error_required)) } },
            singleLine = true,
            visualTransformation = if (state.tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            trailingIcon = {
                Row {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)
                        if (!text.isNullOrBlank()) onTokenChange(text.toString().trim())
                    }) {
                        Icon(painterResource(VcIcons.ContentPaste), contentDescription = stringResource(R.string.settings_token_paste))
                    }
                    IconButton(onClick = onToggleTokenVisible) {
                        Icon(
                            painterResource(if (state.tokenVisible) VcIcons.VisibilityOff else VcIcons.Visibility),
                            contentDescription = stringResource(if (state.tokenVisible) R.string.settings_token_hide else R.string.settings_token_show),
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.secretsUnreadable) {
            Text(
                stringResource(R.string.settings_secrets_unreadable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            stringResource(R.string.settings_token_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * PARITY H12, J4: source picker, the active source's status, frame interval 0.5–5.0 s (step 0.5),
 * JPEG quality 10–100 % (step 5). Both sources use the same interval and quality.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CameraSection(state: SettingsUiState, actions: CameraActions) {
    val camera = state.camera
    val sources = FrameSourceType.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_camera))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            sources.forEachIndexed { index, source ->
                SegmentedButton(
                    selected = state.source == source,
                    onClick = { actions.onSourceSelected(source) },
                    shape = SegmentedButtonDefaults.itemShape(index, sources.size),
                    icon = {
                        Icon(
                            painterResource(if (source == FrameSourceType.GLASSES) VcIcons.Eyeglasses else VcIcons.Smartphone),
                            contentDescription = null,
                            modifier = Modifier.size(SegmentedButtonDefaults.IconSize),
                        )
                    },
                ) {
                    Text(stringResource(if (source == FrameSourceType.GLASSES) R.string.settings_source_glasses else R.string.settings_source_phone))
                }
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val glassesActive = state.source == FrameSourceType.GLASSES
                    Icon(
                        painterResource(if (glassesActive) VcIcons.Eyeglasses else VcIcons.PhotoCamera),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        stringResource(if (glassesActive) R.string.settings_camera_glasses else R.string.settings_camera_phone),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(state.cameraStatus.statusColor()),
                    )
                    Text(
                        frameStatusLabel(state.cameraStatus),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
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
        Text(
            stringResource(R.string.settings_camera_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** PARITY J5, E9, F8, F9: speech language, pause before sending, which voice reads replies. */
@Composable
private fun VoiceSection(state: SettingsUiState, actions: VoiceActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val selected = state.languages.firstOrNull { it.tag == state.speech.languageTag }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_voice))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!state.speechAvailable) {
                    Text(
                        stringResource(R.string.settings_speech_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            actions.onOpenLanguages()
                            picking = true
                        },
                ) {
                    Icon(painterResource(VcIcons.Mic), contentDescription = null, modifier = Modifier.size(20.dp))
                    Column(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    ) {
                        Text(stringResource(R.string.settings_speech_language), style = MaterialTheme.typography.bodyLarge)
                        selected?.let { option ->
                            languageStatus(option)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Text(
                        languageName(state.speech.languageTag),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selected?.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                    OutlinedButton(onClick = { actions.onDownloadLanguage(selected.tag) }) {
                        Icon(painterResource(VcIcons.Download), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.settings_language_download), modifier = Modifier.padding(start = 8.dp))
                    }
                }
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(VcIcons.VolumeUp), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.settings_reply_voice),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(
                            stringResource(if (state.elevenLabsEnabled) R.string.settings_reply_voice_elevenlabs else R.string.settings_reply_voice_system),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        HelpText(stringResource(R.string.settings_voice_help))
        HelpText(stringResource(R.string.settings_voice_server_note))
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (option.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                IconButton(onClick = { actions.onDownloadLanguage(option.tag) }) {
                    Icon(painterResource(VcIcons.Download), contentDescription = stringResource(R.string.settings_language_download))
                }
            }
        }
    }
}

/** PARITY J6: the app's own key (encrypted) and, once a key is saved, the voice picker. */
@Composable
private fun ElevenLabsSection(state: SettingsUiState, actions: VoiceActions) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.settings_section_elevenlabs))
        OutlinedTextField(
            value = state.elevenLabsKey,
            onValueChange = actions.onKeyChange,
            label = { Text(stringResource(R.string.settings_elevenlabs_key)) },
            singleLine = true,
            visualTransformation = if (state.elevenLabsKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            trailingIcon = {
                Row {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)
                        if (!text.isNullOrBlank()) actions.onKeyChange(text.toString().trim())
                    }) {
                        Icon(painterResource(VcIcons.ContentPaste), contentDescription = stringResource(R.string.settings_elevenlabs_key_paste))
                    }
                    IconButton(onClick = actions.onToggleKeyVisible) {
                        Icon(
                            painterResource(if (state.elevenLabsKeyVisible) VcIcons.VisibilityOff else VcIcons.Visibility),
                            contentDescription = stringResource(
                                if (state.elevenLabsKeyVisible) R.string.settings_elevenlabs_key_hide else R.string.settings_elevenlabs_key_show,
                            ),
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = actions.onSaveKey, enabled = state.loaded && state.elevenLabsDirty, modifier = Modifier.weight(1f)) {
                Text(stringResource(if (state.elevenLabsDirty || !state.elevenLabsEnabled) R.string.settings_save else R.string.settings_saved))
            }
            OutlinedButton(onClick = actions.onRemoveKey, enabled = state.elevenLabsEnabled, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_elevenlabs_remove))
            }
        }
        if (state.elevenLabsEnabled) {
            val voice = ElevenLabsVoices.byId(state.elevenLabsVoiceId)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { picking = true }
                        .padding(16.dp),
                ) {
                    Icon(painterResource(VcIcons.GraphicEq), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.settings_elevenlabs_voice),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f),
                    )
                    Text(voice.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HelpText(stringResource(R.string.settings_elevenlabs_help))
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
                Text(voice.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A scrollable single-choice list in a dialog; a tap on a row picks it. */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    footer: String? = null,
    row: @Composable androidx.compose.foundation.layout.RowScope.(T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEach { option ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected(option), role = Role.RadioButton) { onSelect(option) }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(
                            selected = selected(option),
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = AnthropicOrange),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .weight(1f),
                        ) { row(option) }
                    }
                }
                footer?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_dialog_close)) } },
    )
}

@Composable
internal fun HelpText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = position,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            onValueChangeFinished = onChangeFinished,
            colors = SliderDefaults.colors(thumbColor = AnthropicOrange, activeTrackColor = AnthropicOrange),
        )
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
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.settings_testing), style = MaterialTheme.typography.bodyMedium)
        }
        is TestState.PermissionDenied -> Column {
            ResultLine(ok = false, text = stringResource(R.string.settings_test_permission))
            if (test.permanently) {
                TextButton(onClick = { context.openAppSettings() }) { Text(stringResource(R.string.settings_test_permission_open)) }
            }
        }
        is TestState.Done -> {
            val result = test.result
            ResultLine(ok = result is ConnectionTestResult.ChannelOk, text = testResultText(result))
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
    ConnectionTestResult.GatewayDetected -> stringResource(R.string.settings_test_gateway)
    ConnectionTestResult.UnknownServer -> stringResource(R.string.settings_test_unknown)
    ConnectionTestResult.NoHandshake -> stringResource(R.string.settings_test_no_handshake)
    ConnectionTestResult.InvalidAddress -> stringResource(R.string.settings_test_invalid)
}

@Composable
private fun ResultLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painter = painterResource(if (ok) VcIcons.CheckCircle else VcIcons.Error),
            contentDescription = null,
            tint = if (ok) StatusColors.Green else StatusColors.Red,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
