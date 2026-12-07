import SwiftUI

/// What a sheet's content can do (Android `SheetCloser`): close the sheet with its slide, then run
/// [then] once it is gone.
struct NoxiSheetCloser {
    fileprivate let action: (@escaping () -> Void) -> Void

    init(_ action: @escaping (@escaping () -> Void) -> Void) {
        self.action = action
    }

    func close(then: @escaping () -> Void = {}) {
        action(then)
    }
}

/// The actions waiting for a sheet to finish sliding away. A box, so filling it does not redraw.
private final class NoxiSheetPending {
    var actions: [() -> Void] = []

    func run() {
        let actions = self.actions
        self.actions = []
        actions.forEach { $0() }
    }
}

/// The sheet's look (DESIGN.md §9, Android `NoxiSheet`): the elevated ground, top corners 22, a
/// 36 × 5 grabber in label 4, the title at 20 / 600, then the content, the sheet as tall as its
/// content (up to the screen, then the content scrolls under the title). Used by `noxiSheet`; put
/// it inside your own `.sheet` only if you need a presentation those modifiers do not offer.
struct NoxiSheetContainer<Content: View>: View {
    let title: String?
    let content: Content
    @State private var headerHeight: CGFloat = 0
    @State private var contentHeight: CGFloat = 0

    init(title: String? = nil, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    /// The grabber's 5 pt and the 8 pt above and below it.
    private static var grabberHeight: CGFloat { 21 }

    private var sheetHeight: CGFloat {
        Self.grabberHeight + headerHeight + contentHeight
    }

    var body: some View {
        VStack(spacing: 0) {
            grabber
            if let title {
                Text(title)
                    .noxiText(.heading)
                    .foregroundStyle(Graphite.ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24)
                    .padding(.top, 8)
                    .padding(.bottom, 16)
                    .accessibilityAddTraits(.isHeader)
                    .background(NoxiHeightReader(key: NoxiSheetHeaderHeightKey.self))
            }
            ScrollView(.vertical) {
                VStack(alignment: .leading, spacing: 0) {
                    content
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(NoxiHeightReader(key: NoxiSheetContentHeightKey.self))
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .foregroundStyle(Graphite.ink)
        .onPreferenceChange(NoxiSheetHeaderHeightKey.self) { headerHeight = $0 }
        .onPreferenceChange(NoxiSheetContentHeightKey.self) { contentHeight = $0 }
        .presentationDetents(contentHeight > 0 ? [.height(sheetHeight)] : [.medium])
        .presentationDragIndicator(.hidden)
        .presentationBackground(Graphite.elevated)
        .presentationCornerRadius(Radius.card)
        .noxiTheme()
    }

    private var grabber: some View {
        NoxiSheetGrabber()
    }
}

/// The sheet's handle (Android `Grabber`): 36 × 5 pt in label 4, 8 pt above and below. For a sheet
/// that lays itself out (the conversation), with `.presentationDragIndicator(.hidden)`.
struct NoxiSheetGrabber: View {
    var body: some View {
        RoundedRectangle(cornerRadius: 3, style: .circular)
            .fill(Graphite.label4)
            .frame(width: 36, height: 5)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity)
            .accessibilityHidden(true)
    }
}

private struct NoxiSheetHeaderHeightKey: PreferenceKey {
    static let defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

private struct NoxiSheetContentHeightKey: PreferenceKey {
    static let defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// Reports its view's height under [key].
private struct NoxiHeightReader<Key: PreferenceKey>: View where Key.Value == CGFloat {
    let key: Key.Type

    var body: some View {
        GeometryReader { proxy in
            Color.clear.preference(key: key, value: proxy.size.height)
        }
    }
}

private struct NoxiSheetModifier<SheetContent: View>: ViewModifier {
    @Binding var isPresented: Bool
    let title: String?
    let onDismiss: (() -> Void)?
    let sheetContent: (NoxiSheetCloser) -> SheetContent
    @State private var pending = NoxiSheetPending()

    func body(content: Content) -> some View {
        content.sheet(isPresented: $isPresented, onDismiss: {
            onDismiss?()
            pending.run()
        }) {
            NoxiSheetContainer(title: title) {
                sheetContent(NoxiSheetCloser { then in
                    pending.actions.append(then)
                    isPresented = false
                })
            }
        }
    }
}

private struct NoxiItemSheetModifier<Item: Identifiable, SheetContent: View>: ViewModifier {
    @Binding var item: Item?
    let title: (Item) -> String?
    let onDismiss: (() -> Void)?
    let sheetContent: (Item, NoxiSheetCloser) -> SheetContent
    @State private var pending = NoxiSheetPending()

    func body(content: Content) -> some View {
        content.sheet(item: $item, onDismiss: {
            onDismiss?()
            pending.run()
        }) { shown in
            NoxiSheetContainer(title: title(shown)) {
                sheetContent(shown, NoxiSheetCloser { then in
                    pending.actions.append(then)
                    item = nil
                })
            }
        }
    }
}

extension View {
    /// A NoxForge sheet (Android `NoxiSheet`) while [isPresented]: it rises over the page, and a
    /// swipe down or a tap outside closes it, calling [onDismiss]. [content] gets a
    /// `NoxiSheetCloser` so a choice can slide the sheet away before acting. A sheet never opens
    /// another sheet.
    func noxiSheet<SheetContent: View>(
        isPresented: Binding<Bool>,
        title: String? = nil,
        onDismiss: (() -> Void)? = nil,
        @ViewBuilder content: @escaping (NoxiSheetCloser) -> SheetContent
    ) -> some View {
        modifier(NoxiSheetModifier(isPresented: isPresented, title: title, onDismiss: onDismiss, sheetContent: content))
    }

    /// A NoxForge sheet for [item] while it is set; closing the sheet sets it to nil.
    func noxiSheet<Item: Identifiable, SheetContent: View>(
        item: Binding<Item?>,
        title: @escaping (Item) -> String? = { _ in nil },
        onDismiss: (() -> Void)? = nil,
        @ViewBuilder content: @escaping (Item, NoxiSheetCloser) -> SheetContent
    ) -> some View {
        modifier(NoxiItemSheetModifier(item: item, title: title, onDismiss: onDismiss, sheetContent: content))
    }

    /// A single choice in a sheet (Android `ChoiceSheet`): one card of rows, the current one checked
    /// in the accent; a tap slides the sheet away, then calls [onSelect]. [footer] says what the
    /// choice does and scrolls with the rows. [trailing] goes before the check, [row] takes the
    /// free width.
    func noxiChoiceSheet<Option, Row: View>(
        isPresented: Binding<Bool>,
        title: String,
        options: [Option],
        isSelected: @escaping (Option) -> Bool,
        onSelect: @escaping (Option) -> Void,
        onDismiss: (() -> Void)? = nil,
        footer: String? = nil,
        trailing: ((Option) -> AnyView)? = nil,
        @ViewBuilder row: @escaping (Option) -> Row
    ) -> some View {
        noxiSheet(isPresented: isPresented, title: title, onDismiss: onDismiss) { closer in
            NoxiChoiceList(
                options: options,
                isSelected: isSelected,
                footer: footer,
                trailing: trailing,
                row: row,
                onSelect: { option in closer.close { onSelect(option) } }
            )
        }
    }

    /// Explains a permission before the system asks (Android `PermissionRationaleSheet`): the glyph on
    /// a 56 pt tile, the title, why, then Continue and Not now. Continue calls [onContinue] at once
    /// (the system prompt comes up as the sheet leaves); Not now, a swipe away or a tap outside
    /// closes the sheet, then calls [onNotNow].
    func noxiPermissionRationale(
        isPresented: Binding<Bool>,
        icon: NoxiIcon,
        title: String,
        body: String,
        continueTitle: String = NoxiStrings.actionContinue,
        notNowTitle: String = NoxiStrings.actionNotNow,
        onContinue: @escaping () -> Void,
        onNotNow: @escaping () -> Void
    ) -> some View {
        modifier(
            NoxiPermissionRationaleModifier(
                isPresented: isPresented,
                icon: icon,
                title: title,
                message: body,
                continueTitle: continueTitle,
                notNowTitle: notNowTitle,
                onContinue: onContinue,
                onNotNow: onNotNow
            )
        )
    }
}

/// The rows of a choice sheet.
private struct NoxiChoiceList<Option, Row: View>: View {
    let options: [Option]
    let isSelected: (Option) -> Bool
    let footer: String?
    let trailing: ((Option) -> AnyView)?
    let row: (Option) -> Row
    let onSelect: (Option) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            NoxiCard {
                ForEach(Array(options.enumerated()), id: \.offset) { index, option in
                    if index > 0 { RowDivider() }
                    choice(option)
                }
            }
            if let footer {
                SectionFooter(footer)
            }
        }
        .padding(.horizontal, Spacing.gutter)
        .padding(.bottom, 32)
    }

    private func choice(_ option: Option) -> some View {
        let selected = isSelected(option)
        return Button {
            onSelect(option)
        } label: {
            HStack(spacing: 12) {
                // The option takes the free width, so trailing and the check sit at the end.
                HStack(spacing: 0) {
                    row(option)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let trailing {
                    trailing(option)
                }
                if selected {
                    NoxiIconView(.check, size: 20)
                        .foregroundStyle(Graphite.accent)
                        .accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.noxiRow)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}

private struct NoxiPermissionRationaleModifier: ViewModifier {
    @Binding var isPresented: Bool
    let icon: NoxiIcon
    let title: String
    let message: String
    let continueTitle: String
    let notNowTitle: String
    let onContinue: () -> Void
    let onNotNow: () -> Void
    /// Set by Continue, so the sheet's leaving is not taken for Not now.
    @State private var continued = NoxiSheetFlag()

    func body(content: Content) -> some View {
        content.noxiSheet(
            isPresented: $isPresented,
            onDismiss: {
                if continued.value {
                    continued.value = false
                } else {
                    onNotNow()
                }
            }
        ) { closer in
            VStack(alignment: .leading, spacing: 16) {
                IconTile(icon, tint: Graphite.ink, size: 56, iconSize: 28, radius: Radius.tile)
                Text(title)
                    .noxiText(.title)
                    .foregroundStyle(Graphite.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(message)
                    .noxiText(.body)
                    .foregroundStyle(Graphite.label2)
                VStack(spacing: 8) {
                    PillButton(continueTitle, style: .primary, fullWidth: true) {
                        continued.value = true
                        onContinue()
                        closer.close()
                    }
                    PillButton(notNowTitle, style: .ghost, fullWidth: true) {
                        closer.close()
                    }
                }
                .padding(.top, 8)
            }
            .padding(.horizontal, 24)
            .padding(.top, 8)
            .padding(.bottom, 32)
        }
    }
}

private final class NoxiSheetFlag {
    var value = false
}

/// A row that does something inside a sheet's card (Android `SheetActionRow`): its 20 pt glyph, its
/// words at 16 / 400, nothing else. At least 54 pt tall.
struct SheetActionRow: View {
    let text: String
    let icon: NoxiIcon
    var color: Color
    let action: () -> Void

    init(_ text: String, icon: NoxiIcon, color: Color = Graphite.ink, action: @escaping () -> Void) {
        self.text = text
        self.icon = icon
        self.color = color
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                NoxiIconView(icon, size: 20)
                    .accessibilityHidden(true)
                Text(text)
                    .noxiText(.body)
            }
            .foregroundStyle(color)
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.noxiRow)
    }
}
