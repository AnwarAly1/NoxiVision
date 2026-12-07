import NoxiCore

/// The assistant's words (Android `feature/session` `confirm_*`, `feature/settings`
/// `settings_assistant_*`), with the iPhone's facts: no access to other apps' messages, iOS asking
/// before each call, the user sending each text from Messages.
enum AssistantStrings {
    // MARK: Confirmation

    /// The sheet's and the notification's title: "Call Sara Alaoui?", "Send this text?", "Send message?".
    static func title(_ confirmation: Confirmation) -> String {
        switch confirmation.kind {
        case .call: return "Call \(confirmation.recipient ?? "")?"
        case .text: return confirmation.app == Assistant.whatsApp ? "Send this message?" : "Send this text?"
        case .screen: return "Press “\(confirmation.fields.first?.value ?? "")”?"
        case .reply: return "Reply on \(confirmation.app)?"
        default: return "\(confirmation.action)?"
        }
    }

    static let call = "Call"
    static let callPhone = "Phone call"
    static let send = "Send"
    static let sendText = "Send as a text"
    static let press = "Press"
    static let allow = "Allow"
    static let always = "Always allow"
    static let cancel = "Cancel"
    static let voice = "Say yes or no, or tap."
    static func voiceAlternate(_ alternate: String) -> String { "Say “phone” or “\(alternate)”, or no, or tap." }
    static let alwaysFooter = "Always allow stops asking for this tool. Settings, Assistant asks again."
    static let reminderTitle = "Reminder"

    // MARK: Settings

    static let section = "Assistant"
    static let summary = "Calls, texts, reminders"
    static let phone = "On this phone"
    static let phoneHelp = "Claude can look people up, call, text, set reminders, play music from your library in the Music app, open well-known apps, and take photos with your glasses into Photos. Before it calls or texts anyone, the iPhone shows and reads you exactly what goes out, and waits for your yes, said aloud or tapped; iOS then asks once more before a call, and you send each text from Messages. Each access is asked the first time it is needed; you can give it here ahead."
    static let contacts = "Contacts"
    static let reminders = "Reminders"
    static let remindersOn = "Reminders arrive as notifications"
    static let remindersOff = "Needs notifications"
    static let messages = "Messages"
    static let messagesAccess = "Notification access"
    static let messagesUnavailable = "Not on iPhone"
    static let messagesHelp = "iOS lets no app read other apps' notifications, so on iPhone Claude cannot read or answer your WhatsApp, Instagram or other messages. The Android app can."
    static let alwaysAllowed = "Always allowed"
    static let alwaysNone = "Nothing yet"
    static func alwaysForget(_ name: String) -> String { "Ask again for \(name)" }
    static let memory = "Memory"
    static let memoryNone = "Nothing yet"
    static func memoryForget(_ note: String) -> String { "Forget “\(note)”" }
    static let memoryHelp = "What you asked Claude to remember, such as the app you play music in. Claude is given these at the start of every session. Say “remember that…” or “forget that…”, or remove a note here."
    static let alwaysHelp = "Tools that only read, such as searching your email, can be allowed for good from their confirmation. Anything that sends, creates or changes always asks."
    static let accounts = "Email and calendar"
    static let connectors = "Gmail and Google Calendar"
    static let connectorsShort = "Connected on claude.ai, under Settings, Connectors"
    static let openConnectors = "Open claude.ai"
    static let accountsHelp = "Claude uses the connectors of the Claude account the server runs with. Connect Gmail and Google Calendar there; sending an email or an invite always asks you first."
    static let device = "This phone"
    static let key = "Phone key"
    static let keyNone = "Unavailable"
    static let deviceHelp = "Every request this iPhone makes is signed with a key kept in its Secure Enclave. A server that takes only paired phones pairs this one at its first connection while pairing is open (noxivision.sh pair); noxivision.sh devices lists it by these digits. Deleting the app makes a new key."
    static let allowed = "Allowed"
    static let notAllowed = "Not allowed"
    static let openSettings = "Open Settings"

    // MARK: Connection

    static let causeNotPaired = "This phone isn't paired with the server. Run noxivision.sh pair there."
    static let testNotPaired = "The server takes only paired phones, and this one isn't paired. Run noxivision.sh pair on the server, then test again."
}
