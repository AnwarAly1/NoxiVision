import NoxiCore
import SwiftUI

/// The conversation, as a sheet over the camera (Android `ConversationSheet`, DESIGN.md §9): every
/// message, newest at the foot, the field to type (PARITY B1), and New conversation (PARITY L4 Δ:
/// iOS's Reset, moved here so it is never one stray tap away). [focusInput] opens it ready to type.
/// Most of the screen (88 %), with the camera still showing above it.
struct ConversationSheet: View {
    let entries: [TranscriptEntry]
    @Binding var draft: String
    let sendEnabled: Bool
    let onSend: () -> Void
    let onNewConversation: () -> Void
    let focusInput: Bool
    let onClose: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            NoxiSheetGrabber()
            HStack(spacing: 8) {
                Text(SessionStrings.conversationTitle)
                    .noxiText(.heading)
                    .foregroundStyle(Graphite.ink)
                    .accessibilityAddTraits(.isHeader)
                    .frame(maxWidth: .infinity, alignment: .leading)
                RoundIconButton(.editSquare, accessibilityLabel: SessionStrings.newConversation) {
                    NoxiHaptics.tick()
                    onNewConversation()
                }
                .disabled(entries.isEmpty)
                RoundIconButton(.close, accessibilityLabel: SessionStrings.conversationClose, action: onClose)
            }
            .padding(.leading, 24)
            .padding(.trailing, 16)
            .padding(.bottom, 8)
            ZStack {
                if entries.isEmpty {
                    Text(SessionStrings.conversationEmpty)
                        .noxiText(.body)
                        .foregroundStyle(Graphite.label3)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 40)
                } else {
                    // Fills the space, so the newest message rests on the field, as in a chat.
                    ConversationList(entries: entries)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            MessageInput(
                draft: $draft,
                sendEnabled: sendEnabled,
                onSend: {
                    NoxiHaptics.confirm()
                    onSend()
                },
                focusInput: focusInput
            )
            .padding(.leading, 16)
            .padding(.trailing, 16)
            .padding(.top, 8)
            .padding(.bottom, 16)
        }
        .foregroundStyle(Graphite.ink)
        .presentationDetents([.fraction(0.88)])
        .presentationDragIndicator(.hidden)
        .presentationBackground(Graphite.elevated)
        .presentationCornerRadius(Radius.card)
        .noxiTheme()
    }
}

/// PARITY B1: one to four lines, a send button once there is text, Return sends.
private struct MessageInput: View {
    @Binding var draft: String
    let sendEnabled: Bool
    let onSend: () -> Void
    let focusInput: Bool
    @FocusState private var focused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Half a one-line field's height: a pill until it grows.
    private static let fieldRadius: CGFloat = 28

    private var hasText: Bool { !draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Self.fieldRadius, style: .circular)
        HStack(spacing: 0) {
            TextField(
                SessionStrings.inputPlaceholder,
                text: Binding(get: { draft }, set: onEdit),
                prompt: Text(SessionStrings.inputPlaceholder).foregroundStyle(Graphite.label3),
                axis: .vertical
            )
            .lineLimit(1...4)
            .noxiText(.body)
            .foregroundStyle(Graphite.ink)
            .tint(Graphite.ink)
            .textInputAutocapitalization(.sentences)
            .submitLabel(.send)
            .onSubmit(sendIfReady)
            .focused($focused)
            .padding(.leading, 20)
            .padding(.trailing, 12)
            .padding(.vertical, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            if hasText {
                RoundIconButton(
                    .arrowUpward,
                    accessibilityLabel: SessionStrings.actionSend,
                    container: Graphite.accent,
                    pressedContainer: Graphite.accentPressed,
                    tint: Graphite.onAccent,
                    action: onSend
                )
                .disabled(!sendEnabled)
                .transition(reduceMotion ? AnyTransition.identity : AnyTransition.opacity.combined(with: .scale))
            }
        }
        .padding(.trailing, 6)
        .background(shape.fill(Graphite.surface2))
        .overlay {
            if focused {
                shape.strokeBorder(Graphite.ink, lineWidth: 1.5)
            }
        }
        .noxiAnimation(Motion.standard(duration: Motion.fade), value: hasText)
        .task {
            guard focusInput else { return }
            // The field takes the focus once the sheet has risen.
            try? await Task.sleep(nanoseconds: UInt64(Motion.move * 1_000_000_000))
            focused = true
        }
    }

    /// A vertical field puts Return into the text; Return alone at the end sends, as Android's
    /// Send key does. Pasted text keeps its line breaks.
    private func onEdit(_ next: String) {
        if next == draft + "\n" {
            sendIfReady()
            return
        }
        draft = next
    }

    private func sendIfReady() {
        if sendEnabled && hasText { onSend() }
    }
}
