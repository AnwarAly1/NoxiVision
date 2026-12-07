package com.noxideus.noxivision.feature.session

import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.AudioInterruption
import com.noxideus.noxivision.core.model.AudioRouter
import com.noxideus.noxivision.core.model.BackgroundSession
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.CodeReader
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.DetectedCode
import com.noxideus.noxivision.core.model.Directions
import com.noxideus.noxivision.core.model.Earcon
import com.noxideus.noxivision.core.model.Earcons
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesFrames
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.HeyMeta
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.LocationSource
import com.noxideus.noxivision.core.model.ModesRepository
import com.noxideus.noxivision.core.model.ModesState
import com.noxideus.noxivision.core.model.NavigationStart
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.NetworkMonitor
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.SessionConnection
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.SpeechNotice
import com.noxideus.noxivision.core.model.SpeechOutput
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SpeechToText
import com.noxideus.noxivision.core.model.SttError
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.model.Trip
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.VisionMode
import com.noxideus.noxivision.core.model.VoiceAnswer
import com.noxideus.noxivision.core.model.WakeWord
import com.noxideus.noxivision.core.model.WakeWordListener
import com.noxideus.noxivision.core.model.WakeWordState
import com.noxideus.noxivision.core.model.Whereabouts
import com.noxideus.noxivision.core.model.isActive
import com.noxideus.noxivision.core.model.needsSettingsFix
import com.noxideus.noxivision.core.model.scanMessage
import com.noxideus.noxivision.core.model.upsertReply
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.network.MessageIdFactory
import com.noxideus.noxivision.core.network.OutgoingMessage
import com.noxideus.noxivision.core.network.RequestFailure
import com.noxideus.noxivision.core.network.SendResult
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.SessionTransport
import com.noxideus.noxivision.core.network.health.ServerKind
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Something the user should know or act on, shown as a banner (PARITY B10). */
sealed interface SessionBanner {
    /** Host or token missing. */
    data object SetupNeeded : SessionBanner

    /** Auto-connect at launch skipped because the permission is missing (no surprise prompt). */
    data object LocalNetworkNeeded : SessionBanner

    data class LocalNetworkDenied(val permanently: Boolean) : SessionBanner

    /** HTTP 401 on connect (PARITY A9). */
    data object TokenRejected : SessionBanner

    /** The Gateway refused the gateway key (PARITY K5). */
    data object GatewayKeyRejected : SessionBanner

    /** The connection mode asks for one server and [found] answers (null: not a Noxi Vision server). */
    data class WrongServer(val found: ServerType?) : SessionBanner

    /** A message could not be sent because there is no confirmed connection. */
    data object NotSent : SessionBanner

    /** The Gateway's rate limit (PARITY K5): nothing can be sent before [untilMs]. */
    data class RateLimited(val untilMs: Long) : SessionBanner

    /**
     * The Gateway answered a message with HTTP [code] and its `error` text [message] (500: Claude
     * or a tool failed). [code] null: the answer was not a chat response.
     */
    data class GatewayError(val code: Int?, val message: String?) : SessionBanner

    /** The Gateway did not reach Claude's message in time, or never got it. */
    data object GatewayUnreachable : SessionBanner

    /** No reply within [SessionController.REPLY_TIMEOUT_MS]; input is unlocked (PARITY B6). */
    data object ReplyTimeout : SessionBanner

    /** Microphone permission refused at the mic tap (PARITY E8). */
    data class MicDenied(val permanently: Boolean) : SessionBanner

    /** The phone has no speech recognizer: the mic is off, typing still works (PARITY E7). */
    data object SpeechUnavailable : SessionBanner

    /** Listening ended with an error (iOS "Mic: …", PARITY E7). */
    data class SpeechError(val error: SttError) : SessionBanner

    /** The system voice lacks [languageTag], so replies are read in English (PARITY F6). */
    data class SystemVoiceFallback(val languageTag: String) : SessionBanner

    /** ElevenLabs failed with HTTP [httpCode] (or no answer); the system voice spoke instead (PARITY F5). */
    data class ElevenLabsFailed(val httpCode: Int?) : SessionBanner

    /** No voice could read the reply aloud. */
    data object NoVoice : SessionBanner

    /** Nearby devices (Bluetooth) refused, so the glasses can't be used (ARCHITECTURE.md §9). */
    data class BluetoothDenied(val permanently: Boolean) : SessionBanner

    /** "Hey Claude" is on but its model did not load; the mic button still works (Phase 8). */
    data object WakeWordUnavailable : SessionBanner

    /** Claude found directions, but Google Maps is not installed or would not start (ARCHITECTURE.md §6.7). */
    data object MapsUnavailable : SessionBanner

    /** Claude found directions with the app in the background and notifications off: nothing could start them. */
    data object DirectionsBlocked : SessionBanner
}

enum class SendOutcome {
    /** Accepted: the message is in the transcript and on its way. */
    SENT,

    /** Blank text; nothing happens. */
    EMPTY,

    /** Still waiting for the reply to the previous message (PARITY B6). */
    BUSY,

    NOT_CONNECTED,

    /** The Gateway asked to wait (429, PARITY K5); the draft is kept. */
    RATE_LIMITED,
}

/** A code the camera read in a mode other than QR Scanner, offered to copy or send (iOS code toast, PARITY D4). */
data class CodeToast(val code: DetectedCode, val copied: Boolean = false)

/** A permission (camera, microphone) as far as the session knows it (PARITY C7, E8). */
enum class PermissionAccess {
    GRANTED,

    /** Not granted and not asked in this process yet. */
    NOT_REQUESTED,

    DENIED,

    /** The system will not ask again; only app settings can grant it. */
    DENIED_PERMANENTLY,
}

data class SessionState(
    val configured: Boolean = false,
    val connection: ConnectionState = ConnectionState.Idle,
    val turn: TurnState = TurnState.DISCONNECTED,
    val banner: SessionBanner? = null,
    /** Host of the current or last connection attempt. */
    val host: String? = null,
    /** What `/health` reported for the current connection (PARITY A5); Auto mode picks the server from it. */
    val serverKind: ServerKind? = null,
    val transcript: List<TranscriptEntry> = emptyList(),
    /** A message was sent and no new reply has arrived yet (iOS `isProcessing`). */
    val awaitingReply: Boolean = false,
    /** Latest `thinking` text from the server, until the next reply (PARITY B5). */
    val thinking: String? = null,
    val cameraAccess: PermissionAccess = PermissionAccess.NOT_REQUESTED,
    /** Where frames come from (PARITY H12); not saved, as on iOS. */
    val source: FrameSourceType = FrameSourceType.PHONE,
    /** Status of the active frame source (PARITY C8). */
    val frameStatus: FrameSourceStatus = FrameSourceStatus.Disconnected,
    val micAccess: PermissionAccess = PermissionAccess.NOT_REQUESTED,
    /** The phone has a speech recognizer (PARITY E7). */
    val speechAvailable: Boolean = true,
    /** The mic is open (PARITY E1). */
    val listening: Boolean = false,
    /** Listening while the mic button is held: only the release ends the utterance. */
    val holdToTalk: Boolean = false,
    /** Words heard so far in this utterance (PARITY E5). */
    val partial: String = "",
    /** A reply is being read aloud (PARITY F1–F7). */
    val speaking: Boolean = false,
    /** Vision modes and the active one, whose prompt goes with every message (PARITY I1–I5). */
    val modes: ModesState = ModesState(),
    /** The code banner (PARITY D4). */
    val codeToast: CodeToast? = null,
    /** Codes read so far; each new one buzzes (PARITY D2). */
    val codesRead: Int = 0,
    /** The Gateway's rate limit: no message before this time (PARITY K5). */
    val sendBlockedUntilMs: Long? = null,
    /**
     * Resting (wake mode, ARCHITECTURE.md §6.6): "Hey Claude", or "Hey Meta" with registered glasses,
     * starts each [conversation]; the camera runs only during one, and the mic only when asked.
     */
    val wakeMode: Boolean = false,
    /** "Hey Claude" is on in Settings: the phone's mic listens for it between conversations. */
    val heyClaude: Boolean = false,
    /** "Hey Meta, start Noxi Vision" can call the app now (Meta AI's line is open). */
    val heyMetaReady: Boolean = false,
    /** The wake-word listener: [WakeWordState.LISTENING] while the app waits for "Hey Claude". */
    val wakeWord: WakeWordState = WakeWordState.OFF,
    /** Wake mode: from the wake phrase (or a tap, or a typed message) until the session goes quiet. */
    val conversation: Boolean = false,
    /** The confirmation read aloud, whose spoken yes or no the mic listens for (ARCHITECTURE.md §6.8). */
    val voiceConfirm: String? = null,
)

/**
 * Owns the session for the whole process (ARCHITECTURE.md §5).
 * Phase 1: connection lifecycle, permission gate, status and banners.
 * Phase 2: text messages, transcript, replies and edits, awaiting-reply lock, reset.
 * Phase 3: phone camera: permission, runs while the app is in the foreground, latest frame sent with each message.
 * Phase 4: voice: tap or hold to talk, silence ends the utterance, replies read aloud, hands-free loop,
 * tap-to-interrupt, and interruptions by calls or other apps (ARCHITECTURE.md §4, §5).
 * Phase 5: vision modes (the active one prefixes every message) and codes read by the camera.
 * Phase 6: the glasses as a second frame source, with their Bluetooth mic (PARITY G2–G6, H11, H12).
 * Phase 7: the Gateway server (Auto / Channel / Gateway, PARITY J10, K1–K5, B8), and the session
 * going on with the screen off under [BackgroundSession]'s foreground service (PARITY L7).
 * Phase 8: "Hey Claude" (ARCHITECTURE.md §6.6): in wake mode the phone's mic waits for the phrase,
 * and the camera (phone or glasses) runs only from then until the conversation goes quiet.
 * The assistant (ARCHITECTURE.md §6.8): a confirmation from [AssistantPort] is read aloud and the
 * mic listens for the user's yes or no, while the sheet takes a tap.
 *
 * Everything here runs on the main thread ([ApplicationScope] is `Dispatchers.Main.immediate`).
 */
@Singleton
class SessionController @Inject constructor(
    private val transport: SessionTransport,
    private val settings: SettingsRepository,
    private val modes: ModesRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val networkMonitor: NetworkMonitor,
    private val background: BackgroundSession,
    /** The phone's camera. */
    private val phoneCamera: FrameSource,
    @param:GlassesFrames private val glassesCamera: FrameSource,
    private val glasses: GlassesManager,
    private val codeReader: CodeReader,
    private val speechToText: SpeechToText,
    private val speechOutput: SpeechOutput,
    private val audioRouter: AudioRouter,
    private val wakeWord: WakeWordListener,
    private val earcons: Earcons,
    /** Where the phone is, for each message (ARCHITECTURE.md §6.7). */
    private val location: LocationSource,
    /** Directions in Google Maps, when Claude's reply asks for them. */
    private val navigator: Navigator,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope,
    /** Confirmations to read aloud and answer by voice (ARCHITECTURE.md §6.8). */
    private val assistant: AssistantPort,
    /** The assistant's photos and videos: the glasses run while one waits or records. */
    private val cameraHold: CameraHold = CameraHold.None,
    /** "Hey Meta, start Noxi Vision" through the glasses (ARCHITECTURE.md §6.6). */
    private val heyMeta: HeyMeta = HeyMeta.None,
) : SessionConnection {

    private val _state = MutableStateFlow(
        SessionState(
            cameraAccess = if (permissions.isGranted(AppPermission.CAMERA)) PermissionAccess.GRANTED else PermissionAccess.NOT_REQUESTED,
            micAccess = if (permissions.isGranted(AppPermission.MICROPHONE)) PermissionAccess.GRANTED else PermissionAccess.NOT_REQUESTED,
            speechAvailable = speechToText.isAvailable(),
        ),
    )
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _closeApp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The conversation an opening started is over: the app's screen closes (MainActivity finishes its task). */
    val closeApp: Flow<Unit> = _closeApp.asSharedFlow()

    override val connection: StateFlow<ConnectionState> get() = transport.connection

    private val _serverType = MutableStateFlow<ServerType?>(null)
    override val serverType: StateFlow<ServerType?> = _serverType.asStateFlow()

    private val messageIds = MessageIdFactory(clock)

    /** Its prompt goes in front of every message (PARITY B2, I4). */
    private val activeMode: VisionMode get() = _state.value.modes.active

    private val _frameSource = MutableStateFlow(FrameSourceType.PHONE)
    override val frameSource: StateFlow<FrameSourceType> = _frameSource.asStateFlow()

    private val _frameStatus = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
    override val frameStatus: StateFlow<FrameSourceStatus> = _frameStatus.asStateFlow()

    /**
     * The glasses start once their mic route had time to settle (Meta: the hands-free route
     * before the camera stream); [GlassesGate.attempt] changes on a retry.
     */
    private val glassesGate = MutableStateFlow(GlassesGate())
    private var sourceJob: Job? = null
    private var routeJob: Job? = null
    private var autoListenJob: Job? = null

    private var started = false
    private var connectJob: Job? = null
    private var replyTimeoutJob: Job? = null
    private var rateLimitJob: Job? = null

    /** The app's UI is in the foreground (activity started). */
    private val uiVisible = MutableStateFlow(false)

    /** Asked once per process, at a Connect tap, before the session service starts. */
    private var notificationsAsked = false

    /** Started UIs: a new one can start before the old one stops, so a flag alone is not enough. */
    private var startedUis = 0
    private var cameraAutoAsked = false
    private var cameraRequestJob: Job? = null
    private var codeToastJob: Job? = null

    private var speechSettings = SpeechSettings()

    /** Opens the mic, after a short pause when the audio route needs to settle. */
    private var listenJob: Job? = null

    /** Ends the utterance after a silence (PARITY E4), or after a held mic was released. */
    private var silenceJob: Job? = null

    /** Closes a mic that heard nothing: the app's own mic (API 33+) never times out by itself. */
    private var noSpeechJob: Job? = null
    private var micRequestJob: Job? = null
    private var audioReleaseJob: Job? = null

    /**
     * Parts of the current utterance the recognizer already finalized: segments of one session,
     * or the results of sessions that ended at a short pause (0.65 s on the API 36 emulator's
     * on-device recognizer). The session listens on and joins the parts until the user's pause
     * threshold passes (PARITY E4).
     */
    private var heardParts = ""

    /** The held button was released: the next final result ends the utterance. */
    private var finishOnFinal = false

    /** Resting: "Hey Claude" or "Hey Meta" starts each conversation (see [SessionState.wakeMode]). */
    private val wakeMode = MutableStateFlow(false)

    /** "Hey Claude" is on in Settings (Phase 8): the phone's mic listens for it. */
    private val heyClaude = MutableStateFlow(false)

    /** "Hey Meta" is on in Settings. */
    private val heyMetaOn = MutableStateFlow(false)

    /** A "Hey Meta" call, or the app opened, on its way to the mic (connecting, the glasses' mic coming). */
    private var callJob: Job? = null

    /**
     * Resting, the conversation began with the app opened, and the screen hasn't been touched since:
     * once it is over, the app closes ([closeAfterOpening]).
     */
    private var closeWhenDone = false

    /**
     * When a phone tool last took the user into another app or started music ([ActionStep.HANDED_OVER]):
     * until the user speaks again, Claude's next reply is shown, not read over it, and the mic stays
     * closed. Null once a later tool started (Claude still working), or the user spoke.
     */
    private var handedOverAtMs: Long? = null

    /** The glasses' mic is the route, or becoming it (see [applyMicRoute]). */
    private var glassesMicRouted = false

    /** Wake mode: a conversation is going on, so the camera runs and the wake word rests. */
    private val conversation = MutableStateFlow(false)

    /**
     * Wake mode: the camera runs during a conversation and [CAMERA_LINGER_MS] after it, so "Hey Claude"
     * again soon finds it running instead of starting it cold (the glasses take 3 to 4 s).
     */
    private val cameraWanted = MutableStateFlow(false)
    private var cameraLingerJob: Job? = null

    /** This utterance began with the wake phrase, which the recognizer may have heard the end of. */
    private var afterWake = false

    private var locationSettings = LocationSettings()

    /** The session service takes the location type once this is granted (as the camera and mic). */
    private val locationGranted = MutableStateFlow(permissions.isGranted(AppPermission.LOCATION))

    /** Directions in the reply being read aloud: Maps starts once it has been heard, or its voice would talk over it. */
    private var pendingTrip: Trip? = null

    /** The trip each recent reply asked for, so its edit or a repeat doesn't start it again. */
    private val tripsAsked = LinkedHashMap<String, Trip>()

    /** A wake-mode message waiting for the camera's first frame before it goes. */
    private var frameWaitJob: Job? = null

    /** The confirmation read aloud: what is heard next is its answer (see [answerAloud]). */
    private var voiceConfirm: String? = null

    /** The question was asked again after an unclear answer; a second unclear one leaves it to the sheet. */
    private var confirmAskedAgain = false

    /** The source saved last time was put back, once, at the start. */
    private var sourceRestored = false

    init {
        scope.launch {
            transport.serverKind.collect { kind ->
                _serverType.value = when (kind) {
                    is ServerKind.Channel -> ServerType.CHANNEL
                    is ServerKind.Gateway -> ServerType.GATEWAY
                    ServerKind.Unknown, null -> null
                }
                _state.update { it.copy(serverKind = kind) }
            }
        }
        // The service stopped while the app is away: background apps get silence, so the mic closes.
        scope.launch {
            background.active.collect { inBackground -> if (!inBackground && !uiVisible.value) stopListening() }
        }
        scope.launch {
            transport.connection.collect { connection ->
                // Replies broadcast while disconnected are lost, so stop waiting for one; nothing heard could be sent.
                if (connection != ConnectionState.Connected) {
                    replyTimeoutJob?.cancel()
                    stopListening()
                }
                _state.update { it.withConnection(connection).normalized() }
                // iOS starts the camera after the first connection (PARITY C7), so that is when it is asked for.
                if (connection == ConnectionState.Connected) maybeAskForCamera()
            }
        }
        scope.launch {
            transport.events.collect(::onServerEvent)
        }
        // A permission answered anywhere, Settings too: the session service takes the location type at once.
        scope.launch {
            permissionRequester.pending.filter { it == null }.collect { locationGranted.value = permissions.isGranted(AppPermission.LOCATION) }
        }
        scope.launch {
            settings.settings.collect { appSettings ->
                speechSettings = appSettings.speech
                locationSettings = appSettings.location
                _state.update { it.copy(configured = appSettings.server.isComplete) }
                heyClaude.value = appSettings.speech.wakeWord
                heyMetaOn.value = appSettings.speech.heyMeta
                heyMeta.setEnabled(appSettings.speech.heyMeta)
                restoreSource(appSettings.source)
            }
        }
        // Resting (ARCHITECTURE.md §6.6): "Hey Claude", or "Hey Meta" once there are glasses to say it to.
        scope.launch {
            combine(heyClaude, heyMetaOn, glasses.info.map { it.registration == GlassesRegistration.REGISTERED }) { claude, meta, registered ->
                claude || (meta && registered)
            }
                .distinctUntilChanged()
                .collect { on -> if (on != wakeMode.value) setWakeMode(on) }
        }
        scope.launch {
            heyClaude.collect { on ->
                _state.update {
                    it.copy(heyClaude = on, banner = it.banner.takeUnless { banner -> !on && banner == SessionBanner.WakeWordUnavailable })
                }
                // "Hey Claude" keeps the phone's mic; without it a conversation has the glasses' mic.
                applyMicRoute()
            }
        }
        scope.launch { heyMeta.ready.collect { ready -> _state.update { it.copy(heyMetaReady = ready) } } }
        scope.launch { heyMeta.calls.collect { onHeyMeta() } }
        // Network came back or changed: skip the remaining backoff (PARITY A4).
        scope.launch {
            networkMonitor.isOnline.filter { it }.collect { transport.retryNow() }
        }
        scope.launch {
            combine(_frameSource, phoneCamera.status, glassesCamera.status) { source, phone, glasses ->
                if (source == FrameSourceType.GLASSES) glasses else phone
            }.collect { status ->
                _frameStatus.value = status
                _state.update { it.copy(frameStatus = status) }
            }
        }
        // The session service runs while a connection is up or being retried (PARITY L7). Android
        // lets it start, or take on a camera or mic granted since, only while the app is visible.
        scope.launch {
            combine(
                transport.connection.map { it.isActive }.distinctUntilChanged(),
                uiVisible,
                _state.map { Triple(it.cameraAccess, it.micAccess, it.source) }.distinctUntilChanged(),
                locationGranted,
            ) { active, visible, _, _ -> active to visible }
                .collect { (active, visible) ->
                    when {
                        !active -> background.stop()
                        visible -> background.start()
                    }
                }
        }
        // One source runs at a time (in wake mode, only during a conversation); the other is
        // stopped first (PARITY H12). The phone camera runs only while the UI is visible and
        // access is granted: off screen it would film a pocket or a table, and it was most of the
        // app's battery and heat (PARITY C7). The glasses run while the UI is visible or the
        // session service keeps the session going, once their mic route settled. New capture
        // settings apply live.
        scope.launch {
            var startedAttempt = glassesGate.value.attempt
            combine(
                combine(uiVisible, background.active, wakeMode, cameraWanted, cameraHold.glassesWanted) { visible, inBackground, wake, wanted, held ->
                    CameraWindow(onScreen = visible, running = (visible || inBackground) && (!wake || wanted || held))
                },
                _state.map { it.cameraAccess == PermissionAccess.GRANTED }.distinctUntilChanged(),
                _frameSource,
                glassesGate,
                settings.settings.map { it.camera }.distinctUntilChanged(),
            ) { window, granted, source, gate, camera ->
                val running = when {
                    !window.running -> null
                    source == FrameSourceType.PHONE -> FrameSourceType.PHONE.takeIf { granted && window.onScreen }
                    else -> FrameSourceType.GLASSES.takeIf { gate.routeReady }
                }
                RunningSource(running, camera, gate.attempt)
            }
                .distinctUntilChanged()
                .collectLatest { run ->
                    if (run.type != FrameSourceType.PHONE) phoneCamera.stop()
                    if (run.type != FrameSourceType.GLASSES || run.attempt != startedAttempt) glassesCamera.stop()
                    when (run.type) {
                        FrameSourceType.PHONE -> phoneCamera.start(run.config)
                        FrameSourceType.GLASSES -> {
                            startedAttempt = run.attempt
                            glassesCamera.start(run.config)
                        }
                        null -> Unit
                    }
                }
        }
        // A photo or a video from the assistant: the glasses become the source, as with the toggle.
        scope.launch {
            cameraHold.glassesWanted.filter { it }.collect {
                if (_frameSource.value != FrameSourceType.GLASSES && permissions.isGranted(AppPermission.BLUETOOTH)) {
                    Log.d(TAG, "frame source: the glasses, for a capture")
                    switchSource(FrameSourceType.GLASSES)
                }
            }
        }
        scope.launch { speechToText.events.collect(::onSttEvent) }
        // "Hey Claude" (Phase 8): the phone's mic waits for it while connected, with the app visible
        // or under the session service, between conversations.
        scope.launch {
            combine(
                _state.map { it.heyClaude && it.wakeMode && it.connection == ConnectionState.Connected && it.micAccess == PermissionAccess.GRANTED }
                    .distinctUntilChanged(),
                combine(uiVisible, background.active) { visible, inBackground -> visible || inBackground },
                conversation,
            ) { ready, running, talking -> ready && running && !talking }
                .distinctUntilChanged()
                .collect { listen -> if (listen) wakeWord.start() else wakeWord.stop() }
        }
        scope.launch {
            wakeWord.state.collect { wake ->
                _state.update {
                    it.copy(
                        wakeWord = wake,
                        banner = if (wake == WakeWordState.FAILED && it.heyClaude) SessionBanner.WakeWordUnavailable else it.banner,
                    )
                }
            }
        }
        scope.launch { wakeWord.wakes.collect(::onWake) }
        // A conversation is over once nothing went on for a moment (no mic, no wait, no voice): the
        // camera stops and the wake word listens again. The moment covers the gaps between a reply
        // and listening again.
        scope.launch {
            combine(conversation, _state.map { it.listening || it.awaitingReply || it.speaking }.distinctUntilChanged()) { talking, busy ->
                talking && !busy
            }
                .distinctUntilChanged()
                .collectLatest { quiet ->
                    if (!quiet) return@collectLatest
                    delay(CONVERSATION_QUIET_MS)
                    // Listening again after a pause (the reply's audio settling) still belongs to it.
                    listenJob?.join()
                    val current = _state.value
                    if (!current.listening && !current.awaitingReply && !current.speaking) {
                        val close = closeWhenDone
                        endConversation()
                        if (close) closeAfterOpening()
                    }
                }
        }
        // The queue drained by itself (not stopped): the hands-free loop listens again (PARITY E6).
        scope.launch {
            speechOutput.speaking.collect {
                if (!speechOutput.speaking.value && _state.value.speaking) onSpeechFinished()
            }
        }
        scope.launch { speechOutput.notices.collect { showBanner(it.toBanner()) } }
        scope.launch { assistant.pending.collect(::onConfirmation) }
        scope.launch { assistant.steps.collect(::onActionStep) }
        // An action that would sound over a reply (music, a call, another app) waits for it to end.
        scope.launch { _state.map { it.speaking }.distinctUntilChanged().collect(assistant::setSpeaking) }
        scope.launch { audioRouter.interruptions.collect(::onInterruption) }
        scope.launch { modes.state.collect { modes -> _state.update { it.copy(modes = modes) } } }
        scope.launch { codeReader.codes.collect(::onCodeRead) }
        // Registered in Settings while the glasses were failing (e.g. not registered yet): start
        // them again rather than wait for a source switch or a trip away from the app (PARITY H3).
        scope.launch {
            glasses.info.map { it.registration == GlassesRegistration.REGISTERED }.distinctUntilChanged().filter { it }.collect {
                if (_frameSource.value == FrameSourceType.GLASSES && glassesCamera.status.value is FrameSourceStatus.Error) {
                    glassesGate.update { gate -> gate.copy(attempt = gate.attempt + 1) }
                }
            }
        }
    }

    /** Auto-connect once per process if the server is configured (PARITY A8). Never prompts. */
    fun onAppStart() {
        if (started) return
        started = true
        connectJob = scope.launch { connectWithSettings(userInitiated = false) }
    }

    override fun connect() {
        connectJob?.cancel()
        connectJob = scope.launch { connectWithSettings(userInitiated = true) }
    }

    override fun disconnect() {
        connectJob?.cancel()
        transport.disconnect()
    }

    /** After Settings were saved: also retries a connection that stopped on them (token, key, wrong server). */
    override fun reconnectIfActive() {
        val current = transport.connection.value
        if (current.isActive || current.needsSettingsFix) connect()
    }

    fun retryNow() = transport.retryNow()

    /**
     * The app came to the foreground: the camera may run (and access may have been granted in
     * system settings). A pending reconnect runs now: in the background Android blocks the
     * network, so the backoff may have grown while nothing could get through.
     */
    fun onUiStarted() {
        startedUis++
        refreshCameraAccess()
        refreshMicAccess()
        locationGranted.value = permissions.isGranted(AppPermission.LOCATION)
        uiVisible.value = true
        assistant.setUiVisible(true)
        when (transport.connection.value) {
            ConnectionState.Connected -> maybeAskForCamera()
            is ConnectionState.Reconnecting -> transport.retryNow()
            else -> Unit
        }
    }

    /**
     * The app went to the background (or the screen went off). The phone camera stops (PARITY
     * C7). Under the session service the rest of the session goes on: the glasses, mic, replies
     * (PARITY L7). Without it the glasses stop too and the mic closes, since Android gives
     * background apps silence. A reply being read aloud goes on.
     */
    fun onUiStopped() {
        startedUis = (startedUis - 1).coerceAtLeast(0)
        uiVisible.value = startedUis > 0
        assistant.setUiVisible(uiVisible.value)
        if (!uiVisible.value && !background.active.value) stopListening()
    }

    /**
     * The app was swiped away from Recents. Without wake mode that ends the session, as closing an
     * app should (PARITY L7). Resting, the session goes on under the session service, so "Hey Claude"
     * or "Hey Meta" finds it as "Hey Meta" finds Meta AI closed; Stop in its notification ends it.
     */
    fun onAppClosed() {
        if (wakeMode.value) {
            Log.d(TAG, "app closed; wake mode listens on")
            return
        }
        disconnect()
    }

    /** The session may use the glasses and mic: the app is visible, or the session service runs. */
    private fun sessionRunning(): Boolean = uiVisible.value || background.active.value

    /**
     * The mic button (PARITY E3, F7, L3): while a reply is read aloud, stop it and listen
     * after 300 ms; while listening, stop without sending (as on iOS); otherwise listen.
     */
    fun onMicTap() {
        val current = _state.value
        when {
            current.listening || listenJob?.isActive == true -> stopListening()
            current.speaking -> interruptSpeaking()
            else -> startListening(hold = false)
        }
    }

    /** Long press on the mic button: listen until it is released (push-to-talk). */
    fun startHoldToTalk() {
        if (_state.value.listening) {
            silenceJob?.cancel()
            noSpeechJob?.cancel()
            _state.update { it.copy(holdToTalk = true) }
            return
        }
        startListening(hold = true)
    }

    /** The held mic button was released: what was heard is sent. */
    fun endHoldToTalk() {
        val current = _state.value
        if (!current.listening) {
            // Released before the mic opened.
            listenJob?.cancel()
            return
        }
        if (!current.holdToTalk) return
        _state.update { it.copy(holdToTalk = false) }
        finishOnFinal = true
        speechToText.stop()
        // The recognizer sends its final result now; if it never does, send what was shown.
        restartSilenceTimer(FINAL_RESULT_WAIT_MS, closeIfSilent = true)
    }

    /** Stops the reply being read aloud and listens again (tap-to-interrupt, PARITY F7). */
    fun interruptSpeaking() {
        stopSpeaking()
        startListening(hold = false, delayMs = listenSettleMs())
    }

    /** Asks for the camera (rationale, then the system prompt). From the camera notice, or once after connecting. */
    fun requestCameraAccess() {
        cameraAutoAsked = true
        if (cameraRequestJob?.isActive == true) return
        cameraRequestJob = scope.launch {
            val access = when (permissionRequester.request(AppPermission.CAMERA)) {
                PermissionResult.GRANTED -> PermissionAccess.GRANTED
                PermissionResult.DENIED -> PermissionAccess.DENIED
                PermissionResult.DENIED_PERMANENTLY -> PermissionAccess.DENIED_PERMANENTLY
            }
            _state.update { it.copy(cameraAccess = access) }
        }
    }

    fun dismissBanner() = _state.update { it.copy(banner = null) }

    /**
     * The source toggle (bottom bar and Settings, PARITY H12). The glasses need Nearby devices
     * first (rationale, then the system prompt). Switching to them routes the mic to the glasses
     * at once, starts their video once the route settled, and listens 2 s later (PARITY G6).
     */
    override fun selectFrameSource(type: FrameSourceType) {
        if (sourceJob?.isActive == true) return
        sourceJob = scope.launch {
            if (type == FrameSourceType.GLASSES) {
                if (!ensureBluetooth()) return@launch
                glasses.allowPermissionPrompt()
            }
            if (_frameSource.value != type) switchSource(type)
        }
    }

    /**
     * The source saved last time, put back once at the start. The glasses only with Nearby devices
     * already allowed: nothing is asked for before the user does something.
     */
    private fun restoreSource(saved: FrameSourceType) {
        if (sourceRestored) return
        sourceRestored = true
        if (saved != FrameSourceType.GLASSES || _frameSource.value == saved || !permissions.isGranted(AppPermission.BLUETOOTH)) return
        Log.d(TAG, "frame source: the glasses, as last time")
        switchSource(saved, save = false)
    }

    /** The glasses failed and the user asked to try again (PARITY H11). */
    /** Opens Meta AI where [error] is fixed; the glasses start again when the app comes back. */
    fun openGlassesUpdate(error: FrameError) {
        if (!glasses.openUpdate(error)) Log.w(TAG, "the update page for $error did not open")
    }

    fun retryFrameSource() {
        if (_frameSource.value != FrameSourceType.GLASSES || sourceJob?.isActive == true) return
        sourceJob = scope.launch {
            if (!ensureBluetooth()) return@launch
            glasses.allowPermissionPrompt()
            glassesGate.update { it.copy(attempt = it.attempt + 1) }
        }
    }

    /** A mode was tapped in the wheel (PARITY I2). It applies at once; saving it follows. */
    fun selectMode(id: String) {
        val current = _state.value.modes
        if (current.all.none { it.id == id } || current.activeId == id) return
        _state.update { it.copy(modes = current.copy(activeId = id)) }
        scope.launch { modes.setActive(id) }
    }

    /** The banner's Send button: the code goes to Claude with the iOS sentence (PARITY D3, D4). */
    fun sendScannedCode() {
        val toast = _state.value.codeToast ?: return
        hideCodeToast()
        sendText(toast.code.scanMessage())
    }

    /** The UI copied the code: the banner says so, then closes after 1.5 s (PARITY D4). */
    fun onCodeCopied() {
        val toast = _state.value.codeToast ?: return
        _state.update { it.copy(codeToast = toast.copy(copied = true)) }
        closeCodeToastAfter(CODE_COPIED_MS)
    }

    fun dismissCodeToast() = hideCodeToast()

    /**
     * Sends a typed message with the active mode's prefix (PARITY B1–B3). The user
     * bubble appears at once and input stays locked until a reply or an edit, a
     * cancel, the timeout, or a lost connection.
     */
    fun sendText(raw: String): SendOutcome {
        val text = raw.trim()
        if (text.isEmpty()) return SendOutcome.EMPTY
        // The user speaks again: Claude's answer is read as usual.
        handedOverAtMs = null
        // A typed message wins over an open mic.
        stopListening()
        if (_state.value.awaitingReply) return SendOutcome.BUSY
        // Wake mode: a typed message starts a conversation too, so the camera starts for it.
        if (_state.value.connection == ConnectionState.Connected) beginConversation()
        val current = _state.value
        if (current.connection != ConnectionState.Connected) {
            showBanner(SessionBanner.NotSent)
            return SendOutcome.NOT_CONNECTED
        }
        val blockedUntil = current.sendBlockedUntilMs
        if (blockedUntil != null && clock.nowMs() < blockedUntil) {
            showBanner(SessionBanner.RateLimited(blockedUntil))
            return SendOutcome.RATE_LIMITED
        }

        val id = messageIds.next()
        // The latest frame goes with every message (PARITY C6), but only from a running camera, never a stale one.
        val source = _frameSource.value
        val camera = if (source == FrameSourceType.GLASSES) glassesCamera else phoneCamera
        val jpeg = if (current.frameStatus == FrameSourceStatus.Connected) camera.latestJpeg() else null
        // Wake mode: the camera started with the conversation; its first frame takes a few seconds.
        val waitForFrame = jpeg == null && cameraStarting()
        val entry = TranscriptEntry(id, Role.USER, text, clock.nowMs(), withImage = jpeg != null)
        _state.update {
            it.copy(transcript = it.transcript + entry, awaitingReply = true, banner = null).normalized()
        }
        startReplyTimeout()
        speechOutput.prepare()
        val sharesLocation = sharesLocation()
        if (sharesLocation) location.prepare()

        val send = scope.launch {
            // Where the phone is, found while the camera's first frame comes.
            val whereabouts = if (sharesLocation) async { location.current(LOCATION_WAIT_MS) } else null
            val frame = jpeg ?: if (waitForFrame) withTimeoutOrNull(FIRST_FRAME_WAIT_MS) { nextFrame(camera) } else null
            if (frame != null && jpeg == null) {
                _state.update { s -> s.copy(transcript = s.transcript.map { if (it.id == id && it.role == Role.USER) it.copy(withImage = true) else it }) }
            }
            val wire = activeMode.wireText(text, context = wireContext(whereabouts?.await()))
            val result = transport.send(OutgoingMessage(id, wire, source, frame))
            if (result != SendResult.SENT) {
                replyTimeoutJob?.cancel()
                _state.update { s ->
                    s.copy(
                        transcript = s.transcript.map { if (it.id == id && it.role == Role.USER) it.copy(notSent = true) else it },
                        awaitingReply = false,
                        banner = SessionBanner.NotSent,
                    ).normalized()
                }
            }
        }
        if (send.isActive) frameWaitJob = send
        return SendOutcome.SENT
    }

    /**
     * Wake mode: the camera runs only during a conversation, so it is just starting when the first
     * message goes. True when it will run (the session runs; the phone camera is allowed and the
     * app on screen, or the glasses are the source).
     */
    private fun cameraStarting(): Boolean {
        if (!wakeMode.value || !sessionRunning()) return false
        return when (_frameSource.value) {
            FrameSourceType.PHONE -> uiVisible.value && _state.value.cameraAccess == PermissionAccess.GRANTED
            FrameSourceType.GLASSES -> glassesGate.value.routeReady
        }
    }

    /** Each message says where the phone is while the setting is on and the permission granted (§6.7). */
    private fun sharesLocation(): Boolean = locationSettings.shareWithClaude && permissions.isGranted(AppPermission.LOCATION)

    /** The lines under the mode's prompt: where the phone is, and how to ask for directions while Maps is there. */
    private fun wireContext(whereabouts: Whereabouts?): List<String> = listOfNotNull(
        whereabouts?.wireLine(),
        Directions.INSTRUCTION.takeIf { navigator.isAvailable() },
    )

    /** The first frame of a camera that is starting; null if it fails after starting (re)trying. */
    private suspend fun nextFrame(camera: FrameSource): ByteArray? {
        // An error left from before the start doesn't count; one after it does.
        var started = _frameStatus.value !is FrameSourceStatus.Error
        while (true) {
            when (_frameStatus.value) {
                FrameSourceStatus.Connected -> camera.latestJpeg()?.let { return it }
                is FrameSourceStatus.Error -> if (started) return null
                else -> started = true
            }
            delay(FRAME_POLL_MS)
        }
    }

    /** Stops waiting for a reply (tap on the busy button, PARITY B6). A late reply still shows. */
    fun cancelAwaitingReply() {
        replyTimeoutJob?.cancel()
        // A message still waiting for the camera's first frame stays unsent.
        val unsent = frameWaitJob?.takeIf { it.isActive }?.let {
            it.cancel()
            _state.value.transcript.lastOrNull { entry -> entry.role == Role.USER }?.id
        }
        _state.update { s ->
            s.copy(
                transcript = if (unsent == null) s.transcript else s.transcript.map { if (it.id == unsent && it.role == Role.USER) it.copy(notSent = true) else it },
                awaitingReply = false,
                thinking = null,
            ).normalized()
        }
    }

    /**
     * Clears the transcript and any error (PARITY B9). In Channel mode Claude's
     * context lives in the Claude Code session and is not reset, as on iOS.
     */
    fun reset() {
        replyTimeoutJob?.cancel()
        frameWaitJob?.cancel()
        pendingTrip = null
        stopListening()
        stopSpeaking()
        hideCodeToast()
        transport.resetConversation()
        _state.update {
            it.copy(transcript = emptyList(), awaitingReply = false, thinking = null, banner = null).normalized()
        }
    }

    private fun onServerEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.Reply -> {
                // Any reply ends the wait, an edit included, as on iOS: when the user asks
                // for a correction, the edit is Claude's whole answer (PARITY B4, B6).
                replyTimeoutJob?.cancel()
                val now = clock.nowMs()
                // Directions come as a tag in the text (§6.7), taken out before the reply is shown or read.
                val reply = Directions.parse(event.text)
                val upsert = _state.value.transcript.upsertReply(event.id, reply.text, now, event.toolNames)
                _state.update { s ->
                    s.copy(transcript = upsert.entries, awaitingReply = false, thinking = null).normalized()
                }
                // After a tool took the user into another app or started music, the reply is shown only.
                val quiet = handedOver()
                if (quiet) {
                    Log.d(TAG, "reply shown, not read: the user is in another app")
                    handedOverAtMs = null
                }
                // Edits update the bubble but are not read again (decided 2026-12-04).
                if (!upsert.isEdit && !quiet) speak(event, reply.text, tagged = reply.text != event.text)
                reply.trip?.let { askForTrip(event.id, it) }
            }
            is ServerEvent.Thinking -> _state.update { it.copy(thinking = event.text) }
            is ServerEvent.RequestFailed -> onRequestFailed(event)
            // The assistant's frames: AssistantController takes them, and [onConfirmation] reads them out.
            is ServerEvent.ConfirmRequest, is ServerEvent.ConfirmClosed, is ServerEvent.ActionRequest -> Unit
        }
    }

    /**
     * A Gateway message got no reply (PARITY K5). The wait ends; the user bubble is marked "not
     * sent" when Claude never saw it. A 401 also stops the connection ([ConnectionState.KeyRejected]).
     */
    private fun onRequestFailed(event: ServerEvent.RequestFailed) {
        val failure = event.failure
        val neverSeen = failure is RequestFailure.KeyRejected || failure is RequestFailure.RateLimited ||
            failure is RequestFailure.Unreachable
        val waitingForIt = _state.value.transcript.lastOrNull { it.role == Role.USER }?.id == event.messageId
        if (waitingForIt) replyTimeoutJob?.cancel()
        val banner = when (failure) {
            RequestFailure.KeyRejected -> SessionBanner.GatewayKeyRejected
            is RequestFailure.RateLimited -> SessionBanner.RateLimited(clock.nowMs() + failure.retryAfterSeconds * 1_000L)
            is RequestFailure.ServerError -> SessionBanner.GatewayError(failure.code, failure.message)
            RequestFailure.InvalidResponse -> SessionBanner.GatewayError(code = null, message = null)
            RequestFailure.Timeout -> SessionBanner.ReplyTimeout
            is RequestFailure.Unreachable -> SessionBanner.GatewayUnreachable
        }
        _state.update { s ->
            s.copy(
                transcript = if (neverSeen) {
                    s.transcript.map { if (it.id == event.messageId && it.role == Role.USER) it.copy(notSent = true) else it }
                } else {
                    s.transcript
                },
                awaitingReply = s.awaitingReply && !waitingForIt,
                thinking = s.thinking.takeUnless { waitingForIt },
                banner = banner,
                sendBlockedUntilMs = (banner as? SessionBanner.RateLimited)?.untilMs ?: s.sendBlockedUntilMs,
            ).normalized()
        }
        if (banner is SessionBanner.RateLimited) endRateLimitAt(banner.untilMs)
    }

    /** Sending opens again when the wait the Gateway asked for is over; its banner goes with it. */
    private fun endRateLimitAt(untilMs: Long) {
        rateLimitJob?.cancel()
        rateLimitJob = scope.launch {
            delay((untilMs - clock.nowMs()).coerceAtLeast(0))
            _state.update {
                it.copy(
                    sendBlockedUntilMs = null,
                    banner = it.banner.takeUnless { banner -> banner is SessionBanner.RateLimited },
                )
            }
        }
    }

    private fun startReplyTimeout() {
        replyTimeoutJob?.cancel()
        replyTimeoutJob = scope.launch {
            delay(REPLY_TIMEOUT_MS)
            _state.update {
                if (it.awaitingReply) {
                    it.copy(awaitingReply = false, thinking = null, banner = SessionBanner.ReplyTimeout).normalized()
                } else {
                    it
                }
            }
        }
    }

    private suspend fun connectWithSettings(userInitiated: Boolean) {
        val server = settings.current().server
        if (!server.isComplete) {
            if (userInitiated) showBanner(SessionBanner.SetupNeeded)
            return
        }
        if (!permissions.isGranted(AppPermission.LOCAL_NETWORK)) {
            if (!userInitiated) {
                showBanner(SessionBanner.LocalNetworkNeeded)
                return
            }
            when (permissionRequester.request(AppPermission.LOCAL_NETWORK)) {
                PermissionResult.GRANTED -> Unit
                PermissionResult.DENIED -> {
                    showBanner(SessionBanner.LocalNetworkDenied(permanently = false))
                    return
                }
                PermissionResult.DENIED_PERMANENTLY -> {
                    showBanner(SessionBanner.LocalNetworkDenied(permanently = true))
                    return
                }
            }
        }

        // The session service starts with the connection; its notification needs this (Android 13+).
        // The answer doesn't matter: without it the service runs, its notification hidden.
        if (userInitiated && !notificationsAsked && !permissions.isGranted(AppPermission.NOTIFICATIONS)) {
            notificationsAsked = true
            permissionRequester.request(AppPermission.NOTIFICATIONS)
        }
        // Each message says where the phone is (§6.7). Asked once, at a Connect tap and before the
        // service starts, so it takes the location type; after that only from Settings.
        val location = settings.current().location
        if (userInitiated && location.shareWithClaude && !location.permissionAsked && !permissions.isGranted(AppPermission.LOCATION)) {
            settings.updateLocation(location.copy(permissionAsked = true))
            permissionRequester.request(AppPermission.LOCATION)
            locationGranted.value = permissions.isGranted(AppPermission.LOCATION)
        }

        val endpoint = server.toEndpoint()
        _state.update { it.copy(banner = null, host = endpoint.host) }
        // Auto mode asks /health which server this is; every mode records the answer (PARITY A5, J10).
        transport.connect(endpoint)
    }

    private fun showBanner(banner: SessionBanner) = _state.update { it.copy(banner = banner) }

    // -----------------------------------------------------------------------------------------
    // Frame source: phone camera or glasses (Phase 6)
    // -----------------------------------------------------------------------------------------

    /** Nearby devices (Bluetooth) for the glasses: granted already, or asked now. */
    private suspend fun ensureBluetooth(): Boolean {
        if (permissions.isGranted(AppPermission.BLUETOOTH)) return true
        val result = permissionRequester.request(AppPermission.BLUETOOTH)
        if (result == PermissionResult.GRANTED) {
            _state.update { it.copy(banner = it.banner.takeUnless { banner -> banner is SessionBanner.BluetoothDenied }) }
            return true
        }
        showBanner(SessionBanner.BluetoothDenied(permanently = result == PermissionResult.DENIED_PERMANENTLY))
        return false
    }

    private fun switchSource(type: FrameSourceType, save: Boolean = true) {
        Log.d(TAG, "frame source: $type")
        // The mic changes with the source.
        stopListening()
        autoListenJob?.cancel()
        _frameSource.value = type
        _state.update { it.copy(source = type) }
        // Kept for the next start: the glasses stay the source until the user picks the phone.
        if (save) scope.launch { settings.updateSource(type) }
        applyMicRoute()
        // In wake mode the wake word starts each conversation instead.
        if (type == FrameSourceType.GLASSES && !wakeMode.value) {
            autoListenJob = scope.launch {
                delay(GLASSES_AUTO_LISTEN_MS)
                val current = _state.value
                val idle = !current.listening && !current.awaitingReply && !current.speaking
                // Resting may have begun meanwhile (the glasses' registration is read at start).
                if (!wakeMode.value && current.connection == ConnectionState.Connected && idle && sessionRunning() &&
                    permissions.isGranted(AppPermission.MICROPHONE)
                ) {
                    startListening(hold = false, userInitiated = false)
                }
            }
        }
    }

    /**
     * The glasses' Bluetooth mic with the glasses, the phone's otherwise. Resting, only during a
     * conversation, so the hands-free link to the glasses is closed in between; with "Hey Claude", the
     * phone's mic always, since it listens for the phrase all the time. Without that link the
     * glasses' video needs no route to settle; with it, video that starts waits for it (Meta's rule),
     * and video already running goes on.
     */
    private fun applyMicRoute() {
        val glasses = _frameSource.value == FrameSourceType.GLASSES
        val glassesMic = glasses && (!wakeMode.value || (!heyClaude.value && conversation.value))
        if (glassesMic == glassesMicRouted) {
            // The route stays (or is still settling); without the glasses' mic the gate follows the source.
            if (!glassesMic) glassesGate.update { it.copy(routeReady = glasses) }
            return
        }
        glassesMicRouted = glassesMic
        routeJob?.cancel()
        audioRouter.setPreferBluetoothMic(glassesMic)
        val videoRunning = glassesCamera.status.value.let { it == FrameSourceStatus.Connected || it == FrameSourceStatus.Connecting }
        if (glassesMic && !(videoRunning && glassesGate.value.routeReady)) {
            glassesGate.update { it.copy(routeReady = false) }
            routeJob = scope.launch {
                delay(GLASSES_ROUTE_SETTLE_MS)
                glassesGate.update { it.copy(routeReady = true) }
            }
        } else {
            glassesGate.update { it.copy(routeReady = glasses) }
        }
    }

    /** Before listening again after a reply: the glasses' Bluetooth mic needs longer to come back. */
    private fun listenSettleMs(): Long =
        if (_frameSource.value == FrameSourceType.GLASSES) GLASSES_LISTEN_SETTLE_MS else AUDIO_SETTLE_MS

    // -----------------------------------------------------------------------------------------
    // Codes read by the camera (Phase 5)
    // -----------------------------------------------------------------------------------------

    /**
     * iOS `handleDetectedCode` (PARITY D3, D4): in QR Scanner mode the code goes to Claude at
     * once; in other modes a banner offers Copy and Send. When it cannot go now (not connected,
     * or a reply is awaited, which iOS drops silently), the banner shows instead **Δ**.
     */
    private fun onCodeRead(code: DetectedCode) {
        _state.update { it.copy(codesRead = it.codesRead + 1) }
        val current = _state.value
        val canSend = current.connection == ConnectionState.Connected && !current.awaitingReply
        if (activeMode.id == BuiltInModes.QR_SCANNER_ID && canSend) {
            hideCodeToast()
            sendText(code.scanMessage())
        } else {
            _state.update { it.copy(codeToast = CodeToast(code)) }
            closeCodeToastAfter(CODE_TOAST_MS)
        }
    }

    private fun closeCodeToastAfter(delayMs: Long) {
        codeToastJob?.cancel()
        codeToastJob = scope.launch {
            delay(delayMs)
            _state.update { it.copy(codeToast = null) }
        }
    }

    private fun hideCodeToast() {
        codeToastJob?.cancel()
        _state.update { it.copy(codeToast = null) }
    }

    // -----------------------------------------------------------------------------------------
    // Voice (Phase 4)
    // -----------------------------------------------------------------------------------------

    /**
     * Opens the mic. [userInitiated] taps may ask for the permission (rationale first, PARITY E8);
     * the hands-free loop never does. [audioSinceMs]: the wake phrase ended then, and the mic has
     * been recording since; the recognizer hears it from there.
     */
    private fun startListening(hold: Boolean, delayMs: Long = 0, userInitiated: Boolean = true, audioSinceMs: Long? = null) {
        if (_state.value.connection != ConnectionState.Connected) return
        if (!speechToText.isAvailable()) {
            _state.update { it.copy(speechAvailable = false) }
            if (userInitiated) showBanner(SessionBanner.SpeechUnavailable)
            return
        }
        _state.update { it.copy(speechAvailable = true) }
        if (!permissions.isGranted(AppPermission.MICROPHONE)) {
            // A held button is released long before the prompt is answered, so only a tap listens afterwards.
            if (userInitiated) requestMicAccess(listenWhenGranted = !hold)
            return
        }
        stopSpeaking()
        listenJob?.cancel()
        // Undispatched: without a delay the mic opens before this returns (the wake word lets go of
        // it right after).
        listenJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (delayMs > 0) delay(delayMs)
            audioReleaseJob?.cancel()
            // Resting, the conversation starts here: the camera, and with the glasses their mic.
            beginConversation()
            audioRouter.enterListening()
            // A reply follows what is said now: the phone's voice loads, and the phone finds where it is, while the user speaks.
            speechOutput.prepare()
            if (sharesLocation()) location.prepare()
            heardParts = ""
            finishOnFinal = false
            afterWake = audioSinceMs != null
            _state.update {
                it.copy(
                    listening = true,
                    holdToTalk = hold,
                    partial = "",
                    banner = it.banner.takeUnless { banner -> banner.isVoiceProblem() },
                ).normalized()
            }
            listenAgain(audioSinceMs)
            if (!hold) startNoSpeechTimer()
            // Wake mode, as "Hey Meta": a chime says the mic is open, after the phrase and for a follow-up.
            cue(Earcon.LISTENING)
        }
    }

    /** Wake mode's chimes ([Earcons]); without wake mode the screen shows the same. */
    private fun cue(earcon: Earcon) {
        if (wakeMode.value) earcons.play(earcon)
    }

    private fun startNoSpeechTimer() {
        noSpeechJob?.cancel()
        noSpeechJob = scope.launch {
            delay(NO_SPEECH_TIMEOUT_MS)
            val current = _state.value
            if (current.listening && !current.holdToTalk && current.partial.isBlank()) {
                endListening()
                cue(Earcon.CLOSED)
            }
        }
    }

    /** A new recognizer session for the same utterance (the first one, or the next part). */
    private fun listenAgain(audioSinceMs: Long? = null) {
        val endSilenceMs = if (_state.value.holdToTalk) HOLD_END_SILENCE_MS else speechSettings.pauseThresholdMs + END_SILENCE_MARGIN_MS
        speechToText.start(speechSettings.languageTag, endSilenceMs, audioSinceMs)
    }

    /** Closes the mic without sending. */
    private fun stopListening() {
        listenJob?.cancel()
        if (!_state.value.listening) return
        endListening()
    }

    /** The utterance is over: the mic closes. */
    private fun endListening() {
        speechToText.cancel()
        silenceJob?.cancel()
        noSpeechJob?.cancel()
        heardParts = ""
        finishOnFinal = false
        _state.update { it.copy(listening = false, holdToTalk = false, partial = "").normalized() }
        scheduleAudioRelease()
    }

    private fun onSttEvent(event: SttEvent) {
        if (!_state.value.listening) return
        when (event) {
            SttEvent.Ready -> Unit
            SttEvent.SpeechBegan -> {
                // Talking again after a pause: the pause is over. Its words arrive a little later.
                if (!_state.value.holdToTalk && silenceJob?.isActive == true) restartSilenceTimer(speechSettings.pauseThresholdMs)
            }
            is SttEvent.Partial -> {
                noSpeechJob?.cancel()
                _state.update { it.copy(partial = joinParts(heardParts, event.text)) }
                if (!_state.value.holdToTalk) restartSilenceTimer(speechSettings.pauseThresholdMs)
            }
            is SttEvent.Segment -> {
                // Segmented session: a finished part, and the recognizer listens on by itself.
                noSpeechJob?.cancel()
                heardParts = joinParts(heardParts, event.text)
                _state.update { it.copy(partial = heardParts) }
            }
            SttEvent.End -> {
                // The segmented session saw the silence it was asked for (or the held button was released).
                val heard = _state.value.partial
                endListening()
                sendUtterance(heard)
            }
            is SttEvent.Final -> {
                heardParts = joinParts(heardParts, event.text)
                _state.update { it.copy(partial = heardParts) }
                when {
                    finishOnFinal || heardParts.isBlank() -> {
                        val heard = heardParts
                        endListening()
                        sendUtterance(heard)
                    }
                    else -> {
                        // Only a pause in the sentence: keep listening. The silence timer still runs
                        // from the last words (it is not restarted) until speech begins again, and a
                        // held button keeps it off.
                        listenAgain()
                        if (!_state.value.holdToTalk && silenceJob?.isActive != true) {
                            restartSilenceTimer(speechSettings.pauseThresholdMs)
                        }
                    }
                }
            }
            is SttEvent.Error -> {
                // Something was shown before the error: that is what the user said.
                val heard = _state.value.partial
                endListening()
                when (event.error) {
                    SttError.NO_SPEECH -> sendUtterance(heard)
                    SttError.NO_PERMISSION -> {
                        refreshMicAccess()
                        showBanner(SessionBanner.MicDenied(permanently = false))
                    }
                    else -> if (heard.isNotBlank()) {
                        sendUtterance(heard)
                    } else {
                        showBanner(SessionBanner.SpeechError(event.error))
                        cue(Earcon.CLOSED)
                    }
                }
            }
        }
    }

    /**
     * iOS `resetSilenceTimer` (PARITY E4): [delayMs] after the last words, send them. Without
     * words the mic stays open (the recognizer ends it), unless [closeIfSilent].
     */
    private fun restartSilenceTimer(delayMs: Long, closeIfSilent: Boolean = false) {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            delay(delayMs)
            val heard = _state.value.partial
            if (heard.isBlank() && !closeIfSilent) return@launch
            endListening()
            sendUtterance(heard)
        }
    }

    private fun joinParts(first: String, next: String): String = listOf(first, next).map(String::trim).filter(String::isNotEmpty).joinToString(" ")

    private fun sendUtterance(heard: String) {
        // The recognizer heard the mic from just before the wake phrase ended, so "… Claude" may lead.
        val text = if (afterWake) stripWakePhrase(heard) else heard
        afterWake = false
        val confirmation = assistant.pending.value
        if (confirmation != null && confirmation.id == voiceConfirm) return answerAloud(confirmation, text)
        cue(if (text.isBlank()) Earcon.CLOSED else Earcon.HEARD)
        if (text.isNotBlank()) sendText(text)
    }

    private fun requestMicAccess(listenWhenGranted: Boolean) {
        if (micRequestJob?.isActive == true) return
        micRequestJob = scope.launch {
            val access = when (permissionRequester.request(AppPermission.MICROPHONE)) {
                PermissionResult.GRANTED -> PermissionAccess.GRANTED
                PermissionResult.DENIED -> PermissionAccess.DENIED
                PermissionResult.DENIED_PERMANENTLY -> PermissionAccess.DENIED_PERMANENTLY
            }
            _state.update { it.copy(micAccess = access) }
            when (access) {
                PermissionAccess.GRANTED -> if (listenWhenGranted) startListening(hold = false)
                PermissionAccess.DENIED_PERMANENTLY -> showBanner(SessionBanner.MicDenied(permanently = true))
                else -> showBanner(SessionBanner.MicDenied(permanently = false))
            }
        }
    }

    private fun refreshMicAccess() {
        val granted = permissions.isGranted(AppPermission.MICROPHONE)
        _state.update { s ->
            s.copy(
                micAccess = when {
                    granted -> PermissionAccess.GRANTED
                    s.micAccess == PermissionAccess.GRANTED -> PermissionAccess.NOT_REQUESTED
                    else -> s.micAccess
                },
                banner = s.banner.takeUnless { granted && it is SessionBanner.MicDenied },
            )
        }
    }

    /**
     * Every new reply is read aloud, in order (PARITY F1, F2, B11). A late reply closes the mic.
     * [text] is the reply without a directions tag; when it had one ([tagged]), the server's audio
     * would read the tag out, so the phone reads the text instead.
     */
    private fun speak(reply: ServerEvent.Reply, text: String, tagged: Boolean) {
        val audioUrl = reply.audioUrl.takeUnless { tagged }
        if (text.isBlank() && audioUrl == null) return
        stopListening()
        audioReleaseJob?.cancel()
        _state.update { it.copy(speaking = true).normalized() }
        audioRouter.enterSpeaking()
        speechOutput.enqueue(audioUrl?.let { SpeechItem.RemoteAudio(it, text) } ?: SpeechItem.Text(text))
    }

    private fun stopSpeaking() {
        if (!_state.value.speaking) return
        _state.update { it.copy(speaking = false).normalized() }
        speechOutput.stopAll()
        scheduleAudioRelease()
        // Cut short (the mic button, a new question): the directions asked for still start.
        pendingTrip?.let(::startTrip)
    }

    /** Claude asked for directions (§6.7): they start once the reply has been read aloud. */
    private fun askForTrip(replyId: String, trip: Trip) {
        if (tripsAsked[replyId] == trip) return
        tripsAsked[replyId] = trip
        while (tripsAsked.size > TRIPS_REMEMBERED) tripsAsked.remove(tripsAsked.keys.first())
        if (_state.value.speaking) pendingTrip = trip else startTrip(trip)
    }

    /** Google Maps starts navigating, and speaks every turn; in the background a notification may have to be tapped. */
    private fun startTrip(trip: Trip) {
        pendingTrip = null
        val result = navigator.navigate(trip, appVisible = uiVisible.value)
        Log.d(TAG, "directions (${trip.mode.name.lowercase()}): ${result.name.lowercase()}")
        when (result) {
            NavigationStart.STARTED, NavigationStart.NOTIFIED -> Unit
            NavigationStart.BLOCKED -> showBanner(SessionBanner.DirectionsBlocked)
            NavigationStart.UNAVAILABLE -> showBanner(SessionBanner.MapsUnavailable)
        }
    }

    private fun onSpeechFinished() {
        _state.update { it.copy(speaking = false).normalized() }
        scheduleAudioRelease()
        // Directions start now that the reply has been heard. The mic stays closed: it would hear Maps' voice.
        pendingTrip?.let { return startTrip(it) }
        // Music plays, or another app is open: nothing more is asked.
        if (handedOver()) return
        // iOS listens again after a reply when still connected (PARITY E6). Never prompts. A confirmation
        // read aloud waits for its answer even while Claude's reply is pending (it is what Claude waits for).
        val current = _state.value
        val answering = voiceConfirm != null && assistant.pending.value?.id == voiceConfirm
        if (current.connection == ConnectionState.Connected && (!current.awaitingReply || answering) && sessionRunning()) {
            if (permissions.isGranted(AppPermission.MICROPHONE)) {
                startListening(hold = false, delayMs = listenSettleMs(), userInitiated = false)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Confirmations (ARCHITECTURE.md §6.8)
    // -----------------------------------------------------------------------------------------

    /**
     * The confirmation first in line changed. A new one is read aloud, then the mic listens for the
     * answer; while one waits, Claude's reply has no timeout (Claude waits for the user too). One
     * answered on the sheet or a notification, or timed out, stops being read and listened for.
     */
    private fun onConfirmation(confirmation: Confirmation?) {
        val asked = voiceConfirm
        if (asked != null && asked != confirmation?.id) {
            setVoiceConfirm(null)
            val current = _state.value
            if (current.listening) stopListening()
            if (current.speaking) stopSpeaking()
        }
        if (confirmation == null) {
            if (_state.value.awaitingReply) startReplyTimeout()
            return
        }
        replyTimeoutJob?.cancel()
        if (confirmation.id == asked) return
        val current = _state.value
        if (current.connection != ConnectionState.Connected || !sessionRunning()) return
        Log.d(TAG, "confirmation read aloud")
        setVoiceConfirm(confirmation.id)
        confirmAskedAgain = false
        say(Assistant.spokenPrompt(confirmation))
    }

    /** The user's words after a confirmation was read: a clear yes or no answers it; else it is asked once more. */
    private fun answerAloud(confirmation: Confirmation, heard: String) {
        val answer = VoiceAnswer.parse(heard, confirmation.alternate)
        if (answer == null) {
            cue(Earcon.CLOSED)
            if (confirmAskedAgain) {
                // Twice unclear: the sheet and the notification still take a tap until it times out.
                setVoiceConfirm(null)
            } else {
                confirmAskedAgain = true
                say(Assistant.SPOKEN_ASK_AGAIN)
            }
            return
        }
        cue(Earcon.HEARD)
        setVoiceConfirm(null)
        // "Always" for something that is never always allowed (a send) is a plain yes.
        val final = if (answer == ConfirmAnswer.ALWAYS && !confirmation.offerAlways) ConfirmAnswer.ALLOW else answer
        assistant.answer(confirmation.id, final)
    }

    private fun setVoiceConfirm(id: String?) {
        voiceConfirm = id
        _state.update { it.copy(voiceConfirm = id) }
    }

    /** The app's own words, read in the reply voice after anything already being read. */
    private fun say(text: String) {
        stopListening()
        audioReleaseJob?.cancel()
        _state.update { it.copy(speaking = true).normalized() }
        audioRouter.enterSpeaking()
        speechOutput.enqueue(SpeechItem.Text(text))
    }

    // -----------------------------------------------------------------------------------------
    // "Hey Claude" (Phase 8)
    // -----------------------------------------------------------------------------------------

    /**
     * Settings turned wake mode on or off. On: the camera stops until the next conversation, and the
     * mic is the phone's (see [applyMicRoute]). Off: the camera runs again whenever the session does.
     */
    private fun setWakeMode(on: Boolean) {
        Log.d(TAG, "wake mode: $on")
        wakeMode.value = on
        // Switched on in Settings, which asked for the microphone.
        refreshMicAccess()
        _state.update {
            it.copy(wakeMode = on, banner = it.banner.takeUnless { banner -> !on && banner == SessionBanner.WakeWordUnavailable })
        }
        if (on) {
            val current = _state.value
            if (current.listening || current.awaitingReply || current.speaking) beginConversation() else restCamera()
        } else {
            endConversation()
        }
        if (_frameSource.value == FrameSourceType.GLASSES) applyMicRoute()
    }

    /**
     * The wake phrase was heard: a chime, and the mic listens from just after the phrase. The
     * recognizer takes the mic over before the wake word lets go of it, so no word in between is lost.
     */
    private fun onWake(wake: WakeWord) {
        val current = _state.value
        if (!wakeMode.value || current.connection != ConnectionState.Connected || !sessionRunning()) return
        if (conversation.value || current.listening || current.awaitingReply || current.speaking) return
        Log.d(TAG, "wake word: conversation starts")
        startListening(hold = false, userInitiated = false, audioSinceMs = wake.heardAtMs - WAKE_PREROLL_MS)
        if (_state.value.listening) wakeWord.stop()
    }

    /**
     * "Hey Meta, start Noxi Vision" (ARCHITECTURE.md §6.6): the glasses called, so they are worn and
     * become the source. The session connects if it had stopped, the glasses' mic comes, then a chime,
     * and the mic listens for the question, as after "Hey Claude". A reply being read aloud stops.
     */
    private fun onHeyMeta() {
        if (!heyMetaOn.value) return
        startCall("Hey Meta", connect = true) {
            if (_frameSource.value != FrameSourceType.GLASSES && permissions.isGranted(AppPermission.BLUETOOTH)) {
                Log.d(TAG, "frame source: the glasses, for Hey Meta")
                switchSource(FrameSourceType.GLASSES)
            }
            true
        }
    }

    /**
     * The app was opened: by its icon, or by name through Bixby or Google, which open it the same way
     * (ARCHITECTURE.md §6.6). With "Listen when opened" on, a conversation starts as after "Hey Meta",
     * on the source as it is. A reply being read aloud goes on. The app's own notifications and
     * Recents bring it back without this (MainActivity tells them apart).
     *
     * Opened the first time in this process, it is connecting already ([onAppStart]); after that, a
     * session that had stopped connects again, as for a call.
     */
    fun onAppOpened() {
        startCall("opened", connect = started, closes = true) {
            // Told from onCreate or onNewIntent, a moment before the app is on screen.
            val visible = withTimeoutOrNull(OPEN_VISIBLE_WAIT_MS) { uiVisible.first { it } } != null
            visible && settings.current().speech.listenOnOpen && !_state.value.speaking
        }
    }

    /**
     * A conversation starts, if [wanted] says so: the session connects if it had stopped (with
     * [connect]), the glasses' mic comes, then a chime, and the mic listens for the question, as after
     * "Hey Claude". A call that comes meanwhile replaces this one. With [closes], the app closes once
     * the conversation is over.
     */
    private fun startCall(label: String, connect: Boolean, closes: Boolean = false, wanted: suspend () -> Boolean) {
        callJob?.cancel()
        callJob = scope.launch {
            if (!wanted()) return@launch
            if (transport.connection.value != ConnectionState.Connected) {
                // As at launch: no permission prompt for a call.
                if (connect && !transport.connection.value.isActive) {
                    connectJob?.cancel()
                    connectJob = scope.launch { connectWithSettings(userInitiated = false) }
                }
                val connected = withTimeoutOrNull(CALL_CONNECT_WAIT_MS) { transport.connection.first { it == ConnectionState.Connected } }
                if (connected == null) {
                    Log.d(TAG, "$label: not connected")
                    return@launch
                }
            }
            val current = _state.value
            if (current.listening || current.awaitingReply || !sessionRunning()) return@launch
            // The glasses' mic needs a moment (after Meta AI let go of it, for a call).
            beginConversation()
            if (glassesMicRouted) delay(GLASSES_LISTEN_SETTLE_MS)
            if (_state.value.listening || _state.value.awaitingReply) return@launch
            Log.d(TAG, "$label: conversation starts")
            startListening(hold = false, userInitiated = false)
            // Only a conversation that listens (the mic allowed) closes the app when it is over.
            closeWhenDone = closes && wakeMode.value && _state.value.listening
        }
    }

    /**
     * Claude's phone tools (ARCHITECTURE.md §6.8). One that took the user into another app or started
     * music (play_music, open_app, a call, a WhatsApp message) ends the conversation: the mic opened
     * again after a reply said before it closes, unless words came, and the reply after it is shown,
     * not read. A tool after that one is Claude still working, so its reply is read as usual.
     */
    private fun onActionStep(step: ActionStep) {
        when (step) {
            ActionStep.STARTED -> handedOverAtMs = null
            ActionStep.HANDED_OVER -> {
                Log.d(TAG, "action: handed over; quiet until the user speaks")
                handedOverAtMs = clock.nowMs()
                if (_state.value.partial.isBlank()) stopListening()
            }
        }
    }

    private fun handedOver(): Boolean = handedOverAtMs?.let { clock.nowMs() - it < HAND_OVER_QUIET_MS } ?: false

    /** The screen was touched: the conversation an opening started keeps the app open when it is over. */
    fun onUserInteraction() {
        closeWhenDone = false
    }

    /**
     * The conversation an opening started is over: the app closes and the session ends, so nothing
     * runs until the next opening, which connects again. A confirmation still waiting keeps both (its
     * sheet takes the answer). With "Hey Claude" on, the session goes on to listen for it, and only
     * the screen goes.
     */
    private fun closeAfterOpening() {
        if (assistant.pending.value != null) return
        Log.d(TAG, "opened: conversation over, the app closes")
        _closeApp.tryEmit(Unit)
        if (heyClaude.value) return
        restCamera()
        disconnect()
    }

    /**
     * Wake mode: the camera starts (or keeps running), the wake word rests until the conversation is
     * over, and with the glasses their mic takes over.
     */
    private fun beginConversation() {
        if (!wakeMode.value || conversation.value) return
        cameraLingerJob?.cancel()
        cameraWanted.value = true
        conversation.value = true
        _state.update { it.copy(conversation = true) }
        applyMicRoute()
    }

    /** The wake word listens again; the camera rests a little later, or at once without a connection. */
    private fun endConversation() {
        closeWhenDone = false
        if (!conversation.value) return
        Log.d(TAG, "wake word: conversation over")
        conversation.value = false
        _state.update { it.copy(conversation = false) }
        applyMicRoute()
        if (_state.value.connection != ConnectionState.Connected) return restCamera()
        cameraLingerJob?.cancel()
        cameraLingerJob = scope.launch {
            delay(CAMERA_LINGER_MS)
            Log.d(TAG, "wake word: camera rests")
            cameraWanted.value = false
        }
    }

    private fun restCamera() {
        cameraLingerJob?.cancel()
        cameraLingerJob = null
        cameraWanted.value = false
    }

    /** A call, or another app took the audio (PARITY G4): stop listening and speaking. */
    private fun onInterruption(interruption: AudioInterruption) {
        stopListening()
        stopSpeaking()
    }

    /** Focus is held across the short gap between a reply and listening again. */
    private fun scheduleAudioRelease() {
        audioReleaseJob?.cancel()
        audioReleaseJob = scope.launch {
            delay(AUDIO_RELEASE_DELAY_MS)
            val current = _state.value
            if (!current.listening && !current.speaking && listenJob?.isActive != true) audioRouter.release()
        }
    }

    private fun SessionBanner?.isVoiceProblem() =
        this is SessionBanner.SpeechError || this is SessionBanner.MicDenied || this == SessionBanner.SpeechUnavailable

    private fun SpeechNotice.toBanner(): SessionBanner = when (this) {
        is SpeechNotice.SystemVoiceFallback -> SessionBanner.SystemVoiceFallback(languageTag)
        is SpeechNotice.ElevenLabsFailed -> SessionBanner.ElevenLabsFailed(httpCode)
        SpeechNotice.NoVoice -> SessionBanner.NoVoice
    }

    /** Asks once per process, while the UI is visible, if the camera is not granted yet. */
    private fun maybeAskForCamera() {
        if (!uiVisible.value || cameraAutoAsked) return
        refreshCameraAccess()
        if (_state.value.cameraAccess == PermissionAccess.GRANTED) return
        requestCameraAccess()
    }

    private fun refreshCameraAccess() {
        val granted = permissions.isGranted(AppPermission.CAMERA)
        _state.update { s ->
            s.copy(
                cameraAccess = when {
                    granted -> PermissionAccess.GRANTED
                    s.cameraAccess == PermissionAccess.GRANTED -> PermissionAccess.NOT_REQUESTED
                    else -> s.cameraAccess
                },
            )
        }
    }

    private fun SessionState.withConnection(connection: ConnectionState): SessionState = copy(
        connection = connection,
        awaitingReply = awaitingReply && connection == ConnectionState.Connected,
        thinking = thinking.takeIf { connection == ConnectionState.Connected },
        banner = when {
            connection == ConnectionState.AuthFailed -> SessionBanner.TokenRejected
            connection == ConnectionState.KeyRejected -> SessionBanner.GatewayKeyRejected
            connection is ConnectionState.WrongServer -> SessionBanner.WrongServer(connection.found)
            connection == ConnectionState.Connected && banner.isSettingsProblem() -> null
            else -> banner
        },
    )

    private fun SessionBanner?.isSettingsProblem() =
        this == SessionBanner.TokenRejected || this == SessionBanner.GatewayKeyRejected || this is SessionBanner.WrongServer

    /** The turn state follows from the connection, the mic, the wait and the voice (iOS `SessionState`). */
    private fun SessionState.normalized(): SessionState = copy(
        turn = when {
            connection != ConnectionState.Connected -> TurnState.DISCONNECTED
            listening -> TurnState.LISTENING
            awaitingReply -> TurnState.THINKING
            speaking -> TurnState.SPEAKING
            else -> TurnState.READY
        },
    )

    companion object {
        /** Soft timeout that unlocks input when no reply comes (PARITY B6). */
        const val REPLY_TIMEOUT_MS = 120_000L

        /** iOS waits 0.3 s after stopping playback before it listens again (PARITY F7). */
        const val AUDIO_SETTLE_MS = 300L

        /** Asks the recognizer to wait a little longer than the app's own silence timer. */
        const val END_SILENCE_MARGIN_MS = 500L

        /** While the button is held, the recognizer should not end the utterance by itself. */
        const val HOLD_END_SILENCE_MS = 10_000L

        /** After a held mic is released, how long the recognizer gets to send its final result. */
        const val FINAL_RESULT_WAIT_MS = 2_000L

        const val AUDIO_RELEASE_DELAY_MS = 1_000L

        /** A mic that hears no words closes quietly after this (Android recognizers end at about 5 s). */
        const val NO_SPEECH_TIMEOUT_MS = 8_000L

        /** iOS closes the code banner after 5 s (PARITY D4). */
        const val CODE_TOAST_MS = 5_000L

        /** iOS shows "Copied!" for 1.5 s, then closes the banner. */
        const val CODE_COPIED_MS = 1_500L

        /** Meta waits 2 s for the hands-free route before the glasses' video starts. */
        const val GLASSES_ROUTE_SETTLE_MS = 2_000L

        /** iOS listens 2 s after switching to the glasses (PARITY G6). */
        const val GLASSES_AUTO_LISTEN_MS = 2_000L

        /** After a reply played over A2DP, the glasses' hands-free mic takes about a second to return. */
        const val GLASSES_LISTEN_SETTLE_MS = 1_000L

        /**
         * How much audio before the wake word's detection the recognizer hears: the spotter decides a
         * moment after the phrase ends, and a question asked in the same breath has begun by then.
         */
        const val WAKE_PREROLL_MS = 500L

        /** A call ("Hey Meta", or the app opened) with the session stopped: how long the mic waits for it to connect. */
        const val CALL_CONNECT_WAIT_MS = 15_000L

        /** The app was opened: how long the conversation waits for it to be on screen. */
        const val OPEN_VISIBLE_WAIT_MS = 2_000L

        /** After a tool handed over to another app: how long Claude's next reply stays unread. */
        const val HAND_OVER_QUIET_MS = 60_000L

        /** A conversation with nothing going on (no mic, no wait, no voice) for this long is over. */
        const val CONVERSATION_QUIET_MS = 2_000L

        /** Wake mode: how long the camera keeps running after a conversation (see [cameraWanted]). */
        const val CAMERA_LINGER_MS = 15_000L

        /** Wake mode: how long a message waits for the starting camera's first frame (glasses: 3–4 s). */
        const val FIRST_FRAME_WAIT_MS = 6_000L

        /**
         * How long a message waits for where the phone is and its address (§6.7). The search starts
         * as the user speaks, so it is usually done; otherwise the last known place goes.
         */
        const val LOCATION_WAIT_MS = 1_500L

        /** Replies whose directions are remembered, so an edit doesn't start them again. */
        private const val TRIPS_REMEMBERED = 20

        private const val FRAME_POLL_MS = 100L

        private const val TAG = "NoxiVision"
    }
}

/** The glasses may start once [routeReady]; a new [attempt] restarts them. */
private data class GlassesGate(val routeReady: Boolean = false, val attempt: Int = 0)

/**
 * When a camera may run: [running] for the glasses (the UI is visible or the session service runs;
 * in wake mode, during a conversation), and the phone camera also needs [onScreen].
 */
private data class CameraWindow(val onScreen: Boolean, val running: Boolean)

/** Which source runs ([type] null: none), with what settings. */
private data class RunningSource(val type: FrameSourceType?, val config: FrameConfig, val attempt: Int)
