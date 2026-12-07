import AVFoundation
import NoxiCore
import SwiftUI

/// Voice (Android `VoiceContent`, PARITY E9, J5, J6): "Hey Meta" and "Hey Claude", the speech language and the
/// pause before sending, the phone's voice for English replies, then the ElevenLabs key and voice.
///
/// iOS: the phone's voice is one of Apple's British male voices rather than Kokoro, and a language's
/// offline model is downloaded in iOS Settings, so there is no download button.
struct VoicePage: View {
    @ObservedObject var model: SettingsModel
    @State private var pickingLanguage = false
    @State private var pickingPhoneVoice = false
    @State private var pickingElevenLabsVoice = false

    var body: some View {
        if !model.speechAvailable {
            SectionFooter(SettingsStrings.speechUnavailable, color: Graphite.danger)
        }
        GroupedSection(nil, footer: SettingsStrings.wakeWordHelp) {
            NoxiCard {
                SwitchRow(
                    SettingsStrings.heyMeta,
                    subtitle: SettingsStrings.heyMetaShort,
                    isOn: Binding(get: { model.speech.heyMeta }, set: { model.onHeyMetaChange($0) })
                )
                RowDivider()
                SwitchRow(
                    SettingsStrings.wakeWord,
                    subtitle: SettingsStrings.wakeWordShort,
                    isOn: Binding(get: { model.speech.wakeWord }, set: { model.onWakeWordChange($0) })
                )
            }
            if let denied = model.wakeMicDenied {
                DeniedNotice(
                    message: denied.permanently ? SettingsStrings.wakeWordMicDeniedSettings : SettingsStrings.wakeWordMicDenied,
                    showsSettings: denied.permanently,
                    onOpenSettings: { model.openAppSettings() }
                )
            }
        }
        speechSection
        phoneVoiceSection
        repliesSection
    }

    // MARK: - Speech

    private var speechSection: some View {
        let tag = model.speech.languageTag
        let selected = model.languages.first { $0.tag == tag }
        let pause = SpeechSettings.pauseThresholdRangeMs
        return GroupedSection(SettingsStrings.sectionSpeech, footer: SettingsStrings.voiceHelp) {
            NoxiCard {
                ListRow(
                    SettingsStrings.speechLanguage,
                    subtitle: selected.flatMap(languageStatus),
                    value: languageDisplayName(tag),
                    chevron: true,
                    action: {
                        model.refreshLanguages()
                        pickingLanguage = true
                    }
                )
                RowDivider()
                SliderSetting(
                    label: SettingsStrings.pause,
                    value: SettingsStrings.pauseValue(Double(model.speech.pauseThresholdMs) / 1000),
                    position: Double(model.speech.pauseThresholdMs),
                    range: Double(pause.lowerBound)...Double(pause.upperBound),
                    steps: stepsBetween(pause.lowerBound, pause.upperBound, SpeechSettings.pauseThresholdStepMs),
                    onChange: { model.onPauseThresholdChange(Int64($0.rounded())) },
                    onChangeFinished: { model.savePauseThreshold() }
                )
            }
        }
        .noxiChoiceSheet(
            isPresented: $pickingLanguage,
            title: SettingsStrings.speechLanguage,
            options: model.languages,
            isSelected: { $0.tag == model.speech.languageTag },
            onSelect: { model.onSpeechLanguageSelected($0.tag) },
            footer: model.languagesLoading ? SettingsStrings.languageChecking : SettingsStrings.speechLanguageHelp
        ) { option in
            ChoiceText(
                title: languageDisplayName(option.tag),
                detail: [option.tag, languageStatus(option)].compactMap { $0 }.joined(separator: " · ")
            )
        }
    }

    // MARK: - The phone's voice

    /// Replies, first: the phone's own voice for English.
    private var phoneVoiceSection: some View {
        let choices = phoneVoiceChoices()
        return GroupedSection(
            SettingsStrings.sectionReplies,
            footer: SettingsStrings.phoneVoiceHelp + "\n\n" + SettingsStrings.phoneVoiceDownloadHint
        ) {
            NoxiCard {
                ListRow(
                    SettingsStrings.phoneVoice,
                    value: model.systemVoice?.name ?? SettingsStrings.phoneVoiceAutomatic,
                    chevron: true,
                    action: { pickingPhoneVoice = true }
                )
            }
        }
        .noxiChoiceSheet(
            isPresented: $pickingPhoneVoice,
            title: SettingsStrings.phoneVoice,
            options: choices,
            isSelected: { $0.id == selectedPhoneVoiceId },
            onSelect: { model.onSystemVoiceSelected($0.id) },
            footer: SettingsStrings.phoneVoiceDownloadHint
        ) { choice in
            ChoiceText(title: choice.name, detail: choice.detail)
        }
    }

    /// The saved voice when it is still on the phone; nil (best available) otherwise.
    private var selectedPhoneVoiceId: String? {
        model.systemVoice?.identifier
    }

    private func phoneVoiceChoices() -> [PhoneVoiceChoice] {
        var choices = [PhoneVoiceChoice(id: nil, name: SettingsStrings.phoneVoiceAutomatic, detail: nil)]
        for voice in model.britishVoices {
            choices.append(
                PhoneVoiceChoice(
                    id: voice.identifier,
                    name: voice.name,
                    detail: [voice.language, Self.qualityLabel(voice.quality)].joined(separator: " · ")
                )
            )
        }
        return choices
    }

    private static func qualityLabel(_ quality: AVSpeechSynthesisVoiceQuality) -> String {
        switch quality {
        case .premium: return SettingsStrings.voiceQualityPremium
        case .enhanced: return SettingsStrings.voiceQualityEnhanced
        default: return SettingsStrings.voiceQualityDefault
        }
    }

    // MARK: - ElevenLabs (PARITY J6)

    /// The app's own ElevenLabs key (in the Keychain) and, once a key is saved, its voice.
    private var repliesSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            NoxiCard {
                FormTextRow(
                    SettingsStrings.elevenLabsKey,
                    value: Binding(get: { model.elevenLabsKey }, set: { model.onElevenLabsKeyChange($0) }),
                    placeholder: SettingsStrings.notSet,
                    isSecure: !model.elevenLabsKeyVisible,
                    trailing: AnyView(
                        SecretRowActions(
                            visible: model.elevenLabsKeyVisible,
                            pasteLabel: SettingsStrings.elevenLabsKeyPaste,
                            showLabel: SettingsStrings.elevenLabsKeyShow,
                            hideLabel: SettingsStrings.elevenLabsKeyHide,
                            onPaste: { model.onElevenLabsKeyChange($0) },
                            onToggleVisible: { model.elevenLabsKeyVisible.toggle() }
                        )
                    )
                )
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.done)
                if model.elevenLabsEnabled {
                    RowDivider()
                    ListRow(
                        SettingsStrings.elevenLabsVoiceTitle,
                        value: ElevenLabsVoices.byId(model.elevenLabsVoiceId).name,
                        chevron: true,
                        action: { pickingElevenLabsVoice = true }
                    )
                }
            }
            if model.elevenLabsDirty || model.elevenLabsEnabled {
                HStack(spacing: 8) {
                    PillButton(
                        model.elevenLabsDirty || !model.elevenLabsEnabled ? SettingsStrings.save : SettingsStrings.saved,
                        style: .primary,
                        fullWidth: true
                    ) {
                        model.saveElevenLabsKey()
                    }
                    .disabled(!model.elevenLabsDirty)
                    PillButton(SettingsStrings.elevenLabsRemove, style: .danger, fullWidth: true) {
                        model.removeElevenLabsKey()
                    }
                    .disabled(!model.elevenLabsEnabled)
                }
            }
            SectionFooter(SettingsStrings.elevenLabsHelp)
            SectionFooter(SettingsStrings.voiceServerNote)
        }
        .noxiChoiceSheet(
            isPresented: $pickingElevenLabsVoice,
            title: SettingsStrings.elevenLabsVoiceTitle,
            options: ElevenLabsVoices.all,
            isSelected: { $0.id == model.elevenLabsVoiceId },
            onSelect: { model.onElevenLabsVoiceSelected($0.id) }
        ) { voice in
            ChoiceText(title: voice.name, detail: voice.description)
        }
    }
}

/// One of the phone-voice picker's choices: nil is the best voice on the phone.
private struct PhoneVoiceChoice {
    let id: String?
    let name: String
    let detail: String?
}

/// A choice's name, and under it what it is, in a picker's row.
private struct ChoiceText: View {
    let title: String
    let detail: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .noxiText(.body)
                .foregroundStyle(Graphite.ink)
            if let detail, !detail.isEmpty {
                Text(detail)
                    .noxiText(.caption)
                    .foregroundStyle(Graphite.label3)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// How the phone's recognizer handles the language; nil when the phone can't tell.
func languageStatus(_ option: SpeechLanguageOption) -> String? {
    switch option.onDevice {
    case .installed?: return SettingsStrings.languageInstalled
    case .pending?: return SettingsStrings.languagePending
    case .downloadable?: return SettingsStrings.languageDownloadable
    case .none?: return option.online == true ? SettingsStrings.languageOnline : SettingsStrings.languageUnsupported
    case nil: return nil
    }
}
