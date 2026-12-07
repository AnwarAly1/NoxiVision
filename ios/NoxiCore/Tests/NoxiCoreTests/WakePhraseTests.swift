import NoxiCore
import XCTest

/** Ported from Android's `WakePhraseTest`, plus `isHeard`, which only iOS needs. */
final class WakePhraseTests: XCTestCase {
    func testThePhraseAndItsPunctuationGoAndTheRestStartsWithACapital() {
        XCTAssertEqual(WakePhrase.strip("Hey Claude, what is this?"), "What is this?")
        XCTAssertEqual(WakePhrase.strip("hi claude what is this"), "What is this")
        XCTAssertEqual(WakePhrase.strip("Claude. Read the sign"), "Read the sign")
    }

    func testCommonMishearingsOfClaudeGoToo() {
        XCTAssertEqual(WakePhrase.strip("Cloud what's on the menu"), "What's on the menu")
        XCTAssertEqual(WakePhrase.strip("hey clod, translate this"), "Translate this")
        XCTAssertEqual(WakePhrase.strip("high cloud what is this"), "What is this")
        XCTAssertEqual(WakePhrase.strip("Hey claw, read it"), "Read it")
    }

    func testFrenchAndArabic() {
        XCTAssertEqual(WakePhrase.strip("Claude, c'est quoi ?"), "C'est quoi ?")
        XCTAssertEqual(WakePhrase.strip("Eh Claude, regarde ça"), "Regarde ça")
        XCTAssertEqual(WakePhrase.strip("هاي كلود، ما هذا؟"), "ما هذا؟")
    }

    func testThePhraseAloneLeavesNothing() {
        XCTAssertEqual(WakePhrase.strip("Hey Claude"), "")
        XCTAssertEqual(WakePhrase.strip("Claude."), "")
    }

    func testWordsThatOnlyStartLikeClaudeStayAndSoDoesATextWithoutThePhrase() {
        XCTAssertEqual(WakePhrase.strip("Cloudy today?"), "Cloudy today?")
        XCTAssertEqual(WakePhrase.strip("Claudette is here"), "Claudette is here")
        XCTAssertEqual(WakePhrase.strip("what is this"), "what is this")
        XCTAssertEqual(WakePhrase.strip("Hey, what is this?"), "Hey, what is this?")
    }

    func testGreetingAndNameWakeTheAppAnywhereInFreeSpeech() {
        XCTAssertTrue(WakePhrase.isHeard(in: "Hey Claude"))
        XCTAssertTrue(WakePhrase.isHeard(in: "so anyway hey cloud what is this"))
        XCTAssertTrue(WakePhrase.isHeard(in: "OK, Claude"))
        XCTAssertTrue(WakePhrase.isHeard(in: "Hi clod"))
    }

    func testTheNameAloneOrInsideOtherWordsDoesNotWakeIt() {
        XCTAssertFalse(WakePhrase.isHeard(in: "Claude"))
        XCTAssertFalse(WakePhrase.isHeard(in: "the cloud is grey"))
        XCTAssertFalse(WakePhrase.isHeard(in: "hey Claudette"))
        XCTAssertFalse(WakePhrase.isHeard(in: "they clawed at it"))
        XCTAssertFalse(WakePhrase.isHeard(in: ""))
    }
}
