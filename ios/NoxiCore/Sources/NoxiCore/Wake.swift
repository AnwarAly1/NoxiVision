import Foundation

// "Hey Meta" and "Hey Claude" (ARCHITECTURE.md §6.6). The listeners and Meta AI's line are platform code.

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

/// "Hey Meta, start Noxi Vision" (Android `HeyMetaCalls`, ARCHITECTURE.md §6.6): one call can arrive
/// twice, as the app's launch by Meta AI and as the invocation on the line, and it is one call. The
/// invocation calls at once; a launch waits `launchWaitMs` for its invocation, and calls by itself if
/// none came (the line was not open). Either one within `sameCallMs` of a call is the same call.
///
/// iOS: DAT tells no voice launch apart (Android's `isVoiceInvocationsIntent` has no iOS counterpart),
/// so the app sends only invocations here; a second one within `sameCallMs` is the same call.
///
/// Not thread-safe: called on one thread (the main actor in the app). `schedule` runs `work` after
/// `delayMs` on that thread, and returns what cancels it.
public final class HeyMetaCalls {
    /// How long a launch waits for its invocation.
    public static let launchWaitMs: Int64 = 2_000
    /// A launch or invocation this soon after a call is the same call.
    public static let sameCallMs: Int64 = 6_000

    public typealias Schedule = (_ delayMs: Int64, _ work: @escaping () -> Void) -> () -> Void

    private let nowMs: () -> Int64
    private let schedule: Schedule
    private let call: () -> Void
    private var lastCallMs: Int64?
    /// Cancels the launch's wait while it runs.
    private var cancelLaunchWait: (() -> Void)?

    public init(nowMs: @escaping () -> Int64, schedule: @escaping Schedule, call: @escaping () -> Void) {
        self.nowMs = nowMs
        self.schedule = schedule
        self.call = call
    }

    /// Meta AI opened or brought back the app for a call (Android: its intent).
    public func onLaunch() {
        if recent() || cancelLaunchWait != nil { return }
        cancelLaunchWait = schedule(Self.launchWaitMs) { [weak self] in
            guard let self else { return }
            self.cancelLaunchWait = nil
            if !self.recent() { self.fire() }
        }
    }

    /// The invocation came on the line (and was answered).
    public func onInvocation() {
        cancelLaunchWait?()
        cancelLaunchWait = nil
        if !recent() { fire() }
    }

    private func fire() {
        lastCallMs = nowMs()
        call()
    }

    private func recent() -> Bool {
        guard let lastCallMs else { return false }
        return nowMs() - lastCallMs < Self.sameCallMs
    }
}
