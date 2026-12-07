import XCTest
@testable import NoxiCore

/// Port of android core/model HeyMetaCallsTest.kt: one "Hey Meta" reaches the app as Meta AI's launch
/// and as the line's invocation, and it is one call. (Android's intent is `onLaunch` here.)
final class HeyMetaCallsTests: XCTestCase {
    /// A clock and a scheduler that move only when told to, as kotlinx's test scheduler.
    private final class FakeTime {
        private(set) var nowMs: Int64 = 0
        private var pending: [(id: Int, atMs: Int64, work: () -> Void)] = []
        private var nextId = 0

        func schedule(_ delayMs: Int64, _ work: @escaping () -> Void) -> () -> Void {
            nextId += 1
            let id = nextId
            pending.append((id, nowMs + delayMs, work))
            return { [weak self] in self?.pending.removeAll { $0.id == id } }
        }

        /// Runs what falls due, in order, up to `nowMs + ms`.
        func advance(by ms: Int64) {
            let end = nowMs + ms
            while let next = pending.filter({ $0.atMs <= end }).min(by: { $0.atMs < $1.atMs }) {
                pending.removeAll { $0.id == next.id }
                nowMs = next.atMs
                next.work()
            }
            nowMs = end
        }
    }

    private var calls = 0
    private let time = FakeTime()

    private func merger() -> HeyMetaCalls {
        HeyMetaCalls(
            nowMs: { [time] in time.nowMs },
            schedule: { [time] delayMs, work in time.schedule(delayMs, work) },
            call: { [weak self] in self?.calls += 1 }
        )
    }

    func testAnInvocationCallsAtOnceAndItsLaunchAfterItIsTheSameCall() {
        let merger = merger()
        merger.onInvocation()
        XCTAssertEqual(calls, 1)
        merger.onLaunch()
        time.advance(by: HeyMetaCalls.launchWaitMs + 1)
        XCTAssertEqual(calls, 1)
    }

    func testALaunchWaitsForItsInvocationWhichCalls() {
        let merger = merger()
        merger.onLaunch()
        time.advance(by: HeyMetaCalls.launchWaitMs / 2)
        XCTAssertEqual(calls, 0)
        merger.onInvocation()
        XCTAssertEqual(calls, 1)
        time.advance(by: HeyMetaCalls.launchWaitMs)
        XCTAssertEqual(calls, 1)
    }

    func testALaunchWithoutAnInvocationCallsAfterTheWait() {
        let merger = merger()
        merger.onLaunch()
        merger.onLaunch()
        time.advance(by: HeyMetaCalls.launchWaitMs + 1)
        XCTAssertEqual(calls, 1)
        // Its invocation, late (the line was opening), is the same call.
        merger.onInvocation()
        XCTAssertEqual(calls, 1)
    }

    func testALaterHeyMetaIsANewCall() {
        let merger = merger()
        merger.onInvocation()
        time.advance(by: HeyMetaCalls.sameCallMs + 1)
        merger.onInvocation()
        XCTAssertEqual(calls, 2)
    }

    /// iOS sends only invocations: a second one within the same-call window (a line reopened, say) is
    /// the same call.
    func testTwoInvocationsCloseTogetherAreOneCall() {
        let merger = merger()
        merger.onInvocation()
        time.advance(by: HeyMetaCalls.sameCallMs - 1)
        merger.onInvocation()
        XCTAssertEqual(calls, 1)
    }
}
