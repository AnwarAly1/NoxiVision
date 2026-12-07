package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.OnDeviceStatus
import com.noxideus.noxivision.core.model.PhoneVoices
import com.noxideus.noxivision.core.model.SpeechLanguageOption
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.ChoiceSheet
import com.noxideus.noxivision.core.ui.component.FormTextRow
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowIconButton
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite
import java.util.Locale
import kotlin.math.roundToLong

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
    val onPhoneVoiceSelected: (String) -> Unit,
    val onHeyMetaChange: (Boolean) -> Unit,
    val onListenOnOpenChange: (Boolean) -> Unit,
)

/**
 * Voice (PARITY J5, J6, E9, F8, F9; Phase 8): "Hey Meta", listening when opened, and "Hey Claude", then Speech (the language you speak,
 * the pause before sending), then Replies (who reads them aloud: the phone's voice, or ElevenLabs with a
 * key). A choice opens a sheet.
 */
@Composable
internal fun VoiceContent(state: SettingsUiState, actions: VoiceActions) {
    if (!state.speechAvailable) {
        SectionFooter(stringResource(R.string.settings_speech_unavailable), color = Graphite.Danger)
    }
    Section(title = null, footer = stringResource(R.string.settings_wake_word_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_hey_meta),
                subtitle = stringResource(R.string.settings_hey_meta_short),
                trailing = { NoxiSwitch(checked = state.speech.heyMeta, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.speech.heyMeta,
                    role = Role.Switch,
                    onValueChange = actions.onHeyMetaChange,
                ),
            )
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_listen_on_open),
                subtitle = stringResource(R.string.settings_listen_on_open_short),
                trailing = { NoxiSwitch(checked = state.speech.listenOnOpen, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.speech.listenOnOpen,
                    role = Role.Switch,
                    onValueChange = actions.onListenOnOpenChange,
                ),
            )
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_wake_word),
                subtitle = stringResource(R.string.settings_wake_word_short),
                // The row handles the tap, so TalkBack reads one switch with its name.
                trailing = { NoxiSwitch(checked = state.speech.wakeWord, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.speech.wakeWord,
                    role = Role.Switch,
                    onValueChange = actions.onWakeWordChange,
                ),
            )
        }
        state.wakeMicDenied?.let { denied -> WakeMicDeniedNotice(denied.permanently) }
    }
    SpeechSection(state, actions)
    PhoneVoiceSection(state, actions)
    RepliesSection(state, actions)
}

@Composable
private fun SpeechSection(state: SettingsUiState, actions: VoiceActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val selected = state.languages.firstOrNull { it.tag == state.speech.languageTag }
    Section(title = stringResource(R.string.settings_section_speech), footer = stringResource(R.string.settings_voice_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_speech_language),
                subtitle = selected?.let { languageStatus(it) },
                value = languageName(state.speech.languageTag),
                chevron = true,
                onClick = {
                    actions.onOpenLanguages()
                    picking = true
                },
                trailing = if (selected?.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                    {
                        RowIconButton(
                            icon = NoxiIcons.Download,
                            contentDescription = stringResource(R.string.settings_language_download),
                            onClick = { actions.onDownloadLanguage(selected.tag) },
                        )
                    }
                } else {
                    null
                },
            )
            RowDivider()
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
    }
    if (picking) {
        ChoiceSheet(
            title = stringResource(R.string.settings_speech_language),
            options = state.languages,
            selected = { it.tag == state.speech.languageTag },
            onSelect = { actions.onLanguageSelected(it.tag) },
            onDismissRequest = { picking = false },
            footer = stringResource(if (state.languagesLoading) R.string.settings_language_checking else R.string.settings_speech_language_help),
            trailing = { option ->
                if (option.onDevice == OnDeviceStatus.DOWNLOADABLE) {
                    RowIconButton(
                        icon = NoxiIcons.Download,
                        contentDescription = stringResource(R.string.settings_language_download),
                        onClick = { actions.onDownloadLanguage(option.tag) },
                    )
                }
            },
        ) { option ->
            Column(Modifier.weight(1f)) {
                Text(languageName(option.tag), style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(option.tag, languageStatus(option)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Graphite.Label3,
                )
            }
        }
    }
}

/** Replies, first: the phone's own voice for English (Kokoro, ARCHITECTURE.md §6.4). */
@Composable
private fun PhoneVoiceSection(state: SettingsUiState, actions: VoiceActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Section(title = stringResource(R.string.settings_section_replies), footer = stringResource(R.string.settings_phone_voice_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_phone_voice),
                value = PhoneVoices.byId(state.speech.phoneVoice).name,
                chevron = true,
                onClick = { picking = true },
            )
        }
    }
    if (picking) {
        ChoiceSheet(
            title = stringResource(R.string.settings_phone_voice),
            options = PhoneVoices.all,
            selected = { it.id == state.speech.phoneVoice },
            onSelect = { actions.onPhoneVoiceSelected(it.id) },
            onDismissRequest = { picking = false },
        ) { voice ->
            Column(Modifier.weight(1f)) {
                Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                Text(voice.description, style = MaterialTheme.typography.bodySmall, color = Graphite.Label3)
            }
        }
    }
}

/** PARITY J6: the app's own ElevenLabs key (encrypted) and, once a key is saved, its voice. */
@Composable
private fun RepliesSection(state: SettingsUiState, actions: VoiceActions) {
    val paste = rememberPaste()
    var picking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(title = null) {
            NoxiCard {
                FormTextRow(
                    label = stringResource(R.string.settings_elevenlabs_key),
                    value = state.elevenLabsKey,
                    onValueChange = actions.onKeyChange,
                    placeholder = stringResource(R.string.settings_not_set),
                    visualTransformation = if (state.elevenLabsKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    trailing = {
                        SecretRowActions(
                            visible = state.elevenLabsKeyVisible,
                            pasteDescription = stringResource(R.string.settings_elevenlabs_key_paste),
                            showDescription = stringResource(R.string.settings_elevenlabs_key_show),
                            hideDescription = stringResource(R.string.settings_elevenlabs_key_hide),
                            onPaste = { paste(actions.onKeyChange) },
                            onToggleVisible = actions.onToggleKeyVisible,
                        )
                    },
                )
                if (state.elevenLabsEnabled) {
                    RowDivider()
                    ListRow(
                        title = stringResource(R.string.settings_elevenlabs_voice_title),
                        value = ElevenLabsVoices.byId(state.elevenLabsVoiceId).name,
                        chevron = true,
                        onClick = { picking = true },
                    )
                }
            }
        }
        if (state.elevenLabsDirty || state.elevenLabsEnabled) {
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
        }
        SectionFooter(stringResource(R.string.settings_elevenlabs_help))
        SectionFooter(stringResource(R.string.settings_voice_server_note))
    }
    if (picking) {
        ChoiceSheet(
            title = stringResource(R.string.settings_elevenlabs_voice_title),
            options = ElevenLabsVoices.all,
            selected = { it.id == state.elevenLabsVoiceId },
            onSelect = { actions.onVoiceSelected(it.id) },
            onDismissRequest = { picking = false },
        ) { voice ->
            Column(Modifier.weight(1f)) {
                Text(voice.name, style = MaterialTheme.typography.bodyLarge)
                Text(voice.description, style = MaterialTheme.typography.bodySmall, color = Graphite.Label3)
            }
        }
    }
}

/** "Hey Claude" stayed off because the microphone was refused; app settings when it can't be asked again. */
@Composable
private fun WakeMicDeniedNotice(permanently: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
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

/** "Arabic (Morocco)" in the phone's language. */
internal fun languageName(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(Locale.getDefault()).ifBlank { tag } }

/** How this phone's recognizer handles the language; null when the phone can't tell (API < 33). */
@Composable
private fun languageStatus(option: SpeechLanguageOption): String? = when (option.onDevice) {
    OnDeviceStatus.INSTALLED -> stringResource(R.string.settings_language_installed)
    OnDeviceStatus.PENDING -> stringResource(R.string.settings_language_pending)
    OnDeviceStatus.DOWNLOADABLE -> stringResource(R.string.settings_language_downloadable)
    OnDeviceStatus.NONE -> stringResource(if (option.online == true) R.string.settings_language_online else R.string.settings_language_unsupported)
    null -> null
}
