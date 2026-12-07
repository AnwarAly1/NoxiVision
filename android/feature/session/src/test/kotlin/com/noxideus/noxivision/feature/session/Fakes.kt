package com.noxideus.noxivision.feature.session

import androidx.camera.core.Preview
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.AudioInterruption
import com.noxideus.noxivision.core.model.AudioRouter
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.CodeReader
import com.noxideus.noxivision.core.model.DetectedCode
import com.noxideus.noxivision.core.model.Earcon
import com.noxideus.noxivision.core.model.Earcons
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.HeyMeta
import com.noxideus.noxivision.core.model.ModeDraft
import com.noxideus.noxivision.core.model.ModesRepository
import com.noxideus.noxivision.core.model.ModesState
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.model.NetworkMonitor
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.RecognitionLanguages
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.SpeechNotice
import com.noxideus.noxivision.core.model.SpeechOutput
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SpeechToText
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.core.model.WakeWord
import com.noxideus.noxivision.core.model.WakeWordListener
import com.noxideus.noxivision.core.model.WakeWordState
import com.noxideus.noxivision.core.model.ElevenLabsSettings
import com.noxideus.noxivision.core.model.BackgroundSession
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.LocationSource
import com.noxideus.noxivision.core.model.NavigationStart
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.Trip
import com.noxideus.noxivision.core.model.Whereabouts
import com.noxideus.noxivision.core.network.OutgoingMessage
import com.noxideus.noxivision.core.network.SendResult
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.SessionTransport
import com.noxideus.noxivision.core.network.health.ServerKind
import com.noxideus.noxivision.media.camera.CameraPreviewHost
import com.noxideus.noxivision.wearables.GlassesPreviewFrame
import com.noxideus.noxivision.wearables.GlassesPreviewHost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class FakeTransport : SessionTransport {
    override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    override val serverKind = MutableStateFlow<ServerKind?>(null)
    override val events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 16)
    val connects = mutableListOf<ServerEndpoint>()
    var disconnects = 0
    var retries = 0
    val sent = mutableListOf<OutgoingMessage>()
    var sendResult = SendResult.SENT
    var conversationResets = 0

    override fun connect(endpoint: ServerEndpoint) {
        connects += endpoint
        connection.value = ConnectionState.Connecting(0)
    }

    override fun disconnect() {
        disconnects++
        connection.value = ConnectionState.Idle
    }

    override fun retryNow() {
        retries++
    }

    override suspend fun send(message: OutgoingMessage): SendResult {
        sent += message
        return sendResult
    }

    override fun resetConversation() {
        conversationResets++
    }

    /** The assistant's frames to the server, in order: "confirm r1 allow", "result a1 ok: text", "notice m1". */
    val assistantFrames = mutableListOf<String>()

    override fun answerConfirm(id: String, allow: Boolean): Boolean {
        assistantFrames += "confirm $id ${if (allow) "allow" else "deny"}"
        return true
    }

    override fun sendActionResult(id: String, ok: Boolean, text: String): Boolean {
        assistantFrames += "result $id ${if (ok) "ok" else "failed"}: $text"
        return true
    }

    override fun sendNotice(notice: Notice): Boolean {
        assistantFrames += "notice ${notice.id}"
        return true
    }

    /** The last profile set, as `hello` would carry it. */
    var lastProfile: PhoneProfile? = null

    override fun setProfile(profile: PhoneProfile) {
        lastProfile = profile
    }
}

class FakeClock(var now: Long = 1_764_859_200_000L) : Clock {
    override fun nowMs() = now
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.first()
    override suspend fun updateServer(server: ServerSettings) {
        state.value = state.value.copy(server = server)
    }
    override suspend fun updateCamera(camera: FrameConfig) {
        state.value = state.value.copy(camera = camera.coerced())
    }
    override suspend fun updateSpeech(speech: SpeechSettings) {
        state.value = state.value.copy(speech = speech.coerced())
    }
    override suspend fun updateElevenLabs(elevenLabs: ElevenLabsSettings) {
        state.value = state.value.copy(elevenLabs = elevenLabs)
    }
    override suspend fun updateLocation(location: LocationSettings) {
        state.value = state.value.copy(location = location)
    }
    override suspend fun updateAssistant(assistant: AssistantSettings) {
        state.value = state.value.copy(assistant = assistant)
    }
    override suspend fun updateSource(source: com.noxideus.noxivision.core.model.FrameSourceType) {
        state.value = state.value.copy(source = source)
    }
}

/**
 * [granted] is the local network permission; [cameraGranted] the camera; [micGranted] the
 * microphone; [bluetoothGranted] Nearby devices; [notificationsGranted] notifications; [locationGranted] location.
 */
class FakePermissionChecker(
    var granted: Boolean = true,
    var cameraGranted: Boolean = true,
    var micGranted: Boolean = true,
    var bluetoothGranted: Boolean = true,
    var notificationsGranted: Boolean = true,
    var locationGranted: Boolean = true,
    var contactsGranted: Boolean = true,
    var callGranted: Boolean = true,
    var smsGranted: Boolean = true,
) : PermissionChecker {
    override fun isGranted(permission: AppPermission) = when (permission) {
        AppPermission.LOCAL_NETWORK -> granted
        AppPermission.CAMERA -> cameraGranted
        AppPermission.MICROPHONE -> micGranted
        AppPermission.BLUETOOTH -> bluetoothGranted
        AppPermission.NOTIFICATIONS -> notificationsGranted
        AppPermission.LOCATION -> locationGranted
        AppPermission.CONTACTS -> contactsGranted
        AppPermission.CALL_PHONE -> callGranted
        AppPermission.SMS -> smsGranted
    }
}

class FakeSpeechToText(var available: Boolean = true) : SpeechToText {
    override val events = MutableSharedFlow<SttEvent>(extraBufferCapacity = 16)

    /** Language and end-silence hint of each start. */
    val starts = mutableListOf<Pair<String, Long>>()

    /** Where each start asked the recognizer to begin hearing the mic (null: now). */
    val audioSince = mutableListOf<Long?>()
    var listening = false
    var stops = 0
    var cancels = 0
    var support: RecognitionLanguages? = null
    val downloads = mutableListOf<String>()

    override fun isAvailable() = available

    override fun start(languageTag: String, endSilenceMs: Long, audioSinceMs: Long?) {
        starts += languageTag to endSilenceMs
        audioSince += audioSinceMs
        listening = true
    }

    override fun stop() {
        stops++
    }

    override fun cancel() {
        cancels++
        listening = false
    }

    override suspend fun supportedLanguages() = support

    override fun downloadModel(languageTag: String) {
        downloads += languageTag
    }

    fun emit(event: SttEvent) {
        if (event is SttEvent.Final || event is SttEvent.Error || event == SttEvent.End) listening = false
        check(events.tryEmit(event))
    }
}

/** The wake word: [hear] stands for "Hey Claude" being heard; calls are recorded in order. */
class FakeWakeWordListener(private val stt: FakeSpeechToText? = null) : WakeWordListener {
    override val state = MutableStateFlow(WakeWordState.OFF)
    override val wakes = MutableSharedFlow<WakeWord>(extraBufferCapacity = 4)

    /** "start" and "stop" in order; a stop is recorded with whether the recognizer was listening then. */
    val calls = mutableListOf<String>()

    /** [WakeWordState.FAILED] instead of listening, as when the model did not load. */
    var fails = false

    override fun start() {
        if (state.value == WakeWordState.LISTENING) return
        calls += "start"
        state.value = if (fails) WakeWordState.FAILED else WakeWordState.LISTENING
    }

    override fun stop() {
        if (state.value != WakeWordState.LISTENING) {
            state.value = WakeWordState.OFF
            return
        }
        calls += if (stt?.listening == true) "stop (recognizer listening)" else "stop"
        state.value = WakeWordState.OFF
    }

    fun hear(atMs: Long) {
        check(wakes.tryEmit(WakeWord(atMs)))
    }
}

/** Where the phone is: [here], found at once. */
class FakeLocationSource(var here: Whereabouts? = null) : LocationSource {
    var prepares = 0
    val waits = mutableListOf<Long>()

    override fun prepare() {
        prepares++
    }

    override suspend fun current(waitMs: Long): Whereabouts? {
        waits += waitMs
        return here
    }
}

/** Google Maps: installed while [available]; [result] is what a start gives. */
class FakeNavigator(
    var available: Boolean = false,
    var fromBackground: Boolean = false,
    var result: NavigationStart = NavigationStart.STARTED,
) : Navigator {
    val started = mutableListOf<Pair<Trip, Boolean>>()

    override fun isAvailable() = available

    override fun canStartFromBackground() = fromBackground

    override fun navigate(trip: Trip, appVisible: Boolean): NavigationStart {
        started += trip to appVisible
        return result
    }
}

class FakeHeyMeta : HeyMeta {
    override val ready = MutableStateFlow(false)
    override val calls = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    var enabled: Boolean? = null

    override fun setEnabled(on: Boolean) {
        enabled = on
    }

    fun call() {
        calls.tryEmit(Unit)
    }
}

class FakeEarcons : Earcons {
    val played = mutableListOf<Earcon>()

    override fun play(earcon: Earcon) {
        played += earcon
    }
}

class FakeSpeechOutput : SpeechOutput {
    override val speaking = MutableStateFlow(false)
    override val notices = MutableSharedFlow<SpeechNotice>(extraBufferCapacity = 8)
    val queued = mutableListOf<SpeechItem>()
    var stops = 0
    var prepares = 0

    override fun prepare() {
        prepares++
    }

    override fun enqueue(item: SpeechItem) {
        queued += item
        speaking.value = true
    }

    override fun stopAll() {
        stops++
        speaking.value = false
    }

    /** The queue played to the end. */
    fun finish() {
        speaking.value = false
    }
}

class FakeAudioRouter : AudioRouter {
    override val interruptions = MutableSharedFlow<AudioInterruption>(extraBufferCapacity = 4)
    val calls = mutableListOf<String>()

    override fun enterListening() {
        calls += "listen"
    }

    override fun enterSpeaking() {
        calls += "speak"
    }

    override fun release() {
        calls += "release"
    }

    override fun setPreferBluetoothMic(prefer: Boolean) {
        calls += if (prefer) "glasses-mic" else "phone-mic"
    }
}

class FakeFrameSource(override val type: FrameSourceType = FrameSourceType.PHONE) : FrameSource {
    override val status = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
    val starts = mutableListOf<FrameConfig>()
    var running = false
    var jpeg: ByteArray? = null

    override suspend fun start(config: FrameConfig) {
        starts += config
        running = true
    }

    override suspend fun stop() {
        running = false
    }

    override fun latestJpeg() = jpeg
}

class FakePreviewHost : CameraPreviewHost {
    override fun attachPreview(surfaceProvider: Preview.SurfaceProvider) = Unit
    override fun detachPreview(surfaceProvider: Preview.SurfaceProvider) = Unit
}

class FakeGlassesPreviewHost : GlassesPreviewHost {
    override val previewFrames = MutableStateFlow<GlassesPreviewFrame?>(null)
    var shown = false

    override fun setPreviewShown(shown: Boolean) {
        this.shown = shown
    }
}

class FakeGlassesManager : GlassesManager {
    override val info = MutableStateFlow(GlassesInfo(registration = GlassesRegistration.REGISTERED))
    var registrations = 0
    var unregistrations = 0
    var promptsAllowed = 0

    override fun startRegistration(): Boolean {
        registrations++
        return true
    }

    override fun startUnregistration(): Boolean {
        unregistrations++
        return true
    }

    override fun allowPermissionPrompt() {
        promptsAllowed++
    }

    val updatesOpened = mutableListOf<FrameError>()

    override fun openUpdate(error: FrameError): Boolean {
        updatesOpened += error
        return true
    }
}

class FakeNetworkMonitor : NetworkMonitor {
    override val isOnline = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
}

/** The session service: [start] makes it [active] at once, as if Android started it. */
class FakeBackgroundSession(var startsService: Boolean = true) : BackgroundSession {
    override val active = MutableStateFlow(false)
    var starts = 0
    var stops = 0

    override fun start() {
        starts++
        if (startsService) active.value = true
    }

    override fun stop() {
        stops++
        active.value = false
    }
}

/** "Hey Meta" off: with registered glasses it would rest the camera, which only SessionHeyMetaTest is about. */
val NO_CALLS = SpeechSettings(heyMeta = false)

val CONFIGURED = AppSettings(server = ServerSettings(host = "192.168.1.20", port = 18790, token = "tok"), speech = NO_CALLS)

class FakeModesRepository(initial: ModesState = ModesState()) : ModesRepository {
    override val state = MutableStateFlow(initial)
    val activations = mutableListOf<String>()

    override suspend fun setActive(id: String) {
        activations += id
        state.value = state.value.copy(activeId = id)
    }

    override suspend fun setBuiltInShown(id: String, shown: Boolean) {
        val hidden = state.value.hiddenBuiltInIds
        state.value = state.value.copy(hiddenBuiltInIds = if (shown) hidden - id else hidden + id)
    }

    override suspend fun addCustom(draft: ModeDraft): VisionMode {
        val mode = draft.toMode("custom_%08x".format(state.value.custom.size + 1))
        state.value = state.value.copy(custom = state.value.custom + mode)
        return mode
    }

    override suspend fun updateCustom(id: String, draft: ModeDraft) {
        state.value = state.value.copy(custom = state.value.custom.map { if (it.id == id) draft.toMode(id) else it })
    }

    override suspend fun deleteCustom(id: String) {
        val current = state.value
        state.value = current.copy(
            custom = current.custom.filterNot { it.id == id },
            activeId = if (current.activeId == id) "general" else current.activeId,
        )
    }

    override suspend fun restoreCustom(mode: VisionMode, index: Int, active: Boolean) {
        val current = state.value
        val custom = current.custom.toMutableList().apply { add(index.coerceIn(0, size), mode) }
        state.value = current.copy(custom = custom, activeId = if (active) mode.id else current.activeId)
    }
}

class FakeCodeReader : CodeReader {
    override val codes = MutableSharedFlow<DetectedCode>(extraBufferCapacity = 8)
}
