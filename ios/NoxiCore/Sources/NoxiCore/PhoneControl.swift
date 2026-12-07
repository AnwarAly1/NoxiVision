import Foundation

// The assistant's hands on the phone (ARCHITECTURE.md §6.8): apps opened by name, the user's notes
// for Claude, and photos from the glasses into the photo library. Port of the pure parts of Android
// core/model PhoneControl.kt; the screen is Android's alone (an accessibility service), and iOS opens
// a few apps by their links.

// MARK: - Apps

/// An app on the phone, by the names the user and Claude give it.
public struct InstalledApp: Equatable, Hashable, Sendable {
    /// Its name under its icon ("WA Business").
    public var label: String
    /// Android's package name; on iPhone, the link that opens it.
    public var packageName: String
    /// The names people say for it, when they differ from `label` ("WhatsApp Business").
    public var aliases: [String]
    /// A music app play_music can use.
    public var music: Bool

    public init(_ label: String, _ packageName: String, aliases: [String] = [], music: Bool = false) {
        self.label = label
        self.packageName = packageName
        self.aliases = aliases
        self.music = music
    }
}

/// The app a name means: one, several equally (the user picks), or none.
public enum AppMatch: Equatable, Hashable, Sendable {
    case one(InstalledApp)
    case several([InstalledApp])
    case none
}

/// Matching a name to the phone's apps. Every word said must be in the app's name, so "WhatsApp
/// Business" is never "WhatsApp" and "YouTube Music" never "YouTube"; an app's other names count
/// (`KnownApps`), and "YT", "WA", "insta" are said for the full words.
public enum AppNames {
    /// "my gmail app", "Gmail", "g mail" all give "gmail".
    public static func key(_ name: String) -> String { words(name).joined() }

    /// The name's words, lowercased, without accents or "my … app", short forms written out.
    public static func words(_ name: String) -> [String] {
        name.decomposedStringWithCompatibilityMapping
            .replacingOccurrences(of: "\\p{M}+", with: "", options: .regularExpression)
            .lowercased()
            .replacingOccurrences(of: "[^\\p{L}\\p{N}]+", with: " ", options: .regularExpression)
            .split(separator: " ")
            .map(String.init)
            .filter { !fillers.contains($0) }
            .map { shortForms[$0] ?? $0 }
    }

    /// The app `spoken` means among `apps`. An app's own name counts a little more than its other
    /// names, and the fewer words it has beyond those said, the better. Two apps as good: `.several`.
    public static func match(_ spoken: String, _ apps: [InstalledApp]) -> AppMatch {
        let trimmed = Kt.trim(spoken)
        if let app = apps.first(where: { Kt.equalsIgnoreCase($0.packageName, trimmed) }) { return .one(app) }
        let said = words(spoken)
        if said.isEmpty { return .none }
        let scored: [(app: InstalledApp, score: Int)] = apps.compactMap { app in
            let names = [(app.label, 0)] + app.aliases.map { ($0, aliasPenalty) }
            let best = names.compactMap { name, penalty in score(said, words(name)).map { $0 - penalty } }.max()
            return best.map { (app, $0) }
        }
        guard let top = scored.map(\.score).max() else { return .none }
        var seen = Set<String>()
        let best = scored.filter { $0.score == top }.map(\.app).filter { seen.insert($0.packageName).inserted }
        if best.count == 1 { return .one(best[0]) }
        return .several(best.sorted { $0.label.utf16.lexicographicallyPrecedes($1.label.utf16) })
    }

    /// How well `name` is what was `said`, or nil when it is not.
    private static func score(_ said: [String], _ name: [String]) -> Int? {
        if name.isEmpty { return nil }
        if said.joined() == name.joined() { return exact }
        var unused = name
        var fuzzy = 0
        for word in said {
            var index = unused.firstIndex(of: word)
            if index == nil, length(word) >= minPrefix {
                index = unused.firstIndex { $0.utf16.starts(with: word.utf16) }
            }
            if index == nil, let close = unused.firstIndex(where: { close(word, $0) }) {
                index = close
                fuzzy += 1
            }
            guard let found = index else { return inside(said, name) }
            unused.remove(at: found)
        }
        return allSaid - extraWord * unused.count - fuzzyCost * fuzzy
    }

    /// The name is a part of what was said ("Maps" in "Maps directions"): weaker than any match of all.
    private static func inside(_ said: [String], _ name: [String]) -> Int? {
        name.allSatisfy { said.contains($0) } ? nameInside - extraWord * (said.count - name.count) : nil
    }

    /// A word misheard by a letter or two ("advanced" for "revanced").
    private static func close(_ a: String, _ b: String) -> Bool {
        let longest = max(length(a), length(b))
        if min(length(a), length(b)) < minFuzzy { return false }
        return editDistance(Array(a.utf16), Array(b.utf16)) <= (longest >= longWord ? 2 : 1)
    }

    private static func editDistance(_ a: [UInt16], _ b: [UInt16]) -> Int {
        var previous = Array(0...b.count)
        for i in stride(from: 1, through: a.count, by: 1) {
            var current = [Int](repeating: 0, count: b.count + 1)
            current[0] = i
            for j in stride(from: 1, through: b.count, by: 1) {
                let cost = a[i - 1] == b[j - 1] ? 0 : 1
                current[j] = min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.count]
    }

    /// Kotlin's `String.length`: UTF-16 units.
    private static func length(_ s: String) -> Int { s.utf16.count }

    static let fillers: Set<String> = ["my", "the", "app", "application", "appli", "open", "l"]
    static let shortForms: [String: String] = [
        "yt": "youtube", "wa": "whatsapp", "fb": "facebook", "ig": "instagram", "insta": "instagram",
        "msg": "messages", "msgs": "messages",
    ]
    static let exact = 100
    static let allSaid = 80
    static let nameInside = 40
    static let extraWord = 5
    static let fuzzyCost = 3
    static let aliasPenalty = 2
    static let minPrefix = 3
    static let minFuzzy = 5
    static let longWord = 7
}

/// The names people say for well-known apps whose icon says something else, by Android package.
public enum KnownApps {
    static let names: [String: [String]] = [
        "com.whatsapp.w4b": ["WhatsApp Business"],
        "com.google.android.apps.youtube.music": ["YouTube Music"],
        "app.revanced.android.apps.youtube.music": ["YouTube Music", "YouTube Music ReVanced"],
        "com.google.android.youtube": ["YouTube"],
        "app.revanced.android.youtube": ["YouTube", "YouTube ReVanced"],
        "com.google.android.gm": ["Gmail"],
        "com.twitter.android": ["X", "Twitter"],
        "com.facebook.orca": ["Messenger"],
        "com.facebook.stella": ["Meta AI", "Meta View"],
        "com.google.android.apps.maps": ["Google Maps"],
        "com.android.chrome": ["Chrome"],
        "com.sec.android.app.sbrowser": ["Samsung Internet"],
        "com.google.android.apps.photos": ["Google Photos"],
        "com.samsung.android.messaging": ["Samsung Messages"],
        "com.google.android.apps.messaging": ["Google Messages"],
        "com.android.vending": ["Play Store"],
        "com.sec.android.app.clockpackage": ["Alarm"],
        "com.google.android.calendar": ["Google Calendar"],
        "com.samsung.android.calendar": ["Samsung Calendar"],
        "com.samsung.android.app.notes": ["Samsung Notes"],
    ]

    /// `packageName`'s other names, without those `label` already says.
    public static func aliases(_ packageName: String, _ label: String) -> [String] {
        (names[packageName] ?? []).filter { AppNames.key($0) != AppNames.key(label) }
    }
}

// MARK: - Memory

/// What the user asked Claude to remember (remember, forget): notes kept on the phone, given to
/// Claude in every session, and listed in Settings, Assistant, where the user can delete them.
public enum Memory {
    public static let maxNotes = 60
    public static let maxChars = 300

    /// The notes after a change, and what to tell Claude; or why nothing changed.
    public enum Change: Equatable, Sendable {
        case done(notes: [String], text: String)
        case refused(String)
    }

    public static func remember(_ notes: [String], _ note: String) -> Change {
        let clean = Kt.trim(note).replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        if clean.isEmpty { return .refused("Nothing to remember.") }
        if clean.utf16.count > maxChars { return .refused("Too long to remember: say it in one sentence (at most \(maxChars) characters).") }
        if notes.contains(where: { Kt.equalsIgnoreCase($0, clean) }) { return .done(notes: notes, text: "Already remembered.\n\(list(notes))") }
        if notes.count >= maxNotes { return .refused("Memory is full (\(maxNotes) notes): forget one first.\n\(list(notes))") }
        let next = notes + [clean]
        return .done(notes: next, text: "Remembered.\n\(list(next))")
    }

    /// Forgets the note `note` is, or the one it is part of; several: none, and Claude asks which.
    public static func forget(_ notes: [String], _ note: String) -> Change {
        let wanted = Kt.trim(note)
        if wanted.isEmpty { return .refused("Which note? Give its words.") }
        var found = notes.filter { Kt.equalsIgnoreCase($0, wanted) }
        if found.isEmpty {
            let key = AppNames.key(wanted)
            if key.utf16.count >= minPart {
                found = notes.filter { Kt.contains(AppNames.key($0), key) || Kt.contains(key, AppNames.key($0)) }
            }
        }
        switch found.count {
        case 0:
            return .refused("No note like that.\n\(list(notes))")
        case 1:
            var next = notes
            if let index = next.firstIndex(of: found[0]) { next.remove(at: index) }
            return .done(notes: next, text: "Forgotten: \"\(found[0])\".\n\(list(next))")
        default:
            return .refused("Several notes are like that: \(found.map { "\"\($0)\"" }.joined(separator: " / ")). Give the words of one.")
        }
    }

    /// The notes as Claude sees them after a change.
    public static func list(_ notes: [String]) -> String {
        notes.isEmpty ? "Memory is empty." : "Memory now:\n" + notes.map { "- \($0)" }.joined(separator: "\n")
    }

    static let minPart = 4
}

/// The phone as Claude is told about it, again on each change (PROTOCOL.md §1.8, `hello`).
public struct PhoneProfile: Equatable, Hashable, Sendable {
    public var device: String
    public var apps: [InstalledApp]
    public var memory: [String]

    public init(device: String, apps: [InstalledApp], memory: [String]) {
        self.device = device
        self.apps = apps
        self.memory = memory
    }
}

// MARK: - The screen

/// Words on buttons whose press reaches other people, spends money or cannot be undone.
public enum ScreenWords {
    static let consequential: Set<String> = [
        "send", "post", "publish", "share", "reply", "comment", "tweet", "call", "dial", "pay", "buy",
        "purchase", "order", "checkout", "subscribe", "book", "transfer", "confirm", "submit", "delete",
        "remove", "erase", "uninstall", "accept", "decline", "block", "report", "unfollow", "leave", "sign",
        "envoyer", "envoie", "publier", "partager", "répondre", "repondre", "appeler", "payer", "acheter",
        "commander", "confirmer", "valider", "supprimer", "effacer", "bloquer", "signaler", "virement",
        "enviar", "pagar", "comprar", "borrar", "eliminar", "senden", "kaufen", "bezahlen", "löschen",
        "إرسال", "ارسال", "أرسل", "ارسل", "نشر", "مشاركة", "اتصال", "دفع", "شراء", "حذف", "تأكيد",
    ]

    /// True when a press on `label` should be confirmed by the user first.
    public static func isConsequential(_ label: String) -> Bool {
        label.precomposedStringWithCanonicalMapping
            .lowercased()
            .replacingOccurrences(of: "[^\\p{L}\\p{N}]+", with: " ", options: .regularExpression)
            .split(separator: " ")
            .contains { consequential.contains(String($0)) }
    }
}

// MARK: - Photos

public enum PhotoCapture: Equatable, Sendable {
    /// The glasses' photo: JPEG or HEIC bytes.
    case taken(bytes: Data, mimeType: String)
    case failed(reason: String)
}
