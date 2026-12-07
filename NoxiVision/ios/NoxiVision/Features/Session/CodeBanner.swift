import NoxiCore
import SwiftUI
import UIKit

/// The code toast (Android `CodeBanner`, iOS ContentView.swift:385-435, PARITY D4): the type and
/// value of a code the camera read, with Copy and Send to Claude. After a copy the copy button shows
/// a check until the banner closes 1.5 s later. Shaped as NoxForge's toast: the glyph in a round
/// surface step, the type in sentence case over the value, then the actions. A tap on the banner
/// closes it.
struct CodeBanner: View {
    let toast: CodeToast
    let canSend: Bool
    let onCopied: () -> Void
    let onSend: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        let shape = noxiRounded(Radius.card)
        HStack(spacing: 12) {
            ZStack {
                Circle().fill(Graphite.surface2)
                NoxiIconView(.qrCode, size: 18).foregroundStyle(Graphite.success)
            }
            .frame(width: 32, height: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(toast.code.type.label)
                    .noxiText(.captionStrong)
                    .foregroundStyle(Graphite.label2)
                Text(toast.code.value)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(2)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            CopyButton(copied: toast.copied) {
                NoxiHaptics.tick()
                UIPasteboard.general.string = toast.code.value
                onCopied()
            }
            RoundIconButton(
                .arrowUpward,
                accessibilityLabel: SessionStrings.codeSend,
                size: 40,
                container: Graphite.accent,
                pressedContainer: Graphite.accentPressed,
                tint: Graphite.onAccent
            ) {
                NoxiHaptics.confirm()
                onSend()
            }
            .disabled(!(canSend && !toast.copied))
        }
        .padding(.leading, 12)
        .padding(.trailing, 8)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity)
        .background(Graphite.surface)
        .overlay(shape.strokeBorder(Graphite.line, lineWidth: 1))
        .clipShape(shape)
        .contentShape(shape)
        .onTapGesture(perform: onDismiss)
        .accessibilityAction(named: SessionStrings.codeDismiss, onDismiss)
    }
}

/// Copy, then a check in success until the banner closes; disabled once copied, as on iOS.
private struct CopyButton: View {
    let copied: Bool
    let onCopy: () -> Void

    var body: some View {
        Button(action: onCopy) {
            ZStack {
                Circle().fill(copied ? Graphite.success.opacity(0.16) : Graphite.surface2)
                NoxiIconView(copied ? .check : .contentCopy, size: 18)
                    .foregroundStyle(copied ? Graphite.success : Graphite.ink)
            }
            .frame(width: 40, height: 40)
        }
        .buttonStyle(NoxiPressStyle(depth: PressDepth.small, wash: true, shape: Circle()))
        // Disabled once copied, but not dimmed (the press style has no disabled look): the check says what happened.
        .disabled(copied)
        .accessibilityLabel(copied ? SessionStrings.codeCopied : SessionStrings.codeCopy)
    }
}
