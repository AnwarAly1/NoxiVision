package com.noxideus.noxivision.feature.settings

import android.os.Build
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.MessagingApps
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.core.model.ScreenControl
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.network.channel.DeviceAuth
import com.noxideus.noxivision.core.ui.component.IconTile
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.PermissionRationaleSheet
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.RowIconButton
import com.noxideus.noxivision.core.ui.component.RowInsetGlyph
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.openExactAlarmSettings
import com.noxideus.noxivision.core.ui.openAccessibilitySettings
import com.noxideus.noxivision.core.ui.openNotificationAccessSettings
import com.noxideus.noxivision.core.ui.openWebPage
import com.noxideus.noxivision.core.ui.theme.Graphite
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AssistantUiState(
    val settings: AssistantSettings = AssistantSettings(),
    /** Granted runtime permissions among [AssistantViewModel.PERMISSIONS]. */
    val granted: Set<AppPermission> = emptySet(),
    /** Refused for good: only Android's app settings can grant them now. */
    val blocked: Set<AppPermission> = emptySet(),
    /** Notification access is on and the listener runs. */
    val messagesConnected: Boolean = false,
    /** Screen control is on in Android's accessibility settings, and runs. */
    val screenControl: Boolean = false,
    /** Reminders ring on time (Android 12+: "Alarms and reminders" allowed). */
    val exactReminders: Boolean = true,
    /** This phone's id for the server (`noxivision.sh devices`), or null without a key. */
    val deviceId: String? = null,
)

/** The assistant's page (ARCHITECTURE.md §6.8). */
@HiltViewModel
class AssistantViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val phone: PhoneActions,
    messages: MessageFeed,
    screen: ScreenControl,
    private val deviceAuth: DeviceAuth,
) : ViewModel() {

    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { repository.settings.collect { s -> _state.update { it.copy(settings = s.assistant) } } }
        viewModelScope.launch { messages.connected.collect { on -> _state.update { it.copy(messagesConnected = on) } } }
        viewModelScope.launch { screen.enabled.collect { on -> _state.update { it.copy(screenControl = on) } } }
        refresh()
    }

    /** Back from Android's settings: the permissions and special access may have changed. */
    fun refresh() = _state.update { state ->
        val granted = PERMISSIONS.filter(permissions::isGranted).toSet()
        state.copy(
            granted = granted,
            blocked = state.blocked - granted,
            exactReminders = phone.remindersExact(),
            deviceId = deviceAuth.deviceId,
        )
    }

    /** Asks for [permission] (rationale, then Android's prompt). */
    fun request(permission: AppPermission) {
        viewModelScope.launch {
            val result = permissionRequester.request(permission)
            _state.update {
                it.copy(
                    granted = if (result == PermissionResult.GRANTED) it.granted + permission else it.granted,
                    blocked = if (result == PermissionResult.DENIED_PERMANENTLY) it.blocked + permission else it.blocked - permission,
                )
            }
        }
    }

    fun setAnnounce(on: Boolean) = save { it.copy(announceMessages = on) }

    fun setAppAnnounced(packageName: String, on: Boolean) =
        save { it.copy(mutedApps = if (on) it.mutedApps - packageName else it.mutedApps + packageName) }

    /** The tool asks again from now on. */
    fun forget(tool: String) = save { it.copy(alwaysAllowed = it.alwaysAllowed - tool) }

    fun forgetNote(note: String) = save { it.copy(memory = it.memory - note) }

    private fun save(change: (AssistantSettings) -> AssistantSettings) {
        viewModelScope.launch {
            val next = change(repository.current().assistant)
            _state.update { it.copy(settings = next) }
            repository.updateAssistant(next)
        }
    }

    companion object {
        /** Asked the first time Claude needs each; here they can be given ahead. */
        val PERMISSIONS = listOf(AppPermission.CONTACTS, AppPermission.CALL_PHONE, AppPermission.SMS)
    }
}

/** Where Gmail and Google Calendar are connected: the server's Claude account. */
private const val CONNECTORS_URL = "https://claude.ai/settings/connectors"

/**
 * The assistant (ARCHITECTURE.md §6.8): what Claude may do on the phone and its access, the
 * messages it reads out, the tools allowed without asking, email and calendar, and this phone's key.
 */
@Composable
internal fun AssistantContent(viewModel: AssistantViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    AssistantPage(
        state,
        AssistantActions(
            onRequest = viewModel::request,
            onAnnounceChange = viewModel::setAnnounce,
            onAppChange = viewModel::setAppAnnounced,
            onForget = viewModel::forget,
            onForgetNote = viewModel::forgetNote,
        ),
    )
}

internal class AssistantActions(
    val onRequest: (AppPermission) -> Unit,
    val onAnnounceChange: (Boolean) -> Unit,
    val onAppChange: (packageName: String, on: Boolean) -> Unit,
    val onForget: (tool: String) -> Unit,
    val onForgetNote: (note: String) -> Unit,
)

@Composable
internal fun AssistantPage(state: AssistantUiState, actions: AssistantActions) {
    val context = LocalContext.current
    var explainAccess by remember { mutableStateOf(false) }
    var explainScreen by remember { mutableStateOf(false) }

    Section(title = stringResource(R.string.settings_assistant_phone), footer = stringResource(R.string.settings_assistant_phone_help)) {
        NoxiCard {
            AssistantViewModel.PERMISSIONS.forEachIndexed { index, permission ->
                if (index > 0) RowDivider(RowInsetGlyph)
                val granted = permission in state.granted
                val blocked = permission in state.blocked
                ListRow(
                    title = stringResource(permission.label()),
                    icon = permission.icon(),
                    trailing = {
                        StatusValue(
                            if (granted) Graphite.Success else Graphite.Label3,
                            stringResource(if (granted) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                        )
                    },
                    chevron = !granted,
                    chevronIcon = if (blocked) NoxiIcons.OpenInNew else NoxiIcons.ChevronRight,
                    onClick = when {
                        granted -> null
                        blocked -> ({ context.openAppSettings() })
                        else -> ({ actions.onRequest(permission) })
                    },
                    onClickLabel = stringResource(if (blocked) R.string.settings_battery_open else R.string.settings_location_allow),
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                RowDivider(RowInsetGlyph)
                ListRow(
                    title = stringResource(R.string.settings_assistant_reminders),
                    subtitle = stringResource(
                        if (state.exactReminders) R.string.settings_assistant_reminders_exact else R.string.settings_assistant_reminders_late,
                    ),
                    icon = NoxiIcons.Alarm,
                    trailing = {
                        StatusValue(
                            if (state.exactReminders) Graphite.Success else Graphite.Label3,
                            stringResource(if (state.exactReminders) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                        )
                    },
                    chevron = !state.exactReminders,
                    chevronIcon = NoxiIcons.OpenInNew,
                    onClick = if (state.exactReminders) null else ({ context.openExactAlarmSettings() }),
                    onClickLabel = stringResource(R.string.settings_battery_open),
                )
            }
        }
    }

    Section(title = stringResource(R.string.settings_assistant_screen), footer = stringResource(R.string.settings_assistant_screen_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_assistant_screen_control),
                subtitle = stringResource(
                    if (state.screenControl) R.string.settings_assistant_screen_on else R.string.settings_assistant_screen_off,
                ),
                icon = NoxiIcons.Smartphone,
                trailing = {
                    StatusValue(
                        if (state.screenControl) Graphite.Success else Graphite.Label3,
                        stringResource(if (state.screenControl) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                    )
                },
                chevron = true,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = { if (state.screenControl) context.openAccessibilitySettings() else explainScreen = true },
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
        }
    }

    val announce = state.settings.announceMessages
    Section(title = stringResource(R.string.settings_assistant_messages), footer = stringResource(R.string.settings_assistant_messages_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_assistant_access),
                subtitle = stringResource(
                    if (state.messagesConnected) R.string.settings_assistant_access_on else R.string.settings_assistant_access_off,
                ),
                icon = NoxiIcons.Notifications,
                trailing = {
                    StatusValue(
                        if (state.messagesConnected) Graphite.Success else Graphite.Label3,
                        stringResource(if (state.messagesConnected) R.string.settings_location_allowed else R.string.settings_location_not_allowed),
                    )
                },
                chevron = true,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = { if (state.messagesConnected) context.openNotificationAccessSettings() else explainAccess = true },
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
            RowDivider(RowInsetGlyph)
            ListRow(
                title = stringResource(R.string.settings_assistant_announce),
                subtitle = stringResource(R.string.settings_assistant_announce_short),
                icon = NoxiIcons.VolumeUp,
                trailing = { NoxiSwitch(checked = announce, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = announce, role = Role.Switch) { on ->
                    actions.onAnnounceChange(on)
                    if (on && !state.messagesConnected) explainAccess = true
                },
            )
        }
    }
    if (announce) {
        Section(title = stringResource(R.string.settings_assistant_apps), footer = stringResource(R.string.settings_assistant_apps_help)) {
            NoxiCard {
                MessagingApps.ALL.forEachIndexed { index, app ->
                    if (index > 0) RowDivider()
                    val on = app.packageName !in state.settings.mutedApps
                    ListRow(
                        title = app.name,
                        trailing = { NoxiSwitch(checked = on, onCheckedChange = null) },
                        modifier = Modifier.toggleable(value = on, role = Role.Switch) { actions.onAppChange(app.packageName, it) },
                    )
                }
            }
        }
    }

    Section(title = stringResource(R.string.settings_assistant_always), footer = stringResource(R.string.settings_assistant_always_help)) {
        NoxiCard {
            val tools = state.settings.alwaysAllowed.sorted()
            if (tools.isEmpty()) {
                ListRow(title = stringResource(R.string.settings_assistant_always_none), titleColor = Graphite.Label3)
            }
            tools.forEachIndexed { index, tool ->
                if (index > 0) RowDivider()
                val (app, action) = Assistant.describeTool(tool)
                ListRow(
                    title = action,
                    subtitle = app,
                    trailing = {
                        RowIconButton(NoxiIcons.Close, stringResource(R.string.settings_assistant_always_forget, action), onClick = { actions.onForget(tool) })
                    },
                )
            }
        }
    }

    Section(title = stringResource(R.string.settings_assistant_memory), footer = stringResource(R.string.settings_assistant_memory_help)) {
        NoxiCard {
            val notes = state.settings.memory
            if (notes.isEmpty()) {
                ListRow(title = stringResource(R.string.settings_assistant_memory_none), titleColor = Graphite.Label3)
            }
            notes.forEachIndexed { index, note ->
                if (index > 0) RowDivider()
                ListRow(
                    title = note,
                    trailing = {
                        RowIconButton(NoxiIcons.Close, stringResource(R.string.settings_assistant_memory_forget, note), onClick = { actions.onForgetNote(note) })
                    },
                )
            }
        }
    }

    Section(title = stringResource(R.string.settings_assistant_accounts), footer = stringResource(R.string.settings_assistant_accounts_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_assistant_connectors),
                subtitle = stringResource(R.string.settings_assistant_connectors_short),
                leading = { IconTile(NoxiIcons.Mail) },
                chevron = true,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = { context.openWebPage(CONNECTORS_URL) },
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
        }
    }

    Section(title = stringResource(R.string.settings_assistant_device), footer = stringResource(R.string.settings_assistant_device_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_assistant_key),
                icon = NoxiIcons.VerifiedUser,
                value = state.deviceId?.take(DEVICE_ID_SHOWN) ?: stringResource(R.string.settings_assistant_key_none),
                valueColor = if (state.deviceId == null) Graphite.Warning else Graphite.Label2,
            )
        }
    }

    if (explainAccess) {
        PermissionRationaleSheet(
            icon = NoxiIcons.Forum,
            title = stringResource(R.string.settings_assistant_access_title),
            body = stringResource(R.string.settings_assistant_access_body),
            continueLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_continue),
            notNowLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_not_now),
            onContinue = {
                explainAccess = false
                context.openNotificationAccessSettings()
            },
            onNotNow = { explainAccess = false },
        )
    }
    if (explainScreen) {
        PermissionRationaleSheet(
            icon = NoxiIcons.Smartphone,
            title = stringResource(R.string.settings_assistant_screen_title),
            body = stringResource(R.string.settings_assistant_screen_body),
            continueLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_continue),
            notNowLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_not_now),
            onContinue = {
                explainScreen = false
                context.openAccessibilitySettings()
            },
            onNotNow = { explainScreen = false },
        )
    }
}

/** `noxivision.sh devices` shows the id's first 8 digits. */
private const val DEVICE_ID_SHOWN = 8

private fun AppPermission.label(): Int = when (this) {
    AppPermission.CALL_PHONE -> R.string.settings_assistant_calls
    AppPermission.SMS -> R.string.settings_assistant_texts
    else -> R.string.settings_assistant_contacts
}

private fun AppPermission.icon(): Int = when (this) {
    AppPermission.CALL_PHONE -> NoxiIcons.Call
    AppPermission.SMS -> NoxiIcons.Sms
    else -> NoxiIcons.Person
}
