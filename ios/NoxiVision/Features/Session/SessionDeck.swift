import NoxiCore
import SwiftUI

/// The deck (Android `SessionDeck`, DESIGN.md §9): the camera's own band at the bottom, opaque on
/// the ground, where every control lives. The mode wheel, then the shutter between Type and the
/// camera source. It reaches under the home indicator, so the band meets the screen's edge.
struct SessionDeck: View {
    let modes: [NoxiCore.VisionMode]
    let activeMode: NoxiCore.VisionMode
    let onSelectMode: (NoxiCore.VisionMode) -> Void
    let mainButton: ShutterAction
    let micAvailable: Bool
    let source: FrameSourceType
    let sourceStatus: FrameSourceStatus
    let onType: () -> Void
    let onToggleSource: () -> Void
    let onMainButton: (ShutterAction) -> Void
    let onHoldStart: () -> Void
    let onHoldEnd: () -> Void

    var body: some View {
        VStack(spacing: 8) {
            if modes.count > 1 {
                ModeWheel(modes: modes, activeID: activeMode.id, name: { $0.name }, onSelect: onSelectMode)
            }
            HStack(spacing: 0) {
                DeckSideButton(icon: .keyboard, label: SessionStrings.type, action: onType)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Shutter(mainButton, micAvailable: micAvailable, onTap: onMainButton, onHoldStart: onHoldStart, onHoldEnd: onHoldEnd)
                let glasses = source == .glasses
                DeckSideButton(
                    icon: glasses ? .eyeglasses : .smartphone,
                    label: glasses ? SessionStrings.sourceGlasses : SessionStrings.sourcePhone,
                    hint: glasses ? SessionStrings.sourceUsePhone : SessionStrings.sourceUseGlasses,
                    // The source's own state, where it is not simply working (iOS: the icon's colour, PARITY C8).
                    badge: sourceBadge,
                    action: onToggleSource
                )
                .frame(maxWidth: .infinity, alignment: .trailing)
            }
            .padding(.horizontal, Spacing.deckInset)
        }
        .padding(.top, 8)
        .padding(.bottom, 16)
        .frame(maxWidth: .infinity)
        .background(Graphite.ground.ignoresSafeArea(edges: .bottom))
    }

    private var sourceBadge: Color? {
        switch sourceStatus {
        case .connecting, .error: return sourceStatus.statusColor
        default: return nil
        }
    }
}

/// A 52 pt round button beside the shutter, with an optional status dot on its shoulder.
private struct DeckSideButton: View {
    let icon: NoxiIcon
    let label: String
    var hint: String?
    var badge: Color?
    let action: () -> Void

    var body: some View {
        RoundIconButton(icon, accessibilityLabel: label, size: 52, iconSize: 24, accessibilityHint: hint, action: action)
            .overlay(alignment: .topTrailing) {
                if let badge {
                    Circle()
                        .fill(badge)
                        .padding(2)
                        .background(Circle().fill(Graphite.ground))
                        .frame(width: 12, height: 12)
                        .accessibilityHidden(true)
                }
            }
    }
}
