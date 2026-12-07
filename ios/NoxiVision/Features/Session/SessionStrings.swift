import Foundation

/// The session screen's copy (Android `feature/session` `res/values/strings.xml`), verbatim, except
/// where the Android text names Android: those lines say what iOS does instead (marked "iOS").
/// The strings the UI kit shares are in `NoxiStrings`.
enum SessionStrings {
    static let openSettings = "Settings"

    static func server(_ host: String) -> String { "Server \(host)" }

    static let actionSend = "Send"

    static let inputPlaceholder = "Message…"
    static let roleYou = "You"
    static let roleClaude = "Claude"
    static let notSent = "Not sent"
    static let withImage = "Sent with a camera frame"
    static func toolsUsed(_ names: String) -> String { "Tools used: \(names)" }

    static let cameraOffTitle = "Claude can't see"
    static let cameraOffBody = "Allow the camera so Claude sees what your phone sees. Messages work without it."
    static let cameraOffBodySettings = "Camera access is off for Noxi Vision. Turn it on in app settings so Claude sees what your phone sees."
    static let cameraAllow = "Allow camera"
    static func cameraUnavailable(_ reason: String) -> String { "Claude can't see: \(reason)." }

    static let sourcePhone = "Phone"
    static let sourceGlasses = "Glasses"
    static let sourceUsePhone = "use the phone camera"
    static let sourceUseGlasses = "use the glasses"

    // Banners.
    static let bannerSetup = "Set the computer address in Settings, and the channel token if you use the channel server."
    static let bannerToken = "Token rejected. Copy the channel token from the dashboard on your computer."
    static let bannerGatewayKey = "The Gateway rejected the gateway key. Check it in Settings."
    static let bannerWrongServerGateway = "The Gateway server runs at this address, but the connection mode is Channel. Choose Auto or Gateway in Settings."
    static let bannerWrongServerChannel = "The channel server runs at this address, but the connection mode is Gateway. Choose Auto or Channel in Settings."
    static let bannerWrongServerOther = "Something answers at this address, but it isn't a Noxi Vision server. Check the address and port in Settings."

    /// Plurals `session_banner_rate_limited`.
    static func bannerRateLimited(_ seconds: Int) -> String {
        seconds == 1
            ? "Too many messages for the Gateway. You can send again in \(seconds) second."
            : "Too many messages for the Gateway. You can send again in \(seconds) seconds."
    }

    static let bannerRateLimitOver = "You can send again."
    static func bannerGatewayError(_ code: Int) -> String { "The Gateway couldn't answer (HTTP \(code))." }
    static func bannerGatewayErrorMessage(_ code: Int, _ message: String) -> String { "The Gateway couldn't answer (HTTP \(code)): \(message)" }
    static let bannerGatewayInvalid = "The Gateway sent an answer Noxi Vision can't read."
    static let bannerGatewayUnreachable = "The message didn't reach the Gateway. Check that the computer is on and the server is running."
    static let bannerNotSent = "Not connected. The message was not sent."
    static let bannerReplyTimeout = "No reply after 2 minutes. You can send another message; a late reply still shows up."
    static let bannerMicDenied = "Microphone access was denied, so Claude can't hear you. You can still type."
    static let bannerMicDeniedSettings = "Microphone access is off for Noxi Vision. Turn it on in app settings to talk to Claude. You can still type."
    static let bannerSpeechUnavailable = "This phone has no speech recognition service, so voice input is off. You can still type."
    static func bannerSpeechError(_ reason: String) -> String { "Mic: \(reason)" }
    /// iOS: the voices are added in iOS Settings, not Android's text-to-speech settings.
    static func bannerVoiceFallback(_ language: String) -> String {
        "The phone's voice can't speak \(language), so replies are read in English. Add the voice in iOS Settings, Accessibility, Spoken Content, Voices."
    }

    static let bannerElevenLabsKey = "ElevenLabs rejected the API key, so the phone's voice read the reply. Check the key in Settings."
    static func bannerElevenLabsFailed(_ code: Int) -> String { "ElevenLabs failed (HTTP \(code)), so the phone's voice read the reply." }
    static let bannerElevenLabsNoAnswer = "ElevenLabs did not answer, so the phone's voice read the reply."
    /// iOS: Apple Maps is always there, so this means neither maps app would open.
    static let bannerMapsUnavailable = "Claude found directions, but no maps app would open them."
    /// iOS: in the background only a notification can start them.
    static let bannerDirectionsBlocked = "Claude found directions while Noxi Vision was in the background, and notifications are off, so nothing could start them. Allow notifications for Noxi Vision in Settings."
    /// iOS: the system voices, not Android's text-to-speech settings.
    static let bannerNoVoice = "No voice could read the reply aloud. Check the voices in iOS Settings, Accessibility, Spoken Content."
    static let bannerWakeWordUnavailable = "“Hey Claude” can't listen on this phone. The mic button still works."
    /// iOS: the permission is Bluetooth, not Nearby devices.
    static let bannerBluetoothDenied = "The glasses need Bluetooth access to connect."
    static let bannerBluetoothDeniedSettings = "Bluetooth access is off for Noxi Vision. Turn it on in app settings to use the glasses."

    static let wakeTitle = "Say “Hey Claude”"
    static let wakeBody = "Only the phone listens, for its name. A chime tells you it's listening. The camera starts when you call, and stops when the conversation is over."
    static let wakeMicTitle = "Talking needs the microphone"
    static let wakeMicBody = "Tap the mic button to allow it."
    static let heyMetaTitle = "Say “Hey Meta, start Noxi Vision”"
    static let heyMetaBody = "Your glasses call Noxi Vision; the phone's mic stays off until then. A chime tells you it's listening. The camera starts when you call, and stops when the conversation is over."
    static let restTitle = "Tap the mic to talk"
    static let restBody = "The camera starts when you talk, and stops when the conversation is over. With your glasses connected, “Hey Meta, start Noxi Vision” calls it too."

    static let sttNoSpeech = "nothing was heard."
    static let sttNoPermission = "microphone access is off."
    static let sttAudio = "the microphone could not record. Another app may be using it."
    static let sttNetwork = "speech recognition needs the internet for this language."
    static let sttBusy = "speech recognition is busy. Try again."
    static let sttLanguage = "speech recognition can't use the chosen language. Pick another one or download it in Settings."
    static let sttServer = "the speech recognition service failed. Try again."
    static let sttOther = "listening stopped unexpectedly. Try again."

    static let bannerActionAllow = "Allow"
    static let bannerActionTryAgain = "Try again"
    static let bannerActionAppSettings = "Open app settings"

    static let codeCopy = "Copy code"
    static let codeCopied = "Copied"
    static let codeSend = "Send code to Claude"
    static let codeDismiss = "Close"

    static let type = "Type a message"
    static let captionOpen = "Open the conversation"
    static let captionListening = "Listening"
    static func captionYou(_ question: String) -> String { "You · \(question)" }
    static let captionThinking = "Thinking"
    static let conversationTitle = "Conversation"
    static let newConversation = "New conversation"
    static let conversationClose = "Close"
    static let conversationEmpty = "Ask about anything you point at"
}
