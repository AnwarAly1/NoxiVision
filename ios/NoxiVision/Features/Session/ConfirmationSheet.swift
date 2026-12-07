import NoxiCore
import SwiftUI

extension View {
    /// The assistant's confirmation over any screen (Android `ConfirmationHost`, ARCHITECTURE.md §6.8),
    /// as a permission's rationale shows over them. The same confirmation is read aloud and takes a
    /// spoken yes or no.
    func noxiConfirmations(_ session: SessionController) -> some View {
        modifier(ConfirmationHost(assistant: session.assistant, session: session))
    }
}

/// The confirmation shown, by its id.
private struct ShownConfirmation: Identifiable {
    let confirmation: Confirmation
    var id: String { confirmation.id }
}

private struct ConfirmationHost: ViewModifier {
    @ObservedObject var assistant: AssistantController
    @ObservedObject var session: SessionController
    /// The confirmation on the sheet now.
    @State private var displayed: String?
    /// The one whose sheet is leaving (answered or swiped away): it is not shown again.
    @State private var closed: String?
    /// The one answered with a button: its sheet's leaving is not a Cancel.
    @State private var answered: String?

    func body(content: Content) -> some View {
        content.noxiSheet(item: shown) { item, closer in
            ConfirmSheetContent(
                confirmation: item.confirmation,
                listening: session.state.voiceConfirm == item.id,
                onAnswer: { answer in
                    answered = item.id
                    closer.close { assistant.answer(item.id, answer) }
                }
            )
            .onAppear { displayed = item.id }
            .onDisappear {
                // Swiped away or tapped outside: Cancel, as on Android. One answered aloud or on a
                // notification is no longer pending.
                if answered != item.id, assistant.pending?.id == item.id { assistant.answer(item.id, .deny) }
            }
        }
    }

    private var shown: Binding<ShownConfirmation?> {
        Binding(
            get: {
                guard let confirmation = assistant.pending, confirmation.id != closed else { return nil }
                return ShownConfirmation(confirmation: confirmation)
            },
            set: { item in if item == nil, let displayed { closed = displayed } }
        )
    }
}

/**
 * The rationale sheet's layout (DESIGN.md §9, Android `ConfirmSheet`): the kind's glyph on a tile,
 * who acts and what, then exactly what goes out, field by field, and the answer buttons: the verb,
 * the other way when one is offered ("WhatsApp"), "Always allow" for a tool that only reads, and Cancel.
 */
struct ConfirmSheetContent: View {
    let confirmation: Confirmation
    let listening: Bool
    let onAnswer: (ConfirmAnswer) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            IconTile(Self.icon(confirmation.kind), tint: Graphite.ink, size: 56, iconSize: 28, radius: Radius.tile)
            VStack(alignment: .leading, spacing: 4) {
                Text(confirmation.app)
                    .noxiText(.captionStrong)
                    .foregroundStyle(Graphite.label3)
                Text(AssistantStrings.title(confirmation))
                    .noxiText(.title)
                    .foregroundStyle(Graphite.ink)
                    .accessibilityAddTraits(.isHeader)
            }
            if let description = confirmation.description {
                Text(description)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.label2)
            }
            if !confirmation.fields.isEmpty {
                NoxiCard {
                    ForEach(Array(confirmation.fields.enumerated()), id: \.offset) { index, field in
                        if index > 0 { RowDivider() }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(field.name)
                                .noxiText(.captionStrong)
                                .foregroundStyle(Graphite.label3)
                            Text(field.value)
                                .noxiText(.body)
                                .foregroundStyle(Graphite.ink)
                                .textSelection(.enabled)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 12)
                    }
                }
            }
            if listening { SectionFooter(confirmation.alternate.map(AssistantStrings.voiceAlternate) ?? AssistantStrings.voice) }
            VStack(spacing: 8) {
                PillButton(ConfirmVerb.of(confirmation).title, style: .primary, fullWidth: true) { onAnswer(.allow) }
                if let alternate = confirmation.alternate {
                    PillButton(alternate, style: .tinted, fullWidth: true) { onAnswer(.alternate) }
                }
                if confirmation.offerAlways {
                    PillButton(AssistantStrings.always, style: .tinted, fullWidth: true) { onAnswer(.always) }
                }
                PillButton(AssistantStrings.cancel, style: .ghost, fullWidth: true) { onAnswer(.deny) }
            }
            .padding(.top, 8)
            if confirmation.offerAlways { SectionFooter(AssistantStrings.alwaysFooter) }
        }
        .padding(.horizontal, 24)
        .padding(.top, 8)
        .padding(.bottom, 32)
    }

    static func icon(_ kind: ConfirmKind) -> NoxiIcon {
        switch kind {
        case .call: return .call
        case .text: return .sms
        case .reply: return .reply
        case .email: return .mail
        case .calendar: return .event
        case .screen: return .smartphone
        case .other: return .assistant
        }
    }
}
