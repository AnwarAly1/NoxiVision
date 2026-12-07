import XCTest
@testable import NoxiCore

/// Port of android core/model VisionModeTest.kt (VisionModeTest, TranscriptTest). The Kotlin side also
/// checks that the built-in modes and the custom-mode choices in this package match Android's.
final class VisionModeTests: XCTestCase {
    func testWireTextMatchesTheIosFormatExactly() {
        var mode = BuiltInModes.general
        mode.name = "General"
        mode.systemPrompt = "Prompt."
        XCTAssertEqual(mode.wireText("hi", manner: nil), "[Mode: General] Prompt.\n\nUser: hi")
    }

    func testTheButlerMannerGoesAfterTheModesPromptKeepingIossLayout() {
        var mode = BuiltInModes.general
        mode.name = "General"
        mode.systemPrompt = "Prompt."
        XCTAssertEqual(mode.wireText("hi"), "[Mode: General] Prompt. \(Manner.butler)\n\nUser: hi")
        XCTAssertTrue(Manner.butler.contains("British"))
        XCTAssertTrue(Manner.butler.contains("\"sir\""))
        XCTAssertFalse(Manner.butler.contains("\n"))
    }

    func testTheNineBuiltInModes() {
        XCTAssertEqual(
            BuiltInModes.all.map(\.id),
            ["general", "mechanic", "hvac", "plumber", "electrician", "qr_scanner", "inventory", "safety_inspector", "document_reader"]
        )
        XCTAssertTrue(BuiltInModes.all.allSatisfy(\.isBuiltIn))
        XCTAssertEqual(BuiltInModes.qrScanner.id, BuiltInModes.qrScannerId)
        XCTAssertEqual(Set(BuiltInModes.all.map(\.id)).count, 9)
    }
}

final class TranscriptTests: XCTestCase {
    private let user = TranscriptEntry(id: "android-1-1", role: .user, text: "hi", timestampMs: 1)
    private let reply = TranscriptEntry(id: "vc10-1", role: .assistant, text: "A red mug.", timestampMs: 2)

    func testANewReplyIdAppendsAnAssistantEntry() {
        let result = [user].upsertReply(id: "vc10-1", text: "A red mug.", nowMs: 2)
        XCTAssertFalse(result.isEdit)
        XCTAssertEqual(result.entries, [user, reply])
    }

    func testAKnownReplyIdEditsInPlaceKeepingPositionAndTime() {
        let later = TranscriptEntry(id: "vc10-2", role: .assistant, text: "Anything else?", timestampMs: 3)
        let result = [user, reply, later].upsertReply(id: "vc10-1", text: "A red ceramic mug.", nowMs: 99)
        XCTAssertTrue(result.isEdit)
        var edited = reply
        edited.text = "A red ceramic mug."
        XCTAssertEqual(result.entries, [user, edited, later])
    }

    func testAnEditAimedAtAUserMessageIdBecomesANewAssistantEntry() {
        let result = [user].upsertReply(id: "android-1-1", text: "Edited?", nowMs: 5)
        XCTAssertFalse(result.isEdit)
        XCTAssertEqual(result.entries.first, user)
        XCTAssertEqual(result.entries.last, TranscriptEntry(id: "android-1-1", role: .assistant, text: "Edited?", timestampMs: 5))
    }

    func testAGatewayReplyKeepsTheToolsItUsed() {
        let result = [user].upsertReply(id: "gw-android-1-1", text: "Sent.", nowMs: 6, toolNames: ["slack_send", "gmail_draft"])
        XCTAssertEqual(result.entries.last?.toolNames, ["slack_send", "gmail_draft"])
    }
}
