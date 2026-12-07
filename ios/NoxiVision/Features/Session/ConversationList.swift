import NoxiCore
import SwiftUI

/// The conversation (Android `ConversationList`, PARITY B7 Δ), in the conversation sheet: your
/// bubbles on the right, Claude's on the left, newest at the foot. Reply edits change a bubble in
/// place. Bubbles are surface steps on the sheet, yours one step higher.
struct ConversationList: View {
    let entries: [TranscriptEntry]
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ScrollViewReader { reader in
            ScrollView(.vertical) {
                LazyVStack(spacing: 8) {
                    ForEach(entries, id: \.listKey) { entry in
                        ConversationBubble(entry: entry)
                            .id(entry.listKey)
                    }
                }
                .padding(.vertical, 12)
                .padding(.horizontal, 8)
            }
            // The newest bubble rests on the field, as in a chat, also while an edit grows it.
            .defaultScrollAnchor(.bottom)
            .onChange(of: entries.count) {
                guard let last = entries.last else { return }
                withAnimation(Motion.respecting(reduceMotion, Motion.settle(duration: Motion.move))) {
                    reader.scrollTo(last.listKey, anchor: .bottom)
                }
            }
        }
    }
}

private extension TranscriptEntry {
    /// A reply and the message it answers can share an id, so the role is part of the key.
    var listKey: String { "\(role.rawValue):\(id)" }
}

private struct ConversationBubble: View {
    let entry: TranscriptEntry

    var body: some View {
        let isUser = entry.role == .user
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: Radius.md,
            bottomLeadingRadius: isUser ? Radius.md : Radius.xs,
            bottomTrailingRadius: isUser ? Radius.xs : Radius.md,
            topTrailingRadius: Radius.md,
            style: .circular
        )
        HStack(spacing: 0) {
            if isUser { Spacer(minLength: 60) }
            VStack(alignment: isUser ? .trailing : .leading, spacing: 4) {
                let role = isUser ? SessionStrings.roleYou : SessionStrings.roleClaude
                HStack(spacing: 4) {
                    // Not on iOS before: shows that Claude got a camera frame with this message.
                    if entry.withImage {
                        NoxiIconView(.photoCamera, size: 13)
                            .foregroundStyle(Graphite.label2)
                    }
                    Text(role)
                        .noxiText(.captionStrong)
                        .foregroundStyle(Graphite.label2)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(entry.withImage ? "\(role), \(SessionStrings.withImage)" : role)
                Text(entry.text)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.ink)
                    .multilineTextAlignment(isUser ? .trailing : .leading)
                    .textSelection(.enabled)
                if entry.notSent {
                    Text(SessionStrings.notSent)
                        .noxiText(.captionStrong)
                        .foregroundStyle(Graphite.danger)
                }
                if !entry.toolNames.isEmpty {
                    ToolBadges(names: entry.toolNames)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(shape.fill(isUser ? Graphite.surface3 : Graphite.surface))
            if !isUser { Spacer(minLength: 60) }
        }
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, alignment: isUser ? .trailing : .leading)
    }
}

/// iOS TranscriptView (PARITY B8): a wrench, the first two tool names, then "+N" for the rest.
struct ToolBadges: View {
    let names: [String]

    private static let shownTools = 2

    var body: some View {
        let shown = Array(names.prefix(Self.shownTools))
        let more = names.count - shown.count
        HStack(spacing: 4) {
            NoxiIconView(.tool, size: 12)
                .foregroundStyle(Graphite.accentText)
            ForEach(Array(shown.enumerated()), id: \.offset) { _, name in
                Text(name)
                    .noxiText(.floor)
                    .foregroundStyle(Graphite.accentText)
                    .lineLimit(1)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(noxiRounded(Radius.xs).fill(Graphite.accentSoft))
            }
            if more > 0 {
                Text("+\(more)")
                    .noxiText(.floor)
                    .foregroundStyle(Graphite.label3)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(SessionStrings.toolsUsed(names.joined(separator: ", ")))
    }
}
