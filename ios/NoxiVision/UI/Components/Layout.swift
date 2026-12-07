import SwiftUI

/// A rounded rectangle with circular corners, as Compose's `RoundedCornerShape` draws them.
func noxiRounded(_ radius: CGFloat) -> RoundedRectangle {
    RoundedRectangle(cornerRadius: radius, style: .circular)
}

// MARK: - Cards and sections

/// `.card`: a filled surface one step off the ground, radius 22, no border, no shadow. A group of
/// rows is one card; a heading, a footer and a button stand on the ground.
struct NoxiCard<Content: View>: View {
    var color: Color
    let content: Content

    init(color: Color = Graphite.surface, @ViewBuilder content: () -> Content) {
        self.color = color
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(color)
        .clipShape(noxiRounded(Radius.card))
    }
}

/// `.sect-t`: a section's name above its card, sentence case, 13 / 500 in label 3.
struct SectionLabel: View {
    let text: String

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        Text(text)
            .noxiText(.captionStrong)
            .foregroundStyle(Graphite.label3)
            .padding(.horizontal, 2)
            .accessibilityAddTraits(.isHeader)
    }
}

/// `.sect-f`: what a section's card does, under it: 13 / 400 on a 19.5 line.
struct SectionFooter: View {
    let text: String
    var color: Color

    init(_ text: String, color: Color = Graphite.label3) {
        self.text = text
        self.color = color
    }

    var body: some View {
        Text(text)
            .noxiText(.footer)
            .foregroundStyle(color)
            .padding(.horizontal, 2)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// `.sect` (Android `Section`): a name, the content (usually one `NoxiCard`) and an optional
/// footer, 8 pt apart.
struct GroupedSection<Content: View>: View {
    let title: String?
    var footer: String?
    var footerColor: Color
    let content: Content

    init(_ title: String?, footer: String? = nil, footerColor: Color = Graphite.label3, @ViewBuilder content: () -> Content) {
        self.title = title
        self.footer = footer
        self.footerColor = footerColor
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title {
                SectionLabel(title)
            }
            content
            if let footer {
                SectionFooter(footer, color: footerColor)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// `.lrow + .lrow::before`: the 1 pt hairline between two rows, flush with their text: [inset] 16
/// for text rows, `Spacing.rowInsetGlyph` after a glyph, `Spacing.rowInsetTile` after a tile.
struct RowDivider: View {
    var inset: CGFloat = 16

    var body: some View {
        Rectangle()
            .fill(Graphite.separator)
            .frame(height: 1)
            .padding(.leading, inset)
            .accessibilityHidden(true)
    }
}

// MARK: - Rows

/// `.lrow` (Android `ListRow`): a glyph in a 22 pt rail (or a [leading] tile), the title and an
/// optional subtitle, a value in label 2 (at most 45 % of the row, wrapping on the right), a
/// [trailing] control, a chevron in label 4. At least 54 pt tall. With an [action] the whole row is
/// a button whose press washes the row in ink.
struct ListRow: View {
    let title: String
    var subtitle: String?
    var subtitleColor: Color
    var icon: NoxiIcon?
    var iconTint: Color
    var leading: AnyView?
    var value: String?
    var valueColor: Color
    var trailing: AnyView?
    var chevron: Bool
    var chevronIcon: NoxiIcon
    var titleColor: Color
    var subtitleMaxLines: Int?
    var accessibilityHint: String?
    var action: (() -> Void)?

    init(
        _ title: String,
        subtitle: String? = nil,
        subtitleColor: Color = Graphite.label3,
        icon: NoxiIcon? = nil,
        iconTint: Color = Graphite.label2,
        leading: AnyView? = nil,
        value: String? = nil,
        valueColor: Color = Graphite.label2,
        trailing: AnyView? = nil,
        chevron: Bool = false,
        chevronIcon: NoxiIcon = .chevronRight,
        titleColor: Color = Graphite.ink,
        subtitleMaxLines: Int? = nil,
        accessibilityHint: String? = nil,
        action: (() -> Void)? = nil
    ) {
        self.title = title
        self.subtitle = subtitle
        self.subtitleColor = subtitleColor
        self.icon = icon
        self.iconTint = iconTint
        self.leading = leading
        self.value = value
        self.valueColor = valueColor
        self.trailing = trailing
        self.chevron = chevron
        self.chevronIcon = chevronIcon
        self.titleColor = titleColor
        self.subtitleMaxLines = subtitleMaxLines
        self.accessibilityHint = accessibilityHint
        self.action = action
    }

    var body: some View {
        if let action {
            Button(action: action) {
                content
            }
            .buttonStyle(.noxiRow)
            .noxiAccessibilityHint(accessibilityHint)
        } else {
            content
        }
    }

    private var content: some View {
        HStack(spacing: 12) {
            if let leading {
                leading
            } else if let icon {
                NoxiIconView(icon, size: 20)
                    .foregroundStyle(iconTint)
                    .frame(width: 22)
            }
            TitleValueLayout(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .noxiText(.body)
                        .foregroundStyle(titleColor)
                    if let subtitle {
                        Text(subtitle)
                            .noxiText(.caption)
                            .foregroundStyle(subtitleColor)
                            .lineLimit(subtitleMaxLines)
                            .truncationMode(.tail)
                    }
                }
                if let value {
                    Text(value)
                        .noxiText(.body)
                        .foregroundStyle(valueColor)
                        .multilineTextAlignment(.trailing)
                        .lineLimit(2)
                        .truncationMode(.tail)
                }
            }
            if let trailing {
                trailing
            }
            if chevron {
                NoxiIconView(chevronIcon, size: 20)
                    .foregroundStyle(Graphite.label4)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
        .contentShape(Rectangle())
    }
}

/// The title column takes the row; a value beside it takes at most [valueFraction] of the width
/// (Android `.lrow-v`, `maxWidthFraction(0.45)`), so a long value wraps on the right instead of
/// squeezing the title. Both are centred vertically.
struct TitleValueLayout: Layout {
    var spacing: CGFloat = 12
    var valueFraction: CGFloat = 0.45

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let m = measure(width: proposal.width, subviews: subviews)
        return CGSize(width: m.width, height: m.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let m = measure(width: bounds.width, subviews: subviews)
        if let title = subviews.first {
            title.place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: ProposedViewSize(width: m.titleWidth, height: nil))
        }
        if subviews.count > 1 {
            subviews[1].place(at: CGPoint(x: bounds.maxX, y: bounds.midY), anchor: .trailing, proposal: ProposedViewSize(width: m.valueWidth, height: nil))
        }
    }

    private struct Measured {
        var width: CGFloat
        var height: CGFloat
        var titleWidth: CGFloat
        var valueWidth: CGFloat
    }

    private func measure(width: CGFloat?, subviews: Subviews) -> Measured {
        guard let title = subviews.first else { return Measured(width: 0, height: 0, titleWidth: 0, valueWidth: 0) }
        let value = subviews.count > 1 ? subviews[1] : nil
        guard let width, width.isFinite else {
            // The ideal size: both at their natural widths.
            let t = title.sizeThatFits(.unspecified)
            let v = value?.sizeThatFits(.unspecified) ?? .zero
            let gap = value == nil ? 0 : spacing
            return Measured(width: t.width + gap + v.width, height: max(t.height, v.height), titleWidth: t.width, valueWidth: v.width)
        }
        var valueSize = CGSize.zero
        if let value {
            valueSize = value.sizeThatFits(ProposedViewSize(width: max(0, width * valueFraction), height: nil))
        }
        let gap = value == nil ? 0 : spacing
        let titleWidth = max(0, width - valueSize.width - gap)
        let titleSize = title.sizeThatFits(ProposedViewSize(width: titleWidth, height: nil))
        return Measured(width: width, height: max(titleSize.height, valueSize.height), titleWidth: titleWidth, valueWidth: valueSize.width)
    }
}

/// A row that names a setting and switches it: a tap anywhere on the row toggles, and VoiceOver
/// reads it as the system's switch (Android `ListRow(role = Role.Switch, trailing = NoxiSwitch)`).
struct SwitchRow: View {
    let title: String
    var subtitle: String?
    var subtitleColor: Color
    var icon: NoxiIcon?
    var leading: AnyView?
    @Binding var isOn: Bool

    init(
        _ title: String,
        subtitle: String? = nil,
        subtitleColor: Color = Graphite.label3,
        icon: NoxiIcon? = nil,
        leading: AnyView? = nil,
        isOn: Binding<Bool>
    ) {
        self.title = title
        self.subtitle = subtitle
        self.subtitleColor = subtitleColor
        self.icon = icon
        self.leading = leading
        _isOn = isOn
    }

    var body: some View {
        ListRow(
            title,
            subtitle: subtitle,
            subtitleColor: subtitleColor,
            icon: icon,
            leading: leading,
            trailing: AnyView(NoxiSwitchTrack(isOn: isOn)),
            action: { isOn.toggle() }
        )
        .accessibilityRepresentation {
            Toggle(isOn: $isOn) {
                Text(title)
                if let subtitle {
                    Text(subtitle)
                }
            }
            .toggleStyle(.switch)
        }
    }
}

/// A subject of the Settings index (DESIGN.md §9, §11.4): a 32 pt tile in surface 2, the subject,
/// what it is set to (two lines at most, in [summaryColor]: label 3, or warning when it needs the
/// person), a chevron. Separate subject rows with `RowDivider(inset: Spacing.rowInsetTile)`.
struct SubjectRow: View {
    let icon: NoxiIcon
    let title: String
    var summary: String?
    var summaryColor: Color
    let action: () -> Void

    init(_ title: String, icon: NoxiIcon, summary: String? = nil, summaryColor: Color = Graphite.label3, action: @escaping () -> Void) {
        self.title = title
        self.icon = icon
        self.summary = summary
        self.summaryColor = summaryColor
        self.action = action
    }

    var body: some View {
        ListRow(
            title,
            subtitle: summary,
            subtitleColor: summaryColor,
            leading: AnyView(IconTile(icon)),
            chevron: true,
            subtitleMaxLines: 2,
            action: action
        )
    }
}

// MARK: - Tiles and chips

/// A settings glyph on a neutral tile (`.set-cats .lrow-i`): 32 pt, radius 10, surface 2. A mode's
/// tile shows its SF Symbol, in the mode's own colour (DESIGN.md §2.5).
struct IconTile: View {
    enum Glyph {
        case icon(NoxiIcon)
        case mode(String)
    }

    let glyph: Glyph
    var tint: Color
    var container: Color
    var size: CGFloat
    var iconSize: CGFloat
    var radius: CGFloat

    init(
        _ icon: NoxiIcon,
        tint: Color = Graphite.label2,
        container: Color = Graphite.surface2,
        size: CGFloat = 32,
        iconSize: CGFloat = 18,
        radius: CGFloat = Radius.sm
    ) {
        self.init(glyph: .icon(icon), tint: tint, container: container, size: size, iconSize: iconSize, radius: radius)
    }

    init(
        modeSymbol: String,
        tint: Color,
        container: Color = Graphite.surface2,
        size: CGFloat = 32,
        iconSize: CGFloat = 18,
        radius: CGFloat = Radius.sm
    ) {
        self.init(glyph: .mode(modeSymbol), tint: tint, container: container, size: size, iconSize: iconSize, radius: radius)
    }

    init(glyph: Glyph, tint: Color, container: Color, size: CGFloat, iconSize: CGFloat, radius: CGFloat) {
        self.glyph = glyph
        self.tint = tint
        self.container = container
        self.size = size
        self.iconSize = iconSize
        self.radius = radius
    }

    var body: some View {
        ZStack {
            noxiRounded(radius).fill(container)
            switch glyph {
            case .icon(let icon):
                NoxiIconView(icon, size: iconSize)
                    .foregroundStyle(tint)
            case .mode(let symbol):
                ModeIconView(sfName: symbol, size: iconSize, color: tint)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// A status chip: the status word in its semantic colour on a 14 % tint of it, radius 6.
struct StatusChip: View {
    let text: String
    let color: Color
    var icon: NoxiIcon?

    init(_ text: String, color: Color, icon: NoxiIcon? = nil) {
        self.text = text
        self.color = color
        self.icon = icon
    }

    var body: some View {
        HStack(spacing: 4) {
            if let icon {
                NoxiIconView(icon, size: 14)
            }
            Text(text)
                .noxiText(.captionStrong)
                .lineLimit(1)
        }
        .foregroundStyle(color)
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(noxiRounded(Radius.xs).fill(color.opacity(0.14)))
    }
}

// MARK: - Page chrome

/// `.hdr` on a sub-page (Android `ScreenHeader`): the round back button first, then the title at
/// 24 / 600 centred on it (20 / 600 with [compactTitle], for a header that also carries buttons),
/// then the page's own [actions]. It sits on the ground, below the status bar.
struct ScreenHeader: View {
    let title: String
    var subtitle: String?
    var compactTitle: Bool
    var backIcon: NoxiIcon
    var backLabel: String
    var actions: AnyView?
    let onBack: () -> Void

    init(
        _ title: String,
        subtitle: String? = nil,
        compactTitle: Bool = false,
        backIcon: NoxiIcon = .chevronLeft,
        backLabel: String = NoxiStrings.actionBack,
        actions: AnyView? = nil,
        onBack: @escaping () -> Void
    ) {
        self.title = title
        self.subtitle = subtitle
        self.compactTitle = compactTitle
        self.backIcon = backIcon
        self.backLabel = backLabel
        self.actions = actions
        self.onBack = onBack
    }

    var body: some View {
        HStack(spacing: 12) {
            RoundIconButton(backIcon, accessibilityLabel: backLabel, action: onBack)
            VStack(alignment: .leading, spacing: 0) {
                Text(title)
                    .noxiText(compactTitle ? .heading : .title)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .accessibilityAddTraits(.isHeader)
                if let subtitle {
                    Text(subtitle)
                        .noxiText(.captionStrong)
                        .foregroundStyle(Graphite.label3)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let actions {
                actions
            }
        }
        .padding(.horizontal, Spacing.gutter)
        .padding(.vertical, 8)
        .background(Graphite.ground.ignoresSafeArea(edges: .top))
    }
}

/// A settings page (Android `SettingsScaffold` + `SettingsColumn`): the header with Back, then the
/// scrolling column of sections, the 16 pt gutter, 24 pt between sections, 48 pt at the foot.
/// The index has the large title; a subject's page the compact one. Toasts rise from the foot.
/// It draws its own header, so it hides the navigation bar when pushed.
struct PageScaffold<Content: View>: View {
    let title: String
    var subtitle: String?
    var compactTitle: Bool
    var backIcon: NoxiIcon
    var backLabel: String
    var actions: AnyView?
    var toasts: NoxiToastState?
    let onBack: () -> Void
    let content: Content

    init(
        _ title: String,
        subtitle: String? = nil,
        compactTitle: Bool = false,
        backIcon: NoxiIcon = .chevronLeft,
        backLabel: String = NoxiStrings.actionBack,
        actions: AnyView? = nil,
        toasts: NoxiToastState? = nil,
        onBack: @escaping () -> Void,
        @ViewBuilder content: () -> Content
    ) {
        self.title = title
        self.subtitle = subtitle
        self.compactTitle = compactTitle
        self.backIcon = backIcon
        self.backLabel = backLabel
        self.actions = actions
        self.toasts = toasts
        self.onBack = onBack
        self.content = content()
    }

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(
                title,
                subtitle: subtitle,
                compactTitle: compactTitle,
                backIcon: backIcon,
                backLabel: backLabel,
                actions: actions,
                onBack: onBack
            )
            ScrollView {
                VStack(alignment: .leading, spacing: Spacing.section) {
                    content
                }
                .padding(.horizontal, Spacing.gutter)
                .padding(.top, 8)
                .padding(.bottom, Spacing.pageFoot)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background(Graphite.ground.ignoresSafeArea())
        .overlay(alignment: .bottom) {
            if let toasts {
                NoxiToastHost(state: toasts, edge: .bottom)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
    }
}
