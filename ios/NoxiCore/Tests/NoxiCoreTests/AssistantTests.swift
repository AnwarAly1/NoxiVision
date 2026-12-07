import XCTest
@testable import NoxiCore

/// Port of android core/model AssistantTest.kt, with the assistant's frames (ChannelCodecTest.kt,
/// HealthParserTest.kt) and the phone's signature (DeviceAuthTest.kt).
final class AssistantTests: XCTestCase {
    /// Casablanca in December (UTC+1), fixed: the Linux test image may have no time zone data.
    private let casablanca = TimeZone(secondsFromGMT: 3_600)!

    /// 2026-12-07 16:00 in Casablanca (UTC+1).
    private let nowMs: Int64 = 1_796_655_600_000

    func testANoAnywhereWinsThenAlwaysThenAYes() {
        XCTAssertEqual(VoiceAnswer.parse("Yes"), .allow)
        XCTAssertEqual(VoiceAnswer.parse("yeah, go ahead"), .allow)
        XCTAssertEqual(VoiceAnswer.parse("Send it."), .allow)
        XCTAssertEqual(VoiceAnswer.parse("oui vas-y"), .allow)
        XCTAssertEqual(VoiceAnswer.parse("واخا"), .allow)
        XCTAssertEqual(VoiceAnswer.parse("No"), .deny)
        XCTAssertEqual(VoiceAnswer.parse("yes… no, wait"), .deny)
        XCTAssertEqual(VoiceAnswer.parse("Don’t send it"), .deny)
        XCTAssertEqual(VoiceAnswer.parse("send it to Ali instead"), .deny)
        XCTAssertEqual(VoiceAnswer.parse("non merci"), .deny)
        XCTAssertEqual(VoiceAnswer.parse("yes, always"), .always)
        XCTAssertNil(VoiceAnswer.parse("what was the subject?"))
        XCTAssertNil(VoiceAnswer.parse(""))
        XCTAssertNil(VoiceAnswer.parse("please read it again"))
    }

    func testOnlyToolsThatReadMayBeAlwaysAllowed() {
        XCTAssertTrue(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__search_threads"))
        XCTAssertTrue(Assistant.isReadOnlyTool("mcp__claude_ai_Google_Calendar__list_events"))
        XCTAssertTrue(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__getThread"))
        XCTAssertFalse(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__send_message"))
        XCTAssertFalse(Assistant.isReadOnlyTool("mcp__claude_ai_Google_Calendar__create_event"))
        XCTAssertFalse(Assistant.isReadOnlyTool("Bash"))
    }

    func testToolNamesInWordsAsTheServerSaysThem() {
        XCTAssertTrue(Assistant.describeTool("mcp__claude_ai_Gmail__send_message") == ("Gmail", "Send message"))
        XCTAssertTrue(Assistant.describeTool("mcp__claude_ai_Google_Calendar__create_event") == ("Google Calendar", "Create event"))
        XCTAssertTrue(Assistant.describeTool("mcp__noxivision__send_text") == ("Noxi Vision", "Send text"))
        XCTAssertTrue(Assistant.describeTool("Read") == ("Claude Code", "Read"))
        XCTAssertEqual(Assistant.kindOf("Gmail"), .email)
        XCTAssertEqual(Assistant.kindOf("Google Calendar"), .calendar)
        XCTAssertEqual(Assistant.kindOf("Notion"), .other)
    }

    func testWhatIsReadAloud() {
        let email = Assistant.confirmationFor(
            ConfirmPrompt(
                id: "r1",
                tool: "mcp__claude_ai_Gmail__send_message",
                app: "Gmail",
                action: "Send message",
                description: nil,
                fields: [ConfirmField("To", "sara@example.com"), ConfirmField("Subject", "Dinner")],
                timeoutMs: 120_000
            ),
            nowMs: 1_000
        )
        XCTAssertEqual(email.expiresAtMs, 121_000)
        XCTAssertFalse(email.offerAlways)
        XCTAssertEqual(
            Assistant.spokenPrompt(email),
            "Gmail would like to send message. To: sara@example.com. Subject: Dinner. Shall I allow it, sir?"
        )
        var text = email
        text.origin = .phone
        text.kind = .text
        text.fields = [ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212600000000"), ConfirmField("Message", "Running late")]
        XCTAssertEqual(Assistant.spokenPrompt(text), "A text to Sara Alaoui: \"Running late\". Shall I send it, sir?")
        var call = text
        call.kind = .call
        call.fields = Array(text.fields.prefix(2))
        XCTAssertEqual(Assistant.spokenPrompt(call), "Shall I call Sara Alaoui, sir?")
        var search = email
        search.tool = "mcp__claude_ai_Gmail__search_threads"
        XCTAssertTrue(search.offerAlways)
    }

    func testPhoneActionsAreChecked() {
        func parse(_ name: String, _ args: [String: String]) -> PhoneAction.Parsed {
            PhoneAction.parse(name, args, nowMs: nowMs, timeZone: casablanca)
        }
        XCTAssertEqual(parse("call", ["to": "Sara"]), .ok(.call(to: "Sara")))
        XCTAssertEqual(parse("send_text", ["to": "Sara"]), .invalid("missing 'message'"))
        XCTAssertEqual(parse("media", ["command": "Pause"]), .ok(.media(.pause)))
        guard case .invalid = parse("media", ["command": "louder"]) else { return XCTFail("louder is no command") }
        // Messages of other apps are Android's.
        XCTAssertEqual(parse("list_messages", [:]), .invalid("this phone has no 'list_messages' action"))
        XCTAssertEqual(Assistant.iosActions, ["find_contact", "call", "send_text", "set_reminder", "media"])
    }

    func testReminderTimes() {
        func at(_ args: [String: String]) -> Int64? {
            guard case .ok(.setReminder(_, let atMs)) = PhoneAction.parse("set_reminder", args.merging(["text": "Tea"]) { a, _ in a }, nowMs: nowMs, timeZone: casablanca) else { return nil }
            return atMs
        }
        let minute: Int64 = 60_000
        XCTAssertEqual(at(["in_minutes": "20"]), nowMs + 20 * minute)
        XCTAssertEqual(at(["at": "17:30"]), nowMs + 90 * minute)
        // Already past today: tomorrow.
        XCTAssertEqual(at(["at": "9:00"]), nowMs + 17 * 60 * minute)
        XCTAssertEqual(at(["at": "2026-12-24T08:15"]), nowMs + (16 * 24 + 16) * 60 * minute + 15 * minute)
        XCTAssertEqual(PhoneAction.parse("set_reminder", ["text": "Tea"], nowMs: nowMs, timeZone: casablanca), .invalid("give 'in_minutes' or 'at'"))
        XCTAssertEqual(
            PhoneAction.parse("set_reminder", ["text": "Tea", "at": "2026-12-01T08:00"], nowMs: nowMs, timeZone: casablanca),
            .invalid("that time has passed")
        )
        XCTAssertNil(at(["at": "teatime"]))
        XCTAssertNil(at(["at": "25:00"]))
        XCTAssertEqual(PhoneAction.describe(atMs: nowMs + 17 * 60 * minute, nowMs: nowMs, timeZone: casablanca), "tomorrow at 09:00")
        XCTAssertEqual(PhoneAction.describe(atMs: nowMs + 90 * minute, nowMs: nowMs, timeZone: casablanca), "today at 17:30")
        XCTAssertEqual(
            PhoneAction.describe(atMs: nowMs + (16 * 24 + 16) * 60 * minute + 15 * minute, nowMs: nowMs, timeZone: casablanca),
            "Thu 24 Dec at 08:15"
        )
    }

    func testNumbersAndNames() {
        XCTAssertEqual(PhoneNumbers.dialable("+212 600-000 000"), "+212600000000")
        XCTAssertEqual(PhoneNumbers.dialable("(06) 00 00 00 00"), "0600000000")
        XCTAssertNil(PhoneNumbers.dialable("Sara"))
        XCTAssertNil(PhoneNumbers.dialable("12"))
        let sara = Contact(name: "Sara Alaoui", phones: [ContactPhone("+212 522 000000", "work"), ContactPhone("+212 600 000000", "mobile")], emails: ["sara@example.com"])
        XCTAssertEqual(sara.bestPhone?.number, "+212 600 000000")
        XCTAssertEqual(sara.line(), "Sara Alaoui: work +212 522 000000; mobile +212 600 000000; sara@example.com")
    }

    func testTheSignedTextAndTheIdAreTheServers() {
        // channel/devices.test.ts: signedText('abc', '123', 'get', '/ws').
        XCTAssertEqual(DeviceSignature.text(deviceId: "abc", timeMs: 123, method: "get", path: "/ws"), "noxivision-device-v1\nabc\n123\nGET\n/ws")
        XCTAssertEqual(DeviceSignature.deviceId(spki: Data()), "e3b0c44298fc1c149afbf4c8996fb924")
        // FIPS 180-2 vectors: one block, two blocks.
        XCTAssertEqual(DeviceSignature.deviceId(spki: Data("abc".utf8)), "ba7816bf8f01cfea414140de5dae2223")
        XCTAssertEqual(
            Sha256.digest(Data("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".utf8)).map { String(format: "%02x", $0) }.joined(),
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
        )
    }

    func testTheUpgradeCarriesTheKeyAndAnAsciiName() {
        let key = Data([1, 2, 3])
        let headers = DeviceSignature.headers(deviceId: "abc", publicKey: key, name: "Téléphone — Sara", timeMs: 5, signature: Data([9]), withKey: true)
        XCTAssertEqual(headers["X-Noxi-Device"], "abc")
        XCTAssertEqual(headers["X-Noxi-Time"], "5")
        XCTAssertEqual(headers["X-Noxi-Signature"], "CQ==")
        XCTAssertEqual(headers["X-Noxi-Key"], "AQID")
        XCTAssertEqual(headers["X-Noxi-Name"], "Tlphone  Sara")
        XCTAssertEqual(
            Set(DeviceSignature.headers(deviceId: "abc", publicKey: key, name: "x", timeMs: 5, signature: Data([9]), withKey: false).keys),
            ["X-Noxi-Device", "X-Noxi-Time", "X-Noxi-Signature"]
        )
    }

    // MARK: Frames

    func testAPermissionPromptItsClosingAndAPhoneAction() {
        let confirm = ChannelCodec.decode(
            #"{"type":"confirm","id":"r1","tool":"mcp__claude_ai_Gmail__send_message","app":"Gmail","action":"Send message","description":"Send an email","fields":[{"name":"To","value":"sara@example.com"}],"timeout_ms":120000}"#
        )
        XCTAssertEqual(confirm, .confirm(ConfirmPrompt(
            id: "r1",
            tool: "mcp__claude_ai_Gmail__send_message",
            app: "Gmail",
            action: "Send message",
            description: "Send an email",
            fields: [ConfirmField("To", "sara@example.com")],
            timeoutMs: 120_000
        )))
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"confirm_closed","id":"r1","reason":"timeout"}"#), .confirmClosed(id: "r1", reason: "timeout"))
        XCTAssertEqual(
            ChannelCodec.decode(#"{"type":"action","id":"a1","name":"set_reminder","args":{"text":"Tea","in_minutes":"20"}}"#),
            .action(id: "a1", name: "set_reminder", args: ["text": "Tea", "in_minutes": "20"])
        )
        XCTAssertEqual(ChannelCodec.decode(#"{"type":"action","id":"a1"}"#), .malformed(reason: "invalid 'action' frame"))
        XCTAssertEqual(
            ChannelTransport.onMessage(#"{"type":"action","id":"a1","name":"call","args":{"to":"Sara"}}"#, base: nil),
            .event(.actionRequest(id: "a1", name: "call", args: ["to": "Sara"]))
        )
        XCTAssertEqual(ChannelTransport.onMessage(#"{"type":"confirm_closed","id":"r1"}"#, base: nil), .event(.confirmClosed(id: "r1")))
    }

    func testThePhonesAssistantFrames() {
        XCTAssertEqual(ChannelCodec.encode(PhoneFrame.hello(platform: "ios", actions: ["call", "media"])), #"{"type":"hello","platform":"ios","actions":["call","media"]}"#)
        XCTAssertEqual(ChannelCodec.encode(PhoneFrame.confirmAnswer(id: "r1", allow: false)), #"{"type":"confirm_answer","id":"r1","allow":false}"#)
        XCTAssertEqual(ChannelCodec.encode(PhoneFrame.actionResult(id: "a1", ok: true, text: "Calling.")), #"{"type":"action_result","id":"a1","ok":true,"text":"Calling."}"#)
    }

    func testTheAssistantsFeaturesAndTheDeviceCheck() {
        let body = #"{"status":"ok","mode":"channel","clients":0,"tts":false,"auth":"required","device_keys":"required","features":["confirm","actions","notices","devices"]}"#
        XCTAssertEqual(
            HealthParser.parse(body),
            .channel(clients: 0, tts: false, authRequired: true, features: ["confirm", "actions", "notices", "devices"], deviceKeys: "required")
        )
        XCTAssertEqual(HealthParser.parse(#"{"mode":"channel","features":null}"#), .unknown)
    }

    func testAPhoneTheServerDoesNotKnowIsRefusedAndRetried() {
        XCTAssertEqual(ChannelTransport.onFailure(httpStatus: 403, error: IOErrorInfo(.other, message: "x"), opened: false), .retry(.notPaired))
        XCTAssertEqual(ConnectionTester.webSocketFailure(httpStatus: 403, error: IOErrorInfo(.other, message: "x")), .notPaired)
    }
}
