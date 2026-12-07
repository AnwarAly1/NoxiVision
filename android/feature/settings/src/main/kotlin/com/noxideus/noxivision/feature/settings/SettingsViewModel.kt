package com.noxideus.noxivision.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.BatteryOptimization
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.ElevenLabsSettings
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.SessionConnection
import com.noxideus.noxivision.core.model.OnDeviceStatus
import com.noxideus.noxivision.core.model.RecognitionLanguages
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.SimulatedGlasses
import com.noxideus.noxivision.core.model.SpeechLanguageOption
import com.noxideus.noxivision.core.model.SpeechLanguages
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SpeechToText
import com.noxideus.noxivision.core.network.ConnectionTestResult
import com.noxideus.noxivision.core.network.EndpointUrls
import com.noxideus.noxivision.core.network.ServerTester
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class FieldError { REQUIRED, INVALID }

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Done(val result: ConnectionTestResult) : TestState
    data class PermissionDenied(val permanently: Boolean) : TestState
}

/** Nearby devices was refused when the glasses needed it. */
data class BluetoothDenied(val permanently: Boolean)

/** The microphone was refused when "Hey Claude" was switched on. */
data class MicDenied(val permanently: Boolean)

/** Location was refused when sharing it was switched on, or asked for again. */
data class LocationDenied(val permanently: Boolean)

data class SettingsUiState(
    val loaded: Boolean = false,
    val host: String = "",
    val port: String = ServerSettings.DEFAULT_PORT.toString(),
    /** HTTPS (a tunnel or TLS proxy) or plain HTTP on the LAN. Saved with Save, like the address. */
    val secure: Boolean = false,
    val token: String = "",
    val tokenVisible: Boolean = false,
    /** Auto / Channel / Gateway (PARITY J10). Saved with Save, like the address. */
    val mode: ConnectionMode = ConnectionMode.AUTO,
    /** The optional `X-Gateway-Key` (PROTOCOL.md §2.1), stored encrypted. */
    val gatewayKey: String = "",
    val gatewayKeyVisible: Boolean = false,
    val hostError: FieldError? = null,
    val portError: FieldError? = null,
    val tokenError: FieldError? = null,
    /** The form differs from the saved settings. */
    val dirty: Boolean = false,
    val secretsUnreadable: Boolean = false,
    val test: TestState = TestState.Idle,
    val connection: ConnectionState = ConnectionState.Idle,
    /** The server the connection reached; Auto mode shows which one it found. */
    val serverType: ServerType? = null,
    /** Android may stop long sessions with the screen off (ARCHITECTURE.md §8). */
    val batteryOptimized: Boolean = false,
    /** Without it the session service runs with its notification hidden (Android 13+). */
    val notificationsAllowed: Boolean = true,
    /** Capture settings as shown by the sliders; saved when a drag ends (PARITY J4). */
    val camera: FrameConfig = FrameConfig(),
    /** Status of the active source. */
    val cameraStatus: FrameSourceStatus = FrameSourceStatus.Disconnected,
    /** Phone camera or glasses (PARITY H12); not saved. */
    val source: FrameSourceType = FrameSourceType.PHONE,
    /** Registration and the paired glasses (PARITY J7, H8). */
    val glasses: GlassesInfo = GlassesInfo(),
    val bluetoothDenied: BluetoothDenied? = null,
    /** Debug builds: MockDeviceKit glasses can stand in for real ones (ARCHITECTURE.md §7.4). */
    val simulatedGlassesAvailable: Boolean = false,
    val simulatedGlassesEnabled: Boolean = false,
    /** Speech language and pause; the pause slider is saved when a drag ends (PARITY J5, E9). */
    val speech: SpeechSettings = SpeechSettings(),
    /** The speech-language picker: en-US, fr-FR, then the Arabic locales the recognizers report. */
    val languages: List<SpeechLanguageOption> = SpeechLanguages.options(null, SpeechLanguages.DEFAULT),
    val languagesLoading: Boolean = false,
    /** The phone has a speech recognizer at all. */
    val speechAvailable: Boolean = true,
    /** "Hey Claude" stayed off: the microphone was refused (Phase 8). */
    val wakeMicDenied: MicDenied? = null,
    /** The key field (PARITY J6). Saved only with Save. */
    val elevenLabsKey: String = "",
    val elevenLabsKeyVisible: Boolean = false,
    /** A key is saved: ElevenLabs reads replies, and the voice picker shows. */
    val elevenLabsEnabled: Boolean = false,
    val elevenLabsVoiceId: String = ElevenLabsVoices.DEFAULT_ID,
    /** The key field differs from the saved key. */
    val elevenLabsDirty: Boolean = false,
    /** Where the phone is goes with each message (ARCHITECTURE.md §6.7). Saved at once. */
    val location: LocationSettings = LocationSettings(),
    val locationGranted: Boolean = false,
    val locationDenied: LocationDenied? = null,
    /** Google Maps is installed: Claude can start directions. */
    val mapsAvailable: Boolean = false,
    /** "Appear on top" is allowed: directions start with the app in the background, without a notification. */
    val mapsFromBackground: Boolean = false,
    /** The assistant's settings, for its row's summary (its page has [AssistantViewModel]). */
    val assistant: AssistantSettings = AssistantSettings(),
)

/**
 * Server settings, Test Connection and connect / disconnect (PARITY J1–J3, A7); camera source and
 * settings (H12, J4); glasses (J7); voice: speech language, pause, ElevenLabs key and voice (J5,
 * J6, E9).
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val session: SessionConnection,
    private val tester: ServerTester,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val speechToText: SpeechToText,
    private val glasses: GlassesManager,
    private val simulatedGlasses: SimulatedGlasses,
    private val battery: BatteryOptimization,
    private val navigator: Navigator,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState(simulatedGlassesAvailable = simulatedGlasses.available))
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var saved = ServerSettings()
    private var testJob: Job? = null
    private var savedElevenLabs = ElevenLabsSettings()
    private var support: RecognitionLanguages? = null

    private var wakeJob: Job? = null
    private var locationJob: Job? = null

    /** Downloads asked for in this screen; the recognizer reports them as pending only later. */
    private val downloadsRequested = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            val current = repository.current()
            saved = current.server
            _state.update {
                it.copy(
                    loaded = true,
                    host = current.server.host,
                    port = current.server.port.toString(),
                    secure = current.server.secure,
                    token = current.server.token,
                    mode = current.server.mode,
                    gatewayKey = current.server.gatewayKey,
                    secretsUnreadable = current.secretsUnreadable,
                    camera = current.camera,
                    speech = current.speech,
                    elevenLabsKey = current.elevenLabs.apiKey,
                    elevenLabsEnabled = current.elevenLabs.enabled,
                    elevenLabsVoiceId = current.elevenLabs.voiceId,
                    speechAvailable = speechToText.isAvailable(),
                    location = current.location,
                )
            }
            savedElevenLabs = current.elevenLabs
            refreshLanguages()
        }
        viewModelScope.launch {
            session.connection.collect { connection -> _state.update { it.copy(connection = connection) } }
        }
        viewModelScope.launch {
            repository.settings.collect { settings -> _state.update { it.copy(assistant = settings.assistant) } }
        }
        viewModelScope.launch {
            session.serverType.collect { type -> _state.update { it.copy(serverType = type) } }
        }
        refreshBackground()
        viewModelScope.launch {
            session.frameStatus.collect { status -> _state.update { it.copy(cameraStatus = status) } }
        }
        viewModelScope.launch {
            session.frameSource.collect { source -> _state.update { it.copy(source = source) } }
        }
        viewModelScope.launch {
            glasses.info.collect { info -> _state.update { it.copy(glasses = info) } }
        }
        viewModelScope.launch {
            simulatedGlasses.enabled.collect { enabled -> _state.update { it.copy(simulatedGlassesEnabled = enabled) } }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Camera source and glasses (PARITY H12, J7)
    // -----------------------------------------------------------------------------------------

    /** The segmented picker. The glasses need Nearby devices first. */
    fun onSourceSelected(type: FrameSourceType) {
        if (type == FrameSourceType.PHONE) {
            session.selectFrameSource(type)
            return
        }
        viewModelScope.launch {
            if (ensureBluetooth()) session.selectFrameSource(type)
        }
    }

    /**
     * Opens Meta AI to register Noxi Vision (PARITY H3). Offered whenever the app is not
     * registered, as on iOS: in UNAVAILABLE Meta AI may still be missing (it then reports that) or
     * have no glasses paired, and MockDeviceKit starts there too.
     */
    fun connectGlasses() {
        if (!_state.value.glasses.registration.canRegister()) return
        viewModelScope.launch {
            if (ensureBluetooth()) glasses.startRegistration()
        }
    }

    /** Opens Meta AI to remove Noxi Vision's registration (Meta AI keeps one app at a time). */
    fun disconnectGlasses() {
        if (_state.value.glasses.registration == GlassesRegistration.REGISTERED) glasses.startUnregistration()
    }

    /** Opens Meta AI where the glasses' update error is fixed (firmware, or App connections). */
    fun openGlassesUpdate(error: FrameError) {
        glasses.openUpdate(error)
    }

    fun onSimulatedGlassesChange(enabled: Boolean) = simulatedGlasses.setEnabled(enabled)

    private fun GlassesRegistration.canRegister() =
        this == GlassesRegistration.NOT_REGISTERED || this == GlassesRegistration.UNAVAILABLE

    private suspend fun ensureBluetooth(): Boolean {
        val result = if (permissions.isGranted(AppPermission.BLUETOOTH)) {
            PermissionResult.GRANTED
        } else {
            permissionRequester.request(AppPermission.BLUETOOTH)
        }
        val denied = when (result) {
            PermissionResult.GRANTED -> null
            PermissionResult.DENIED -> BluetoothDenied(permanently = false)
            PermissionResult.DENIED_PERMANENTLY -> BluetoothDenied(permanently = true)
        }
        _state.update { it.copy(bluetoothDenied = denied) }
        return denied == null
    }

    /** While dragging: snapped to the 0.5 s steps, not saved yet. */
    fun onFrameIntervalChange(ms: Long) = _state.update {
        it.copy(camera = it.camera.copy(frameIntervalMs = snap(ms, FrameConfig.FRAME_INTERVAL_STEP_MS)).coerced())
    }

    /** While dragging: snapped to steps of 5, not saved yet. */
    fun onJpegQualityChange(quality: Int) = _state.update {
        it.copy(camera = it.camera.copy(jpegQuality = snap(quality.toLong(), FrameConfig.JPEG_QUALITY_STEP.toLong()).toInt()).coerced())
    }

    /** Drag ended: saves, and a running camera picks the values up at once. */
    fun saveCamera() {
        val camera = _state.value.camera
        viewModelScope.launch { repository.updateCamera(camera) }
    }

    // -----------------------------------------------------------------------------------------
    // Voice (PARITY J5, J6, E9)
    // -----------------------------------------------------------------------------------------

    /** Asks the recognizers again which languages they have (after a download, or back on the screen). */
    fun refreshLanguages() {
        if (_state.value.languagesLoading) return
        _state.update { it.copy(languagesLoading = true) }
        viewModelScope.launch {
            support = speechToText.supportedLanguages()
            support?.let { reported -> downloadsRequested.removeAll { reported.onDeviceStatus(it) == OnDeviceStatus.INSTALLED } }
            _state.update { it.copy(languagesLoading = false, languages = languageOptions(it.speech.languageTag)) }
        }
    }

    /** Saved at once; the next listening session uses it. */
    fun onSpeechLanguageSelected(tag: String) {
        val speech = _state.value.speech.copy(languageTag = tag).coerced()
        _state.update { it.copy(speech = speech, languages = languageOptions(speech.languageTag)) }
        viewModelScope.launch { repository.updateSpeech(speech) }
    }

    /** Asks the system to download the on-device model; Android shows its own progress. */
    fun downloadLanguage(tag: String) {
        speechToText.downloadModel(tag)
        downloadsRequested += tag
        _state.update { it.copy(languages = languageOptions(it.speech.languageTag)) }
    }

    /**
     * "Hey Claude" (Phase 8): on only once the microphone is allowed (rationale, then the system
     * prompt). Saved at once; the session starts or stops listening for it.
     */
    fun onWakeWordChange(on: Boolean) {
        if (wakeJob?.isActive == true) return
        wakeJob = viewModelScope.launch {
            val denied = if (!on || permissions.isGranted(AppPermission.MICROPHONE)) {
                null
            } else {
                when (permissionRequester.request(AppPermission.MICROPHONE)) {
                    PermissionResult.GRANTED -> null
                    PermissionResult.DENIED -> MicDenied(permanently = false)
                    PermissionResult.DENIED_PERMANENTLY -> MicDenied(permanently = true)
                }
            }
            _state.update { it.copy(wakeMicDenied = denied) }
            if (denied != null) return@launch
            val speech = _state.value.speech.copy(wakeWord = on)
            _state.update { it.copy(speech = speech) }
            repository.updateSpeech(speech)
        }
    }

    /** "Hey Meta, start Noxi Vision" (ARCHITECTURE.md §6.6). Saved at once; the line to Meta AI opens or closes. */
    fun onHeyMetaChange(on: Boolean) {
        val speech = _state.value.speech.copy(heyMeta = on)
        _state.update { it.copy(speech = speech) }
        viewModelScope.launch { repository.updateSpeech(speech) }
    }

    /** Opening the app starts a conversation (ARCHITECTURE.md §6.6). Saved at once; the next opening follows it. */
    fun onListenOnOpenChange(on: Boolean) {
        val speech = _state.value.speech.copy(listenOnOpen = on)
        _state.update { it.copy(speech = speech) }
        viewModelScope.launch { repository.updateSpeech(speech) }
    }

    /** The phone's own voice for English replies (Kokoro). Saved at once; the next reply uses it. */
    fun onPhoneVoiceSelected(id: String) {
        val speech = _state.value.speech.copy(phoneVoice = id).coerced()
        _state.update { it.copy(speech = speech) }
        viewModelScope.launch { repository.updateSpeech(speech) }
    }

    // -----------------------------------------------------------------------------------------
    // Location and directions (ARCHITECTURE.md §6.7)
    // -----------------------------------------------------------------------------------------

    /**
     * Sharing the location with Claude: on only once the location is allowed (rationale, then the
     * system prompt), as "Hey Claude" with the microphone. Saved at once; the next message uses it.
     */
    fun onShareLocationChange(on: Boolean) {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            if (on && !ensureLocation()) return@launch
            saveLocation(_state.value.location.copy(shareWithClaude = on))
        }
    }

    /** The access row, while sharing is on and the location not allowed: asks again. */
    fun requestLocationAccess() {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch { ensureLocation() }
    }

    private suspend fun ensureLocation(): Boolean {
        val result = if (permissions.isGranted(AppPermission.LOCATION)) {
            PermissionResult.GRANTED
        } else {
            permissionRequester.request(AppPermission.LOCATION)
        }
        val denied = when (result) {
            PermissionResult.GRANTED -> null
            PermissionResult.DENIED -> LocationDenied(permanently = false)
            PermissionResult.DENIED_PERMANENTLY -> LocationDenied(permanently = true)
        }
        _state.update { it.copy(locationDenied = denied, locationGranted = denied == null) }
        // Asked here, so a Connect tap doesn't ask again.
        if (!_state.value.location.permissionAsked) saveLocation(_state.value.location.copy(permissionAsked = true))
        return denied == null
    }

    private suspend fun saveLocation(location: LocationSettings) {
        _state.update { it.copy(location = location) }
        repository.updateLocation(location)
    }

    /** While dragging: snapped to 0.5 s steps, not saved yet. */
    fun onPauseThresholdChange(ms: Long) = _state.update {
        it.copy(speech = it.speech.copy(pauseThresholdMs = snap(ms, SpeechSettings.PAUSE_THRESHOLD_STEP_MS)).coerced())
    }

    fun savePauseThreshold() {
        val speech = _state.value.speech
        viewModelScope.launch { repository.updateSpeech(speech) }
    }

    fun onElevenLabsKeyChange(value: String) = _state.update {
        it.copy(elevenLabsKey = value, elevenLabsDirty = value.trim() != savedElevenLabs.apiKey)
    }

    fun onToggleElevenLabsKeyVisible() = _state.update { it.copy(elevenLabsKeyVisible = !it.elevenLabsKeyVisible) }

    /** Saves the key (encrypted); an empty field removes it. */
    fun saveElevenLabsKey() = persistElevenLabs(savedElevenLabs.copy(apiKey = _state.value.elevenLabsKey.trim()))

    fun removeElevenLabsKey() = persistElevenLabs(savedElevenLabs.copy(apiKey = ""))

    /** Saved at once, with the saved key (not an unsaved edit in the field). */
    fun onElevenLabsVoiceSelected(id: String) = persistElevenLabs(savedElevenLabs.copy(voiceId = ElevenLabsVoices.byId(id).id))

    private fun persistElevenLabs(elevenLabs: ElevenLabsSettings) {
        savedElevenLabs = elevenLabs
        _state.update {
            val field = if (elevenLabs.apiKey.isEmpty() || !it.elevenLabsDirty) elevenLabs.apiKey else it.elevenLabsKey
            it.copy(
                elevenLabsKey = field,
                elevenLabsEnabled = elevenLabs.enabled,
                elevenLabsVoiceId = elevenLabs.voiceId,
                elevenLabsDirty = field.trim() != elevenLabs.apiKey,
                elevenLabsKeyVisible = false,
            )
        }
        viewModelScope.launch {
            repository.updateElevenLabs(elevenLabs)
            refreshSecretsUnreadable()
        }
    }

    /** Either secret (token, ElevenLabs key) may still be unreadable after the other was saved. */
    private suspend fun refreshSecretsUnreadable() {
        val unreadable = repository.current().secretsUnreadable
        _state.update { it.copy(secretsUnreadable = unreadable) }
    }

    private fun languageOptions(selected: String): List<SpeechLanguageOption> =
        SpeechLanguages.options(support, selected).map { option ->
            if (option.tag in downloadsRequested && option.onDevice != OnDeviceStatus.INSTALLED) option.copy(onDevice = OnDeviceStatus.PENDING) else option
        }

    fun onHostChange(value: String) = edit { it.copy(host = value, hostError = null) }

    fun onPortChange(value: String) = edit { it.copy(port = value.filter(Char::isDigit).take(5), portError = null) }

    /** HTTPS on or off. The port follows when it was the other one's default (18790 and 443). */
    fun onSecureChange(on: Boolean) = edit {
        val port = when {
            on && it.port == ServerSettings.DEFAULT_PORT.toString() -> ServerSettings.DEFAULT_SECURE_PORT.toString()
            !on && it.port == ServerSettings.DEFAULT_SECURE_PORT.toString() -> ServerSettings.DEFAULT_PORT.toString()
            else -> it.port
        }
        it.copy(secure = on, port = port, portError = null)
    }

    fun onTokenChange(value: String) = edit { it.copy(token = value, tokenError = null) }

    fun onToggleTokenVisible() = _state.update { it.copy(tokenVisible = !it.tokenVisible) }

    fun onModeChange(mode: ConnectionMode) = edit { it.copy(mode = mode, tokenError = null) }

    fun onGatewayKeyChange(value: String) = edit { it.copy(gatewayKey = value) }

    fun onToggleGatewayKeyVisible() = _state.update { it.copy(gatewayKeyVisible = !it.gatewayKeyVisible) }

    /**
     * Battery, notification and location access, and Google Maps, can change in system settings or
     * the Play Store; read again when the screen is back.
     */
    fun refreshBackground() = _state.update {
        val locationGranted = permissions.isGranted(AppPermission.LOCATION)
        it.copy(
            batteryOptimized = battery.isOptimized(),
            notificationsAllowed = permissions.isGranted(AppPermission.NOTIFICATIONS),
            locationGranted = locationGranted,
            locationDenied = it.locationDenied.takeUnless { locationGranted },
            mapsAvailable = navigator.isAvailable(),
            mapsFromBackground = navigator.canStartFromBackground(),
        )
    }

    /** Saves host and port (token optional). Restarts an active or rejected connection. */
    fun save() {
        val server = validate(requireToken = false) ?: return
        viewModelScope.launch {
            persist(server)
            session.reconnectIfActive()
        }
    }

    /** Saves if needed, then connects (the Channel mode needs a token; Auto finds out on Connect). */
    fun connect() {
        val server = validate(requireToken = _state.value.mode == ConnectionMode.CHANNEL) ?: return
        viewModelScope.launch {
            if (_state.value.dirty) persist(server)
            session.connect()
        }
    }

    fun disconnect() = session.disconnect()

    /** Runs `/health` + a token or key check against the values in the form, saved or not. */
    fun testConnection() {
        val server = validate(requireToken = _state.value.mode == ConnectionMode.CHANNEL) ?: return
        testJob?.cancel()
        testJob = viewModelScope.launch {
            if (!permissions.isGranted(AppPermission.LOCAL_NETWORK)) {
                when (permissionRequester.request(AppPermission.LOCAL_NETWORK)) {
                    PermissionResult.GRANTED -> Unit
                    PermissionResult.DENIED -> {
                        _state.update { it.copy(test = TestState.PermissionDenied(permanently = false)) }
                        return@launch
                    }
                    PermissionResult.DENIED_PERMANENTLY -> {
                        _state.update { it.copy(test = TestState.PermissionDenied(permanently = true)) }
                        return@launch
                    }
                }
            }
            _state.update { it.copy(test = TestState.Running) }
            val result = tester.test(server.toEndpoint())
            _state.update { it.copy(test = TestState.Done(result)) }
        }
    }

    private suspend fun persist(server: ServerSettings) {
        repository.updateServer(server)
        saved = server.copy(host = server.host.trim(), token = server.token.trim(), gatewayKey = server.gatewayKey.trim())
        _state.update { it.copy(dirty = isDirty(it)) }
        refreshSecretsUnreadable()
    }

    private fun edit(transform: (SettingsUiState) -> SettingsUiState) {
        testJob?.cancel()
        _state.update { current ->
            val next = transform(current).copy(test = TestState.Idle)
            next.copy(dirty = isDirty(next))
        }
    }

    private fun snap(value: Long, step: Long): Long = Math.round(value.toDouble() / step) * step

    private fun isDirty(state: SettingsUiState): Boolean {
        val parsed = HostInput.parse(state.host)
        val port = parsed.port ?: parsed.defaultPort() ?: state.port.toIntOrNull()
        val secure = parsed.secure ?: state.secure
        return parsed.host != saved.host || port != saved.port || secure != saved.secure || state.token.trim() != saved.token ||
            state.mode != saved.mode || state.gatewayKey.trim() != saved.gatewayKey
    }

    /** A pasted `https://` or `wss://` address without a port means 443; other schemes keep the port field. */
    private fun HostInput.Parsed.defaultPort(): Int? = ServerSettings.DEFAULT_SECURE_PORT.takeIf { secure == true }

    /**
     * Normalizes the form (a pasted URL fills host and port, and its scheme sets HTTPS) and returns
     * the settings, or null with errors shown.
     */
    private fun validate(requireToken: Boolean): ServerSettings? {
        val current = _state.value
        val parsed = HostInput.parse(current.host)
        val secure = parsed.secure ?: current.secure
        val portText = (parsed.port ?: parsed.defaultPort())?.toString() ?: current.port
        val port = portText.toIntOrNull()
        val token = current.token.trim()

        val hostError = when {
            parsed.host.isBlank() -> FieldError.REQUIRED
            !EndpointUrls.isValidHost(parsed.host) -> FieldError.INVALID
            else -> null
        }
        val portError = when {
            portText.isBlank() -> FieldError.REQUIRED
            port == null || port !in ServerSettings.PORT_RANGE -> FieldError.INVALID
            else -> null
        }
        val tokenError = if (requireToken && token.isEmpty()) FieldError.REQUIRED else null

        _state.update {
            it.copy(
                host = parsed.host,
                port = portText,
                secure = secure,
                hostError = hostError,
                portError = portError,
                tokenError = tokenError,
            )
        }
        if (hostError != null || portError != null || tokenError != null || port == null) return null
        return ServerSettings(
            host = parsed.host,
            port = port,
            token = token,
            mode = current.mode,
            gatewayKey = current.gatewayKey.trim(),
            secure = secure,
        )
    }
}
