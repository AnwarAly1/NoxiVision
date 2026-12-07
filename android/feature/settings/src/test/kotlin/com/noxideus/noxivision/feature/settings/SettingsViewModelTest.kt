package com.noxideus.noxivision.feature.settings

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.NavigationStart
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.Trip
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.BatteryOptimization
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.SessionConnection
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.SimulatedGlasses
import com.noxideus.noxivision.core.model.OnDeviceStatus
import com.noxideus.noxivision.core.model.RecognitionLanguages
import com.noxideus.noxivision.core.model.SpeechLanguageOption
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SpeechToText
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.core.model.ElevenLabsSettings
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.network.ConnectionTestResult
import com.noxideus.noxivision.core.network.ServerTester
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private class FakeSettings(initial: AppSettings) : SettingsRepository {
        val state = MutableStateFlow(initial)
        val saves = mutableListOf<ServerSettings>()
        override val settings: Flow<AppSettings> = state
        override suspend fun current() = state.first()
        override suspend fun updateServer(server: ServerSettings) {
            saves += server
            state.value = state.value.copy(server = server)
        }
        val cameraSaves = mutableListOf<FrameConfig>()
        override suspend fun updateCamera(camera: FrameConfig) {
            cameraSaves += camera
            state.value = state.value.copy(camera = camera.coerced())
        }
        val speechSaves = mutableListOf<SpeechSettings>()
        override suspend fun updateSpeech(speech: SpeechSettings) {
            speechSaves += speech
            state.value = state.value.copy(speech = speech.coerced())
        }
        val elevenLabsSaves = mutableListOf<ElevenLabsSettings>()
        override suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings) {
            elevenLabsSaves += elevenLabs
            // Saving a secret again makes it readable, as in the real repository.
            state.value = state.value.copy(elevenLabs = elevenLabs.copy(apiKey = elevenLabs.apiKey.trim()), secretsUnreadable = false)
        }
        val locationSaves = mutableListOf<LocationSettings>()
        override suspend fun updateLocation(location: LocationSettings) {
            locationSaves += location
            state.value = state.value.copy(location = location)
        }
        override suspend fun updateAssistant(assistant: AssistantSettings) {
            state.value = state.value.copy(assistant = assistant)
        }
        override suspend fun updateSource(source: com.noxideus.noxivision.core.model.FrameSourceType) {
            state.value = state.value.copy(source = source)
        }
    }

    private class FakeNavigator(var available: Boolean = true, var fromBackground: Boolean = false) : Navigator {
        override fun isAvailable() = available
        override fun canStartFromBackground() = fromBackground
        override fun navigate(trip: Trip, appVisible: Boolean) = NavigationStart.STARTED
    }

    private class FakeSpeech : SpeechToText {
        var available = true
        var support: RecognitionLanguages? = null
        var checks = 0
        val downloads = mutableListOf<String>()
        override fun isAvailable() = available
        override val events: Flow<SttEvent> = emptyFlow()
        override fun start(languageTag: String, endSilenceMs: Long, audioSinceMs: Long?) = Unit
        override fun stop() = Unit
        override fun cancel() = Unit
        override suspend fun supportedLanguages(): RecognitionLanguages? {
            checks++
            return support
        }
        override fun downloadModel(languageTag: String) {
            downloads += languageTag
        }
    }

    private class FakeSession : SessionConnection {
        override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
        override val frameSource = MutableStateFlow(FrameSourceType.PHONE)
        override val frameStatus = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
        override val serverType = MutableStateFlow<ServerType?>(null)
        var connects = 0
        var disconnects = 0
        var reconnects = 0
        val selected = mutableListOf<FrameSourceType>()
        override fun connect() { connects++ }
        override fun disconnect() { disconnects++ }
        override fun reconnectIfActive() { reconnects++ }
        override fun selectFrameSource(type: FrameSourceType) {
            selected += type
            frameSource.value = type
        }
    }

    private class FakeGlasses : GlassesManager {
        override val info = MutableStateFlow(GlassesInfo(registration = GlassesRegistration.NOT_REGISTERED))
        var registrations = 0
        var unregistrations = 0
        override fun startRegistration(): Boolean {
            registrations++
            return true
        }
        override fun startUnregistration(): Boolean {
            unregistrations++
            return true
        }
        override fun allowPermissionPrompt() = Unit
        override fun openUpdate(error: FrameError) = false
    }

    private class FakeSimulatedGlasses(override val available: Boolean = true) : SimulatedGlasses {
        override val enabled = MutableStateFlow(false)
        override fun setEnabled(enabled: Boolean) {
            this.enabled.value = enabled
        }
    }

    private class FakeTester : ServerTester {
        val tested = mutableListOf<ServerEndpoint>()
        var next = CompletableDeferred<ConnectionTestResult>()
        override suspend fun test(endpoint: ServerEndpoint): ConnectionTestResult {
            tested += endpoint
            return next.await()
        }
    }

    private val dispatcher = UnconfinedTestDispatcher()
    private val session = FakeSession()
    private val tester = FakeTester()
    private var granted = true
    private var bluetoothGranted = true
    private var notificationsGranted = true
    private var micGranted = true
    private var locationGranted = true
    private var batteryOptimized = false
    private val permissions = PermissionChecker {
        when (it) {
            AppPermission.BLUETOOTH -> bluetoothGranted
            AppPermission.NOTIFICATIONS -> notificationsGranted
            AppPermission.MICROPHONE -> micGranted
            AppPermission.LOCATION -> locationGranted
            else -> granted
        }
    }
    private val battery = BatteryOptimization { batteryOptimized }
    private val requester = PermissionCoordinator()
    private val speech = FakeSpeech()
    private val glasses = FakeGlasses()
    private val simulated = FakeSimulatedGlasses()
    private val navigator = FakeNavigator()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(settings: FakeSettings = FakeSettings(SAVED)) =
        SettingsViewModel(settings, session, tester, permissions, requester, speech, glasses, simulated, battery, navigator)

    @Test
    fun `loads the saved settings into the form`() = runTest(dispatcher) {
        val vm = viewModel(FakeSettings(SAVED.copy(secretsUnreadable = true)))
        val state = vm.state.value
        assertThat(state.loaded).isTrue()
        assertThat(state.host).isEqualTo("192.168.1.20")
        assertThat(state.port).isEqualTo("18790")
        assertThat(state.token).isEqualTo("tok")
        assertThat(state.dirty).isFalse()
        assertThat(state.secretsUnreadable).isTrue()
    }

    @Test
    fun `edits mark the form dirty, reverting clears it`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onHostChange("192.168.1.21")
        assertThat(vm.state.value.dirty).isTrue()
        vm.onHostChange("192.168.1.20")
        assertThat(vm.state.value.dirty).isFalse()
        vm.onPortChange("18791")
        assertThat(vm.state.value.dirty).isTrue()
    }

    @Test
    fun `port field keeps digits only, at most five`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onPortChange("18a79-0123")
        assertThat(vm.state.value.port).isEqualTo("18790")
    }

    @Test
    fun `invalid fields are flagged and nothing is saved`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)

        vm.save()
        assertThat(vm.state.value.hostError).isEqualTo(FieldError.REQUIRED)

        vm.onHostChange("has space")
        vm.onPortChange("70000")
        vm.save()
        assertThat(vm.state.value.hostError).isEqualTo(FieldError.INVALID)
        assertThat(vm.state.value.portError).isEqualTo(FieldError.INVALID)

        vm.onHostChange("192.168.1.20")
        vm.onPortChange("0")
        vm.save()
        assertThat(vm.state.value.hostError).isNull()
        assertThat(vm.state.value.portError).isEqualTo(FieldError.INVALID)
        assertThat(settings.saves).isEmpty()
    }

    @Test
    fun `save trims, persists and restarts an active connection`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)
        vm.onHostChange("  192.168.1.30 ")
        vm.onTokenChange(" new-token ")

        vm.save()

        assertThat(settings.saves).containsExactly(ServerSettings("192.168.1.30", 18790, "new-token"))
        assertThat(vm.state.value.dirty).isFalse()
        assertThat(session.reconnects).isEqualTo(1)
    }

    @Test
    fun `a pasted URL fills host and port`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)
        vm.onHostChange("http://192.168.1.30:18791/")
        vm.save()

        assertThat(vm.state.value.host).isEqualTo("192.168.1.30")
        assertThat(vm.state.value.port).isEqualTo("18791")
        assertThat(settings.saves.single()).isEqualTo(ServerSettings("192.168.1.30", 18791, ""))
    }

    @Test
    fun `a pasted https address turns HTTPS on, with port 443 when it names none`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)
        vm.onHostChange("https://noxivision.example.com/")
        vm.save()

        assertThat(vm.state.value.host).isEqualTo("noxivision.example.com")
        assertThat(vm.state.value.port).isEqualTo("443")
        assertThat(vm.state.value.secure).isTrue()
        assertThat(settings.saves.single()).isEqualTo(ServerSettings("noxivision.example.com", 443, "", secure = true))
        assertThat(vm.state.value.dirty).isFalse()
    }

    @Test
    fun `a pasted http address turns HTTPS off and keeps the port field`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings(server = ServerSettings("noxivision.example.com", 443, "t", secure = true)))
        val vm = viewModel(settings)
        vm.onPortChange("18790")
        vm.onHostChange("http://192.168.1.30")
        vm.save()

        assertThat(settings.saves.single()).isEqualTo(ServerSettings("192.168.1.30", 18790, "t", secure = false))
    }

    @Test
    fun `the HTTPS switch moves a default port along, and leaves a chosen one`() = runTest(dispatcher) {
        val vm = viewModel(FakeSettings(AppSettings()))

        vm.onSecureChange(true)
        assertThat(vm.state.value.port).isEqualTo("443")
        assertThat(vm.state.value.dirty).isTrue()
        vm.onSecureChange(false)
        assertThat(vm.state.value.port).isEqualTo("18790")
        assertThat(vm.state.value.dirty).isFalse()

        vm.onPortChange("8443")
        vm.onSecureChange(true)
        assertThat(vm.state.value.port).isEqualTo("8443")
    }

    @Test
    fun `a saved https server loads with the switch on`() = runTest(dispatcher) {
        val vm = viewModel(FakeSettings(AppSettings(server = ServerSettings("noxivision.example.com", 443, "t", secure = true))))

        assertThat(vm.state.value.secure).isTrue()
        assertThat(vm.state.value.port).isEqualTo("443")
        assertThat(vm.state.value.dirty).isFalse()
    }

    @Test
    fun `save allows an empty token, connect and test in Channel mode do not`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)
        vm.onHostChange("192.168.1.30")
        vm.onModeChange(ConnectionMode.CHANNEL)

        vm.save()
        assertThat(settings.saves).hasSize(1)

        vm.connect()
        assertThat(vm.state.value.tokenError).isEqualTo(FieldError.REQUIRED)
        assertThat(session.connects).isEqualTo(0)

        vm.testConnection()
        assertThat(tester.tested).isEmpty()
    }

    @Test
    fun `Auto and Gateway modes connect without a token`() = runTest(dispatcher) {
        val settings = FakeSettings(AppSettings())
        val vm = viewModel(settings)
        vm.onHostChange("192.168.1.30")

        vm.connect()
        assertThat(vm.state.value.tokenError).isNull()
        assertThat(session.connects).isEqualTo(1)

        vm.onModeChange(ConnectionMode.GATEWAY)
        vm.testConnection()
        assertThat(tester.tested.single().mode).isEqualTo(ConnectionMode.GATEWAY)
    }

    @Test
    fun `mode and gateway key load, mark the form dirty, and are saved trimmed`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED.copy(server = SAVED.server.copy(mode = ConnectionMode.GATEWAY, gatewayKey = "gk-1")))
        val vm = viewModel(settings)
        assertThat(vm.state.value.mode).isEqualTo(ConnectionMode.GATEWAY)
        assertThat(vm.state.value.gatewayKey).isEqualTo("gk-1")
        assertThat(vm.state.value.dirty).isFalse()

        vm.onModeChange(ConnectionMode.AUTO)
        assertThat(vm.state.value.dirty).isTrue()
        vm.onModeChange(ConnectionMode.GATEWAY)
        assertThat(vm.state.value.dirty).isFalse()

        vm.onGatewayKeyChange("  gk-2 ")
        assertThat(vm.state.value.dirty).isTrue()
        vm.save()

        assertThat(settings.saves.last().gatewayKey).isEqualTo("gk-2")
        assertThat(settings.saves.last().mode).isEqualTo(ConnectionMode.GATEWAY)
        assertThat(vm.state.value.dirty).isFalse()
        assertThat(session.reconnects).isEqualTo(1)
    }

    @Test
    fun `the server type follows the session`() = runTest(dispatcher) {
        val vm = viewModel()
        session.serverType.value = ServerType.GATEWAY
        assertThat(vm.state.value.serverType).isEqualTo(ServerType.GATEWAY)
    }

    @Test
    fun `battery optimization and notification access are read again on request`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.batteryOptimized).isFalse()
        assertThat(vm.state.value.notificationsAllowed).isTrue()

        batteryOptimized = true
        notificationsGranted = false
        vm.refreshBackground()

        assertThat(vm.state.value.batteryOptimized).isTrue()
        assertThat(vm.state.value.notificationsAllowed).isFalse()
    }

    @Test
    fun `connect saves pending edits first`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        vm.onTokenChange("other")

        vm.connect()

        assertThat(settings.saves.single().token).isEqualTo("other")
        assertThat(session.connects).isEqualTo(1)
    }

    @Test
    fun `test uses the form values, saved or not`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onHostChange("10.0.0.5")

        vm.testConnection()
        assertThat(vm.state.value.test).isEqualTo(TestState.Running)
        assertThat(tester.tested.single()).isEqualTo(ServerEndpoint("10.0.0.5", 18790, "tok"))

        tester.next.complete(ConnectionTestResult.TokenRejected)
        assertThat(vm.state.value.test).isEqualTo(TestState.Done(ConnectionTestResult.TokenRejected))
    }

    @Test
    fun `test asks for the local network permission first`() = runTest(dispatcher) {
        granted = false
        val vm = viewModel()

        vm.testConnection()
        assertThat(requester.pending.value).isEqualTo(AppPermission.LOCAL_NETWORK)
        assertThat(tester.tested).isEmpty()

        requester.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.DENIED_PERMANENTLY)
        assertThat(vm.state.value.test).isEqualTo(TestState.PermissionDenied(permanently = true))
        assertThat(tester.tested).isEmpty()
    }

    @Test
    fun `editing a field clears the previous test result`() = runTest(dispatcher) {
        val vm = viewModel()
        tester.next.complete(ConnectionTestResult.NoHandshake)
        vm.testConnection()
        assertThat(vm.state.value.test).isEqualTo(TestState.Done(ConnectionTestResult.NoHandshake))

        vm.onTokenChange("x")
        assertThat(vm.state.value.test).isEqualTo(TestState.Idle)
    }

    @Test
    fun `camera settings load, and the camera status follows the source`() = runTest(dispatcher) {
        val vm = viewModel(FakeSettings(SAVED.copy(camera = FrameConfig(frameIntervalMs = 2_500, jpegQuality = 60))))
        assertThat(vm.state.value.camera).isEqualTo(FrameConfig(2_500, 60))
        assertThat(vm.state.value.cameraStatus).isEqualTo(FrameSourceStatus.Disconnected)

        session.frameStatus.value = FrameSourceStatus.Connected
        assertThat(vm.state.value.cameraStatus).isEqualTo(FrameSourceStatus.Connected)
        session.frameStatus.value = FrameSourceStatus.Error(FrameError.IN_USE)
        assertThat(vm.state.value.cameraStatus).isEqualTo(FrameSourceStatus.Error(FrameError.IN_USE))
    }

    @Test
    fun `camera sliders snap to their steps and save when the drag ends`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)

        vm.onFrameIntervalChange(1_740)
        vm.onJpegQualityChange(72)
        assertThat(vm.state.value.camera).isEqualTo(FrameConfig(1_500, 70))
        assertThat(settings.cameraSaves).isEmpty()

        vm.saveCamera()
        assertThat(settings.cameraSaves).containsExactly(FrameConfig(1_500, 70))
        assertThat(settings.state.value.camera).isEqualTo(FrameConfig(1_500, 70))

        // Out of range values are clamped.
        vm.onFrameIntervalChange(9_000)
        vm.onJpegQualityChange(3)
        assertThat(vm.state.value.camera).isEqualTo(FrameConfig(5_000, 10))
    }

    @Test
    fun `connection state mirrors the session, and disconnect reaches it`() = runTest(dispatcher) {
        val vm = viewModel()
        session.connection.value = ConnectionState.Connected
        assertThat(vm.state.value.connection).isEqualTo(ConnectionState.Connected)
        vm.disconnect()
        assertThat(session.disconnects).isEqualTo(1)
    }

    // -----------------------------------------------------------------------------------------
    // Voice (PARITY J5, J6, E9)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `the language picker lists en-US, fr-FR and the Arabic locales the recognizers report`() = runTest(dispatcher) {
        speech.support = RecognitionLanguages(
            installedOnDevice = setOf("en-US", "fr-FR"),
            supportedOnDevice = setOf("ar-SA"),
            online = setOf("en-US", "fr-FR", "ar-SA", "ar-MA", "ar-EG", "de-DE"),
        )
        val vm = viewModel(FakeSettings(SAVED.copy(speech = SpeechSettings("fr-FR", 2_000))))

        val state = vm.state.value
        assertThat(state.speech).isEqualTo(SpeechSettings("fr-FR", 2_000))
        assertThat(state.languages).containsExactly(
            SpeechLanguageOption("en-US", OnDeviceStatus.INSTALLED, true),
            SpeechLanguageOption("fr-FR", OnDeviceStatus.INSTALLED, true),
            SpeechLanguageOption("ar-EG", OnDeviceStatus.NONE, true),
            SpeechLanguageOption("ar-MA", OnDeviceStatus.NONE, true),
            SpeechLanguageOption("ar-SA", OnDeviceStatus.DOWNLOADABLE, true),
        ).inOrder()
        assertThat(state.languagesLoading).isFalse()
    }

    @Test
    fun `picking a language saves it at once`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        vm.onSpeechLanguageSelected("ar-MA")
        assertThat(vm.state.value.speech.languageTag).isEqualTo("ar-MA")
        assertThat(settings.speechSaves).containsExactly(SpeechSettings("ar-MA", 1_500))
    }

    @Test
    fun `picking a phone voice saves it at once`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        vm.onPhoneVoiceSelected("bm_daniel")
        assertThat(vm.state.value.speech.phoneVoice).isEqualTo("bm_daniel")
        assertThat(settings.speechSaves).containsExactly(SpeechSettings("en-US", 1_500, phoneVoice = "bm_daniel"))
    }

    @Test
    fun `a download is asked for and shown as pending until the recognizer has it`() = runTest(dispatcher) {
        speech.support = RecognitionLanguages(supportedOnDevice = setOf("ar-SA"), online = setOf("ar-SA"))
        val vm = viewModel()
        vm.downloadLanguage("ar-SA")
        assertThat(speech.downloads).containsExactly("ar-SA")
        assertThat(vm.state.value.languages.first { it.tag == "ar-SA" }.onDevice).isEqualTo(OnDeviceStatus.PENDING)

        speech.support = RecognitionLanguages(installedOnDevice = setOf("ar-SA"), online = setOf("ar-SA"))
        vm.refreshLanguages()
        assertThat(vm.state.value.languages.first { it.tag == "ar-SA" }.onDevice).isEqualTo(OnDeviceStatus.INSTALLED)
    }

    @Test
    fun `the pause slider snaps to 0,5 s and saves when the drag ends`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        vm.onPauseThresholdChange(2_240)
        assertThat(vm.state.value.speech.pauseThresholdMs).isEqualTo(2_000)
        assertThat(settings.speechSaves).isEmpty()
        vm.savePauseThreshold()
        assertThat(settings.speechSaves).containsExactly(SpeechSettings("en-US", 2_000))
        vm.onPauseThresholdChange(9_000)
        assertThat(vm.state.value.speech.pauseThresholdMs).isEqualTo(3_000)
    }

    @Test
    fun `Hey Claude switches on once the microphone is allowed, and is saved at once`() = runTest(dispatcher) {
        micGranted = false
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)

        vm.onWakeWordChange(true)
        assertThat(requester.pending.value).isEqualTo(AppPermission.MICROPHONE)
        assertThat(vm.state.value.speech.wakeWord).isFalse()
        assertThat(settings.speechSaves).isEmpty()

        requester.onResult(AppPermission.MICROPHONE, PermissionResult.GRANTED)
        assertThat(vm.state.value.speech.wakeWord).isTrue()
        assertThat(settings.speechSaves.single()).isEqualTo(SAVED.speech.copy(wakeWord = true))

        vm.onWakeWordChange(false)
        assertThat(vm.state.value.speech.wakeWord).isFalse()
        assertThat(settings.speechSaves.last()).isEqualTo(SAVED.speech)
    }

    @Test
    fun `a refused microphone keeps Hey Claude off and says why`() = runTest(dispatcher) {
        micGranted = false
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)

        vm.onWakeWordChange(true)
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.DENIED)
        assertThat(vm.state.value.wakeMicDenied).isEqualTo(MicDenied(permanently = false))
        assertThat(vm.state.value.speech.wakeWord).isFalse()

        vm.onWakeWordChange(true)
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.DENIED_PERMANENTLY)
        assertThat(vm.state.value.wakeMicDenied).isEqualTo(MicDenied(permanently = true))
        assertThat(settings.speechSaves).isEmpty()
    }

    @Test
    fun `location sharing, its access, Google Maps and the background start are shown`() = runTest(dispatcher) {
        locationGranted = false
        navigator.fromBackground = true
        val vm = viewModel(FakeSettings(SAVED))
        assertThat(vm.state.value.location).isEqualTo(LocationSettings())
        assertThat(vm.state.value.locationGranted).isFalse()
        assertThat(vm.state.value.mapsAvailable).isTrue()
        assertThat(vm.state.value.mapsFromBackground).isTrue()

        // Allowed and Maps removed in system settings, back on the screen.
        locationGranted = true
        navigator.available = false
        vm.refreshBackground()
        assertThat(vm.state.value.locationGranted).isTrue()
        assertThat(vm.state.value.mapsAvailable).isFalse()
    }

    @Test
    fun `sharing goes on only once the location is allowed, and off at once`() = runTest(dispatcher) {
        locationGranted = false
        val settings = FakeSettings(SAVED.copy(location = LocationSettings(shareWithClaude = false)))
        val vm = viewModel(settings)

        vm.onShareLocationChange(true)
        assertThat(requester.pending.value).isEqualTo(AppPermission.LOCATION)
        requester.onResult(AppPermission.LOCATION, PermissionResult.DENIED)
        assertThat(vm.state.value.location.shareWithClaude).isFalse()
        assertThat(vm.state.value.locationDenied).isEqualTo(LocationDenied(permanently = false))
        // Asked here: a Connect tap won't ask again.
        assertThat(settings.state.value.location).isEqualTo(LocationSettings(shareWithClaude = false, permissionAsked = true))

        vm.onShareLocationChange(true)
        locationGranted = true
        requester.onResult(AppPermission.LOCATION, PermissionResult.GRANTED)
        assertThat(vm.state.value.location.shareWithClaude).isTrue()
        assertThat(vm.state.value.locationDenied).isNull()
        assertThat(vm.state.value.locationGranted).isTrue()

        vm.onShareLocationChange(false)
        assertThat(requester.pending.value).isNull()
        assertThat(settings.locationSaves.last()).isEqualTo(LocationSettings(shareWithClaude = false, permissionAsked = true))
    }

    @Test
    fun `the access row asks again while sharing is on, and a refusal for good says where to allow it`() = runTest(dispatcher) {
        locationGranted = false
        val vm = viewModel(FakeSettings(SAVED))
        vm.requestLocationAccess()
        requester.onResult(AppPermission.LOCATION, PermissionResult.DENIED_PERMANENTLY)
        assertThat(vm.state.value.locationDenied).isEqualTo(LocationDenied(permanently = true))
        assertThat(vm.state.value.location.shareWithClaude).isTrue()
    }

    @Test
    fun `with the microphone allowed Hey Claude switches on without asking`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        vm.onWakeWordChange(true)
        assertThat(requester.pending.value).isNull()
        assertThat(settings.speechSaves.single().wakeWord).isTrue()
    }

    @Test
    fun `no recognizer is shown in settings`() = runTest(dispatcher) {
        speech.available = false
        assertThat(viewModel().state.value.speechAvailable).isFalse()
    }

    @Test
    fun `the ElevenLabs key is saved with Save, and the voice picker needs a saved key`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED)
        val vm = viewModel(settings)
        assertThat(vm.state.value.elevenLabsEnabled).isFalse()

        vm.onElevenLabsKeyChange(" sk_new ")
        assertThat(vm.state.value.elevenLabsDirty).isTrue()
        assertThat(vm.state.value.elevenLabsEnabled).isFalse()
        assertThat(settings.elevenLabsSaves).isEmpty()

        vm.saveElevenLabsKey()
        assertThat(settings.elevenLabsSaves.last()).isEqualTo(ElevenLabsSettings("sk_new", ElevenLabsVoices.DEFAULT_ID))
        assertThat(vm.state.value.elevenLabsEnabled).isTrue()
        assertThat(vm.state.value.elevenLabsDirty).isFalse()

        vm.onElevenLabsVoiceSelected("CYw3kZ02Hs0563khs1Fj")
        assertThat(settings.elevenLabsSaves.last()).isEqualTo(ElevenLabsSettings("sk_new", "CYw3kZ02Hs0563khs1Fj"))
        assertThat(vm.state.value.elevenLabsVoiceId).isEqualTo("CYw3kZ02Hs0563khs1Fj")

        vm.removeElevenLabsKey()
        assertThat(settings.elevenLabsSaves.last()).isEqualTo(ElevenLabsSettings("", "CYw3kZ02Hs0563khs1Fj"))
        assertThat(vm.state.value.elevenLabsEnabled).isFalse()
        assertThat(vm.state.value.elevenLabsKey).isEmpty()
    }

    @Test
    fun `choosing a voice keeps the saved key, not an unsaved edit`() = runTest(dispatcher) {
        val settings = FakeSettings(SAVED.copy(elevenLabs = ElevenLabsSettings("sk_saved")))
        val vm = viewModel(settings)
        vm.onElevenLabsKeyChange("sk_typing")
        vm.onElevenLabsVoiceSelected("EXAVITQu4vr4xnSDxMaL")
        assertThat(settings.elevenLabsSaves.last()).isEqualTo(ElevenLabsSettings("sk_saved", "EXAVITQu4vr4xnSDxMaL"))
        assertThat(vm.state.value.elevenLabsKey).isEqualTo("sk_typing")
        assertThat(vm.state.value.elevenLabsDirty).isTrue()
    }

    @Test
    fun `saving the key again clears the unreadable secret notice`() = runTest(dispatcher) {
        val vm = viewModel(FakeSettings(SAVED.copy(secretsUnreadable = true)))
        vm.onElevenLabsKeyChange("sk_again")
        vm.saveElevenLabsKey()
        assertThat(vm.state.value.secretsUnreadable).isFalse()
    }

    // -----------------------------------------------------------------------------------------
    // Camera source and glasses (H12, J7)
    // -----------------------------------------------------------------------------------------

    @Test
    fun `the source picker follows the session, and the phone needs no permission`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.source).isEqualTo(FrameSourceType.PHONE)

        session.frameSource.value = FrameSourceType.GLASSES
        assertThat(vm.state.value.source).isEqualTo(FrameSourceType.GLASSES)

        bluetoothGranted = false
        vm.onSourceSelected(FrameSourceType.PHONE)
        assertThat(requester.pending.value).isNull()
        assertThat(session.selected).containsExactly(FrameSourceType.PHONE)
    }

    @Test
    fun `picking the glasses asks for Nearby devices first, and a refusal keeps the phone`() = runTest(dispatcher) {
        bluetoothGranted = false
        val vm = viewModel()

        vm.onSourceSelected(FrameSourceType.GLASSES)
        assertThat(requester.pending.value).isEqualTo(AppPermission.BLUETOOTH)
        assertThat(session.selected).isEmpty()

        requester.onResult(AppPermission.BLUETOOTH, PermissionResult.DENIED_PERMANENTLY)
        assertThat(vm.state.value.bluetoothDenied).isEqualTo(BluetoothDenied(permanently = true))
        assertThat(session.selected).isEmpty()

        vm.onSourceSelected(FrameSourceType.GLASSES)
        requester.onResult(AppPermission.BLUETOOTH, PermissionResult.GRANTED)
        assertThat(vm.state.value.bluetoothDenied).isNull()
        assertThat(session.selected).containsExactly(FrameSourceType.GLASSES)
    }

    @Test
    fun `connect opens Meta AI only while not registered, remove only while registered`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.disconnectGlasses()
        assertThat(glasses.unregistrations).isEqualTo(0)

        vm.connectGlasses()
        assertThat(glasses.registrations).isEqualTo(1)

        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERED, deviceName = "Oakley Meta HSTN", deviceConnected = true)
        assertThat(vm.state.value.glasses.deviceName).isEqualTo("Oakley Meta HSTN")
        vm.connectGlasses()
        assertThat(glasses.registrations).isEqualTo(1)
        vm.disconnectGlasses()
        assertThat(glasses.unregistrations).isEqualTo(1)
    }

    @Test
    fun `connect is offered while Meta AI reports no glasses yet, as iOS offers it whenever not registered`() = runTest(dispatcher) {
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.UNAVAILABLE)
        val vm = viewModel()
        vm.connectGlasses()
        assertThat(glasses.registrations).isEqualTo(1)

        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERING)
        vm.connectGlasses()
        assertThat(glasses.registrations).isEqualTo(1)
    }

    @Test
    fun `connect waits for Nearby devices`() = runTest(dispatcher) {
        bluetoothGranted = false
        val vm = viewModel()
        vm.connectGlasses()
        requester.onResult(AppPermission.BLUETOOTH, PermissionResult.DENIED)
        assertThat(glasses.registrations).isEqualTo(0)
        assertThat(vm.state.value.bluetoothDenied).isEqualTo(BluetoothDenied(permanently = false))
    }

    @Test
    fun `the simulated glasses switch shows only when available and follows the simulator`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.state.value.simulatedGlassesAvailable).isTrue()
        assertThat(vm.state.value.simulatedGlassesEnabled).isFalse()

        vm.onSimulatedGlassesChange(true)
        assertThat(simulated.enabled.value).isTrue()
        assertThat(vm.state.value.simulatedGlassesEnabled).isTrue()

        val release = SettingsViewModel(FakeSettings(SAVED), session, tester, permissions, requester, speech, glasses, FakeSimulatedGlasses(available = false), battery, navigator)
        assertThat(release.state.value.simulatedGlassesAvailable).isFalse()
    }

    private companion object {
        val SAVED = AppSettings(server = ServerSettings("192.168.1.20", 18790, "tok"))
    }
}
