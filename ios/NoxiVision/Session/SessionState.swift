import Foundation
import NoxiCore

/** Something the user should know or act on, shown as a banner (Android `SessionBanner`, PARITY B10). */
enum SessionBanner: Equatable {
    /** Host or token missing. */
    case setupNeeded
    /** HTTP 401 on connect (PARITY A9). */
    case tokenRejected
    /** The Gateway refused the gateway key (PARITY K5). */
    case gatewayKeyRejected
    /** The connection mode asks for one server and `found` answers (nil: not a Noxi Vision server). */
    case wrongServer(found: ServerType?)
    /** A message could not be sent because there is no confirmed connection. */
    case notSent
    /** The Gateway's rate limit: nothing can be sent before `untilMs`. */
    case rateLimited(untilMs: Int64)
    /** The Gateway answered with HTTP `code` and its `error` text (nil code: not a chat response). */
    case gatewayError(code: Int?, message: String?)
    /** The Gateway did not reach Claude's message in time, or never got it. */
    case gatewayUnreachable
    /** No reply within 120 s; input is unlocked (PARITY B6). */
    case replyTimeout
    /** Microphone or speech recognition refused at the mic tap (PARITY E8). */
    case micDenied(permanently: Bool)
    /** No speech recognizer for the language: the mic is off, typing still works (PARITY E7). */
    case speechUnavailable
    /** Listening ended with an error (PARITY E7). */
    case speechError(SttError)
    /** The phone has no voice for `languageTag`, so replies are read in English (PARITY F6). */
    case systemVoiceFallback(languageTag: String)
    /** ElevenLabs failed with HTTP `httpCode` (or no answer); the phone's voice spoke instead (PARITY F5). */
    case elevenLabsFailed(httpCode: Int?)
    /** No voice could read the reply aloud. */
    case noVoice
    /** Bluetooth refused, so the glasses can't be used. */
    case bluetoothDenied(permanently: Bool)
    /** "Hey Claude" is on but cannot listen (no on-device recognizer, or the mic did not open). */
    case wakeWordUnavailable
    /** Claude found directions, but no maps app would start. */
    case mapsUnavailable
    /** Claude found directions with the app in the background and notifications off. */
    case directionsBlocked

    var isVoiceProblem: Bool {
        switch self {
        case .speechError, .micDenied, .speechUnavailable: return true
        default: return false
        }
    }

    var isSettingsProblem: Bool {
        switch self {
        case .tokenRejected, .gatewayKeyRejected, .wrongServer: return true
        default: return false
        }
    }
}

enum SendOutcome {
    /** Accepted: the message is in the transcript and on its way. */
    case sent
    /** Blank text; nothing happens. */
    case empty
    /** Still waiting for the reply to the previous message (PARITY B6). */
    case busy
    case notConnected
    /** The Gateway asked to wait (429); the draft is kept. */
    case rateLimited
}

/** A code the camera read in a mode other than QR Scanner, offered to copy or send (PARITY D4). */
struct CodeToast: Equatable {
    let code: DetectedCode
    var copied = false
}

/** A permission (camera, microphone) as far as the session knows it (PARITY C7, E8). */
enum PermissionAccess: Equatable {
    case granted
    /** Not granted and not asked yet. */
    case notRequested
    case denied
    /** iOS will not ask again; only the Settings app can grant it. */
    case deniedPermanently
}

/** What the session screen shows (Android `SessionState`). */
struct SessionState {
    var configured = false
    var connection: ConnectionState = .idle
    var turn: TurnState = .disconnected
    var banner: SessionBanner?
    /** Host of the current or last connection attempt. */
    var host: String?
    /** What `/health` reported for the current connection (PARITY A5). */
    var serverKind: ServerKind?
    var transcript: [TranscriptEntry] = []
    /** A message was sent and no reply has arrived yet. */
    var awaitingReply = false
    /** Latest `thinking` text from the server, until the next reply (PARITY B5). */
    var thinking: String?
    var cameraAccess: PermissionAccess = .notRequested
    /** Where frames come from (PARITY H12); not saved. */
    var source: FrameSourceType = .phone
    /** Status of the active frame source (PARITY C8). */
    var frameStatus: FrameSourceStatus = .disconnected
    var micAccess: PermissionAccess = .notRequested
    /** The phone has a speech recognizer for the language (PARITY E7). */
    var speechAvailable = true
    /** The mic is open (PARITY E1). */
    var listening = false
    /** Listening while the mic button is held: only the release ends the utterance. */
    var holdToTalk = false
    /** Words heard so far in this utterance (PARITY E5). */
    var partial = ""
    /** A reply is being read aloud. */
    var speaking = false
    /** Vision modes and the active one (PARITY I1–I5). */
    var modes = ModesState()
    /** The code banner (PARITY D4). */
    var codeToast: CodeToast?
    /** Codes read so far; each new one buzzes (PARITY D2). */
    var codesRead = 0
    /** The Gateway's rate limit: no message before this time. */
    var sendBlockedUntilMs: Int64?
    /**
     * Resting (wake mode, ARCHITECTURE.md §6.6): "Hey Claude", or "Hey Meta" with registered glasses,
     * starts each conversation; the camera runs only during one, and the mic only when asked.
     */
    var wakeMode = false
    /** "Hey Claude" is on in Settings: the phone's mic listens for it between conversations. */
    var heyClaude = false
    /** "Hey Meta, start Noxi Vision" can call the app now (Meta AI's line is open). */
    var heyMetaReady = false
    var wakeWord: WakeWordState = .off
    /** Wake mode: from the wake phrase (or a tap, or a typed message) until the session goes quiet. */
    var conversation = false
    /** The id of the confirmation read aloud whose spoken answer the mic waits for (ARCHITECTURE.md §6.8). */
    var voiceConfirm: String?
}
