import NoxiCore
import SwiftUI

/// The status capsule (DESIGN.md §9; Android `feature/session` `StatusCapsule`): one word with its
/// dot, top left over the camera, on `Graphite.bar`. Not set up, it says so; while the connection is
/// down it says the connection's state (counting down a retry); once it is up, what Claude is doing.
/// It replaces iOS's two pills (PARITY A6 Δ, L2 Δ). A tap opens Settings.
struct StatusCapsule: View {
    let configured: Bool
    let connection: ConnectionState
    let turn: TurnState
    let onTap: () -> Void

    init(configured: Bool, connection: ConnectionState, turn: TurnState, onTap: @escaping () -> Void) {
        self.configured = configured
        self.connection = connection
        self.turn = turn
        self.onTap = onTap
    }

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 8) {
                StatusDot(dotColor)
                label
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(1)
            }
            .padding(.leading, 14)
            .padding(.trailing, 16)
            .frame(minHeight: 44)
            .background(Capsule().fill(Graphite.bar))
        }
        .buttonStyle(NoxiPressStyle(depth: PressDepth.none, wash: true, shape: Capsule()))
        .accessibilityElement(children: .combine)
        .accessibilityHint(NoxiStrings.sessionActionOpenSettings)
    }

    private var dotColor: Color {
        if !configured { return Graphite.label3 }
        if connection == .connected { return turn.statusColor }
        return connection.statusColor
    }

    @ViewBuilder
    private var label: some View {
        if !configured {
            Text(NoxiStrings.sessionStatusNotSetUp)
        } else if connection == .connected {
            Text(turn.statusLabel)
        } else {
            ConnectionHeadlineText(connection)
        }
    }
}
