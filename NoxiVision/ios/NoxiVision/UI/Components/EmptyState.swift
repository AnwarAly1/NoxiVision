import SwiftUI

/// An empty state's frame (Android `SessionScreen` `EmptyState`): centred, 12 pt between its parts,
/// on a `Graphite.bar` card over the camera (radius 22, 24 pt inside, 24 pt from the sides), or
/// plain with a clear [background] on the ground.
struct EmptyStateCard<Content: View>: View {
    var background: Color
    let content: Content

    init(background: Color = Graphite.bar, @ViewBuilder content: () -> Content) {
        self.background = background
        self.content = content()
    }

    var body: some View {
        VStack(spacing: 12) {
            content
        }
        .multilineTextAlignment(.center)
        .padding(24)
        .background(noxiRounded(Radius.card).fill(background))
        .padding(.horizontal, 24)
    }
}

/// An empty state (DESIGN.md §9): the logo or a glyph, a title, one sentence, one action. Never an
/// illustration. The full form (the welcome: the 176 pt logo, 24 / 600 title, 16 / 400 body, a 52 pt
/// primary button) or [compact] (a notice: a 36 pt glyph, 20 / 600, 14 / 400, a 44 pt button).
struct EmptyState: View {
    enum Art {
        case logo
        case icon(NoxiIcon)
    }

    let art: Art
    let title: String
    var message: String?
    var actionTitle: String?
    var action: (() -> Void)?
    var compact: Bool
    var background: Color

    init(
        art: Art,
        title: String,
        message: String? = nil,
        actionTitle: String? = nil,
        compact: Bool = false,
        background: Color = Graphite.bar,
        action: (() -> Void)? = nil
    ) {
        self.art = art
        self.title = title
        self.message = message
        self.actionTitle = actionTitle
        self.compact = compact
        self.background = background
        self.action = action
    }

    var body: some View {
        EmptyStateCard(background: background) {
            switch art {
            case .logo:
                NoxiLogo(width: 176)
                    .padding(.bottom, 4)
            case .icon(let icon):
                NoxiIconView(icon, size: 36)
                    .foregroundStyle(Graphite.label2)
            }
            Text(title)
                .noxiText(compact ? .heading : .title)
                .foregroundStyle(Graphite.ink)
                .accessibilityAddTraits(.isHeader)
            if let message {
                Text(message)
                    .noxiText(compact ? .supporting : .body)
                    .foregroundStyle(Graphite.label2)
            }
            if let actionTitle, let action {
                PillButton(actionTitle, style: .primary, small: compact, action: action)
                    .padding(.top, compact ? 0 : 8)
            }
        }
    }

    /// Not set up: the logo, what the app needs, Open settings (Android `WelcomeContent`).
    static func welcome(onOpenSettings: @escaping () -> Void) -> EmptyState {
        EmptyState(
            art: .logo,
            title: NoxiStrings.sessionWelcomeTitle,
            message: NoxiStrings.sessionWelcomeBody,
            actionTitle: NoxiStrings.sessionActionOpenSettings,
            action: onOpenSettings
        )
    }
}
