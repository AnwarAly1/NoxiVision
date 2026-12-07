import Foundation

/// Exponential reconnect delay: 1, 2, 4, 8, 16, then 30 s, each with ±`jitter` (PARITY A4). Jitter is
/// applied before the cap, so no delay exceeds `maxMs`.
public struct Backoff {
    public static let defaultBaseMs: Int64 = 1_000
    public static let defaultMaxMs: Int64 = 30_000
    public static let defaultJitter = 0.2

    /// 2^20 × base already exceeds any sane cap; avoids overflow.
    private static let maxShift = 20

    public let baseMs: Int64
    public let maxMs: Int64
    public let jitter: Double
    /// A uniform random number in `0..<1` (Kotlin `Random.nextDouble()`), injectable for tests.
    private let random: () -> Double

    /// Kotlin `require`s these bounds; here they are preconditions.
    public init(
        baseMs: Int64 = Backoff.defaultBaseMs,
        maxMs: Int64 = Backoff.defaultMaxMs,
        jitter: Double = Backoff.defaultJitter,
        random: @escaping () -> Double = { Double.random(in: 0..<1) }
    ) {
        precondition(baseMs > 0 && maxMs >= baseMs, "invalid backoff bounds")
        precondition((0.0...1.0).contains(jitter), "jitter must be within 0..1")
        self.baseMs = baseMs
        self.maxMs = maxMs
        self.jitter = jitter
        self.random = random
    }

    /// Delay before retry number `attempt` (1 = first retry). Kotlin `require`s `attempt >= 1`; here it is
    /// a precondition.
    public func delayFor(_ attempt: Int) -> Int64 {
        precondition(attempt >= 1, "attempt starts at 1")
        let shift = min(attempt - 1, Backoff.maxShift)
        let exponential = min(baseMs << Int64(shift), maxMs)
        let factor = 1.0 + jitter * (random() * 2.0 - 1.0)
        return min(max(Kt.roundToLong(Double(exponential) * factor), 1), maxMs)
    }
}
