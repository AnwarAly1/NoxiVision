import SwiftUI
import UIKit

/// The pasteboard's text, trimmed; nil when it holds no text (Android `rememberPaste`). Reading it
/// shows iOS's paste notice.
func pastedText() -> String? {
    guard let text = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty else {
        return nil
    }
    return text
}

/// Paste and show / hide, at the end of a secret's form row (Android `SecretRowActions`).
struct SecretRowActions: View {
    let visible: Bool
    let pasteLabel: String
    let showLabel: String
    let hideLabel: String
    let onPaste: (String) -> Void
    let onToggleVisible: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            RowIconButton(.contentPaste, accessibilityLabel: pasteLabel) {
                if let text = pastedText() { onPaste(text) }
            }
            RowIconButton(visible ? .visibilityOff : .visibility, accessibilityLabel: visible ? hideLabel : showLabel, action: onToggleVisible)
        }
    }
}

/// A status at the end of a row: its dot in the semantic colour, then the word in label 2.
struct StatusValue: View {
    let color: Color
    let text: String

    init(_ color: Color, _ text: String) {
        self.color = color
        self.text = text
    }

    var body: some View {
        HStack(spacing: 6) {
            StatusDot(color)
            Text(text)
                .noxiText(.supporting)
                .foregroundStyle(Graphite.label2)
        }
        .accessibilityElement(children: .combine)
    }
}

/// A slider in a card: its name and value on one line, the track under them (Android
/// `SliderSetting`). [onChange] gets each position while dragging; [onChangeFinished] once the drag
/// ends.
struct SliderSetting: View {
    let label: String
    let value: String
    let position: Double
    let range: ClosedRange<Double>
    let steps: Int
    let onChange: (Double) -> Void
    let onChangeFinished: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(label)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(value)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.label2)
            }
            .accessibilityHidden(true)
            NoxiSlider(
                value: Binding(get: { position }, set: onChange),
                in: range,
                steps: steps,
                onEditingChanged: { editing in
                    if !editing { onChangeFinished() }
                }
            )
            .accessibilityLabel(label)
            .accessibilityValue(value)
        }
        .padding(.leading, 16)
        .padding(.trailing, 16)
        .padding(.top, 14)
        .padding(.bottom, 4)
    }
}

/// Slider `steps`: the positions strictly between the two ends (Android `stepsBetween`).
func stepsBetween(_ first: Int64, _ last: Int64, _ step: Int64) -> Int {
    Int((last - first) / step - 1)
}

/// A permission a setting needed was refused: why, in danger, and app settings when only they can
/// grant it now (Android `BluetoothDeniedNotice`, `WakeMicDeniedNotice`, `LocationDeniedNotice`).
struct DeniedNotice: View {
    let message: String
    let showsSettings: Bool
    let onOpenSettings: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionFooter(message, color: Graphite.danger)
            if showsSettings {
                PillButton(SettingsStrings.openAppSettings, small: true, action: onOpenSettings)
            }
        }
        .padding(.top, 4)
    }
}

/// A verdict line: a glyph in its status colour, then what was found in ink (Android `ResultLine`).
struct ResultLine: View {
    let ok: Bool
    let text: String

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            NoxiIconView(ok ? .checkCircle : .error, size: 20)
                .foregroundStyle(ok ? Graphite.success : Graphite.danger)
                .accessibilityHidden(true)
            Text(text)
                .noxiText(.supporting)
                .foregroundStyle(Graphite.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
    }
}
