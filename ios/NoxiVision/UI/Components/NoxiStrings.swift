import Foundation

/// The design system's copy, verbatim from the Android app (`core/ui/src/main/res/values/strings.xml`,
/// and the lines of `feature/session` and `feature/settings` its components show). English only
/// (DESIGN.md §13). Sentence case; a label ends without a period.
enum NoxiStrings {
    static let brandName = "Noxi Vision"

    // MARK: Connection status (PARITY A6, A10)

    static let statusIdle = "Disconnected"
    static let statusConnecting = "Connecting…"
    static let statusConnected = "Connected"
    static func statusReconnectingIn(_ seconds: Int) -> String { "Reconnecting in \(seconds) s" }
    static let statusReconnectingNow = "Reconnecting…"
    static let statusTokenRejected = "Token rejected"
    static let statusKeyRejected = "Gateway key rejected"
    static let statusWrongServer = "Wrong server"

    static let causeTimeout = "No answer from the server (timeout)"
    static let causeRefused = "Connection refused. Is the server running?"
    static let causeDNS = "Host name not found"
    static let causeNoRoute = "Network unreachable"
    static let causeUnreachable = "Server unreachable"
    static func causeHTTP(_ code: Int) -> String { "Server error (HTTP \(code))" }
    static let causeHandshake = "The server did not confirm the connection"
    static let causeDropped = "Connection lost"
    static let causeToken = "The server rejected the channel token"
    static let causeKey = "The Gateway rejected the gateway key"
    static let causeWrongServerGateway = "The Gateway server answers here, and the mode is Channel"
    static let causeWrongServerChannel = "The channel server answers here, and the mode is Gateway"
    static let causeWrongServerOther = "This address isn't a Noxi Vision server"

    // MARK: Session state, in the status capsule (PARITY L2)

    static let turnDisconnected = "Disconnected"
    static let turnReady = "Ready"
    static let turnListening = "Listening"
    static let turnThinking = "Thinking"
    static let turnSpeaking = "Speaking"

    // MARK: Frame source status (PARITY C8)

    static let frameDisconnected = "Disconnected"
    static let frameConnecting = "Connecting…"
    static let frameConnected = "Connected"
    static func frameError(_ reason: String) -> String { "Error: \(reason)" }
    static let frameErrorNoCamera = "no back camera found"
    static let frameErrorInUse = "another app is using the camera"
    static let frameErrorDisabled = "the camera is disabled on this device"
    static let frameErrorDoNotDisturb = "Do Not Disturb is blocking the camera"
    static let frameErrorOther = "the camera could not start"
    // Glasses (iOS RayBanManager wording, PARITY H10). Shown after "Error: " or "Claude can't see: ".
    static let frameErrorGlassesNotRegistered = "the glasses are not registered with Meta AI. Open Settings and tap Connect glasses via Meta AI"
    static let frameErrorGlassesNotFound = "glasses not found. Power them on and open the hinges"
    static let frameErrorGlassesDisconnected = "glasses disconnected. Check Bluetooth"
    static let frameErrorGlassesPermission = "glasses camera access denied. Allow it in the Meta AI app"
    static let frameErrorGlassesHinges = "open the glasses hinges to stream"
    static let frameErrorGlassesHot = "glasses overheating. Streaming paused"
    static let frameErrorGlassesBattery = "the glasses battery is too low to stream"
    static let frameErrorGlassesTimeout = "connection to the glasses timed out"
    static let frameErrorGlassesStream = "the glasses video failed"
    static let frameErrorGlassesUpdate = "the glasses need an update in the Meta AI app"
    static let frameErrorGlassesMetaAI = "the Meta AI app is not installed"
    /// iOS: Bluetooth, where Android says Nearby devices.
    static let frameErrorGlassesBluetooth = "Bluetooth access is off for Noxi Vision"
    static let frameErrorGlassesSDK = "the glasses SDK failed"

    // MARK: Actions

    static let actionDismiss = "Dismiss"
    static let actionContinue = "Continue"
    static let actionNotNow = "Not now"
    static let actionBack = "Back"

    // MARK: The launch splash (shown in capitals)

    static let splashWaking = "Waking up"
    static let splashGlasses = "Pairing glasses"
    static func splashLinking(_ name: String) -> String { "Linking \(name)" }
    static let splashClaudeCode = "Claude Code"
    static let splashClaude = "Claude"
    static let splashReady = "Ready"
    static let splashSkip = "Skip"

    // MARK: The session's chrome (feature/session strings.xml)

    static let sessionStatusNotSetUp = "Not set up"
    static let sessionActionOpenSettings = "Open settings"
    static let sessionActionConnect = "Connect"
    static let sessionActionRetryNow = "Retry now"
    static let sessionMainConnecting = "Connecting"
    static let sessionMainCancel = "Stop waiting for the reply"
    static let sessionMainTalk = "Talk to Claude. Hold to talk until you let go"
    static let sessionMainMicUnavailable = "Voice input is not available"
    static let sessionMainListening = "Stop listening"
    static let sessionMainSpeaking = "Stop the reply and talk"
    static func sessionModePill(_ name: String) -> String { "\(name) mode" }
    static let sessionWelcomeTitle = "Connect to your computer"
    static let sessionWelcomeBody = "Noxi Vision talks to the channel server running next to Claude Code on your computer. Enter its address and channel token in Settings."

    // MARK: Settings' footer (feature/settings strings.xml)

    static func aboutVersion(_ version: String) -> String { "Version \(version)" }
    static let aboutNotice = "Not made or endorsed by Meta, Anthropic or ElevenLabs. Based on VisionClaude by MR Dula Solutions (MIT licence)."
}
