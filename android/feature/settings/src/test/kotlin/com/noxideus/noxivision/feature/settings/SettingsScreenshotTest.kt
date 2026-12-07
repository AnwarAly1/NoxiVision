package com.noxideus.noxivision.feature.settings

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.ModeDraft
import com.noxideus.noxivision.core.model.ModesState
import com.noxideus.noxivision.core.model.OnDeviceStatus
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.SpeechLanguageOption
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.network.ConnectionTestResult
import com.noxideus.noxivision.core.ui.component.ChoiceSheet
import com.noxideus.noxivision.core.ui.component.NoxiToastVisuals
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.NoxiVisionTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * Settings drawn on the JVM, for looking at (android/design/README.md): run with
 * `./gradlew :feature:settings:testDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'`; the
 * pictures land in feature/settings/build/outputs/roborazzi. Excluded from the usual test run.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SettingsScreenshotTest {

    private val state = SettingsUiState(
        loaded = true,
        host = "192.168.1.20",
        port = "18790",
        token = "nv_4f9c2a7e1b",
        mode = ConnectionMode.AUTO,
        connection = ConnectionState.Connected,
        serverType = ServerType.CHANNEL,
        batteryOptimized = true,
        cameraStatus = FrameSourceStatus.Connected,
        glasses = GlassesInfo(registration = GlassesRegistration.REGISTERED, deviceName = "Oakley Meta HSTN", deviceConnected = true),
        speech = SpeechSettings(languageTag = "en-US", wakeWord = true),
        languages = listOf(
            SpeechLanguageOption("en-US", OnDeviceStatus.INSTALLED, online = true),
            SpeechLanguageOption("fr-FR", OnDeviceStatus.DOWNLOADABLE, online = true),
            SpeechLanguageOption("ar-MA", OnDeviceStatus.NONE, online = true),
            SpeechLanguageOption("ar-SA", OnDeviceStatus.NONE, online = false),
        ),
    )

    private val chef = ModeDraft(name = "Chef", systemPrompt = "You are a chef.", quickActions = "What can I cook?").toMode("custom_chef")

    @Test
    fun index() = shoot("settings_index") {
        SettingsIndex(
            state = state,
            modes = ModesUiState(loaded = true, custom = listOf(chef)),
            onBack = {},
            onOpenPage = {},
            onConnect = {},
            onDisconnect = {},
        )
    }

    @Test
    fun server() = page("settings_server", SettingsPage.SERVER) {
        ServerContent(
            state.copy(test = TestState.Done(ConnectionTestResult.ChannelOk(clients = 1, serverTts = true))),
            ServerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }

    @Test
    fun serverErrors() = page("settings_server_errors", SettingsPage.SERVER) {
        ServerContent(
            state.copy(host = "http://", hostError = FieldError.INVALID, token = "", tokenError = FieldError.REQUIRED, dirty = true),
            ServerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }

    @Test
    fun modes() {
        val modes = ModesViewModel(FakeModes(ModesState(custom = listOf(chef), hiddenBuiltInIds = setOf("hvac"))))
        page("settings_modes", SettingsPage.MODES) {
            ModesContent(modes, remember { SnackbarHostState() }, {})
        }
    }

    @Test
    fun camera() = page("settings_camera", SettingsPage.CAMERA) {
        CameraContent(state, CameraActions({}, {}, {}, {}))
    }

    @Test
    fun glasses() = page("settings_glasses", SettingsPage.GLASSES) {
        GlassesContent(state, GlassesActions({}, {}, {}, {}, {}))
    }

    @Test
    fun voice() = page("settings_voice", SettingsPage.VOICE) {
        VoiceContent(state, voiceActions)
    }

    @Test
    fun location() = page("settings_location", SettingsPage.LOCATION) {
        LocationContent(state.copy(locationGranted = true, mapsAvailable = true), LocationActions({}, {}))
    }

    @Test
    fun locationDenied() = page("settings_location_denied", SettingsPage.LOCATION) {
        LocationContent(state.copy(locationDenied = LocationDenied(permanently = true)), LocationActions({}, {}))
    }

    @Test
    fun assistant() = page("settings_assistant", SettingsPage.ASSISTANT) {
        AssistantPage(
            AssistantUiState(
                settings = AssistantSettings(
                    announceMessages = true,
                    mutedApps = setOf("com.linkedin.android"),
                    alwaysAllowed = setOf("mcp__claude_ai_Gmail__search_threads", "mcp__claude_ai_Google_Calendar__list_events"),
                ),
                granted = setOf(AppPermission.CONTACTS),
                messagesConnected = true,
                exactReminders = false,
                deviceId = "3f9a1c2e7b5d40aa91c0e2f4d6b8a1c3",
            ),
            AssistantActions({}, {}, { _, _ -> }, {}, {}),
        )
    }

    @Test
    fun background() = page("settings_background", SettingsPage.BACKGROUND) {
        BackgroundContent(state.copy(notificationsAllowed = false))
    }

    @Test
    fun languageSheet() = shoot("settings_language_sheet") {
        SettingsScaffold(title = "Voice", onBack = {}, compactTitle = true) { VoiceContent(state, voiceActions) }
        ChoiceSheet(
            title = "Speech language",
            options = state.languages,
            selected = { it.tag == "en-US" },
            onSelect = {},
            onDismissRequest = {},
            footer = "You speak in this language, and the phone's voice reads replies in it. Modes and prompts stay in English.",
        ) { option -> Text(languageName(option.tag), style = MaterialTheme.typography.bodyLarge) }
    }

    @Test
    fun toast() {
        val modes = ModesViewModel(FakeModes(ModesState()))
        shoot("settings_toast") {
            val host = remember { SnackbarHostState() }
            LaunchedEffect(Unit) { host.showSnackbar(NoxiToastVisuals("Deleted Chef", actionLabel = "Undo", icon = NoxiIcons.Delete)) }
            SettingsScaffold(title = "Modes", onBack = {}, compactTitle = true, snackbarHostState = host) {
                ModesContent(modes, remember { SnackbarHostState() }, {})
            }
        }
    }

    @Test
    fun modeEditor() = shoot("settings_mode_editor") {
        ModeEditorContent(
            isNew = false,
            loaded = true,
            draft = ModeDraft(name = "Chef", icon = "fork.knife", color = "#E87B35", systemPrompt = "You are a chef.", quickActions = "What can I cook?, Is this fresh?"),
            actions = ModeEditorActions({}, {}, {}, {}, {}, {}, {}, {}),
        )
    }

    private val voiceActions = VoiceActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun page(name: String, page: SettingsPage, content: @Composable () -> Unit) = shoot(name) {
        SettingsScaffold(title = pageTitle(page), onBack = {}, compactTitle = true) { content() }
    }

    private fun pageTitle(page: SettingsPage): String = when (page) {
        SettingsPage.SERVER -> "Server"
        SettingsPage.MODES -> "Modes"
        SettingsPage.CAMERA -> "Camera"
        SettingsPage.GLASSES -> "Glasses"
        SettingsPage.VOICE -> "Voice"
        SettingsPage.LOCATION -> "Location"
        SettingsPage.ASSISTANT -> "Assistant"
        SettingsPage.BACKGROUND -> "Background"
    }

    private fun shoot(name: String, content: @Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        // Robolectric's default theme has an action bar; the app has none.
        activity.actionBar?.hide()
        activity.setContent {
            // As MainActivity draws it: the theme, then a Surface on the background colour.
            NoxiVisionTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        // Long enough for a sheet to rise and a toast to arrive.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }
}
