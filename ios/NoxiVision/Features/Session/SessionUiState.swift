import Foundation
import NoxiCore

/// Why Claude cannot see right now, shown in the middle of the screen when connected (Android
/// `CameraNotice`, PARITY C7, C8).
enum CameraNotice: Equatable {
    /// Camera access is missing; [permanently]: only the Settings app can grant it.
    case accessNeeded(permanently: Bool)
    /// [action]: what the notice offers, if anything (the glasses can be retried or registered).
    case unavailable(FrameError, action: NoticeAction?)
}

enum NoticeAction: Equatable {
    /// Start the glasses again (PARITY H11).
    case retry
    /// Register the glasses in Settings.
    case openSettings
}

/// Resting between conversations (ARCHITECTURE.md §6.6): what the caption says.
enum WakeHint: Equatable {
    /// "Hey Claude": the wake word is listening.
    case listening
    /// The mic is needed to answer a call ("Hey Claude" or "Hey Meta").
    case micNeeded
    /// "Hey Meta, start Noxi Vision" can call the app.
    case heyMeta
    /// The glasses can't call now (not connected): the mic button starts a conversation.
    case tap
}

/// What the session screen shows, derived from `SessionState` (Android `SessionUiState` and
/// `SessionViewModel.toUiState`).
struct SessionUiState {
    var connection: ConnectionState = .idle
    var turn: TurnState = .disconnected
    var banner: SessionBanner?
    var configured = false
    var host: String?
    var transcript: [TranscriptEntry] = []
    var thinking: String?
    var awaitingReply = false
    var mainButton: ShutterAction = .setup
    /// Show the live camera behind the UI (otherwise the ground).
    var showCameraPreview = false
    /// Show the glasses' video behind the UI instead.
    var showGlassesPreview = false
    var source: FrameSourceType = .phone
    var frameStatus: FrameSourceStatus = .disconnected
    var cameraNotice: CameraNotice?
    /// Words heard so far while listening (PARITY E5); nil otherwise.
    var liveTranscript: String?
    /// False when the phone has no speech recognizer: the shutter shows the mic as off.
    var micAvailable = true
    /// The mode wheel's modes, in order (PARITY I2, I5).
    var modes: [NoxiCore.VisionMode] = []
    var activeMode: NoxiCore.VisionMode = BuiltInModes.general
    /// A code the camera read, offered to send or copy (PARITY D4).
    var codeToast: CodeToast?
    /// The code banner's Send works: connected and not waiting for a reply.
    var canSendCode = false
    /// Goes up with every code read; the screen buzzes on each.
    var codesRead = 0
    /// Wake mode between conversations; nil otherwise.
    var wakeHint: WakeHint?
}

extension SessionUiState {
    init(_ state: SessionState) {
        let connection = state.connection
        // Idle, or stopped on a setting (token, gateway key, wrong server): Connect starts again.
        let disconnected = !connection.isActive
        let frameStatus = state.frameStatus
        let glasses = state.source == .glasses
        let connected = connection == .connected

        self.init()
        self.connection = connection
        turn = state.turn
        banner = state.banner
        configured = state.configured
        host = state.host
        transcript = state.transcript
        thinking = state.thinking
        awaitingReply = state.awaitingReply
        mainButton = Self.mainButton(state, disconnected: disconnected)
        showCameraPreview = !glasses && state.cameraAccess == .granted
        showGlassesPreview = glasses
        source = state.source
        self.frameStatus = frameStatus
        // While not connected the middle of the screen shows the connection instead.
        if !connected {
            cameraNotice = nil
        } else if glasses {
            if case .error(let error) = frameStatus { cameraNotice = Self.glassesNotice(error) }
        } else if state.cameraAccess != .granted {
            cameraNotice = .accessNeeded(permanently: state.cameraAccess == .deniedPermanently)
        } else if case .error(let error) = frameStatus {
            cameraNotice = .unavailable(error, action: nil)
        }
        // iOS shows the words once there are some (PARITY E5).
        liveTranscript = state.listening && !state.partial.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? state.partial : nil
        micAvailable = state.speechAvailable
        modes = state.modes.visible
        activeMode = state.modes.active
        codeToast = state.codeToast
        canSendCode = connected && !state.awaitingReply
        codesRead = state.codesRead
        if !state.wakeMode || !connected || state.conversation {
            wakeHint = nil
        } else if state.micAccess != .granted {
            wakeHint = .micNeeded
        } else if state.heyClaude && state.wakeWord == .listening {
            wakeHint = .listening
        } else if state.heyMetaReady {
            wakeHint = .heyMeta
        } else if !state.heyClaude {
            wakeHint = .tap
        }
    }

    private static func mainButton(_ state: SessionState, disconnected: Bool) -> ShutterAction {
        if !state.configured && disconnected { return .setup }
        if disconnected { return .connect }
        if case .connecting = state.connection { return .connecting }
        if case .reconnecting = state.connection { return .retry }
        if state.listening { return .listening }
        if state.awaitingReply { return .cancel }
        if state.speaking { return .speaking }
        return .talk
    }

    /// Unregistered glasses are fixed in Settings; any other glasses problem can be retried.
    private static func glassesNotice(_ error: FrameError) -> CameraNotice {
        .unavailable(error, action: error == .glassesNotRegistered ? .openSettings : .retry)
    }
}
