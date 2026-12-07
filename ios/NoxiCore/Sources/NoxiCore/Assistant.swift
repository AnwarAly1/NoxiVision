import Foundation

// The assistant (ARCHITECTURE.md §6.8): Claude acts for the user (email, calendar, calls, texts,
// reminders, media), and anything that reaches other people is confirmed on the phone first, by voice
// or by a tap. Port of Android core/model Assistant.kt; iOS has no access to other apps' messages.

/// One line of what a confirmation is about: "To", "sara@example.com".
public struct ConfirmField: Equatable, Hashable, Sendable {
    public var name: String
    public var value: String

    public init(_ name: String, _ value: String) {
        self.name = name
        self.value = value
    }
}

/// What a confirmation is about, for its icon, its title and the words read out.
public enum ConfirmKind: String, CaseIterable, Hashable, Sendable {
    case call = "CALL"
    case text = "TEXT"
    case reply = "REPLY"
    case email = "EMAIL"
    case calendar = "CALENDAR"
    case other = "OTHER"
}

public enum ConfirmAnswer: String, CaseIterable, Hashable, Sendable {
    case allow = "ALLOW"
    /// Allow, and from now on without asking (offered only for tools that read: `Confirmation.offerAlways`).
    case always = "ALWAYS"
    case deny = "DENY"
}

/// Something the user says yes or no to before it runs: Claude Code asking whether a tool may run
/// (`.prompt`: sending an email, creating an invite), relayed by the channel server (PROTOCOL.md §1.8),
/// or a phone action that reaches someone (`.phone`: a call, a text).
public struct Confirmation: Equatable, Hashable, Sendable {
    public enum Origin: String, Hashable, Sendable {
        case prompt = "PROMPT"
        case phone = "PHONE"
    }

    public var id: String
    public var origin: Origin
    public var kind: ConfirmKind
    /// Who acts: "Gmail", "Google Calendar", "Phone".
    public var app: String
    /// What it does, in words: "Send message", "Call", "Send text".
    public var action: String
    public var fields: [ConfirmField]
    /// Claude Code's tool name ("mcp__claude_ai_Gmail__send_message"), or the phone action's ("call").
    public var tool: String
    /// Claude Code's description of the call, when it gave one.
    public var description: String?
    /// The phone's clock when the confirmation counts as "no".
    public var expiresAtMs: Int64

    public init(
        id: String,
        origin: Origin,
        kind: ConfirmKind,
        app: String,
        action: String,
        fields: [ConfirmField],
        tool: String,
        description: String? = nil,
        expiresAtMs: Int64
    ) {
        self.id = id
        self.origin = origin
        self.kind = kind
        self.app = app
        self.action = action
        self.fields = fields
        self.tool = tool
        self.description = description
        self.expiresAtMs = expiresAtMs
    }

    /// "Always allow" is offered only for a prompt whose tool reads (searching mail, listing events).
    public var offerAlways: Bool { origin == .prompt && Assistant.isReadOnlyTool(tool) }

    /// Who it reaches, for the words read out: the To field.
    public var recipient: String? { fields.first { $0.name.lowercased() == "to" }?.value }
}

/// Claude Code's permission prompt, as the channel server relays it (PROTOCOL.md §1.8 `confirm`).
public struct ConfirmPrompt: Equatable, Hashable, Sendable {
    public var id: String
    public var tool: String
    public var app: String
    public var action: String
    public var description: String?
    public var fields: [ConfirmField]
    public var timeoutMs: Int64

    public init(id: String, tool: String, app: String, action: String, description: String?, fields: [ConfirmField], timeoutMs: Int64) {
        self.id = id
        self.tool = tool
        self.app = app
        self.action = action
        self.description = description
        self.fields = fields
        self.timeoutMs = timeoutMs
    }
}

public enum Assistant {
    /// How long a phone action waits for the user's answer; the server waits 30 s more (assistant.ts).
    public static let confirmTimeoutMs: Int64 = 120_000

    /// The phone tools (channel/assistant.ts `PHONE_TOOLS`).
    public static let findContact = "find_contact"
    public static let call = "call"
    public static let sendText = "send_text"
    public static let setReminder = "set_reminder"
    public static let media = "media"

    /// What the iPhone offers (the `hello` frame). Android also reads and answers other apps' messages.
    public static let iosActions = [findContact, call, sendText, setReminder, media]

    /// Verbs of tools that only read, so "Always allow" may skip their prompt. Anything else always asks.
    static let readVerbs: Set<String> = ["get", "list", "search", "read", "find", "fetch", "query", "lookup", "view", "show", "check", "count"]

    /// True when the tool's own name starts with a verb that reads: `mcp__claude_ai_Gmail__search_threads`.
    public static func isReadOnlyTool(_ tool: String) -> Bool {
        let own = tool.components(separatedBy: "__").last ?? tool
        let first = words(own).split(separator: " ").first.map { String($0).lowercased() } ?? ""
        return readVerbs.contains(first)
    }

    /// `send_message` and `sendMessage` both read "Send message" (as channel/assistant.ts `words`).
    public static func words(_ identifier: String) -> String {
        let spaced = identifier
            .replacingOccurrences(of: "([a-z0-9])([A-Z])", with: "$1 $2", options: .regularExpression)
            .replacingOccurrences(of: "[_\\-.]+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
            .lowercased()
        guard let first = spaced.first else { return spaced }
        return first.uppercased() + spaced.dropFirst()
    }

    /// Who a tool belongs to and what it does, as channel/assistant.ts `describeTool` says it.
    public static func describeTool(_ tool: String) -> (app: String, action: String) {
        guard tool.hasPrefix("mcp__") else {
            let action = words(tool)
            return ("Claude Code", action.isEmpty ? tool : action)
        }
        let rest = String(tool.dropFirst("mcp__".count))
        let server: String
        let own: String
        if let range = rest.range(of: "__") {
            server = String(rest[..<range.lowerBound])
            own = String(rest[range.upperBound...])
        } else {
            server = rest
            own = ""
        }
        let app: String
        if server == "noxivision" {
            app = "Noxi Vision"
        } else {
            let name = (server.hasPrefix("claude_ai_") ? String(server.dropFirst("claude_ai_".count)) : server)
                .replacingOccurrences(of: "_", with: " ")
                .trimmingCharacters(in: .whitespaces)
            app = name.isEmpty ? server : name
        }
        let action = words(own)
        return (app, action.isEmpty ? "Use a tool" : action)
    }

    /// The kind of a relayed prompt, from its app.
    public static func kindOf(_ app: String) -> ConfirmKind {
        let name = app.lowercased()
        if name.contains("calendar") { return .calendar }
        if name.contains("mail") || name.contains("outlook") { return .email }
        return .other
    }

    public static func confirmationFor(_ prompt: ConfirmPrompt, nowMs: Int64) -> Confirmation {
        let description = prompt.description.flatMap { Kt.isBlank($0) ? nil : $0 }
        return Confirmation(
            id: prompt.id,
            origin: .prompt,
            kind: kindOf(prompt.app),
            app: prompt.app,
            action: prompt.action,
            fields: prompt.fields,
            tool: prompt.tool,
            description: description,
            expiresAtMs: nowMs + prompt.timeoutMs
        )
    }

    // MARK: What is read out

    /// The longest a value is read out; the screen shows it all.
    static let spokenValue = 220
    static let spokenFields = 4

    /// Asked again, once, when the answer was not a clear yes or no.
    public static let spokenAskAgain = "I beg your pardon, sir. Yes or no?"

    /// The confirmation read aloud, in the butler's manner the replies have.
    public static func spokenPrompt(_ c: Confirmation) -> String {
        let to = c.recipient.map(clipSpoken)
        let message = c.fields.first { $0.name.lowercased() == "message" }.map { clipSpoken($0.value) }
        switch c.kind {
        case .call:
            return "Shall I call \(to ?? "them"), sir?"
        case .text:
            return "A text to \(to ?? "them"): \"\(message ?? "")\". Shall I send it, sir?"
        case .reply:
            return "A reply on \(c.app) to \(to ?? "them"): \"\(message ?? "")\". Shall I send it, sir?"
        default:
            let details = c.fields.prefix(spokenFields).map { "\($0.name): \(clipSpoken($0.value))." }.joined(separator: " ")
            return ["\(c.app) would like to \(c.action.lowercased()).", details, "Shall I allow it, sir?"]
                .filter { !Kt.isBlank($0) }
                .joined(separator: " ")
        }
    }

    static func clipSpoken(_ value: String) -> String {
        let flat = value.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        let units = Array(flat.utf16)
        guard units.count > spokenValue else { return flat }
        let head = String(decoding: units.prefix(spokenValue), as: UTF16.self)
        let cut = head.range(of: " ", options: .backwards).map { String(head[..<$0.lowerBound]) } ?? head
        return cut + "…"
    }
}

/// The user's spoken answer to a confirmation. A "no" anywhere wins, so "yes, no, wait" cancels; then
/// "always"; then a "yes". Anything else is not understood (nil), and the question is asked again.
public enum VoiceAnswer {
    /// Includes words that change the request ("instead", "but", "later"): the user wants something
    /// else, so this one is cancelled and they say what they want next.
    static let no: Set<String> = [
        "no", "nope", "nah", "don't", "dont", "cancel", "stop", "wait", "never", "negative", "not",
        "instead", "but", "change", "actually", "later", "rather", "except",
        "non", "annule", "annuler", "arrête", "arrete", "attends", "nein", "nicht", "abbrechen",
        "não", "nao", "cancela", "cancelar", "annulla", "لا", "لأ", "بلاش", "lla",
    ]
    static let noPhrases = ["hold on", "never mind", "no way", "pas maintenant", "laisse tomber"]
    static let always: Set<String> = ["always", "toujours", "siempre", "immer", "sempre", "دائما", "ديما", "dima"]
    static let alwaysPhrases = ["every time", "from now on"]
    static let yes: Set<String> = [
        "yes", "yeah", "yep", "yup", "yea", "sure", "ok", "okay", "okey", "alright", "confirm", "confirmed",
        "affirmative", "absolutely", "definitely", "certainly", "correct", "proceed", "allow",
        "approve", "approved", "send", "call", "reply",
        "oui", "ouais", "vas-y", "envoie", "envoyer", "appelle", "si", "sí", "claro", "vale", "dale",
        "ja", "genau", "sim", "certo", "نعم", "ايه", "إيه", "أجل", "واخا", "wakha", "iyeh",
    ]
    static let yesPhrases = ["go ahead", "do it", "send it", "d'accord", "bien sûr", "of course"]

    public static func parse(_ heard: String) -> ConfirmAnswer? {
        let text = normalize(heard)
        if text.isEmpty { return nil }
        let words = Set(text.split(separator: " ").map(String.init))
        let padded = " \(text) "
        func has(_ set: Set<String>, _ phrases: [String]) -> Bool {
            !words.isDisjoint(with: set) || phrases.contains { padded.contains(" \($0) ") }
        }
        if has(no, noPhrases) { return .deny }
        if has(always, alwaysPhrases) { return .always }
        if has(yes, yesPhrases) { return .allow }
        return nil
    }

    /// Lowercase, curly apostrophes made straight, and anything but letters, digits, `'` and `-` made a space.
    static func normalize(_ text: String) -> String {
        text.precomposedStringWithCanonicalMapping
            .lowercased()
            .replacingOccurrences(of: "’", with: "'")
            .replacingOccurrences(of: "[^\\p{L}\\p{N}'\\-]+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }
}

// MARK: - Phone actions

public enum MediaCommand: String, CaseIterable, Hashable, Sendable {
    case play
    case pause
    case next
    case previous
}

/// What Claude asked the phone to do (PROTOCOL.md §1.8 `action`), with its arguments checked.
public enum PhoneAction: Equatable, Hashable, Sendable {
    case findContact(query: String)
    /// `to` is a contact's name or a number.
    case call(to: String)
    case sendText(to: String, message: String)
    /// `atMs`: when, on the phone's clock.
    case setReminder(text: String, atMs: Int64)
    case media(MediaCommand)

    /// The action, or why it cannot run (the text goes back to Claude).
    public enum Parsed: Equatable, Hashable, Sendable {
        case ok(PhoneAction)
        case invalid(String)
    }

    /// The longest reminder ahead: a year.
    static let maxReminderMinutes: Int64 = 366 * 24 * 60

    public static func parse(_ name: String, _ args: [String: String], nowMs: Int64, timeZone: TimeZone) -> Parsed {
        func arg(_ key: String) -> String? {
            guard let value = args[key].map(Kt.trim), !value.isEmpty else { return nil }
            return value
        }
        func missing(_ key: String) -> Parsed { .invalid("missing '\(key)'") }
        switch name {
        case Assistant.findContact:
            return arg("query").map { .ok(.findContact(query: $0)) } ?? missing("query")
        case Assistant.call:
            return arg("to").map { .ok(.call(to: $0)) } ?? missing("to")
        case Assistant.sendText:
            guard let to = arg("to") else { return missing("to") }
            guard let message = arg("message") else { return missing("message") }
            return .ok(.sendText(to: to, message: message))
        case Assistant.setReminder:
            guard let text = arg("text") else { return missing("text") }
            switch reminderTime(inMinutes: arg("in_minutes"), at: arg("at"), nowMs: nowMs, timeZone: timeZone) {
            case .success(let atMs): return .ok(.setReminder(text: text, atMs: atMs))
            case .failure(let reason): return .invalid(reason.text)
            }
        case Assistant.media:
            let command = arg("command")?.lowercased()
            return MediaCommand.allCases.first { $0.rawValue == command }.map { .ok(.media($0)) }
                ?? .invalid("'command' is one of play, pause, next, previous")
        default:
            return .invalid("this phone has no '\(name)' action")
        }
    }

    struct Reason: Error {
        let text: String
    }

    /// `in_minutes`, or `at` as "HH:MM" (the next one) or "YYYY-MM-DDTHH:MM", in the phone's time zone.
    static func reminderTime(inMinutes: String?, at: String?, nowMs: Int64, timeZone: TimeZone) -> Result<Int64, Reason> {
        if let inMinutes {
            guard let minutes = Double(inMinutes) else { return .failure(Reason(text: "'in_minutes' is not a number")) }
            guard minutes >= 1, minutes <= Double(maxReminderMinutes) else {
                return .failure(Reason(text: "'in_minutes' must be from 1 to \(maxReminderMinutes)"))
            }
            return .success((nowMs + Int64(minutes * 60) * 1_000) / 1_000 * 1_000)
        }
        guard let at else { return .failure(Reason(text: "give 'in_minutes' or 'at'")) }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let now = Date(timeIntervalSince1970: TimeInterval(nowMs) / 1_000)
        let invalid = Reason(text: "'at' is \"HH:MM\" or \"YYYY-MM-DDTHH:MM\"")
        let time: Date
        if at.contains("T") || at.count > 8 {
            let parts = at.replacingOccurrences(of: " ", with: "T").split(separator: "T").map(String.init)
            guard parts.count == 2 else { return .failure(invalid) }
            let date = parts[0].split(separator: "-").compactMap { Int($0) }
            let clock = parts[1].split(separator: ":").prefix(3).compactMap { Int($0) }
            guard date.count == 3, clock.count >= 2, validClock(clock),
                  let made = calendar.date(from: DateComponents(year: date[0], month: date[1], day: date[2], hour: clock[0], minute: clock[1], second: clock.count > 2 ? clock[2] : 0)),
                  calendar.component(.day, from: made) == date[2]
            else { return .failure(invalid) }
            time = made
        } else {
            let clock = at.split(separator: ":", omittingEmptySubsequences: false).compactMap { Int($0) }
            guard clock.count == 2 || clock.count == 3, validClock(clock) else { return .failure(invalid) }
            var day = calendar.dateComponents([.year, .month, .day], from: now)
            day.hour = clock[0]
            day.minute = clock[1]
            day.second = clock.count > 2 ? clock[2] : 0
            guard let today = calendar.date(from: day) else { return .failure(invalid) }
            if today > now {
                time = today
            } else {
                guard let tomorrow = calendar.date(byAdding: .day, value: 1, to: calendar.startOfDay(for: now)) else { return .failure(invalid) }
                var next = calendar.dateComponents([.year, .month, .day], from: tomorrow)
                next.hour = day.hour
                next.minute = day.minute
                next.second = day.second
                guard let made = calendar.date(from: next) else { return .failure(invalid) }
                time = made
            }
        }
        let atMs = Int64((time.timeIntervalSince1970 * 1_000).rounded()) / 1_000 * 1_000
        if atMs <= nowMs { return .failure(Reason(text: "that time has passed")) }
        if atMs > nowMs + maxReminderMinutes * 60_000 { return .failure(Reason(text: "that is more than a year away")) }
        return .success(atMs)
    }

    private static func validClock(_ clock: [Int]) -> Bool {
        (0...23).contains(clock[0]) && (0...59).contains(clock[1]) && (clock.count < 3 || (0...59).contains(clock[2]))
    }

    /// "Mon 8 Dec at 09:00", or "today at 17:30", "tomorrow at 07:00".
    public static func describe(atMs: Int64, nowMs: Int64, timeZone: TimeZone) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let at = Date(timeIntervalSince1970: TimeInterval(atMs) / 1_000)
        let now = Date(timeIntervalSince1970: TimeInterval(nowMs) / 1_000)
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: now), to: calendar.startOfDay(for: at)).day
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = timeZone
        let day: String
        switch days {
        case 0: day = "today"
        case 1: day = "tomorrow"
        default:
            formatter.dateFormat = "EEE d MMM"
            day = formatter.string(from: at)
        }
        formatter.dateFormat = "HH:mm"
        return "\(day) at \(formatter.string(from: at))"
    }
}

/// A phone number as dialled: digits with an optional leading `+`, and the usual separators.
public enum PhoneNumbers {
    /// The digits to dial, or nil when `text` is not a number (then it is a contact's name).
    public static func dialable(_ text: String) -> String? {
        let digits = Kt.trim(text).replacingOccurrences(of: "[\\s\\-.()/]", with: "", options: .regularExpression)
        return digits.range(of: "^\\+?[0-9]{3,15}$", options: .regularExpression) != nil ? digits : nil
    }
}

public struct ContactPhone: Equatable, Hashable, Sendable {
    public var number: String
    public var label: String

    public init(_ number: String, _ label: String) {
        self.number = number
        self.label = label
    }
}

public struct Contact: Equatable, Hashable, Sendable {
    public var name: String
    public var phones: [ContactPhone]
    public var emails: [String]

    public init(name: String, phones: [ContactPhone], emails: [String]) {
        self.name = name
        self.phones = phones
        self.emails = emails
    }

    /// The number to call or text: the mobile one, or the first.
    public var bestPhone: ContactPhone? { phones.first { $0.label == "mobile" } ?? phones.first }

    /// One line for Claude: "Sara Alaoui: mobile +212 600 000000; sara@example.com".
    public func line() -> String {
        let details = phones.map { "\($0.label) \($0.number)" } + emails
        return details.isEmpty ? name : name + ": " + details.joined(separator: "; ")
    }
}

/// What came of a phone action: `text` goes back to Claude as the tool's result.
public struct ActionOutcome: Equatable, Hashable, Sendable {
    public var ok: Bool
    public var text: String

    public init(_ ok: Bool, _ text: String) {
        self.ok = ok
        self.text = text
    }
}

// MARK: - This phone's key (channel/devices.ts)

/// What the phone signs, byte for byte the same as the server's `signedText` (channel/devices.ts).
public enum DeviceSignature {
    static let version = "noxivision-device-v1"

    public static func text(deviceId: String, timeMs: Int64, method: String, path: String) -> String {
        "\(version)\n\(deviceId)\n\(timeMs)\n\(method.uppercased())\n\(path)"
    }

    /// The first 32 hex digits of SHA-256 over the public key (DER SubjectPublicKeyInfo).
    public static func deviceId(spki: Data) -> String {
        String(Sha256.digest(spki).map { String(format: "%02x", $0) }.joined().prefix(32))
    }

    /// The signed request's headers (PROTOCOL.md §1.9). `withKey`: the WebSocket upgrade, which also
    /// carries the public key and the phone's name, so a server that is pairing can add it.
    public static func headers(
        deviceId: String,
        publicKey: Data,
        name: String,
        timeMs: Int64,
        signature: Data,
        withKey: Bool
    ) -> [String: String] {
        var headers = [
            "X-Noxi-Device": deviceId,
            "X-Noxi-Time": String(timeMs),
            "X-Noxi-Signature": signature.base64EncodedString(),
        ]
        if withKey {
            headers["X-Noxi-Key"] = publicKey.base64EncodedString()
            if let ascii = asciiName(name) { headers["X-Noxi-Name"] = ascii }
        }
        return headers
    }

    /// A header value must be plain ASCII; the server cleans the name again.
    static func asciiName(_ name: String) -> String? {
        let kept = String(String.UnicodeScalarView(name.unicodeScalars.filter { $0.value >= 0x20 && $0.value <= 0x7e }))
        let trimmed = String(kept.trimmingCharacters(in: .whitespaces).prefix(60))
        return trimmed.isEmpty ? nil : trimmed
    }
}

// MARK: - Settings

/// The assistant, in Settings.
public struct AssistantSettings: Equatable, Hashable, Codable, Sendable {
    /// Tools that read, answered "Always allow": their prompts are allowed without asking.
    public var alwaysAllowed: Set<String>

    public init(alwaysAllowed: Set<String> = []) {
        self.alwaysAllowed = alwaysAllowed
    }
}
