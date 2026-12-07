import NoxiCore
import SwiftUI

/// Modes (Android `ModesContent`, PARITY I5–I8): the active mode, the built-in modes with their Show
/// switch, then the custom ones, which a tap edits and a swipe to the left deletes. A deletion is
/// followed by an Undo toast at the page's foot (`ModesModel.toasts`), never a confirm.
struct ModesPage: View {
    @ObservedObject var modes: ModesModel
    let onOpenEditor: (String?) -> Void

    var body: some View {
        NoxiCard {
            ListRow(
                SettingsStrings.modesActive(modes.active.name),
                subtitle: modes.active.systemPrompt,
                leading: AnyView(ModeIconTile(mode: modes.active)),
                subtitleMaxLines: 1
            )
        }
        GroupedSection(SettingsStrings.modesBuiltIn, footer: SettingsStrings.modesBuiltInHelp) {
            NoxiCard {
                let rows = modes.builtIn
                ForEach(rows.indices, id: \.self) { index in
                    let row = rows[index]
                    if index > 0 { RowDivider(inset: Spacing.rowInsetTile) }
                    SwitchRow(
                        row.mode.name,
                        leading: AnyView(ModeIconTile(mode: row.mode)),
                        isOn: Binding(get: { row.shown }, set: { modes.setShown(row.mode.id, shown: $0) })
                    )
                }
            }
        }
        GroupedSection(SettingsStrings.modesCustomTitle, footer: SettingsStrings.modesCustomHelp) {
            NoxiCard {
                ForEach(modes.custom) { mode in
                    SwipeToDelete(label: SettingsStrings.modesDelete, onDelete: { modes.delete(mode.id) }) {
                        ListRow(
                            mode.name,
                            subtitle: SettingsStrings.modesCustom,
                            leading: AnyView(ModeIconTile(mode: mode)),
                            chevron: true,
                            accessibilityHint: SettingsStrings.modesEdit,
                            action: { onOpenEditor(mode.id) }
                        )
                    }
                    RowDivider(inset: Spacing.rowInsetTile)
                }
                ListRow(
                    SettingsStrings.modesAdd,
                    leading: AnyView(IconTile(.addCircle, tint: Graphite.ink)),
                    chevron: true,
                    action: { onOpenEditor(nil) }
                )
            }
        }
    }
}

/// A mode's glyph on a neutral tile (Android `ModeIconTile`): NoxForge's settings tiles are never
/// tinted. The glyph keeps the colour the person chose for the mode, the one place it shows.
struct ModeIconTile: View {
    let symbol: String
    let color: Color
    var size: CGFloat = 32
    var iconSize: CGFloat = 18

    init(mode: NoxiCore.VisionMode, size: CGFloat = 32, iconSize: CGFloat = 18) {
        self.init(symbol: mode.icon, color: mode.uiColor, size: size, iconSize: iconSize)
    }

    init(symbol: String, color: Color, size: CGFloat = 32, iconSize: CGFloat = 18) {
        self.symbol = symbol
        self.color = color
        self.size = size
        self.iconSize = iconSize
    }

    var body: some View {
        IconTile(
            modeSymbol: symbol,
            tint: color,
            size: size,
            iconSize: iconSize,
            radius: size > 32 ? Radius.tile : Radius.sm
        )
    }
}

/// ← Delete, NoxForge's swipe meaning (Android `SwipeToDismissBox` with only end-to-start): danger
/// behind the row, the glyph on it. A swipe past a third of the row deletes; VoiceOver gets a Delete
/// action instead.
private struct SwipeToDelete<Content: View>: View {
    let label: String
    let onDelete: () -> Void
    let content: Content
    @State private var offset: CGFloat = 0
    @State private var width: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(label: String, onDelete: @escaping () -> Void, @ViewBuilder content: () -> Content) {
        self.label = label
        self.onDelete = onDelete
        self.content = content()
    }

    var body: some View {
        ZStack(alignment: .trailing) {
            if offset < 0 {
                Graphite.danger
                    .overlay(alignment: .trailing) {
                        NoxiIconView(.delete, size: 24)
                            .foregroundStyle(Graphite.onAccent)
                            .padding(.horizontal, 20)
                    }
                    .accessibilityHidden(true)
            }
            content
                .background(Graphite.surface)
                .offset(x: offset)
        }
        .clipped()
        .background {
            GeometryReader { proxy in
                Color.clear
                    .onAppear { width = proxy.size.width }
                    .onChange(of: proxy.size.width) { width = proxy.size.width }
            }
        }
        // Simultaneous, so the page still scrolls; only a mostly sideways drag moves the row.
        .simultaneousGesture(
            DragGesture(minimumDistance: 20)
                .onChanged { value in
                    guard abs(value.translation.width) > abs(value.translation.height) else { return }
                    offset = min(0, value.translation.width)
                }
                .onEnded { value in
                    let threshold = max(width, 1) / 3
                    if value.translation.width < -threshold, abs(value.translation.width) > abs(value.translation.height) {
                        withAnimation(Motion.respecting(reduceMotion, Motion.standard(duration: Motion.fade))) {
                            offset = -max(width, 1)
                        }
                        onDelete()
                    } else {
                        withAnimation(Motion.respecting(reduceMotion, Motion.standard(duration: Motion.fade))) {
                            offset = 0
                        }
                    }
                }
        )
        .accessibilityAction(named: Text(label), onDelete)
    }
}
