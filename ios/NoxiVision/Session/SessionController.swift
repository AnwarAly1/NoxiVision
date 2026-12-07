import Combine
import Foundation
import NoxiCore
import UIKit

/**
 * Owns the session for the whole process: the iOS port of Android's `SessionController`, step for
 * step. Connection lifecycle and banners; text messages, replies and edits; the camera (phone or
 * glasses) with the latest frame sent with each message; voice (tap or hold to talk, silence ends
 * the utterance, replies read aloud, the hands-free loop, tap-to-interrupt); vision modes; codes
 * read by the camera; the Gateway; "Hey Meta" and "Hey Claude"; where the phone is, and directions;
 * the assistant's photos (Android `CaptureController`).
 *
 * Android's reactive `combine`s are recomputed here by `refresh…()` calls after each change.
 */
@MainActor
final class SessionController: ObservableObject {
    @Published private(set) var state = SessionState()
    /** The glasses' newest picture while they are the source. */
    @Published private(set) var glassesPreview: UIImage?

    // Timings (Android's companion constants).
    static let replyTimeoutMs: Int64 = 120_000
    static let audioSettleMs: Int64 = 300
    static let endSilenceMarginMs: Int64 = 500
    static let holdEndSilenceMs: Int64 = 10_000
    static let finalResultWaitMs: Int64 = 2_000
    static let audioReleaseDelayMs: Int64 = 1_000
    static let noSpeechTimeoutMs: Int64 = 8_000
    static let codeToastMs: Int64 = 5_000
    static let codeCopiedMs: Int64 = 1_500
    static let glassesRouteSettleMs: Int64 = 2_000
    static let glassesAutoListenMs: Int64 = 2_000
    static let glassesListenSettleMs: Int64 = 1_000
    /** "Hey Meta" with the session stopped: how long the mic waits for it to connect. */
    static let heyMetaConnectWaitMs: Int64 = 15_000
    static let wakePrerollSeconds: TimeInterval = 0.5
    static let conversationQuietMs: Int64 = 2_000
    static let cameraLingerMs: Int64 = 15_000
    static let firstFrameWaitMs: Int64 = 6_000
    /** The glasses stream: their first frame takes 3 to 4 s from cold (Android `CaptureController`). */
    static let glassesWaitMs: Int64 = 20_000
    static let photoRetryMs: Int64 = 1_000
    static let locationWaitMs = 1_500
    private static let tripsRemembered = 20
    private static let framePollMs: Int64 = 100

    let settings: SettingsStore
    let permissions: Permissions
    let glasses: GlassesManager
    let phoneCamera: PhoneCamera
    /** Confirmations and the phone tools (ARCHITECTURE.md §6.8). */
    let assistant: AssistantController

    private let transport: RoutingConnection
    private let glassesCamera: GlassesSource
    private let speechToText: SpeechToText
    private let speechOutput: SpeechOutput
    private let audioRouter: AudioRouter
    private let wakeWord: WakeWordListener
    /** "Hey Meta, start Noxi Vision" through the glasses (ARCHITECTURE.md §6.6). */
    private let heyMeta: DatHeyMeta
    private let earcons = Earcons()
    private let location = LocationSource()
    private let navigator = Navigator()
    private let network = NetworkMonitor()
    private var messageCounter = 0
    private var cancellables = Set<AnyCancellable>()

    private var started = false
    private var uiVisible = false
    private var cameraAutoAsked = false
    private var notificationsAsked = false
    private var speechSettings = SpeechSettings()
    private var locationSettings = LocationSettings()
    private var cameraConfig = FrameConfig()
    /** Resting: "Hey Claude" or "Hey Meta" starts each conversation (see `SessionState.wakeMode`). */
    private var wakeMode = false
    /** "Hey Claude" is on in Settings: the phone's mic listens for it. */
    private var heyClaude = false
    /** "Hey Meta" is on in Settings. */
    private var heyMetaOn = false
    /** The glasses' mic is the route, or becoming it (see `applyMicRoute`). */
    private var glassesMicRouted = false
    private var conversation = false
    private var cameraWanted = false
    private var afterWake = false
    private var heardParts = ""
    private var finishOnFinal = false
    private var pendingTrip: Trip?
    private var tripsAsked: [(id: String, trip: Trip)] = []
    private var routeReady = false
    private var glassesAttempt = 0
    private var runningSource: (type: FrameSourceType?, attempt: Int)?

    private var connectJob: Task<Void, Never>?
    private var replyTimeoutJob: Task<Void, Never>?
    private var rateLimitJob: Task<Void, Never>?
    private var cameraRequestJob: Task<Void, Never>?
    private var codeToastJob: Task<Void, Never>?
    private var listenJob: Task<Void, Never>?
    private var silenceJob: Task<Void, Never>?
    private var noSpeechJob: Task<Void, Never>?
    private var micRequestJob: Task<Void, Never>?
    private var audioReleaseJob: Task<Void, Never>?
    private var sourceJob: Task<Void, Never>?
    private var routeJob: Task<Void, Never>?
    private var autoListenJob: Task<Void, Never>?
    private var cameraLingerJob: Task<Void, Never>?
    private var quietJob: Task<Void, Never>?
    private var frameWaitJob: Task<Void, Never>?
    /** A "Hey Meta" call on its way to the mic (connecting, the glasses' mic coming). */
    private var heyMetaJob: Task<Void, Never>?
    /** The confirmation read aloud, whose spoken answer the mic waits for. */
    private var voiceConfirm: String?
    /** An unclear answer was asked again once already. */
    private var confirmAskedAgain = false
    /** The source saved last time was put back, once, at the start. */
    private var sourceRestored = false
    /** Photos waiting for the glasses: their camera runs meanwhile, even in wake mode between conversations. */
    private var captureHolds = 0

    init(settings: SettingsStore, permissions: Permissions, glasses: GlassesManager) {
        self.settings = settings
        self.permissions = permissions
        self.glasses = glasses
        let mic = MicFeed()
        transport = RoutingConnection()
        assistant = AssistantController(transport: transport, settings: settings, permissions: permissions)
        phoneCamera = PhoneCamera()
        glassesCamera = GlassesSource()
        speechToText = SpeechToText(mic: mic)
        speechOutput = SpeechOutput(settings: settings)
        audioRouter = AudioRouter()
        wakeWord = WakeWordListener(mic: mic)
        heyMeta = DatHeyMeta(glasses: glasses)
        wire()
    }

    // MARK: - Wiring (Android's init block)

    private func wire() {
        transport.onServerKind = { [weak self] kind in
            self?.update { $0.serverKind = kind }
        }
        transport.onConnection = { [weak self] connection in
            self?.assistant.onConnection(connection)
            self?.onConnection(connection)
        }
        transport.onEvent = { [weak self] event in
            self?.assistant.onEvent(event)
            self?.onServerEvent(event)
        }
        assistant.capture = self
        assistant.$pending
            .removeDuplicates()
            .sink { [weak self] confirmation in self?.onConfirmation(confirmation) }
            .store(in: &cancellables)
        network.onOnline = { [weak self] in self?.transport.retryNow() }
        phoneCamera.onStatusChanged = { [weak self] _ in self?.refreshFrameStatus() }
        glassesCamera.onStatusChanged = { [weak self] _ in self?.refreshFrameStatus() }
        glassesCamera.onPreview = { [weak self] image in self?.glassesPreview = image }
        phoneCamera.onCode = { [weak self] code in self?.onCodeRead(code) }
        speechToText.onEvent = { [weak self] event in self?.onSttEvent(event) }
        speechOutput.onSpeakingChanged = { [weak self] speaking in
            guard let self, !speaking, self.state.speaking else { return }
            self.onSpeechFinished()
        }
        speechOutput.onNotice = { [weak self] notice in
            guard let self else { return }
            switch notice {
            case let .systemVoiceFallback(tag): self.showBanner(.systemVoiceFallback(languageTag: tag))
            case let .elevenLabsFailed(code): self.showBanner(.elevenLabsFailed(httpCode: code))
            case .noVoice: self.showBanner(.noVoice)
            }
        }
        audioRouter.onInterruption = { [weak self] in
            self?.stopListening()
            self?.stopSpeaking()
        }
        wakeWord.prepareAudio = { [weak self] in self?.audioRouter.enterListening() }
        wakeWord.onStateChanged = { [weak self] wake in
            guard let self else { return }
            self.update {
                $0.wakeWord = wake
                if wake == .failed, $0.heyClaude { $0.banner = .wakeWordUnavailable }
            }
        }
        wakeWord.onWake = { [weak self] heardAt in self?.onWake(heardAt: heardAt) }

        settings.$settings
            .sink { [weak self] appSettings in self?.onSettings(appSettings) }
            .store(in: &cancellables)
        settings.$modes
            .sink { [weak self] modes in self?.update { $0.modes = modes } }
            .store(in: &cancellables)
        // Resting (ARCHITECTURE.md §6.6): "Hey Claude", or "Hey Meta" once there are glasses to say it to.
        glasses.$info
            .map { $0.registration == .registered }
            .removeDuplicates()
            .sink { [weak self] registered in self?.refreshResting(glassesRegistered: registered) }
            .store(in: &cancellables)
        heyMeta.$ready
            .removeDuplicates()
            .sink { [weak self] ready in self?.update { $0.heyMetaReady = ready } }
            .store(in: &cancellables)
        heyMeta.calls
            .sink { [weak self] in self?.onHeyMeta() }
            .store(in: &cancellables)
        // Registered in Settings while the glasses were failing: start them again (PARITY H3).
        glasses.$info
            .map { $0.registration == .registered }
            .removeDuplicates()
            .filter { $0 }
            .sink { [weak self] _ in
                guard let self, self.state.source == .glasses, case .error = self.glassesCamera.status else { return }
                self.glassesAttempt += 1
                self.refreshCamera()
            }
            .store(in: &cancellables)
    }

    private func onSettings(_ appSettings: AppSettings) {
        speechSettings = appSettings.speech
        locationSettings = appSettings.location
        let cameraChanged = cameraConfig != appSettings.camera
        cameraConfig = appSettings.camera
        update { $0.configured = appSettings.server.isComplete }
        heyMetaOn = appSettings.speech.heyMeta
        heyMeta.setEnabled(appSettings.speech.heyMeta)
        if appSettings.speech.wakeWord != heyClaude { setHeyClaude(appSettings.speech.wakeWord) }
        refreshResting()
        if cameraChanged { refreshCamera(force: true) }
        restoreSource(appSettings.source)
    }

    // MARK: - Lifecycle

    /** Auto-connect once per process if the server is configured (PARITY A8). Never prompts. */
    func onAppStart() {
        guard !started else { return }
        started = true
        connectJob = Task { @MainActor [weak self] in await self?.connectWithSettings(userInitiated: false) }
    }

    func connect() {
        connectJob?.cancel()
        connectJob = Task { @MainActor [weak self] in await self?.connectWithSettings(userInitiated: true) }
    }

    func disconnect() {
        connectJob?.cancel()
        transport.disconnect()
    }

    /** After Settings were saved: also retries a connection that stopped on them (token, key, wrong server). */
    func reconnectIfActive() {
        let current = transport.connection
        if current.isActive || current.needsSettingsFix { connect() }
    }

    func retryNow() {
        transport.retryNow()
    }

    /** The app came to the foreground: the camera may run, and a pending reconnect runs now. */
    func onUiStarted() {
        refreshCameraAccess()
        refreshMicAccess()
        uiVisible = true
        assistant.setUiVisible(true)
        switch transport.connection {
        case .connected: maybeAskForCamera()
        case .reconnecting: transport.retryNow()
        default: break
        }
        refreshAll()
    }

    /**
     * The app went to the background. The phone camera stops (PARITY C7). Resting ("Hey Claude", or
     * "Hey Meta" with registered glasses), or with the glasses as the source, the session goes on
     * while iOS keeps the app alive.
     */
    func onUiStopped() {
        uiVisible = false
        assistant.setUiVisible(false)
        if !backgroundActive { stopListening() }
        refreshAll()
    }

    /**
     * iOS keeps an app running in the background while its audio session is in use: "Hey Claude"
     * listening, or a conversation through the glasses (Android's session service, PARITY L7). A
     * "Hey Meta" call finds the session resting there, as Android's does.
     */
    private var backgroundActive: Bool {
        transport.connection.isActive && (wakeMode || state.source == .glasses)
    }

    private var sessionRunning: Bool { uiVisible || backgroundActive }

    private func refreshAll() {
        refreshCamera()
        refreshWakeListening()
    }

    // MARK: - Mic button (PARITY E3, F7, L3)

    /** While a reply is read aloud, stop it and listen; while listening, stop without sending; otherwise listen. */
    func onMicTap() {
        if state.listening || listenJob != nil {
            stopListening()
        } else if state.speaking {
            interruptSpeaking()
        } else {
            startListening(hold: false)
        }
    }

    /** Long press on the mic button: listen until it is released (push-to-talk). */
    func startHoldToTalk() {
        if state.listening {
            silenceJob?.cancel()
            silenceJob = nil
            noSpeechJob?.cancel()
            noSpeechJob = nil
            update { $0.holdToTalk = true }
            return
        }
        startListening(hold: true)
    }

    /** The held mic button was released: what was heard is sent. */
    func endHoldToTalk() {
        guard state.listening else {
            // Released before the mic opened.
            listenJob?.cancel()
            listenJob = nil
            return
        }
        guard state.holdToTalk else { return }
        update { $0.holdToTalk = false }
        finishOnFinal = true
        speechToText.stop()
        // The recognizer sends its final result now; if it never does, send what was shown.
        restartSilenceTimer(Self.finalResultWaitMs, closeIfSilent: true)
    }

    /** Stops the reply being read aloud and listens again (tap-to-interrupt, PARITY F7). */
    func interruptSpeaking() {
        stopSpeaking()
        startListening(hold: false, delayMs: listenSettleMs())
    }

    /** Asks for the camera (rationale, then the system prompt). */
    func requestCameraAccess() {
        cameraAutoAsked = true
        guard cameraRequestJob == nil else { return }
        cameraRequestJob = Task { @MainActor [weak self] in
            guard let self else { return }
            let result = await self.permissions.request(.camera)
            self.update { $0.cameraAccess = Self.access(result) }
            self.cameraRequestJob = nil
            self.refreshCamera()
        }
    }

    func dismissBanner() {
        update { $0.banner = nil }
    }

    // MARK: - Frame source (PARITY H12)

    /** The source toggle. The glasses need Bluetooth first; the mic follows the source. */
    func selectFrameSource(_ type: FrameSourceType) {
        guard sourceJob == nil else { return }
        sourceJob = Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.sourceJob = nil }
            if type == .glasses, !(await self.ensureBluetooth()) { return }
            if self.state.source != type { self.switchSource(type) }
        }
    }

    /**
     * The source saved last time, put back once at the start. The glasses only with Bluetooth
     * already allowed: nothing is asked for before the user does something.
     */
    private func restoreSource(_ saved: FrameSourceType) {
        guard !sourceRestored else { return }
        sourceRestored = true
        guard saved == .glasses, state.source != saved, permissions.isGranted(.bluetooth) else { return }
        NSLog("NoxiVision: frame source: the glasses, as last time")
        switchSource(saved, save: false)
    }

    /** The glasses failed and the user asked to try again (PARITY H11). */
    func retryFrameSource() {
        guard state.source == .glasses, sourceJob == nil else { return }
        sourceJob = Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.sourceJob = nil }
            guard await self.ensureBluetooth() else { return }
            self.glassesAttempt += 1
            self.refreshCamera()
        }
    }

    // MARK: - Modes and codes (PARITY I2, D3, D4)

    /** A mode was tapped in the wheel. It applies at once. */
    func selectMode(_ id: String) {
        let modes = state.modes
        guard modes.all.contains(where: { $0.id == id }), modes.activeId != id else { return }
        settings.setActive(id)
    }

    /** The code banner's Send: the code goes to Claude with the iOS sentence. */
    func sendScannedCode() {
        guard let toast = state.codeToast else { return }
        hideCodeToast()
        _ = sendText(toast.code.scanMessage())
    }

    /** The UI copied the code: the banner says so, then closes after 1.5 s. */
    func onCodeCopied() {
        guard var toast = state.codeToast else { return }
        toast.copied = true
        update { $0.codeToast = toast }
        closeCodeToast(afterMs: Self.codeCopiedMs)
    }

    func dismissCodeToast() {
        hideCodeToast()
    }

    // MARK: - Messages (PARITY B1–B11)

    /**
     * Sends a typed message with the active mode's prefix. The user bubble appears at once and input
     * stays locked until a reply or an edit, a cancel, the timeout, or a lost connection.
     */
    @discardableResult
    func sendText(_ raw: String) -> SendOutcome {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return .empty }
        // A typed message wins over an open mic.
        stopListening()
        if state.awaitingReply { return .busy }
        // Wake mode: a typed message starts a conversation too, so the camera starts for it.
        if state.connection == .connected { beginConversation() }
        guard state.connection == .connected else {
            showBanner(.notSent)
            return .notConnected
        }
        if let blockedUntil = state.sendBlockedUntilMs, Self.nowMs() < blockedUntil {
            showBanner(.rateLimited(untilMs: blockedUntil))
            return .rateLimited
        }

        messageCounter += 1
        let id = "ios-\(Self.nowMs())-\(messageCounter)"
        // The latest frame goes with every message, but only from a running camera, never a stale one.
        let source = state.source
        let jpeg = state.frameStatus == .connected ? latestJpeg(source) : nil
        let waitForFrame = jpeg == nil && cameraStarting()
        let entry = TranscriptEntry(id: id, role: .user, text: text, timestampMs: Self.nowMs(), withImage: jpeg != nil)
        update {
            $0.transcript.append(entry)
            $0.awaitingReply = true
            $0.banner = nil
        }
        startReplyTimeout()
        speechOutput.prepare()
        let sharesLocation = self.sharesLocation
        if sharesLocation { location.prepare() }

        let mode = state.modes.active
        frameWaitJob = Task { @MainActor [weak self] in
            guard let self else { return }
            // Where the phone is, found while the camera's first frame comes.
            let locating: Task<Whereabouts?, Never>? = sharesLocation
                ? Task { @MainActor [location = self.location] in await location.current(waitMs: Self.locationWaitMs) }
                : nil
            var frame = jpeg
            if frame == nil, waitForFrame { frame = await self.nextFrame(source) }
            if Task.isCancelled {
                locating?.cancel()
                return
            }
            if frame != nil, jpeg == nil {
                self.update { s in
                    s.transcript = s.transcript.map { $0.id == id && $0.role == .user ? $0.with(withImage: true) : $0 }
                }
            }
            let whereabouts = await locating?.value
            let context = self.wireContext(whereabouts)
            let wire = mode.wireText(text, manner: Manner.butler, context: context)
            self.frameWaitJob = nil
            let result = await self.transport.send(OutgoingMessage(id: id, text: wire, source: source, jpeg: frame))
            if result != .sent {
                self.replyTimeoutJob?.cancel()
                self.update { s in
                    s.transcript = s.transcript.map { $0.id == id && $0.role == .user ? $0.with(notSent: true) : $0 }
                    s.awaitingReply = false
                    s.banner = .notSent
                }
            }
        }
        return .sent
    }

    /** Stops waiting for a reply (tap on the busy button, PARITY B6). A late reply still shows. */
    func cancelAwaitingReply() {
        replyTimeoutJob?.cancel()
        var unsent: String?
        if let job = frameWaitJob {
            job.cancel()
            frameWaitJob = nil
            unsent = state.transcript.last(where: { $0.role == .user })?.id
        }
        update { s in
            if let unsent {
                s.transcript = s.transcript.map { $0.id == unsent && $0.role == .user ? $0.with(notSent: true) : $0 }
            }
            s.awaitingReply = false
            s.thinking = nil
        }
    }

    /** Clears the transcript and any error (PARITY B9). The Channel's context lives in Claude Code. */
    func reset() {
        replyTimeoutJob?.cancel()
        frameWaitJob?.cancel()
        frameWaitJob = nil
        pendingTrip = nil
        stopListening()
        stopSpeaking()
        hideCodeToast()
        transport.resetConversation()
        update {
            $0.transcript = []
            $0.awaitingReply = false
            $0.thinking = nil
            $0.banner = nil
        }
    }

    // MARK: - Server events

    private func onConnection(_ connection: ConnectionState) {
        // Replies broadcast while disconnected are lost, so stop waiting for one.
        if connection != .connected {
            replyTimeoutJob?.cancel()
            stopListening()
        }
        update { s in
            s.connection = connection
            s.awaitingReply = s.awaitingReply && connection == .connected
            if connection != .connected { s.thinking = nil }
            switch connection {
            case .authFailed: s.banner = .tokenRejected
            case .keyRejected: s.banner = .gatewayKeyRejected
            case let .wrongServer(found): s.banner = .wrongServer(found: found)
            case .connected: if s.banner?.isSettingsProblem == true { s.banner = nil }
            default: break
            }
        }
        // The camera is asked for after the first connection (PARITY C7).
        if connection == .connected { maybeAskForCamera() }
        refreshAll()
    }

    private func onServerEvent(_ event: ServerEvent) {
        switch event {
        case let .reply(id, text, audioUrl, toolNames):
            // Any reply ends the wait, an edit included (PARITY B4, B6).
            replyTimeoutJob?.cancel()
            // Directions come as a tag in the text, taken out before the reply is shown or read.
            let parsed = Directions.parse(text)
            let upsert = state.transcript.upsertReply(id: id, text: parsed.text, nowMs: Self.nowMs(), toolNames: toolNames)
            update {
                $0.transcript = upsert.entries
                $0.awaitingReply = false
                $0.thinking = nil
            }
            // Edits update the bubble but are not read again.
            if !upsert.isEdit { speak(text: parsed.text, audioUrl: parsed.text != text ? nil : audioUrl) }
            if let trip = parsed.trip { askForTrip(replyId: id, trip: trip) }
        case let .thinking(text):
            update { $0.thinking = text }
        case let .requestFailed(messageId, failure):
            onRequestFailed(messageId: messageId, failure: failure)
        case .confirmRequest, .confirmClosed, .actionRequest:
            // The assistant's (AssistantController).
            break
        }
    }

    /** A Gateway message got no reply (PARITY K5). */
    private func onRequestFailed(messageId: String, failure: RequestFailure) {
        let neverSeen: Bool
        let banner: SessionBanner
        switch failure {
        case .keyRejected:
            neverSeen = true
            banner = .gatewayKeyRejected
        case let .rateLimited(seconds):
            neverSeen = true
            banner = .rateLimited(untilMs: Self.nowMs() + Int64(seconds) * 1_000)
        case let .serverError(code, message):
            neverSeen = false
            banner = .gatewayError(code: code, message: message)
        case .invalidResponse:
            neverSeen = false
            banner = .gatewayError(code: nil, message: nil)
        case .timeout:
            neverSeen = false
            banner = .replyTimeout
        case .unreachable:
            neverSeen = true
            banner = .gatewayUnreachable
        }
        let waitingForIt = state.transcript.last(where: { $0.role == .user })?.id == messageId
        if waitingForIt { replyTimeoutJob?.cancel() }
        update { s in
            if neverSeen {
                s.transcript = s.transcript.map { $0.id == messageId && $0.role == .user ? $0.with(notSent: true) : $0 }
            }
            s.awaitingReply = s.awaitingReply && !waitingForIt
            if waitingForIt { s.thinking = nil }
            s.banner = banner
            if case let .rateLimited(until) = banner { s.sendBlockedUntilMs = until }
        }
        if case let .rateLimited(until) = banner { endRateLimit(at: until) }
    }

    /** Sending opens again when the wait the Gateway asked for is over; its banner goes with it. */
    private func endRateLimit(at untilMs: Int64) {
        rateLimitJob?.cancel()
        rateLimitJob = after(ms: max(0, untilMs - Self.nowMs())) { [weak self] in
            self?.update {
                $0.sendBlockedUntilMs = nil
                if case .rateLimited = $0.banner { $0.banner = nil }
            }
        }
    }

    private func startReplyTimeout() {
        replyTimeoutJob?.cancel()
        replyTimeoutJob = after(ms: Self.replyTimeoutMs) { [weak self] in
            guard let self, self.state.awaitingReply else { return }
            self.update {
                $0.awaitingReply = false
                $0.thinking = nil
                $0.banner = .replyTimeout
            }
        }
    }

    private func connectWithSettings(userInitiated: Bool) async {
        let current = settings.settings
        let server = current.server
        guard server.isComplete else {
            if userInitiated { showBanner(.setupNeeded) }
            return
        }
        // Directions in the background are offered as a notification; asked once, at a Connect tap.
        if userInitiated, !notificationsAsked, !permissions.isGranted(.notifications) {
            notificationsAsked = true
            _ = await permissions.request(.notifications)
        }
        // Each message says where the phone is. Asked once, at a Connect tap; after that only from Settings.
        var location = current.location
        if userInitiated, location.shareWithClaude, !location.permissionAsked, !permissions.isGranted(.location) {
            location.permissionAsked = true
            settings.updateLocation(location)
            _ = await permissions.request(.location)
        }
        if Task.isCancelled { return }
        let endpoint = server.toEndpoint()
        update {
            $0.banner = nil
            $0.host = endpoint.host
        }
        transport.connect(endpoint)
    }

    private func showBanner(_ banner: SessionBanner) {
        update { $0.banner = banner }
    }

    // MARK: - Camera sources

    private func latestJpeg(_ source: FrameSourceType) -> Data? {
        source == .glasses ? glassesCamera.latestJpeg() : phoneCamera.latestJpeg()
    }

    private func refreshFrameStatus() {
        let status = state.source == .glasses ? glassesCamera.status : phoneCamera.status
        update { $0.frameStatus = status }
    }

    /**
     * One source runs at a time (in wake mode, only during a conversation). The phone camera runs
     * only while the app is on screen with access granted (PARITY C7); the glasses run while the
     * session does, once their mic route settled.
     */
    private func refreshCamera(force: Bool = false) {
        let running = sessionRunning && (!wakeMode || cameraWanted || captureHolds > 0)
        let type: FrameSourceType?
        if !running {
            type = nil
        } else if state.source == .phone {
            type = state.cameraAccess == .granted && uiVisible ? .phone : nil
        } else {
            type = routeReady ? .glasses : nil
        }
        let wanted = (type: type, attempt: glassesAttempt)
        if !force, let current = runningSource, current.type == wanted.type, current.attempt == wanted.attempt { return }
        let previousAttempt = runningSource?.attempt
        runningSource = wanted
        if type != .phone { phoneCamera.stop() }
        if type != .glasses || previousAttempt != glassesAttempt { glassesCamera.stop() }
        switch type {
        case .phone: phoneCamera.start(cameraConfig)
        case .glasses: glassesCamera.start(cameraConfig)
        case nil: break
        }
        refreshFrameStatus()
    }

    /** Wake mode: the camera started with the conversation; its first frame takes a few seconds. */
    private func cameraStarting() -> Bool {
        guard wakeMode, sessionRunning else { return false }
        switch state.source {
        case .phone: return uiVisible && state.cameraAccess == .granted
        case .glasses: return routeReady
        }
    }

    /** The first frame of a camera that is starting; nil if it fails, or after 6 s. */
    private func nextFrame(_ source: FrameSourceType) async -> Data? {
        let deadline = Self.nowMs() + Self.firstFrameWaitMs
        var startedTrying: Bool
        if case .error = state.frameStatus { startedTrying = false } else { startedTrying = true }
        while !Task.isCancelled, Self.nowMs() < deadline {
            switch state.frameStatus {
            case .connected:
                if let jpeg = latestJpeg(source) { return jpeg }
            case .error:
                if startedTrying { return nil }
            default:
                startedTrying = true
            }
            try? await Task.sleep(nanoseconds: UInt64(Self.framePollMs) * 1_000_000)
        }
        return nil
    }

    /** Bluetooth for the glasses: granted already, or asked now. */
    private func ensureBluetooth() async -> Bool {
        let result = await permissions.request(.bluetooth)
        if result == .granted {
            update { if case .bluetoothDenied = $0.banner { $0.banner = nil } }
            return true
        }
        showBanner(.bluetoothDenied(permanently: result == .deniedPermanently))
        return false
    }

    private func switchSource(_ type: FrameSourceType, save: Bool = true) {
        // The mic changes with the source.
        stopListening()
        autoListenJob?.cancel()
        update { $0.source = type }
        // Kept for the next start: the glasses stay the source until the user picks the phone.
        if save { settings.updateSource(type) }
        applyMicRoute()
        refreshCamera()
        // In wake mode the wake word starts each conversation instead.
        if type == .glasses, !wakeMode {
            autoListenJob = after(ms: Self.glassesAutoListenMs) { [weak self] in
                guard let self else { return }
                let s = self.state
                let idle = !s.listening && !s.awaitingReply && !s.speaking
                // Resting may have begun meanwhile (the glasses' registration is read at start).
                if !self.wakeMode, s.connection == .connected, idle, self.sessionRunning, self.permissions.isGranted(.microphone) {
                    self.startListening(hold: false, userInitiated: false)
                }
            }
        }
    }

    /**
     * The glasses' Bluetooth mic with the glasses, the phone's otherwise. Resting, only during a
     * conversation, so the hands-free link to the glasses is closed in between; with "Hey Claude", the
     * phone's mic always, since it listens for the phrase all the time. Without that link the glasses'
     * video needs no route to settle; with it, video that starts waits for it (Meta's rule), and video
     * already running goes on.
     */
    private func applyMicRoute() {
        let glasses = state.source == .glasses
        let glassesMic = glasses && (!wakeMode || (!heyClaude && conversation))
        if glassesMic == glassesMicRouted {
            // The route stays (or is still settling); without the glasses' mic the gate follows the source.
            if !glassesMic { routeReady = glasses }
            refreshCamera()
            return
        }
        glassesMicRouted = glassesMic
        routeJob?.cancel()
        audioRouter.setPreferBluetoothMic(glassesMic)
        let videoRunning = glassesCamera.status == .connected || glassesCamera.status == .connecting
        if glassesMic && !(videoRunning && routeReady) {
            routeReady = false
            routeJob = after(ms: Self.glassesRouteSettleMs) { [weak self] in
                self?.routeReady = true
                self?.refreshCamera()
            }
        } else {
            routeReady = glasses
        }
        refreshCamera()
    }

    /** Before listening again after a reply: the glasses' Bluetooth mic needs longer to come back. */
    private func listenSettleMs() -> Int64 {
        state.source == .glasses ? Self.glassesListenSettleMs : Self.audioSettleMs
    }

    // MARK: - The assistant's photos (Android `CaptureController`, ARCHITECTURE.md §6.8)

    /** Registered, connected, and Bluetooth allowed: the glasses can be the source. */
    private var glassesUsable: Bool {
        glasses.info.registration == .registered && glasses.info.deviceConnected && permissions.isGranted(.bluetooth)
    }

    /**
     * Waits for the glasses' stream, asking the glasses to start again if they had given up; false
     * when they do not stream in time.
     */
    private func glassesStreaming() async -> Bool {
        if case .error = glassesCamera.status {
            glassesAttempt += 1
            refreshCamera()
        }
        let deadline = Self.nowMs() + Self.glassesWaitMs
        while !Task.isCancelled, Self.nowMs() < deadline {
            if glassesCamera.status == .connected { return true }
            try? await Task.sleep(nanoseconds: UInt64(Self.framePollMs) * 1_000_000)
        }
        return glassesCamera.status == .connected
    }

    private func glassesPhoto() async -> ActionOutcome {
        // The glasses become the source, as with the toggle, and run while the photo waits.
        captureHolds += 1
        defer {
            captureHolds -= 1
            refreshCamera()
        }
        if state.source != .glasses {
            NSLog("NoxiVision: frame source: the glasses, for a capture")
            switchSource(.glasses)
        } else {
            refreshCamera()
        }
        guard await glassesStreaming() else {
            let why: String
            if case .error(let error) = glassesCamera.status {
                why = " (" + error.rawValue.lowercased().replacingOccurrences(of: "_", with: " ") + ")"
            } else {
                why = ""
            }
            return ActionOutcome(false, "The glasses' camera did not start\(why).")
        }
        var taken = await glassesCamera.capturePhoto()
        // The stream may have just started: a second try a moment later.
        if case .failed(let reason) = taken {
            NSLog("NoxiVision: glasses photo failed once: \(reason)")
            try? await Task.sleep(nanoseconds: UInt64(Self.photoRetryMs) * 1_000_000)
            taken = await glassesCamera.capturePhoto()
        }
        switch taken {
        case .failed(let reason):
            return ActionOutcome(false, "The glasses did not take the photo (\(reason)).")
        case .taken(let bytes, _):
            NSLog("NoxiVision: photo from the glasses taken")
            return await Self.keep(bytes, from: "the glasses")
        }
    }

    /** Why no photo may be kept, or nil when Photos takes them (asked now, with the app on screen). */
    private static func galleryRefusal() async -> ActionOutcome? {
        switch await Gallery.access() {
        case .allowed:
            return nil
        case .notAllowed:
            return ActionOutcome(false, "Noxi Vision may not add photos to the iPhone's Photos: the user can allow it in the Settings app, Noxi Vision, Photos.")
        case .askInApp:
            return ActionOutcome(false, "Noxi Vision may not add photos to the iPhone's Photos yet. Ask the user to open the app and ask again: the iPhone will ask them.")
        }
    }

    private static func keep(_ photo: Data, from camera: String) async -> ActionOutcome {
        guard await Gallery.savePhoto(photo) else {
            return ActionOutcome(false, "The photo was taken with \(camera), but it could not be saved in the iPhone's Photos.")
        }
        return ActionOutcome(true, "Photo taken with \(camera) and saved in the iPhone's Photos.")
    }

    // MARK: - Codes (PARITY D3, D4)

    /** In QR Scanner mode the code goes to Claude at once; in other modes a banner offers Copy and Send. */
    private func onCodeRead(_ code: DetectedCode) {
        update { $0.codesRead += 1 }
        let canSend = state.connection == .connected && !state.awaitingReply
        if state.modes.active.id == BuiltInModes.qrScannerId, canSend {
            hideCodeToast()
            _ = sendText(code.scanMessage())
        } else {
            update { $0.codeToast = CodeToast(code: code) }
            closeCodeToast(afterMs: Self.codeToastMs)
        }
    }

    private func closeCodeToast(afterMs: Int64) {
        codeToastJob?.cancel()
        codeToastJob = after(ms: afterMs) { [weak self] in
            self?.update { $0.codeToast = nil }
        }
    }

    private func hideCodeToast() {
        codeToastJob?.cancel()
        update { $0.codeToast = nil }
    }

    // MARK: - Voice (PARITY E1–E8, F1–F7)

    /**
     * Opens the mic. User taps may ask for the permission (rationale first); the hands-free loop
     * never does. `audioSince`: the wake phrase was heard then, and the mic has been recording since.
     */
    private func startListening(hold: Bool, delayMs: Int64 = 0, userInitiated: Bool = true, audioSince: TimeInterval? = nil) {
        guard state.connection == .connected else { return }
        guard speechToText.isAvailable(languageTag: speechSettings.languageTag) else {
            update { $0.speechAvailable = false }
            if userInitiated { showBanner(.speechUnavailable) }
            return
        }
        update { $0.speechAvailable = true }
        guard permissions.isGranted(.microphone) else {
            // A held button is released long before the prompt is answered, so only a tap listens afterwards.
            if userInitiated { requestMicAccess(listenWhenGranted: !hold) }
            return
        }
        stopSpeaking()
        listenJob?.cancel()
        let open = { [weak self] in
            guard let self else { return }
            self.listenJob = nil
            self.audioReleaseJob?.cancel()
            // Resting, the conversation starts here: the camera, and with the glasses their mic.
            self.beginConversation()
            self.audioRouter.enterListening()
            // A reply follows what is said now: the phone finds where it is while the user speaks.
            self.speechOutput.prepare()
            if self.sharesLocation { self.location.prepare() }
            self.heardParts = ""
            self.finishOnFinal = false
            self.afterWake = audioSince != nil
            self.update {
                $0.listening = true
                $0.holdToTalk = hold
                $0.partial = ""
                if $0.banner?.isVoiceProblem == true { $0.banner = nil }
            }
            self.listenAgain(audioSince: audioSince)
            if !hold { self.startNoSpeechTimer() }
            // Wake mode, as "Hey Meta": a chime says the mic is open.
            self.cue(.listening)
        }
        if delayMs > 0 {
            listenJob = after(ms: delayMs) { open() }
        } else {
            open()
        }
    }

    /** Wake mode's chimes; without wake mode the screen shows the same. */
    private func cue(_ earcon: Earcon) {
        if wakeMode { earcons.play(earcon) }
    }

    private func startNoSpeechTimer() {
        noSpeechJob?.cancel()
        noSpeechJob = after(ms: Self.noSpeechTimeoutMs) { [weak self] in
            guard let self else { return }
            let s = self.state
            if s.listening, !s.holdToTalk, s.partial.trimmingCharacters(in: .whitespaces).isEmpty {
                self.endListening()
                self.cue(.closed)
            }
        }
    }

    /** A new recognizer session for the same utterance (the first one, or the next part). */
    private func listenAgain(audioSince: TimeInterval? = nil) {
        let endSilence = state.holdToTalk ? Self.holdEndSilenceMs : speechSettings.pauseThresholdMs + Self.endSilenceMarginMs
        speechToText.start(languageTag: speechSettings.languageTag, endSilenceMs: Int(endSilence), audioSince: audioSince)
    }

    /** Closes the mic without sending. */
    private func stopListening() {
        listenJob?.cancel()
        listenJob = nil
        guard state.listening else { return }
        endListening()
    }

    /** The utterance is over: the mic closes. */
    private func endListening() {
        speechToText.cancel()
        silenceJob?.cancel()
        silenceJob = nil
        noSpeechJob?.cancel()
        noSpeechJob = nil
        heardParts = ""
        finishOnFinal = false
        update {
            $0.listening = false
            $0.holdToTalk = false
            $0.partial = ""
        }
        scheduleAudioRelease()
    }

    private func onSttEvent(_ event: SttEvent) {
        guard state.listening else { return }
        switch event {
        case .ready:
            break
        case .speechBegan:
            // Talking again after a pause: the pause is over.
            if !state.holdToTalk, silenceJob != nil { restartSilenceTimer(speechSettings.pauseThresholdMs) }
        case let .partial(text):
            noSpeechJob?.cancel()
            noSpeechJob = nil
            update { $0.partial = Self.join(self.heardParts, text) }
            if !state.holdToTalk { restartSilenceTimer(speechSettings.pauseThresholdMs) }
        case let .segment(text):
            noSpeechJob?.cancel()
            noSpeechJob = nil
            heardParts = Self.join(heardParts, text)
            update { $0.partial = self.heardParts }
        case .end:
            let heard = state.partial
            endListening()
            sendUtterance(heard)
        case let .final(text):
            heardParts = Self.join(heardParts, text)
            update { $0.partial = self.heardParts }
            if finishOnFinal || heardParts.trimmingCharacters(in: .whitespaces).isEmpty {
                let heard = heardParts
                endListening()
                sendUtterance(heard)
            } else {
                // Only a pause in the sentence: keep listening, with the silence timer from the last words.
                listenAgain()
                if !state.holdToTalk, silenceJob == nil { restartSilenceTimer(speechSettings.pauseThresholdMs) }
            }
        case let .error(error):
            // Something was shown before the error: that is what the user said.
            let heard = state.partial
            endListening()
            switch error {
            case .noSpeech:
                sendUtterance(heard)
            case .noPermission:
                refreshMicAccess()
                showBanner(.micDenied(permanently: false))
            default:
                if !heard.trimmingCharacters(in: .whitespaces).isEmpty {
                    sendUtterance(heard)
                } else {
                    showBanner(.speechError(error))
                    cue(.closed)
                }
            }
        }
    }

    /** `delayMs` after the last words, send them. Without words the mic stays open, unless `closeIfSilent`. */
    private func restartSilenceTimer(_ delayMs: Int64, closeIfSilent: Bool = false) {
        silenceJob?.cancel()
        silenceJob = after(ms: delayMs) { [weak self] in
            guard let self else { return }
            self.silenceJob = nil
            let heard = self.state.partial
            if heard.trimmingCharacters(in: .whitespaces).isEmpty, !closeIfSilent { return }
            self.endListening()
            self.sendUtterance(heard)
        }
    }

    private static func join(_ first: String, _ next: String) -> String {
        [first, next]
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
            .joined(separator: " ")
    }

    private func sendUtterance(_ heard: String) {
        // The recognizer heard the mic from just before the wake phrase ended, so "… Claude" may lead.
        let text = afterWake ? WakePhrase.strip(heard) : heard
        afterWake = false
        if let confirmation = assistant.pending, confirmation.id == voiceConfirm {
            answerAloud(confirmation, heard: text)
            return
        }
        let blank = text.trimmingCharacters(in: .whitespaces).isEmpty
        cue(blank ? .closed : .heard)
        if !blank { _ = sendText(text) }
    }

    private func requestMicAccess(listenWhenGranted: Bool) {
        guard micRequestJob == nil else { return }
        micRequestJob = Task { @MainActor [weak self] in
            guard let self else { return }
            let result = await self.permissions.request(.microphone)
            self.micRequestJob = nil
            let access = Self.access(result)
            self.update { $0.micAccess = access }
            switch access {
            case .granted:
                if listenWhenGranted { self.startListening(hold: false) }
                self.refreshWakeListening()
            case .deniedPermanently:
                self.showBanner(.micDenied(permanently: true))
            default:
                self.showBanner(.micDenied(permanently: false))
            }
        }
    }

    private func refreshMicAccess() {
        let granted = permissions.isGranted(.microphone)
        update { s in
            if granted {
                s.micAccess = .granted
                if case .micDenied = s.banner { s.banner = nil }
            } else if s.micAccess == .granted {
                s.micAccess = .notRequested
            }
        }
    }

    /** Every new reply is read aloud, in order. A tagged reply is read from its text, not the server's audio. */
    private func speak(text: String, audioUrl: String?) {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || audioUrl != nil else { return }
        stopListening()
        audioReleaseJob?.cancel()
        update { $0.speaking = true }
        audioRouter.enterSpeaking()
        if let audioUrl {
            speechOutput.enqueue(.remoteAudio(url: audioUrl, text: text))
        } else {
            speechOutput.enqueue(.text(text))
        }
    }

    private func stopSpeaking() {
        guard state.speaking else { return }
        update { $0.speaking = false }
        speechOutput.stopAll()
        scheduleAudioRelease()
        // Cut short: the directions asked for still start.
        if let trip = pendingTrip { startTrip(trip) }
    }

    /** Claude asked for directions: they start once the reply has been read aloud. */
    private func askForTrip(replyId: String, trip: Trip) {
        if tripsAsked.contains(where: { $0.id == replyId && $0.trip == trip }) { return }
        tripsAsked.removeAll { $0.id == replyId }
        tripsAsked.append((replyId, trip))
        while tripsAsked.count > Self.tripsRemembered { tripsAsked.removeFirst() }
        if state.speaking { pendingTrip = trip } else { startTrip(trip) }
    }

    private func startTrip(_ trip: Trip) {
        pendingTrip = nil
        permissions.refreshNotifications()
        switch navigator.navigate(trip, appVisible: uiVisible, notificationsAllowed: permissions.notificationsAllowed) {
        case .started, .notified: break
        case .blocked: showBanner(.directionsBlocked)
        case .unavailable: showBanner(.mapsUnavailable)
        }
    }

    private func onSpeechFinished() {
        update { $0.speaking = false }
        scheduleAudioRelease()
        // Directions start now that the reply has been heard. The mic stays closed: it would hear Maps.
        if let trip = pendingTrip {
            startTrip(trip)
            return
        }
        // Listen again after a reply when still connected (PARITY E6). Never prompts. A confirmation
        // read aloud waits for its answer even while Claude's reply is pending (it is what Claude waits for).
        let s = state
        let answering = voiceConfirm != nil && assistant.pending?.id == voiceConfirm
        if s.connection == .connected, !s.awaitingReply || answering, sessionRunning, permissions.isGranted(.microphone) {
            startListening(hold: false, delayMs: listenSettleMs(), userInitiated: false)
        }
    }

    // MARK: - Confirmations (ARCHITECTURE.md §6.8)

    /**
     * The confirmation first in line changed. A new one is read aloud, then the mic listens for the
     * answer; while one waits, Claude's reply has no timeout (Claude waits for the user too). One
     * answered on the sheet or a notification, or timed out, stops being read and listened for.
     */
    private func onConfirmation(_ confirmation: Confirmation?) {
        let asked = voiceConfirm
        if let asked, asked != confirmation?.id {
            setVoiceConfirm(nil)
            if state.listening { stopListening() }
            if state.speaking { stopSpeaking() }
        }
        guard let confirmation else {
            if state.awaitingReply { startReplyTimeout() }
            return
        }
        replyTimeoutJob?.cancel()
        if confirmation.id == asked { return }
        guard state.connection == .connected, sessionRunning else { return }
        NSLog("NoxiVision: confirmation read aloud")
        setVoiceConfirm(confirmation.id)
        confirmAskedAgain = false
        say(Assistant.spokenPrompt(confirmation))
    }

    /** The user's words after a confirmation was read: a clear yes or no answers it; else it is asked once more. */
    private func answerAloud(_ confirmation: Confirmation, heard: String) {
        guard let answer = VoiceAnswer.parse(heard, alternate: confirmation.alternate) else {
            cue(.closed)
            if confirmAskedAgain {
                // Twice unclear: the sheet and the notification still take a tap until it times out.
                setVoiceConfirm(nil)
            } else {
                confirmAskedAgain = true
                say(Assistant.spokenAskAgain)
            }
            return
        }
        cue(.heard)
        setVoiceConfirm(nil)
        // "Always" for something that is never always allowed (a send) is a plain yes.
        assistant.answer(confirmation.id, answer == .always && !confirmation.offerAlways ? .allow : answer)
    }

    private func setVoiceConfirm(_ id: String?) {
        voiceConfirm = id
        update { $0.voiceConfirm = id }
    }

    /** The app's own words, read in the reply voice after anything already being read. */
    private func say(_ text: String) {
        stopListening()
        audioReleaseJob?.cancel()
        update { $0.speaking = true }
        audioRouter.enterSpeaking()
        speechOutput.enqueue(.text(text))
    }

    // MARK: - "Hey Meta" and "Hey Claude" (ARCHITECTURE.md §6.6)

    /** Resting is "Hey Claude", or "Hey Meta" once there are glasses to say it to. */
    private func refreshResting(glassesRegistered: Bool? = nil) {
        let registered = glassesRegistered ?? (glasses.info.registration == .registered)
        let on = heyClaude || (heyMetaOn && registered)
        if on != wakeMode { setWakeMode(on) }
    }

    /** "Hey Claude" keeps the phone's mic; without it a conversation has the glasses' mic. */
    private func setHeyClaude(_ on: Bool) {
        heyClaude = on
        update {
            $0.heyClaude = on
            if !on, $0.banner == .wakeWordUnavailable { $0.banner = nil }
        }
        applyMicRoute()
        refreshWakeListening()
    }

    /** Resting began or ended. */
    private func setWakeMode(_ on: Bool) {
        wakeMode = on
        refreshMicAccess()
        update {
            $0.wakeMode = on
            if !on, $0.banner == .wakeWordUnavailable { $0.banner = nil }
        }
        if on {
            if state.listening || state.awaitingReply || state.speaking { beginConversation() } else { restCamera() }
        } else {
            endConversation()
        }
        applyMicRoute()
        refreshAll()
    }

    /**
     * "Hey Meta, start Noxi Vision" (ARCHITECTURE.md §6.6): the glasses called, so they are worn and
     * become the source. The session connects if it had stopped (no permission prompts), the glasses'
     * mic comes, then a chime, and the mic listens for the question, as after "Hey Claude". A reply
     * being read aloud stops; a call while listening or waiting for a reply changes nothing.
     */
    private func onHeyMeta() {
        guard heyMetaOn else { return }
        heyMetaJob?.cancel()
        heyMetaJob = Task { @MainActor [weak self] in
            guard let self else { return }
            if self.state.source != .glasses, self.permissions.isGranted(.bluetooth) {
                NSLog("NoxiVision: frame source: the glasses, for Hey Meta")
                self.switchSource(.glasses)
            }
            if self.transport.connection != .connected {
                // As at launch: no permission prompt for a call.
                if !self.transport.connection.isActive {
                    self.connectJob?.cancel()
                    self.connectJob = Task { @MainActor [weak self] in await self?.connectWithSettings(userInitiated: false) }
                }
                guard await self.connected(withinMs: Self.heyMetaConnectWaitMs) else {
                    NSLog("NoxiVision: Hey Meta: not connected")
                    return
                }
            }
            let s = self.state
            if s.listening || s.awaitingReply || !self.sessionRunning { return }
            // The glasses' mic needs a moment after Meta AI let go of it.
            self.beginConversation()
            if self.glassesMicRouted {
                try? await Task.sleep(nanoseconds: UInt64(Self.glassesListenSettleMs) * 1_000_000)
            }
            if Task.isCancelled || self.state.listening || self.state.awaitingReply { return }
            NSLog("NoxiVision: Hey Meta: conversation starts")
            self.startListening(hold: false, userInitiated: false)
        }
    }

    /** Waits for the connection; false if it isn't there in time, or the wait was cancelled. */
    private func connected(withinMs ms: Int64) async -> Bool {
        let deadline = Self.nowMs() + ms
        while transport.connection != .connected {
            if Task.isCancelled || Self.nowMs() >= deadline { return false }
            try? await Task.sleep(nanoseconds: UInt64(Self.framePollMs) * 1_000_000)
        }
        return true
    }

    /** The phrase was heard: a chime, and the mic listens from just before it ended. */
    private func onWake(heardAt: TimeInterval) {
        let s = state
        guard heyClaude, wakeMode, s.connection == .connected, sessionRunning else { return }
        guard !conversation, !s.listening, !s.awaitingReply, !s.speaking else { return }
        startListening(hold: false, userInitiated: false, audioSince: heardAt - Self.wakePrerollSeconds)
        if state.listening { wakeWord.stop() }
    }

    /** "Hey Claude": the phone's mic waits for it while connected, between conversations. */
    private func refreshWakeListening() {
        let ready = state.heyClaude && state.wakeMode && state.connection == .connected && permissions.isGranted(.microphone)
        if ready && sessionRunning && !conversation {
            wakeWord.start()
        } else {
            wakeWord.stop()
        }
    }

    /**
     * Wake mode: the camera starts (or keeps running), the wake word rests until the conversation is
     * over, and with the glasses their mic takes over.
     */
    private func beginConversation() {
        guard wakeMode, !conversation else { return }
        cameraLingerJob?.cancel()
        cameraWanted = true
        conversation = true
        update { $0.conversation = true }
        applyMicRoute()
        refreshAll()
    }

    /** The wake word listens again; the camera rests a little later, or at once without a connection. */
    private func endConversation() {
        guard conversation else { return }
        conversation = false
        update { $0.conversation = false }
        applyMicRoute()
        if state.connection != .connected {
            restCamera()
        } else {
            cameraLingerJob?.cancel()
            cameraLingerJob = after(ms: Self.cameraLingerMs) { [weak self] in
                self?.cameraWanted = false
                self?.refreshCamera()
            }
        }
        refreshAll()
    }

    private func restCamera() {
        cameraLingerJob?.cancel()
        cameraLingerJob = nil
        cameraWanted = false
        refreshCamera()
    }

    /** A conversation is over once nothing went on for a moment (no mic, no wait, no voice). */
    private func checkConversationQuiet() {
        let busy = state.listening || state.awaitingReply || state.speaking
        guard conversation, !busy else {
            quietJob?.cancel()
            quietJob = nil
            return
        }
        guard quietJob == nil else { return }
        quietJob = after(ms: Self.conversationQuietMs) { [weak self] in
            guard let self else { return }
            self.quietJob = nil
            let s = self.state
            if !s.listening, !s.awaitingReply, !s.speaking, self.listenJob == nil { self.endConversation() }
        }
    }

    // MARK: - Audio focus

    /** The audio session is kept across the short gap between a reply and listening again. */
    private func scheduleAudioRelease() {
        audioReleaseJob?.cancel()
        audioReleaseJob = after(ms: Self.audioReleaseDelayMs) { [weak self] in
            guard let self else { return }
            let s = self.state
            // "Hey Claude" keeps the mic, so the session stays.
            if !s.listening, !s.speaking, self.listenJob == nil, self.wakeWord.state != .listening {
                self.audioRouter.release()
            }
        }
    }

    // MARK: - Camera permission

    /** Asks once per process, while the app is on screen, if the camera is not granted yet. */
    private func maybeAskForCamera() {
        guard uiVisible, !cameraAutoAsked else { return }
        refreshCameraAccess()
        guard state.cameraAccess != .granted else { return }
        requestCameraAccess()
    }

    private func refreshCameraAccess() {
        let granted = permissions.isGranted(.camera)
        update { s in
            if granted {
                s.cameraAccess = .granted
            } else if s.cameraAccess == .granted {
                s.cameraAccess = .notRequested
            } else if permissions.isDeniedForGood(.camera) {
                s.cameraAccess = .deniedPermanently
            }
        }
    }

    // MARK: - Helpers

    /** Each message says where the phone is while the setting is on and the permission granted. */
    private var sharesLocation: Bool {
        locationSettings.shareWithClaude && permissions.isGranted(.location)
    }

    /** The lines under the mode's prompt: where the phone is, and how to ask for directions. */
    private func wireContext(_ whereabouts: Whereabouts?) -> [String] {
        [whereabouts?.wireLine(), navigator.isAvailable() ? Directions.instruction : nil].compactMap { $0 }
    }

    /** Applies a change, then derives the turn state (iOS `SessionState`) and what follows from it. */
    private func update(_ change: (inout SessionState) -> Void) {
        var next = state
        change(&next)
        if next.connection != .connected {
            next.turn = .disconnected
        } else if next.listening {
            next.turn = .listening
        } else if next.awaitingReply {
            next.turn = .thinking
        } else if next.speaking {
            next.turn = .speaking
        } else {
            next.turn = .ready
        }
        let busyChanged = next.listening != state.listening || next.awaitingReply != state.awaitingReply ||
            next.speaking != state.speaking || next.conversation != state.conversation
        state = next
        if busyChanged { checkConversationQuiet() }
    }

    /** Runs `body` on the main actor after `ms`, unless the returned task is cancelled first. */
    private func after(ms: Int64, _ body: @escaping @MainActor () -> Void) -> Task<Void, Never> {
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: UInt64(max(0, ms)) * 1_000_000)
            guard !Task.isCancelled else { return }
            body()
        }
    }

    private static func access(_ result: PermissionResult) -> PermissionAccess {
        switch result {
        case .granted: return .granted
        case .denied: return .denied
        case .deniedPermanently: return .deniedPermanently
        }
    }

    static func nowMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1_000)
    }
}

extension SessionController: CameraCapture {
    /**
     * take_photo: the glasses when they are connected, as Meta's own capture; without them the phone
     * camera's latest picture, which it has only with the app on screen.
     */
    func takePhoto() async -> ActionOutcome {
        let noCamera = ActionOutcome(
            false,
            "No camera can take it: the glasses are not connected, and the phone's camera runs only with Noxi Vision on screen."
        )
        let withGlasses = glassesUsable
        guard withGlasses || phoneCamera.status == .connected else { return noCamera }
        // Photos is asked first (with the app on screen), so no photo is taken that cannot be kept.
        if let refusal = await Self.galleryRefusal() { return refusal }
        if withGlasses { return await glassesPhoto() }
        guard phoneCamera.status == .connected, let jpeg = phoneCamera.latestJpeg() else { return noCamera }
        NSLog("NoxiVision: photo from the phone taken")
        return await Self.keep(jpeg, from: "the phone's camera (the glasses are not connected)")
    }
}

private extension TranscriptEntry {
    /** A copy with the picture or not-sent mark changed. */
    func with(withImage: Bool? = nil, notSent: Bool? = nil) -> TranscriptEntry {
        var copy = self
        if let withImage { copy.withImage = withImage }
        if let notSent { copy.notSent = notSent }
        return copy
    }
}
