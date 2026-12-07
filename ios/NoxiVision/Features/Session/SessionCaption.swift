import NoxiCore
import SwiftUI

/// What the caption shows, most urgent first (Android `CaptionContent`).
enum CaptionContent: Equatable {
    /// The words heard so far (PARITY E5).
    case listening(words: String)
    /// A reply is on its way: the question, and the server's hint when it sent one (PARITY B5).
    case thinking(question: String?, hint: String?)
    /// The last exchange: the question in one line, the answer under it (PARITY B7 Δ).
    case exchange(question: String?, answer: TranscriptEntry?)
    /// Not connected: why, and where to (PARITY A7); the capsule says the state itself.
    case connection(ConnectionState, host: String?)
    /// Wake mode between conversations (Phase 8).
    case wake(WakeHint)
}

func captionContent(_ state: SessionUiState) -> CaptionContent? {
    if let words = state.liveTranscript { return .listening(words: words) }
    let connected = state.connection == .connected
    if !connected && state.configured { return .connection(state.connection, host: state.host) }
    let lastQuestion = state.transcript.last(where: { $0.role == .user })?.text
    if state.awaitingReply || state.thinking != nil { return .thinking(question: lastQuestion, hint: state.thinking) }
    if let last = state.transcript.last {
        let answer = last.role == .assistant ? last : nil
        let question = answer != nil
            ? state.transcript.dropLast().last(where: { $0.role == .user })?.text
            : last.text
        return .exchange(question: question, answer: answer)
    }
    return state.wakeHint.map { .wake($0) }
}

/// The caption (Android `SessionCaption`): over the camera, above the deck, on the bar colour so it
/// reads over any picture. A tap opens the whole conversation when there is one.
struct SessionCaption: View {
    let content: CaptionContent
    let onOpenConversation: () -> Void

    /// The answer's first four lines are enough to know what it said; the sheet has the rest.
    private static let captionLines = 4

    private var opens: Bool {
        switch content {
        case .exchange, .thinking: return true
        default: return false
        }
    }

    var body: some View {
        let shape = noxiRounded(Radius.card)
        Group {
            if opens {
                Button(action: onOpenConversation) { card }
                    .buttonStyle(NoxiPressStyle(depth: PressDepth.none, wash: true, shape: shape))
                    .accessibilityHint(SessionStrings.captionOpen)
            } else {
                card
            }
        }
    }

    private var card: some View {
        VStack(alignment: .leading, spacing: 4) {
            inner
        }
        .padding(.leading, 16)
        .padding(.trailing, 16)
        .padding(.top, 12)
        .padding(.bottom, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(noxiRounded(Radius.card).fill(Graphite.bar))
        .contentShape(noxiRounded(Radius.card))
    }

    @ViewBuilder
    private var inner: some View {
        switch content {
        case .listening(let words):
            CaptionHeader(SessionStrings.captionListening, icon: .graphicEq, iconTint: Graphite.danger)
            Text(words.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "…" : words)
                .noxiText(.heading)
                .foregroundStyle(Graphite.ink)
                .lineLimit(3)
                .truncationMode(.tail)
        case .thinking(let question, let hint):
            if let question {
                CaptionHeader(SessionStrings.captionYou(question), trailing: .forum)
            }
            HStack(spacing: 8) {
                NoxiSpinner(color: Graphite.label2, track: Graphite.label4, lineWidth: 2, size: 16)
                Text(hint ?? SessionStrings.captionThinking)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.label2)
                    .lineLimit(2)
                    .truncationMode(.tail)
            }
        case .exchange(let question, let answer):
            if let question {
                CaptionHeader(SessionStrings.captionYou(question), trailing: .forum)
            }
            if let answer {
                Text(answer.text)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(Self.captionLines)
                    .truncationMode(.tail)
                if !answer.toolNames.isEmpty {
                    ToolBadges(names: answer.toolNames)
                }
            }
        case .connection(let state, let host):
            // The capsule already says the state; the caption says why, and where to.
            if let detail = connectionDetail(state) {
                Text(detail)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(3)
                    .truncationMode(.tail)
            }
            if let host {
                Text(SessionStrings.server(host))
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.label3)
            }
        case .wake(let hint):
            let text = Self.wakeText(hint)
            CaptionHeader(
                text.title,
                icon: text.icon,
                iconTint: hint == .micNeeded ? Graphite.label2 : Graphite.accent,
                strong: true
            )
            Text(text.body)
                .noxiText(.supporting)
                .foregroundStyle(Graphite.label2)
        }
    }

    /// Resting between conversations: "Hey Claude", the mic needed, "Hey Meta", or a tap.
    private static func wakeText(_ hint: WakeHint) -> (title: String, body: String, icon: NoxiIcon) {
        switch hint {
        case .listening: return (SessionStrings.wakeTitle, SessionStrings.wakeBody, .graphicEq)
        case .micNeeded: return (SessionStrings.wakeMicTitle, SessionStrings.wakeMicBody, .micOff)
        case .heyMeta: return (SessionStrings.heyMetaTitle, SessionStrings.heyMetaBody, .eyeglasses)
        case .tap: return (SessionStrings.restTitle, SessionStrings.restBody, .mic)
        }
    }
}

/// The caption's first line: what it is about, in caption type, with an optional glyph each side.
private struct CaptionHeader: View {
    let text: String
    var icon: NoxiIcon?
    var iconTint: Color = Graphite.label3
    var trailing: NoxiIcon?
    var strong = false

    init(_ text: String, icon: NoxiIcon? = nil, iconTint: Color = Graphite.label3, trailing: NoxiIcon? = nil, strong: Bool = false) {
        self.text = text
        self.icon = icon
        self.iconTint = iconTint
        self.trailing = trailing
        self.strong = strong
    }

    var body: some View {
        HStack(spacing: 8) {
            if let icon {
                NoxiIconView(icon, size: 16).foregroundStyle(iconTint)
            }
            Text(text)
                // titleSmall is 16 / 600 on 1.3; labelMedium 13 / 500.
                .noxiText(strong ? .bodyStrong : .captionStrong)
                .foregroundStyle(strong ? Graphite.ink : Graphite.label3)
                .lineLimit(1)
                .truncationMode(.tail)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let trailing {
                NoxiIconView(trailing, size: 16).foregroundStyle(Graphite.label3)
            }
        }
    }
}
