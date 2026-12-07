import SwiftUI

/// The mode wheel (DESIGN.md §9; Android `feature/session` `ModeWheel`): the modes as words in a row,
/// as a camera app lists its modes, the active one on a tinted thumb (`accentSoft` with an
/// `accentLine` hairline) and scrolled to the middle. The thumb lands on the new mode; it does not
/// slide. The row can bring any mode, the first and the last too, to the centre. Works with any
/// `Identifiable` mode type: pass its [name].
struct ModeWheel<Mode: Identifiable>: View {
    let modes: [Mode]
    let activeID: Mode.ID
    let name: (Mode) -> String
    let onSelect: (Mode) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(modes: [Mode], activeID: Mode.ID, name: @escaping (Mode) -> String, onSelect: @escaping (Mode) -> Void) {
        self.modes = modes
        self.activeID = activeID
        self.name = name
        self.onSelect = onSelect
    }

    /// How far an item may stick out past the half-width padding: about half the shortest mode.
    private static var edgeAllowance: CGFloat { 32 }

    var body: some View {
        GeometryReader { proxy in
            ScrollViewReader { reader in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 4) {
                        ForEach(modes) { mode in
                            ModeWheelItem(name: name(mode), active: mode.id == activeID) {
                                onSelect(mode)
                            }
                            .id(mode.id)
                        }
                    }
                    // Half the width on each side, so the first and the last mode can sit in the middle too.
                    .padding(.horizontal, max(0, proxy.size.width / 2 - Self.edgeAllowance))
                }
                .onAppear {
                    // The first time the wheel opens on its mode; after that it moves there.
                    reader.scrollTo(activeID, anchor: .center)
                }
                .onChange(of: activeID) {
                    // Compose's `animateScrollBy` default: `spring()`, no bounce, stiffness 1500
                    // (response 2π / √1500 ≈ 0.162 s).
                    withAnimation(Motion.respecting(reduceMotion, .spring(response: 0.162, dampingFraction: 1))) {
                        reader.scrollTo(activeID, anchor: .center)
                    }
                }
            }
        }
        .frame(height: 48)
    }
}

private struct ModeWheelItem: View {
    let name: String
    let active: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(name)
                .noxiText(NoxiTextStyle.supporting.weight(active ? .semibold : .medium))
                .foregroundStyle(active ? Graphite.ink : Graphite.label2)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .frame(minHeight: 40)
                .background {
                    if active {
                        Capsule()
                            .fill(Graphite.accentSoft)
                            .overlay(Capsule().strokeBorder(Graphite.accentLine, lineWidth: 1))
                    }
                }
                .contentShape(Capsule())
        }
        .buttonStyle(NoxiPressStyle(depth: PressDepth.small, wash: false, shape: Capsule()))
        // A 48 pt target around the 40 pt pill.
        .padding(.vertical, 4)
        .accessibilityLabel(NoxiStrings.sessionModePill(name))
        .accessibilityAddTraits(active ? [.isSelected] : [])
    }
}
