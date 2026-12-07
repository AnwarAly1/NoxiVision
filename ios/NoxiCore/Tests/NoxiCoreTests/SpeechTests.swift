import XCTest
@testable import NoxiCore

/// Port of android core/model SpeechTest.kt. (The voice-list parity test runs on the Kotlin side: it
/// reads Speech.swift.)
final class SpeechTests: XCTestCase {
    func testThePickerIsEldrinThenTenMoreVoices() {
        XCTAssertEqual(ElevenLabsVoices.all.count, 11)
        XCTAssertEqual(Set(ElevenLabsVoices.all.map(\.id)).count, 11)
        XCTAssertTrue(ElevenLabsVoices.all.contains { $0.id == ElevenLabsVoices.iosDefaultId })
    }

    func testTheDefaultIsEldrinABritishMan() {
        let first = ElevenLabsVoices.all.first!
        XCTAssertEqual(first.id, ElevenLabsVoices.defaultId)
        XCTAssertEqual(first.name, "Eldrin")
        XCTAssertEqual(first.gender, .male)
        XCTAssertTrue(first.description.contains("British"))
    }

    func testAnUnknownVoiceIdFallsBackToEldrin() {
        XCTAssertEqual(ElevenLabsVoices.byId("nope").name, "Eldrin")
        XCTAssertEqual(ElevenLabsVoices.byId(ElevenLabsVoices.iosDefaultId).name, "Rachel")
        XCTAssertEqual(ElevenLabsVoices.byId("CYw3kZ02Hs0563khs1Fj").name, "Dave")
    }

    func testThePhoneVoicesAreKokorosFourBritishMenGeorgeByDefault() {
        XCTAssertEqual(PhoneVoices.all.map(\.name), ["George", "Daniel", "Fable", "Lewis"])
        XCTAssertEqual(PhoneVoices.all.map(\.id), ["bm_george", "bm_daniel", "bm_fable", "bm_lewis"])
        XCTAssertEqual(PhoneVoices.byId(PhoneVoices.defaultId).name, "George")
        XCTAssertEqual(PhoneVoices.byId("af_heart").name, "George")
        XCTAssertEqual(SpeechSettings().phoneVoice, "bm_george")
        XCTAssertEqual(SpeechSettings(phoneVoice: "bm_lewis").coerced().phoneVoice, "bm_lewis")
        XCTAssertEqual(SpeechSettings(phoneVoice: "nope").coerced().phoneVoice, "bm_george")
    }

    func testLanguageTagsAreNormalized() {
        XCTAssertEqual(SpeechLanguages.normalize("ar_SA"), "ar-SA")
        XCTAssertEqual(SpeechLanguages.normalize(" AR-sa "), "ar-SA")
        XCTAssertEqual(SpeechLanguages.normalize("fr-FR"), "fr-FR")
        XCTAssertNil(SpeechLanguages.normalize(""))
        XCTAssertTrue(SpeechLanguages.isArabic("ar-MA"))
        XCTAssertFalse(SpeechLanguages.isArabic("arn-CL"))
    }

    func testThePickerOffersEnglishFrenchAndEveryReportedArabicLocale() {
        let support = RecognitionLanguages(
            installedOnDevice: ["en-US", "ar-SA"],
            pendingOnDevice: ["ar-EG"],
            supportedOnDevice: ["en-US", "fr-FR", "ar-SA", "ar-EG", "ar-AE"],
            online: ["en-US", "fr-FR", "ar-MA", "ar-SA", "de-DE"]
        )
        let options = SpeechLanguages.options(support: support, selected: "en-US")
        XCTAssertEqual(options.map(\.tag), ["en-US", "fr-FR", "ar-AE", "ar-EG", "ar-MA", "ar-SA"])
        XCTAssertEqual(options.first { $0.tag == "ar-SA" }, SpeechLanguageOption(tag: "ar-SA", onDevice: .installed, online: true))
        XCTAssertEqual(options.first { $0.tag == "ar-EG" }?.onDevice, .pending)
        XCTAssertEqual(options.first { $0.tag == "ar-AE" }, SpeechLanguageOption(tag: "ar-AE", onDevice: .downloadable, online: false))
        XCTAssertEqual(options.first { $0.tag == "ar-MA" }, SpeechLanguageOption(tag: "ar-MA", onDevice: OnDeviceStatus.none, online: true))
    }

    func testWithoutSupportInformationThePickerStillOffersArabicAndKeepsTheSavedChoice() {
        let options = SpeechLanguages.options(support: nil, selected: "ar-DZ")
        XCTAssertEqual(options.map(\.tag), ["en-US", "fr-FR", "ar", "ar-DZ"])
        XCTAssertTrue(options.allSatisfy { $0.onDevice == nil && $0.online == nil })
    }

    func testARecognizerThatCannotListItsLanguagesLeavesArabicOfferedAndUnknown() {
        var support = RecognitionLanguages(installedOnDevice: ["en-US"], supportedOnDevice: ["fr-FR", "de-DE"], complete: false)
        XCTAssertEqual(
            SpeechLanguages.options(support: support, selected: "en-US"),
            [
                SpeechLanguageOption(tag: "en-US", onDevice: .installed, online: false),
                SpeechLanguageOption(tag: "fr-FR", onDevice: .downloadable, online: false),
                SpeechLanguageOption(tag: "ar", onDevice: nil, online: nil),
            ]
        )
        // Every recognizer answered and none has Arabic: nothing is invented.
        support.complete = true
        XCTAssertEqual(SpeechLanguages.options(support: support, selected: "en-US").map(\.tag), ["en-US", "fr-FR"])
    }

    func testSpeechSettingsAreClampedAndNormalized() {
        XCTAssertEqual(SpeechSettings(languageTag: "ar_MA", pauseThresholdMs: 100).coerced(), SpeechSettings(languageTag: "ar-MA", pauseThresholdMs: 500))
        XCTAssertEqual(SpeechSettings(languageTag: "", pauseThresholdMs: 9_000).coerced(), SpeechSettings(languageTag: "en-US", pauseThresholdMs: 3_000))
    }

    /// Android `DataStoreSettingsRepositoryTest`: "Hey Meta" on and "Hey Claude" off by default.
    func testHeyMetaIsOnAndHeyClaudeOffByDefault() {
        XCTAssertTrue(SpeechSettings().heyMeta)
        XCTAssertFalse(SpeechSettings().wakeWord)
        XCTAssertFalse(SpeechSettings(heyMeta: false).coerced().heyMeta)
        XCTAssertTrue(SpeechSettings(wakeWord: true).coerced().wakeWord)
    }

    /// Android `StoredSettingsSerializerTest`: settings from before version 3 turn "Hey Claude" off once.
    func testSettingsFromBeforeVersion3TurnHeyClaudeOffAndKeepTheRest() {
        let stored = SpeechSettings(languageTag: "fr-FR", pauseThresholdMs: 2_000, wakeWord: true)
        let migrated = SettingsVersion.migrate(stored, from: 0)
        XCTAssertEqual(SettingsVersion.current, 3)
        XCTAssertFalse(migrated.wakeWord)
        XCTAssertTrue(migrated.heyMeta)
        XCTAssertEqual(migrated.languageTag, "fr-FR")
        XCTAssertEqual(migrated.pauseThresholdMs, 2_000)
        XCTAssertFalse(SettingsVersion.migrate(stored, from: 2).wakeWord)
    }

    func testHeyClaudeChosenAgainInVersion3StaysOn() {
        let chosen = SpeechSettings(wakeWord: true, heyMeta: false)
        XCTAssertEqual(SettingsVersion.migrate(chosen, from: 3), chosen)
    }

    func testTheElevenLabsKeyNeverAppearsInLogs() {
        let settings = ElevenLabsSettings(apiKey: "sk_secret")
        XCTAssertFalse(String(describing: settings).contains("sk_secret"))
        XCTAssertFalse(String(reflecting: settings).contains("sk_secret"))
        XCTAssertFalse(String(describing: AppSettings(elevenLabs: settings)).contains("sk_secret"))
        var dumped = ""
        dump(settings, to: &dumped)
        XCTAssertFalse(dumped.contains("sk_secret"))
        XCTAssertFalse(ElevenLabsSettings(apiKey: " ").enabled)
        XCTAssertTrue(settings.enabled)
    }
}
