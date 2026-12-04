package com.noxideus.visionclaude.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.FrameSource
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.core.model.PermissionRequester
import com.noxideus.visionclaude.core.model.PermissionResult
import com.noxideus.visionclaude.core.model.ServerSettings
import com.noxideus.visionclaude.core.model.SessionConnection
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.network.ConnectionTestResult
import com.noxideus.visionclaude.core.network.EndpointUrls
import com.noxideus.visionclaude.core.network.ServerTester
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

data class SettingsUiState(
    val loaded: Boolean = false,
    val host: String = "",
    val port: String = ServerSettings.DEFAULT_PORT.toString(),
    val token: String = "",
    val tokenVisible: Boolean = false,
    val hostError: FieldError? = null,
    val portError: FieldError? = null,
    val tokenError: FieldError? = null,
    /** The form differs from the saved settings. */
    val dirty: Boolean = false,
    val secretsUnreadable: Boolean = false,
    val test: TestState = TestState.Idle,
    val connection: ConnectionState = ConnectionState.Idle,
    /** Capture settings as shown by the sliders; saved when a drag ends (PARITY J4). */
    val camera: FrameConfig = FrameConfig(),
    val cameraStatus: FrameSourceStatus = FrameSourceStatus.Disconnected,
)

/** Server settings, Test Connection and connect / disconnect (PARITY J1–J3, A7); camera settings (J4). */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val session: SessionConnection,
    private val tester: ServerTester,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val frameSource: FrameSource,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var saved = ServerSettings()
    private var testJob: Job? = null

    init {
        viewModelScope.launch {
            val current = repository.current()
            saved = current.server
            _state.update {
                it.copy(
                    loaded = true,
                    host = current.server.host,
                    port = current.server.port.toString(),
                    token = current.server.token,
                    secretsUnreadable = current.secretsUnreadable,
                    camera = current.camera,
                )
            }
        }
        viewModelScope.launch {
            session.connection.collect { connection -> _state.update { it.copy(connection = connection) } }
        }
        viewModelScope.launch {
            frameSource.status.collect { status -> _state.update { it.copy(cameraStatus = status) } }
        }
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

    fun onHostChange(value: String) = edit { it.copy(host = value, hostError = null) }

    fun onPortChange(value: String) = edit { it.copy(port = value.filter(Char::isDigit).take(5), portError = null) }

    fun onTokenChange(value: String) = edit { it.copy(token = value, tokenError = null) }

    fun onToggleTokenVisible() = _state.update { it.copy(tokenVisible = !it.tokenVisible) }

    /** Saves host and port (token optional). Restarts an active or rejected connection. */
    fun save() {
        val server = validate(requireToken = false) ?: return
        viewModelScope.launch {
            persist(server)
            session.reconnectIfActive()
        }
    }

    /** Saves if needed, then connects (needs a token). */
    fun connect() {
        val server = validate(requireToken = true) ?: return
        viewModelScope.launch {
            if (_state.value.dirty) persist(server)
            session.connect()
        }
    }

    fun disconnect() = session.disconnect()

    /** Runs `/health` + a WebSocket probe against the values in the form, saved or not. */
    fun testConnection() {
        val server = validate(requireToken = true) ?: return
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
        saved = server.copy(host = server.host.trim(), token = server.token.trim())
        _state.update { it.copy(dirty = isDirty(it), secretsUnreadable = false) }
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
        val port = parsed.port ?: state.port.toIntOrNull()
        return parsed.host != saved.host || port != saved.port || state.token.trim() != saved.token
    }

    /** Normalizes the form (a pasted URL fills host and port) and returns the settings, or null with errors shown. */
    private fun validate(requireToken: Boolean): ServerSettings? {
        val current = _state.value
        val parsed = HostInput.parse(current.host)
        val portText = parsed.port?.toString() ?: current.port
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
                hostError = hostError,
                portError = portError,
                tokenError = tokenError,
            )
        }
        if (hostError != null || portError != null || tokenError != null || port == null) return null
        return ServerSettings(host = parsed.host, port = port, token = token)
    }
}
