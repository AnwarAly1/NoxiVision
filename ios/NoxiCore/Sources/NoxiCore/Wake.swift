import Foundation

// "Hey Claude" (ARCHITECTURE.md §6.6). Android only so far; the listener itself is platform code.

/// The wake phrase was heard at `heardAtMs` (Android: `SystemClock.elapsedRealtime`, a monotonic clock).
public struct WakeWord: Equatable, Hashable, Codable, Sendable {
    public var heardAtMs: Int64

    public init(heardAtMs: Int64) {
        self.heardAtMs = heardAtMs
    }
}

public enum WakeWordState: String, CaseIterable, Codable, Hashable, Sendable {
    /// Not listening.
    case off = "OFF"

    /// The mic is open and every chunk goes through the keyword spotter.
    case listening = "LISTENING"

    /// The model did not load (for good), or the mic did not open (starting again tries it again).
    case failed = "FAILED"
}

/// The short sounds of a "Hey Claude" conversation, as Meta's glasses give for "Hey Meta": they play
/// where replies play, so in the glasses when they are the media output.
public enum Earcon: String, CaseIterable, Codable, Hashable, Sendable {
    /// The mic just opened: say the question.
    case listening = "LISTENING"

    /// The question was heard and goes to Claude.
    case heard = "HEARD"

    /// The mic closed without a question (nothing said, or only the phrase).
    case closed = "CLOSED"
}
