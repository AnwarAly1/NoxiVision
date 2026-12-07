import XCTest
@testable import NoxiCore

/// Port of android core/model ModesTest.kt (ModesTest, CodesTest).
final class ModesTests: XCTestCase {
    private let chef = VisionMode(
        id: "custom_1a2b3c4d", name: "Chef", icon: "fork.knife", color: "#EF4444",
        systemPrompt: "You are a chef.", quickActions: ["What can I cook?"], isBuiltIn: false
    )

    func testAFreshInstallHasGeneralActiveAndEveryModeShown() {
        let state = ModesState()
        XCTAssertEqual(state.active, BuiltInModes.general)
        XCTAssertEqual(state.visible, BuiltInModes.all)
    }

    func testAnUnknownActiveIdFallsBackToGeneral() {
        XCTAssertEqual(ModesState(activeId: "custom_gone").active, BuiltInModes.general)
    }

    func testCustomModesFollowTheBuiltInOnesAndCanBeActive() {
        let state = ModesState(custom: [chef], activeId: chef.id)
        XCTAssertEqual(state.all.last, chef)
        XCTAssertEqual(state.active, chef)
    }

    func testHiddenBuiltInModesLeaveThePillsExceptTheActiveOne() {
        let state = ModesState(hiddenBuiltInIds: ["hvac", "plumber"], activeId: "plumber")
        XCTAssertFalse(state.visible.map(\.id).contains("hvac"))
        XCTAssertTrue(state.visible.map(\.id).contains("plumber"))
        XCTAssertFalse(state.isShown(BuiltInModes.plumber))
        XCTAssertTrue(state.isShown(chef))
    }

    func testSaveNeedsANameAndAPrompt() {
        XCTAssertTrue(ModeDraft(name: "Chef", systemPrompt: "Cook.").canSave)
        XCTAssertFalse(ModeDraft(name: "  ", systemPrompt: "Cook.").canSave)
        XCTAssertFalse(ModeDraft(name: "Chef", systemPrompt: " \n ").canSave)
    }

    func testADraftBecomesACustomModeAsOnIos() {
        let draft = ModeDraft(name: " Chef ", icon: "fork.knife", color: "#EF4444", systemPrompt: " You are a chef. ", quickActions: "What can I cook?, , Is this fresh? ,")
        let mode = draft.toMode(id: "custom_1a2b3c4d")
        XCTAssertEqual(
            mode,
            VisionMode(
                id: "custom_1a2b3c4d", name: "Chef", icon: "fork.knife", color: "#EF4444",
                systemPrompt: "You are a chef.", quickActions: ["What can I cook?", "Is this fresh?"], isBuiltIn: false
            )
        )
        XCTAssertEqual(ModeDraft.of(mode).toMode(id: mode.id), mode)
    }

    func testNewCustomIdsAreCustomAnd8LowercaseHexDigits() {
        let pattern = try! NSRegularExpression(pattern: "^custom_[0-9a-f]{8}$")
        for _ in 0..<20 {
            let id = ModeDraft.newId()
            XCTAssertNotNil(pattern.firstMatch(in: id, range: NSRange(id.startIndex..., in: id)), id)
        }
    }

    func testANewDraftUsesTheDefaultIconAndColor() {
        XCTAssertEqual(ModeDraft().icon, "star.fill")
        XCTAssertEqual(ModeDraft().color, "#E87B35")
        XCTAssertEqual(CustomModeChoices.icons.count, 52)
        XCTAssertEqual(CustomModeChoices.colors.count, 12)
        XCTAssertTrue(CustomModeChoices.icons.contains(CustomModeChoices.defaultIcon))
        XCTAssertTrue(CustomModeChoices.colors.contains(CustomModeChoices.defaultColor))
    }
}

final class CodesTests: XCTestCase {
    func testTheScanMessageIsTheIosSentenceWithAReadableType() {
        XCTAssertEqual(
            DetectedCode(type: .qr, value: "https://example.com").scanMessage(),
            "I scanned a QR code: https://example.com. What is this?"
        )
        XCTAssertEqual(
            DetectedCode(type: .ean13, value: "6111242100015").scanMessage(),
            "I scanned a EAN-13 code: 6111242100015. What is this?"
        )
    }

    func testTheSameValueIsIgnoredWhileItStaysInView() {
        let debouncer = CodeDebouncer()
        XCTAssertTrue(debouncer.accept("A", nowMs: 0))
        XCTAssertFalse(debouncer.accept("A", nowMs: 2_000))
        // Still in view: each sighting restarts the 3 s.
        XCTAssertFalse(debouncer.accept("A", nowMs: 4_500))
        // Gone for 3 s, then back.
        XCTAssertTrue(debouncer.accept("A", nowMs: 7_500))
    }

    func testADifferentValueIsReportedAtOnce() {
        let debouncer = CodeDebouncer()
        XCTAssertTrue(debouncer.accept("A", nowMs: 0))
        XCTAssertTrue(debouncer.accept("B", nowMs: 100))
        XCTAssertTrue(debouncer.accept("A", nowMs: 200))
    }

    func testResetForgetsTheLastValue() {
        let debouncer = CodeDebouncer()
        _ = debouncer.accept("A", nowMs: 0)
        debouncer.reset()
        XCTAssertTrue(debouncer.accept("A", nowMs: 100))
    }
}
