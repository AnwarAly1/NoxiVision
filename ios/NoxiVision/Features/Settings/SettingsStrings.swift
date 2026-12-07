import Foundation

/// Settings' copy (Android `feature/settings` `res/values/strings.xml`), verbatim, except where the
/// Android text names Android, Google Play or what iOS does not have: those lines say what iOS does
/// instead (marked "iOS"). Android-only rows (Background, battery, local network, "Appear on top",
/// simulated glasses, Kokoro voices) have no strings here.
enum SettingsStrings {
    static let title = "Settings"
    static let back = "Back"

    static let connect = "Connect"
    static let disconnect = "Disconnect"

    static let sectionServer = "Server"

    static let sectionCamera = "Camera"
    static let cameraPhone = "Phone camera"
    static let cameraInterval = "Frame interval"
    static func cameraIntervalValue(_ seconds: Double) -> String { String(format: "%.1f s", seconds) }
    static let cameraQuality = "JPEG quality"
    static func cameraQualityValue(_ quality: Int) -> String { "\(quality) %" }
    static let cameraGlasses = "Glasses camera"
    static let sourcePhone = "Phone"
    static let sourceGlasses = "Glasses"
    static let cameraHelp = "The active camera keeps one picture per interval, and the latest goes to Claude with each message. A shorter interval or a higher quality uses more battery and data. The glasses also take over the microphone."

    static let sectionGlasses = "Glasses"
    static let glassesNoDevice = "No glasses"
    static func glassesStream(_ status: String) -> String { "Stream: \(status)" }
    static let glassesPaired = "Paired"
    static let glassesRegistration = "Registration"
    static let glassesRegistered = "Registered"
    static let glassesNotRegistered = "Not registered"
    static let glassesRegistering = "Registering…"
    static let glassesUnregistering = "Removing…"
    static let glassesConnect = "Connect glasses via Meta AI"
    static let glassesDisconnect = "Remove from Meta AI"
    static let glassesSetup = "Setup instructions"
    static let glassesFooterDefault = "Pair your Meta glasses in the Meta AI app to use their camera and microphone"
    static let glassesFooterRegister = "Tap 'Connect glasses via Meta AI' to register. Meta AI opens and asks you to approve Noxi Vision."
    static let glassesFooterNotStreaming = "Registered, but the stream isn't running. Make sure the glasses are on, with the hinges open, and that Developer Mode is on in Meta AI."
    static let glassesFooterUnavailable = "Meta AI reports no glasses ready to register. Pair them in Meta AI and turn them on, then tap 'Connect glasses via Meta AI' (see Setup instructions)."
    static let glassesProblemMetaAI = "Meta AI isn't installed. Install it, pair your glasses there, then connect again."
    static let glassesProblemUnauthorized = "Meta AI didn't allow Noxi Vision. Turn on Developer Mode in Meta AI (see Setup instructions), then connect again."
    static let glassesProblemFailed = "Registration didn't finish. Try connecting again."
    static let glassesGetMetaAI = "Get Meta AI"
    /// iOS: the glasses need Bluetooth, not Nearby devices.
    static let glassesBluetoothDenied = "The glasses need Bluetooth access"
    static let glassesBluetoothDeniedSettings = "Bluetooth is off for Noxi Vision. Turn it on in app settings to use the glasses."
    static let openAppSettings = "Open app settings"

    static let sectionVoice = "Voice"
    /// iOS: Apple's recognizer answers per language, so it is the language that has none.
    static let speechUnavailable = "Speech recognition isn't available on this phone for this language, so voice input is off. Typing still works."
    static let speechLanguage = "Speech language"
    static let speechLanguageHelp = "You speak in this language, and the phone's voice reads replies in it. Modes and prompts stay in English."
    static let languageInstalled = "On the phone, works offline"
    static let languagePending = "Downloading for offline use…"
    /// iOS: there is no API to start the download; iOS Settings does it.
    static let languageDownloadable = "Can be downloaded in iOS Settings to work offline"
    static let languageOnline = "Online only"
    static let languageUnsupported = "Not supported by this phone's speech recognition"
    static let languageChecking = "Checking the phone's languages…"
    static let pause = "Pause before sending"
    static let wakeWord = "“Hey Claude”"
    /// iOS: "Hey Claude" listens while the app is open, or in the background during a session; not
    /// after the app is closed. It needs Apple's on-device recognizer.
    static let wakeWordHelp = "“Hey Meta, start Noxi Vision”: Meta AI on your glasses hears it, then a chime tells you Noxi Vision is listening, through the glasses' mic. Until then the phone's mic and the camera stay off. Needs your glasses registered.\n\n“Hey Claude”: the phone's mic listens for its name between conversations, which uses much more battery. Say “Claude” the English way, like “klawd”. It listens while the app is open, and in the background while a session runs; not after you close the app. It needs Apple's on-device speech recognition for your language."
    static let heyMeta = "“Hey Meta, start Noxi Vision”"
    static let heyMetaShort = "Your glasses call it. The phone's mic stays off until then"
    static let wakeWordMicDenied = "“Hey Claude” needs the microphone to listen for its name"
    static let wakeWordMicDeniedSettings = "The microphone is off for Noxi Vision. Turn it on in app settings to use “Hey Claude”."
    static func pauseValue(_ seconds: Double) -> String { String(format: "%.1f s", seconds) }
    static let phoneVoice = "Phone voice"
    /// iOS: the voice is one of Apple's British male voices.
    static let phoneVoiceHelp = "Reads English replies, on this phone and offline, when no ElevenLabs key is saved or ElevenLabs can't be reached. Replies in other languages use the phone's own voice for that language."
    /// iOS: better voices are a download in iOS Settings.
    static let phoneVoiceDownloadHint = "For a more natural voice, download an Enhanced or Premium British voice in iOS Settings, Accessibility, Spoken Content, Voices, English. It shows here once it is on the phone."
    static let phoneVoiceAutomatic = "Best available"
    static let voiceQualityPremium = "Premium"
    static let voiceQualityEnhanced = "Enhanced"
    static let voiceQualityDefault = "Default"
    static let voiceHelp = "How long Noxi Vision waits after you stop speaking before it sends your words. Lower values feel snappier. Hold the mic button to talk until you let go."
    static let voiceServerNote = "When the channel server has its own ElevenLabs key, its replies arrive with audio in the server's voice, and the settings here don't change it. They apply to replies without audio."

    static let elevenLabsKey = "ElevenLabs key"
    static let elevenLabsKeyShow = "Show key"
    static let elevenLabsKeyHide = "Hide key"
    static let elevenLabsKeyPaste = "Paste key"
    static let elevenLabsRemove = "Remove key"
    static let elevenLabsVoiceTitle = "ElevenLabs voice"
    static let elevenLabsHelp = "Add an ElevenLabs API key to read replies in natural voices, in whatever language Claude answers. The key is stored encrypted on this phone and sent only to ElevenLabs."

    static let host = "Address"
    static let hostPlaceholder = "192.168.x.x"
    static let port = "Port"
    static let secure = "HTTPS"
    static let secureShort = "On for an https:// address, such as a tunnel. Off for a computer on your Wi-Fi"
    static let token = "Token"
    static let tokenShow = "Show token"
    static let tokenHide = "Hide token"
    static let tokenPaste = "Paste token"
    static let modeAuto = "Auto"
    static let modeChannel = "Channel"
    static let modeGateway = "Gateway"
    static let modeAutoHelp = "Auto asks the server which one it is on every Connect: the channel server (your Claude Code session) or the Gateway server"
    static let modeChannelHelp = "Only the channel server, which runs inside your Claude Code session"
    static let modeGatewayHelp = "Only the Gateway server, which calls the Claude API itself. Replies are read by this phone."
    static let gatewayKey = "Gateway key"
    static let gatewayKeyPaste = "Paste gateway key"
    static let gatewayKeyShow = "Show gateway key"
    static let gatewayKeyHide = "Hide gateway key"
    static let gatewayKeyHelp = "Only if the Gateway sets GATEWAY_API_KEY in its .env file. Sent as X-Gateway-Key and stored encrypted on this phone."
    static let serverIsChannel = "Channel server"
    static let serverIsGateway = "Gateway server"

    static let sectionLocation = "Location"
    static let locationShare = "Share my location with Claude"
    static let locationShareShort = "Each message says where your phone is"
    static let locationHelp = "Claude gets the street, the coordinates and how precise they are, and your speed and heading when you move, so it can tell you what is around you and find the places you ask for. Your location goes only with your messages, to the Noxi Vision server and Claude."
    static let locationAccess = "Location access"
    static let locationAccessNeeded = "Needed to share where you are"
    static let locationAllowed = "Allowed"
    static let locationNotAllowed = "Not allowed"
    static let locationAllow = "Allow location"
    static let locationDenied = "Sharing your location needs location access"
    static let locationDeniedSettings = "Location is off for Noxi Vision. Turn it on in app settings to share where you are."
    static let sectionDirections = "Directions"
    /// iOS: Google Maps, or Apple Maps without it; a notification in the background.
    static let directionsHelp = "Ask Claude to take you somewhere, as in “Take me to the nearest petrol station”. Directions open in Google Maps, or Apple Maps when Google Maps isn't installed, and speak every turn. With Noxi Vision in the background, iOS lets the app open nothing: a notification starts the directions when you tap it."
    static let directionsMaps = "Maps app"
    static let directionsGoogleMaps = "Google Maps"
    static let directionsAppleMaps = "Apple Maps"
    /// iOS: Android's Background page had this row; here it is what starts directions from the background.
    static let notifications = "Notifications"
    static let notificationsOn = "On"
    static let notificationsOff = "Off"
    static let notificationsOnHelp = "Directions found in the background arrive as a notification"
    static let notificationsOffHelp = "Directions found in the background can't start until you come back"
    static let notificationsAllow = "Allow notifications"
    static let notificationsDenied = "Notifications are off for Noxi Vision. Turn them on in app settings to start directions from the background."
    static let summaryLocationShared = "Location shared"
    static let summaryLocationOff = "Location not shared"
    static let summaryLocationNeeded = "Location access needed"
    /// iOS: Apple Maps is always there.
    static let summaryMapsGoogle = "directions in Google Maps"
    static let summaryMapsApple = "directions in Apple Maps"

    static let tokenHelp = "The token is shown on the dashboard at http://localhost:18790 on your computer and in the server log. It is stored encrypted on this phone."
    /// iOS: the secrets are in the Keychain, which can lose them on a restore.
    static let secretsUnreadable = "A saved secret (the channel token or the ElevenLabs key) could not be decrypted. Enter it again."

    static let errorRequired = "Required"
    static let errorHostInvalid = "Enter an IP address or host name, without http://"
    static let errorPortInvalid = "Enter a port from 1 to 65535"

    static let save = "Save"
    static let saved = "Saved"
    static let test = "Test connection"
    static let testing = "Testing…"

    static func testOk(_ tts: String) -> String { "OK: channel server reached and token accepted. Server voice: \(tts)." }
    static let testTtsOn = "on"
    static let testTtsOff = "off"
    static let testTtsUnknown = "unknown"
    static let testToken = "The server rejected this token. Copy it from the dashboard on your computer."
    static func testUnreachable(_ reason: String) -> String {
        "Can't reach the server: \(reason). Check that the phone and the computer are on the same Wi-Fi and that the server is running."
    }

    static func testHttp(_ code: Int) -> String { "The server answered with HTTP \(code)" }
    static let testGatewayOk = "OK: Gateway server reached and the key accepted (or none is set)"
    static let testGatewayKey = "The Gateway rejected this key. Use the GATEWAY_API_KEY value from the server's .env file."
    static let testWrongGateway = "The Gateway server answers here, but the mode is Channel. Choose Auto or Gateway."
    static let testWrongChannel = "The channel server answers here, but the mode is Gateway. Choose Auto or Channel."
    static let testUnknown = "Something answered, but it is not a Noxi Vision server. Check the port."
    static let testNoHandshake = "The server is up but did not confirm the WebSocket connection"
    static let testInvalid = "That address is not valid"

    // Modes.
    static let sectionModes = "Modes"
    static func modesActive(_ name: String) -> String { "Active: \(name)" }
    static let modesCustom = "Custom"
    static let modesAdd = "Add custom mode"
    static let modesEdit = "Edit"
    static let modesDelete = "Delete"
    static func modesDeleted(_ name: String) -> String { "Deleted \(name)" }
    static let modesUndo = "Undo"
    static let modeEditorTitleNew = "New custom mode"
    static let modeEditorTitleEdit = "Edit custom mode"
    static let modeEditorCancel = "Cancel"
    static let modeEditorSave = "Save"
    static let modeEditorDelete = "Delete mode"
    static let modeEditorName = "Name"
    static let modeEditorNamePlaceholder = "e.g. Chef, Gardener, Tutor"
    static let modeEditorIcon = "Icon"
    static let modeEditorColor = "Color"
    static let modeEditorPrompt = "System prompt"
    static let modeEditorPromptHelp = "Instructions for Claude when this mode is active. Be specific about the expertise and response style you want."
    static let modeEditorActions = "Quick actions"
    static let modeEditorActionsPlaceholder = "What is this?, Check condition, Read label"
    static let modeEditorActionsHelp = "Suggested voice commands shown when this mode is selected. Separate them with commas."
    static let modeEditorUntitled = "Untitled mode"
    static let modeEditorNoPrompt = "No system prompt"

    /// VoiceOver names for `CustomModeChoices.colors`.
    static let modeColorNames: [String: String] = [
        "#E87B35": "Orange",
        "#EF4444": "Red",
        "#F59E0B": "Amber",
        "#EAB308": "Yellow",
        "#22C55E": "Green",
        "#06B6D4": "Cyan",
        "#3B82F6": "Blue",
        "#6366F1": "Indigo",
        "#A855F7": "Purple",
        "#EC4899": "Pink",
        "#F43F5E": "Rose",
        "#84CC16": "Lime",
    ]

    // Glasses setup (PARITY H13).
    static let glassesSetupTitle = "Glasses setup"
    static let glassesSetupHeading = "Meta glasses setup"
    static let glassesSetupSubheading = "Developer Mode configuration"
    static let glassesSetupVerification = "From 9 December 2026, Meta requires a verified developer organization (business or identity verification) and a designated test account for Developer Mode. Without them, Meta AI may refuse to register Noxi Vision."
    static let glassesSetupPrerequisites = "Prerequisites"
    static let glassesSetupPreGlasses = "Ray-Ban Meta, Ray-Ban Meta Optics, Meta Ray-Ban Display, Oakley Meta HSTN or Oakley Meta Vanguard glasses"
    static let glassesSetupPreMetaAI = "The Meta AI app (version 292 or later) on this phone, and glasses software version 130 or later"
    static let glassesSetupPrePaired = "Glasses paired and connected in the Meta AI app"
    /// iOS: the App Store.
    static let glassesSetupLinkMetaAI = "Get Meta AI on the App Store"
    static let glassesSetupStep1 = "Step 1: Pair your glasses"
    static let glassesSetupStepOpenMetaAI = "Open the Meta AI app on this phone"
    static let glassesSetupStepSignIn = "Sign in with your Meta account"
    static let glassesSetupStepPair = "Follow the pairing flow to connect your glasses over Bluetooth"
    static let glassesSetupStepUpdate = "Install the updates Meta AI offers for the app and the glasses"
    static let glassesSetupStep2 = "Step 2: Turn on Developer Mode"
    static let glassesSetupStepAppInfo = "In Meta AI, open Settings → App Info, then tap the App version number five times"
    static let glassesSetupStepDevMode = "Turn on Developer Mode, then tap Enable to confirm"
    static let glassesSetupStep3 = "Step 3: Connect in Noxi Vision"
    static let glassesSetupStepReturn = "Come back to Noxi Vision and open Settings"
    static let glassesSetupStepConnect = "Tap 'Connect glasses via Meta AI'. Meta AI opens: approve Noxi Vision there"
    /// iOS: Bluetooth, not Nearby devices.
    static let glassesSetupStepSource = "Back in Noxi Vision, pick Glasses as the camera source (here in Settings or in the bottom bar) and allow Bluetooth"
    static let glassesSetupStepCamera = "The first time, Meta AI asks to share the glasses camera with Noxi Vision: tap Allow"
    static let glassesSetupStepDone = "The glasses' camera feed appears in Noxi Vision, and their microphone hears you"
    static let glassesSetupTroubleshooting = "Troubleshooting"
    static let glassesSetupTroubleNotFound = "No glasses found: power them on, open the hinges and put them on"
    static let glassesSetupTroubleRefused = "Meta AI refuses Noxi Vision: check that Developer Mode is on (Step 2). Meta AI keeps one Developer Mode app at a time: remove others under Meta AI Settings → App connections → Developer mode apps"
    static let glassesSetupTroubleUpdate = "Update needed: open Meta AI and install the updates it offers"
    static let glassesSetupTroubleLost = "Connection lost: tap Try again, or switch to the phone and back. Restart the glasses if it keeps failing"
    static let glassesSetupLinkDocs = "Meta wearables developer docs"
    static let glassesSetupLinkForum = "Community forum"

    // The index.
    static let sectionSpeech = "Speech"
    static let sectionReplies = "Replies"
    static let serverType = "Server type"
    static let notSet = "Not set"
    static let optional = "Optional"
    static let cameraSource = "Source"
    static let cameraFrames = "Frames"
    /// iOS: it does not listen after the app is closed.
    static let wakeWordShort = "The phone listens for its name while a session runs. Uses more battery"
    static let modesBuiltIn = "Built-in"
    static let modesBuiltInHelp = "A mode switched off stays out of the mode wheel. Modes add expert context to every question."
    static let modesCustomTitle = "Your modes"
    static let modesCustomHelp = "Tap a mode to edit it, or swipe it left to delete it"
    static func summaryPair(_ first: String, _ second: String) -> String { "\(first) · \(second)" }
    static let summaryServerNone = "Not set up"
    static let summaryServerSecret = "A saved secret needs entering again"

    /// Plurals `settings_summary_modes`.
    static func summaryModes(_ active: String, _ count: Int) -> String {
        count == 1 ? "\(active) · \(count) mode in the wheel" : "\(active) · \(count) modes in the wheel"
    }

    static func summaryCamera(_ source: String, _ seconds: Double) -> String {
        "\(source) · a frame every \(String(format: "%.1f", seconds)) s"
    }

    static let summaryWakeOn = "“Hey Claude” on"
    static let summaryWakeOff = "“Hey Meta” off"
    static let summaryHeyMetaOn = "“Hey Meta” on"
    /// iOS: per language.
    static let summaryVoiceNone = "No speech recognition for this language"
}

/// Links shared by the glasses page and the setup screen (Android `GlassesLinks`; the iOS ones).
enum GlassesLinks {
    /// Meta AI on the App Store, as Meta's DAT docs link it (display-overview, Requirements).
    static let metaAIAppStore = "https://apps.apple.com/us/app/meta-ai-assistant-glasses/id1558240027"
    static let datDocs = "https://wearables.developer.meta.com/docs/develop/"
    /// The iOS SDK's discussions (project.yml's package), as Android links the Android SDK's.
    static let datForum = "https://github.com/meta/meta-wearables-dat-ios/discussions"
}
