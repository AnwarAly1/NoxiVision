import SwiftUI

/// An error, shaped as NoxForge's toast (Android `ErrorBanner`, PARITY B10): the error glyph in
/// danger on a round surface step, the message (three lines), an optional action pill and a close
/// button. It floats, so it is the one card with a hairline and a shadow. It stays until closed or
/// acted on; the caller places it (above the caption in the session).
struct ErrorBanner: View {
    let message: String
    var actionLabel: String?
    var onAction: (() -> Void)?
    let onDismiss: () -> Void

    init(_ message: String, actionLabel: String? = nil, onAction: (() -> Void)? = nil, onDismiss: @escaping () -> Void) {
        self.message = message
        self.actionLabel = actionLabel
        self.onAction = onAction
        self.onDismiss = onDismiss
    }

    var body: some View {
        let shape = noxiRounded(Radius.card)
        HStack(spacing: 12) {
            ZStack {
                Circle().fill(Graphite.surface2)
                NoxiIconView(.error, size: 18)
                    .foregroundStyle(Graphite.danger)
            }
            .frame(width: 32, height: 32)
            Text(message)
                .noxiText(.supporting)
                .foregroundStyle(Graphite.ink)
                .lineLimit(3)
                .truncationMode(.tail)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let actionLabel, let onAction {
                PillButton(actionLabel, small: true, action: onAction)
            }
            RoundIconButton(
                .close,
                accessibilityLabel: NoxiStrings.actionDismiss,
                iconSize: 18,
                container: .clear,
                pressedContainer: Graphite.surface2,
                tint: Graphite.label2,
                action: onDismiss
            )
        }
        .padding(.leading, 12)
        .padding(.trailing, 4)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity)
        .background(Graphite.surface)
        .overlay(shape.strokeBorder(Graphite.line, lineWidth: 1))
        .clipShape(shape)
        .shadow(color: Color.black.opacity(0.4), radius: 12, x: 0, y: 6)
    }
}
