import Foundation

/**
 * "Hey Claude" in recognized text (Android `stripWakePhrase`, ARCHITECTURE.md §6.6).
 *
 * The recognizer writes the name as it hears it: "Claude", but also "cloud", "clod", "claw" and
 * other near spellings. The greeting is optional at the start of a question ("Claude, what is
 * this?"), and required to wake the app from free speech, as on Android, whose keyword spotter
 * only knows greeting + name.
 */
public enum WakePhrase {
    private static let greetings = "hey|hi|high|hay|hé|eh|ok|okay|هاي|هلا|يا"
    private static let names = "claude|claud|clod|cloud|clyde|clawed|claw|clog|كلود"

    /** The phrase at the start of what was heard, with the punctuation after it. */
    private static let leading = regex(
        #"^\s*(?:(?:"# + greetings + #")[\s,]+)?(?:"# + names + #")(?![\p{L}\p{N}])[\s,.!?;:،-]*"#
    )

    /** Greeting + name anywhere, as whole words. */
    private static let anywhere = regex(
        #"(?<![\p{L}\p{N}])(?:"# + greetings + #")[\s,]+(?:"# + names + #")(?![\p{L}\p{N}])"#
    )

    /**
     * What was heard, without the wake phrase. When a phrase was taken off, the rest starts with a
     * capital; a text without the phrase comes back trimmed and otherwise unchanged.
     */
    public static func strip(_ heard: String) -> String {
        let trimmed = heard.trimmingCharacters(in: .whitespacesAndNewlines)
        let ns = heard as NSString
        guard let match = leading.firstMatch(in: heard, range: NSRange(location: 0, length: ns.length)),
              match.range.length > 0 else {
            return trimmed
        }
        let rest = ns.replacingCharacters(in: match.range, with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        if rest.utf16.count == trimmed.utf16.count { return rest }
        guard let first = rest.first else { return rest }
        return first.uppercased() + rest.dropFirst()
    }

    /** True when free speech holds the wake phrase: a greeting, then the name. */
    public static func isHeard(in text: String) -> Bool {
        let ns = text as NSString
        return anywhere.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) != nil
    }

    private static func regex(_ pattern: String) -> NSRegularExpression {
        // The patterns are constants, checked by the tests.
        // swiftlint:disable:next force_try
        try! NSRegularExpression(pattern: pattern, options: [.caseInsensitive])
    }
}
