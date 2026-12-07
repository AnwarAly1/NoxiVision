import Foundation

// The assistant's hands on the phone (ARCHITECTURE.md §6.8): apps opened by name, and photos from
// the glasses into the photo library. Port of the pure parts of Android core/model PhoneControl.kt;
// the screen is Android's alone (an accessibility service), and iOS opens a few apps by their links.

// MARK: - Apps

/// Matching a spoken app name to the apps' own names.
public enum AppNames {
    /// "my gmail app", "Gmail", "g mail" all give "gmail".
    public static func key(_ name: String) -> String {
        name.decomposedStringWithCompatibilityMapping
            .replacingOccurrences(of: "\\p{M}+", with: "", options: .regularExpression)
            .lowercased()
            .replacingOccurrences(of: "\\b(my|the|app|application|appli|l'appli|open)\\b", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "[^\\p{L}\\p{N}]+", with: "", options: .regularExpression)
    }

    /// The best of `labels` for `spoken`: the same name, then one that starts with it, then one that
    /// contains it, the shortest first ("Maps" finds "Maps" before "Maps Go"). Nil when none does.
    public static func best<Labels: Sequence>(_ spoken: String, _ labels: Labels) -> String? where Labels.Element == String {
        let wanted = key(spoken)
        if wanted.isEmpty { return nil }
        let keyed = labels.map { ($0, key($0)) }.filter { !$0.1.isEmpty }
        func length(_ s: String) -> Int { s.utf16.count }
        if let same = keyed.filter({ $0.1 == wanted }).min(by: { length($0.0) < length($1.0) }) { return same.0 }
        if let start = keyed.filter({ $0.1.unicodeScalars.starts(with: wanted.unicodeScalars) }).min(by: { length($0.1) < length($1.1) }) {
            return start.0
        }
        if let within = keyed.filter({ length(wanted) >= minContained && Kt.contains($0.1, wanted) }).min(by: { length($0.1) < length($1.1) }) {
            return within.0
        }
        return keyed.filter { length($0.1) >= minContained && Kt.contains(wanted, $0.1) }.max(by: { length($0.1) < length($1.1) })?.0
    }

    /// "ma" is in too many names to mean one.
    static let minContained = 3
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
