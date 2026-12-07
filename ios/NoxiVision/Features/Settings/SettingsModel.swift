import AVFoundation
import Combine
import Foundation
import NoxiCore
import UIKit

/// Why a form field was refused (Android `FieldError`).
enum FieldError: Equatable {
    case required
    case invalid
}

/// Test connection (Android `TestState`). iOS has no local-network permission to ask for first, so
/// there is no `PermissionDenied`.
enum ConnectionTestState: Equatable {
    case idle
    case running
    case done(ConnectionTestResult)
}

/// A permission refused when a setting needed it (Android `BluetoothDenied`, `MicDenied`,
/// `LocationDenied`): `permanently` when only the Settings app can grant it now.
struct PermissionDenial: Equatable {
    let permanently: Bool
}

/// Settings' state and actions (Android `SettingsViewModel`): the server form, Test connection and
/// connect / disconnect (PARITY J1–J3, J10, A7); camera source and capture (H12, J4); glasses
/// (J7); voice: language, pause, "Hey Claude", the phone's voice, the ElevenLabs key and voice (J5,
/// J6, E9); location and directions (ARCHITECTURE.md §6.7).
///
/// One lives while Settings is open, shared by every page (Android's settings-graph view model).
/// What the session, the glasses and the permissions own is read from them live; the form, the
/// sliders while dragged and the refusals are kept here.
@MainActor
final class SettingsModel: ObservableObject {
    let session: SessionController

    // MARK: Server form: saved with Save

    @Published private(set) var host: String
    @Published private(set) var port: String
    /// HTTPS (a tunnel or TLS proxy) or plain HTTP on the LAN.
    @Published private(set) var secure: Bool
    @Published private(set) var token: String
    @Published var tokenVisible = false
    /// Auto / Channel / Gateway (PARITY J10).
    @Published private(set) var mode: ConnectionMode
    /// The optional `X-Gateway-Key` (PROTOCOL.md §2.1).
    @Published private(set) var gatewayKey: String
    @Published var gatewayKeyVisible = false
    @Published private(set) var hostError: FieldError?
    @Published private(set) var portError: FieldError?
    @Published private(set) var tokenError: FieldError?
    /// The form differs from the saved settings.
    @Published private(set) var dirty = false
    @Published private(set) var test: ConnectionTestState = .idle

    // MARK: Camera and glasses

    /// Capture settings as the sliders show them; saved when a drag ends (PARITY J4).
    @Published private(set) var camera: FrameConfig
    @Published private(set) var bluetoothDenied: PermissionDenial?

    // MARK: Voice

    /// Language and pause; the pause slider is saved when a drag ends (PARITY J5, E9).
    @Published private(set) var speech: SpeechSettings
    /// The speech-language picker: en-US, fr-FR, then the Arabic locales the recognizer reports.
    @Published private(set) var languages: [SpeechLanguageOption]
    @Published private(set) var languagesLoading = false
    /// "Hey Claude" stayed off: the microphone was refused.
    @Published private(set) var wakeMicDenied: PermissionDenial?
    /// iOS: the phone's British male voices, best first (`SpeechOutput.britishMaleVoices`).
    @Published private(set) var britishVoices: [AVSpeechSynthesisVoice] = []
    /// The key field (PARITY J6). Saved only with Save.
    @Published private(set) var elevenLabsKey: String
    @Published var elevenLabsKeyVisible = false
    /// The key field differs from the saved key.
    @Published private(set) var elevenLabsDirty = false

    // MARK: Location and directions

    @Published private(set) var locationDenied: PermissionDenial?
    /// iOS: the notification that starts directions found in the background was refused here.
    @Published private(set) var notificationsDenied = false
    /// Google Maps is on the phone; else directions open in Apple Maps (`Navigator`).
    @Published private(set) var googleMapsInstalled = false
    /// The phone's key id (PROTOCOL.md §1.9); nil until read, or when it has no key.
    @Published private(set) var deviceId: String?
    @Published private(set) var deviceIdLoaded = false

    private var saved: ServerSettings
    private var savedElevenLabs: ElevenLabsSettings
    private var support: RecognitionLanguages?
    private var testTask: Task<Void, Never>?
    private var wakeTask: Task<Void, Never>?
    private var locationTask: Task<Void, Never>?
    private var bag: Set<AnyCancellable> = []

    init(session: SessionController) {
        self.session = session
        let current = session.settings.settings
        saved = current.server
        savedElevenLabs = current.elevenLabs
        host = current.server.host
        port = String(current.server.port)
        secure = current.server.secure
        token = current.server.token
        mode = current.server.mode
        gatewayKey = current.server.gatewayKey
        camera = current.camera
        speech = current.speech
        languages = SpeechLanguages.options(support: nil, selected: current.speech.languageTag)
        elevenLabsKey = current.elevenLabs.apiKey

        // What the pages read live: redraw when it changes. Only the session fields Settings shows,
        // so the glasses' video and the transcript do not redraw the pages.
        session.$state
            .map(SessionFields.init)
            .removeDuplicates()
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &bag)
        session.glasses.$info
            .removeDuplicates()
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &bag)
        session.settings.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &bag)
        session.permissions.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &bag)

        refreshLanguages()
        refreshBackground()
    }

    /// The parts of `SessionState` Settings shows.
    private struct SessionFields: Equatable {
        let connection: ConnectionState
        let serverKind: ServerKind?
        let source: FrameSourceType
        let frameStatus: FrameSourceStatus
        let speechAvailable: Bool

        init(_ state: SessionState) {
            connection = state.connection
            serverKind = state.serverKind
            source = state.source
            frameStatus = state.frameStatus
            speechAvailable = state.speechAvailable
        }
    }

    private var store: SettingsStore { session.settings }
    private var permissions: Permissions { session.permissions }

    // MARK: Live

    var connection: ConnectionState { session.state.connection }

    /// The server the connection reached; Auto mode shows which one it found.
    var serverType: ServerType? {
        switch session.state.serverKind {
        case .channel?: return .channel
        case .gateway?: return .gateway
        case .unknown?, nil: return nil
        }
    }

    /// Status of the active source.
    var cameraStatus: FrameSourceStatus { session.state.frameStatus }
    /// Phone camera or glasses (PARITY H12); not saved.
    var source: FrameSourceType { session.state.source }
    /// Registration and the paired glasses (PARITY J7, H8).
    var glasses: GlassesInfo { session.glasses.info }
    /// The phone has a recognizer for the language (iOS: per language).
    var speechAvailable: Bool { session.state.speechAvailable }
    var secretsUnreadable: Bool { store.settings.secretsUnreadable }
    /// A key is saved: ElevenLabs reads replies, and the voice picker shows.
    var elevenLabsEnabled: Bool { store.settings.elevenLabs.enabled }
    var elevenLabsVoiceId: String { store.settings.elevenLabs.voiceId }
    /// Where the phone is goes with each message. Saved at once.
    var location: LocationSettings { store.settings.location }
    var locationGranted: Bool { permissions.isGranted(.location) }
    var notificationsAllowed: Bool { permissions.notificationsAllowed }
    /// The Apple voice picked for English replies; nil: the best British male voice.
    var systemVoiceId: String? { store.systemVoiceId }

    /// The picked voice, if it is still on the phone.
    var systemVoice: AVSpeechSynthesisVoice? {
        systemVoiceId.flatMap { AVSpeechSynthesisVoice(identifier: $0) }
    }

    /// Back from the Settings app or the App Store: notification and location access, the voices
    /// and Google Maps may have changed (Android `refreshBackground`).
    func refreshBackground() {
        permissions.refreshNotifications()
        if locationGranted { locationDenied = nil }
        if notificationsAllowed { notificationsDenied = false }
        googleMapsInstalled = URL(string: "comgooglemaps://").map { UIApplication.shared.canOpenURL($0) } ?? false
        britishVoices = SpeechOutput.britishMaleVoices()
    }

    // MARK: - Camera source and glasses (PARITY H12, J7)

    /// The segmented picker. The glasses need Bluetooth first.
    func onSourceSelected(_ type: FrameSourceType) {
        if type == .phone {
            session.selectFrameSource(type)
            return
        }
        Task {
            if await ensureBluetooth() { session.selectFrameSource(type) }
        }
    }

    /// Opens Meta AI to register Noxi Vision (PARITY H3). Offered whenever the app is not registered.
    func connectGlasses() {
        let registration = glasses.registration
        guard registration == .notRegistered || registration == .unavailable else { return }
        Task {
            if await ensureBluetooth() { session.glasses.startRegistration() }
        }
    }

    /// Opens Meta AI to remove Noxi Vision's registration (Meta AI keeps one app at a time).
    func disconnectGlasses() {
        if glasses.registration == .registered { session.glasses.startUnregistration() }
    }

    private func ensureBluetooth() async -> Bool {
        bluetoothDenied = Self.denial(await permissions.request(.bluetooth))
        return bluetoothDenied == nil
    }

    /// While dragging: snapped to the 0.5 s steps, not saved yet.
    func onFrameIntervalChange(_ ms: Int64) {
        var next = camera
        next.frameIntervalMs = Self.snap(ms, FrameConfig.frameIntervalStepMs)
        camera = next.coerced()
    }

    /// While dragging: snapped to steps of 5, not saved yet.
    func onJpegQualityChange(_ quality: Int) {
        var next = camera
        next.jpegQuality = Int(Self.snap(Int64(quality), Int64(FrameConfig.jpegQualityStep)))
        camera = next.coerced()
    }

    /// Drag ended: saves, and a running camera picks the values up at once.
    func saveCamera() {
        store.updateCamera(camera)
    }

    // MARK: - Voice (PARITY J5, J6, E9)

    /// Asks the recognizer again which languages it has (back on the screen, or opening the picker).
    func refreshLanguages() {
        guard !languagesLoading else { return }
        languagesLoading = true
        Task {
            support = SpeechToText.supportedLanguages()
            languagesLoading = false
            languages = SpeechLanguages.options(support: support, selected: speech.languageTag)
        }
    }

    /// Saved at once; the next listening session uses it.
    func onSpeechLanguageSelected(_ tag: String) {
        var next = speech
        next.languageTag = tag
        speech = next.coerced()
        languages = SpeechLanguages.options(support: support, selected: speech.languageTag)
        store.updateSpeech(speech)
    }

    /// "Hey Claude": on only once the microphone is allowed (rationale, then the system prompt).
    /// Saved at once; the session starts or stops listening for it.
    func onWakeWordChange(_ on: Bool) {
        guard wakeTask == nil else { return }
        wakeTask = Task {
            defer { wakeTask = nil }
            var denied: PermissionDenial?
            if on {
                let result = await permissions.request(.microphone)
                denied = Self.denial(result)
            }
            wakeMicDenied = denied
            guard denied == nil else { return }
            var next = speech
            next.wakeWord = on
            speech = next
            store.updateSpeech(next)
        }
    }

    /// "Hey Meta, start Noxi Vision" (ARCHITECTURE.md §6.6). Saved at once; the line to Meta AI opens
    /// or closes.
    func onHeyMetaChange(_ on: Bool) {
        var next = speech
        next.heyMeta = on
        speech = next
        store.updateSpeech(next)
    }

    /// iOS: the Apple voice for English replies; nil for the best one on the phone. Saved at once.
    func onSystemVoiceSelected(_ id: String?) {
        store.setSystemVoice(id)
    }

    /// While dragging: snapped to 0.5 s steps, not saved yet.
    func onPauseThresholdChange(_ ms: Int64) {
        var next = speech
        next.pauseThresholdMs = Self.snap(ms, SpeechSettings.pauseThresholdStepMs)
        speech = next.coerced()
    }

    func savePauseThreshold() {
        store.updateSpeech(speech)
    }

    func onElevenLabsKeyChange(_ value: String) {
        elevenLabsKey = value
        elevenLabsDirty = Self.trim(value) != savedElevenLabs.apiKey
    }

    /// Saves the key (in the Keychain); an empty field removes it.
    func saveElevenLabsKey() {
        var next = savedElevenLabs
        next.apiKey = Self.trim(elevenLabsKey)
        persistElevenLabs(next)
    }

    func removeElevenLabsKey() {
        var next = savedElevenLabs
        next.apiKey = ""
        persistElevenLabs(next)
    }

    /// Saved at once, with the saved key (not an unsaved edit in the field).
    func onElevenLabsVoiceSelected(_ id: String) {
        var next = savedElevenLabs
        next.voiceId = ElevenLabsVoices.byId(id).id
        persistElevenLabs(next)
    }

    private func persistElevenLabs(_ elevenLabs: ElevenLabsSettings) {
        savedElevenLabs = elevenLabs
        let field = elevenLabs.apiKey.isEmpty || !elevenLabsDirty ? elevenLabs.apiKey : elevenLabsKey
        elevenLabsKey = field
        elevenLabsDirty = Self.trim(field) != elevenLabs.apiKey
        elevenLabsKeyVisible = false
        store.updateElevenLabs(elevenLabs)
    }

    // MARK: - Location and directions (ARCHITECTURE.md §6.7)

    /// Sharing the location with Claude: on only once the location is allowed (rationale, then the
    /// system prompt). Saved at once; the next message uses it.
    func onShareLocationChange(_ on: Bool) {
        guard locationTask == nil else { return }
        locationTask = Task {
            defer { locationTask = nil }
            if on {
                let allowed = await ensureLocation()
                if !allowed { return }
            }
            var next = store.settings.location
            next.shareWithClaude = on
            store.updateLocation(next)
        }
    }

    /// The access row, while sharing is on and the location not allowed: asks again.
    func requestLocationAccess() {
        guard locationTask == nil else { return }
        locationTask = Task {
            defer { locationTask = nil }
            _ = await ensureLocation()
        }
    }

    private func ensureLocation() async -> Bool {
        let denied = Self.denial(await permissions.request(.location))
        locationDenied = denied
        // Asked here, so a Connect tap doesn't ask again.
        if !store.settings.location.permissionAsked {
            var next = store.settings.location
            next.permissionAsked = true
            store.updateLocation(next)
        }
        return denied == nil
    }

    /// iOS: the Notifications row while they are off. Asks (rationale, then the system prompt);
    /// iOS shows its prompt only once, so a refusal points to app settings.
    func requestNotifications() {
        Task {
            let result = await permissions.request(.notifications)
            permissions.refreshNotifications()
            notificationsDenied = result != .granted
        }
    }

    func openAppSettings() {
        permissions.openAppSettings()
    }

    // MARK: - Assistant (ARCHITECTURE.md §6.8)

    var contactsGranted: Bool { permissions.isGranted(.contacts) }
    /// iOS will not ask again: only the Settings app can allow it.
    var contactsBlocked: Bool { permissions.isDeniedForGood(.contacts) }

    /// Tools allowed for good, by name.
    var alwaysAllowed: [String] { store.settings.assistant.alwaysAllowed.sorted() }

    /// The Contacts row: rationale, then the system prompt; refused for good, the Settings app.
    func requestContacts() {
        if contactsBlocked {
            openAppSettings()
            return
        }
        Task {
            _ = await permissions.request(.contacts)
            objectWillChange.send()
        }
    }

    /// Its confirmation asks again.
    func forgetAlwaysAllowed(_ tool: String) {
        var next = store.settings.assistant
        next.alwaysAllowed.remove(tool)
        store.updateAssistant(next)
    }

    /// What the user asked Claude to remember, oldest first.
    var memory: [String] { store.settings.assistant.memory }

    /// Claude is told without it from the next `hello` on.
    func forgetNote(_ note: String) {
        var next = store.settings.assistant
        guard let index = next.memory.firstIndex(of: note) else { return }
        next.memory.remove(at: index)
        store.updateAssistant(next)
    }

    /// The phone's key id (Keychain), read off the main thread.
    func refreshDeviceId() {
        guard deviceId == nil else { return }
        Task {
            let id = await Task.detached(priority: .utility) { DeviceKey.shared.deviceId }.value
            deviceId = id
            deviceIdLoaded = true
        }
    }

    // MARK: - Server (PARITY J1–J3, J10)

    func onHostChange(_ value: String) {
        edit {
            host = value
            hostError = nil
        }
    }

    func onPortChange(_ value: String) {
        edit {
            port = String(Self.digits(value).prefix(5))
            portError = nil
        }
    }

    /// HTTPS on or off. The port follows when it was the other one's default (18790 and 443).
    func onSecureChange(_ on: Bool) {
        edit {
            let plain = String(ServerSettings.defaultPort)
            let tls = String(ServerSettings.defaultSecurePort)
            if on, port == plain {
                port = tls
            } else if !on, port == tls {
                port = plain
            }
            secure = on
            portError = nil
        }
    }

    func onTokenChange(_ value: String) {
        edit {
            token = value
            tokenError = nil
        }
    }

    func onModeChange(_ value: ConnectionMode) {
        edit {
            mode = value
            tokenError = nil
        }
    }

    func onGatewayKeyChange(_ value: String) {
        edit { gatewayKey = value }
    }

    /// Saves the server (token optional). Restarts an active or rejected connection.
    func save() {
        guard let server = validate(requireToken: false) else { return }
        persist(server)
        session.reconnectIfActive()
    }

    /// Saves if needed, then connects (the Channel mode needs a token; Auto finds out on Connect).
    func connect() {
        guard let server = validate(requireToken: mode == .channel) else { return }
        if dirty { persist(server) }
        session.connect()
    }

    func disconnect() {
        session.disconnect()
    }

    /// Runs `/health` + a token or key check against the values in the form, saved or not.
    func testConnection() {
        guard let server = validate(requireToken: mode == .channel) else { return }
        testTask?.cancel()
        test = .running
        testTask = Task {
            let result = await ServerRequests.testConnection(server.toEndpoint())
            if Task.isCancelled { return }
            test = .done(result)
        }
    }

    private func persist(_ server: ServerSettings) {
        store.updateServer(server)
        saved = ServerSettings(
            host: Self.trim(server.host),
            port: server.port,
            token: Self.trim(server.token),
            mode: server.mode,
            gatewayKey: Self.trim(server.gatewayKey),
            secure: server.secure
        )
        dirty = isDirty()
    }

    /// Any edit of the form: the last test no longer applies.
    private func edit(_ change: () -> Void) {
        testTask?.cancel()
        testTask = nil
        change()
        test = .idle
        dirty = isDirty()
    }

    private func isDirty() -> Bool {
        let parsed = HostInput.parse(host)
        let parsedPort = parsed.port ?? Self.defaultPort(parsed) ?? Int(port)
        let parsedSecure = parsed.secure ?? secure
        return parsed.host != saved.host || parsedPort != saved.port || parsedSecure != saved.secure ||
            Self.trim(token) != saved.token || mode != saved.mode || Self.trim(gatewayKey) != saved.gatewayKey
    }

    /// Normalizes the form (a pasted URL fills host and port, and its scheme sets HTTPS) and returns
    /// the settings, or nil with the errors shown.
    private func validate(requireToken: Bool) -> ServerSettings? {
        let parsed = HostInput.parse(host)
        let parsedSecure = parsed.secure ?? secure
        let portText = (parsed.port ?? Self.defaultPort(parsed)).map { String($0) } ?? port
        let portNumber = Int(portText)
        let trimmedToken = Self.trim(token)

        let newHostError: FieldError?
        if Self.isBlank(parsed.host) {
            newHostError = .required
        } else if !EndpointUrls.isValidHost(parsed.host) {
            newHostError = .invalid
        } else {
            newHostError = nil
        }
        let newPortError: FieldError?
        if Self.isBlank(portText) {
            newPortError = .required
        } else if let portNumber, ServerSettings.portRange.contains(portNumber) {
            newPortError = nil
        } else {
            newPortError = .invalid
        }
        let newTokenError: FieldError? = requireToken && trimmedToken.isEmpty ? .required : nil

        host = parsed.host
        port = portText
        secure = parsedSecure
        hostError = newHostError
        portError = newPortError
        tokenError = newTokenError
        guard newHostError == nil, newPortError == nil, newTokenError == nil, let portNumber else { return nil }
        return ServerSettings(
            host: parsed.host,
            port: portNumber,
            token: trimmedToken,
            mode: mode,
            gatewayKey: Self.trim(gatewayKey),
            secure: parsedSecure
        )
    }

    // MARK: - Helpers

    /// A pasted `https://` or `wss://` address without a port means 443; other schemes keep the port field.
    private static func defaultPort(_ parsed: HostInput.Parsed) -> Int? {
        parsed.secure == true ? ServerSettings.defaultSecurePort : nil
    }

    private static func denial(_ result: PermissionResult) -> PermissionDenial? {
        switch result {
        case .granted: return nil
        case .denied: return PermissionDenial(permanently: false)
        case .deniedPermanently: return PermissionDenial(permanently: true)
        }
    }

    /// Kotlin `Math.round(value / step) * step`.
    private static func snap(_ value: Int64, _ step: Int64) -> Int64 {
        Int64((Double(value) / Double(step)).rounded()) * step
    }

    /// The decimal digits typed, in any script, as ASCII (Kotlin `filter(Char::isDigit)`, then a
    /// form `Int` reads).
    private static func digits(_ text: String) -> String {
        var result = ""
        for scalar in text.unicodeScalars where scalar.properties.generalCategory == .decimalNumber {
            if let value = scalar.properties.numericValue { result += String(Int(value)) }
        }
        return result
    }

    private static func trim(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func isBlank(_ text: String) -> Bool {
        trim(text).isEmpty
    }
}
