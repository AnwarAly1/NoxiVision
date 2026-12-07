import SwiftUI

/// NoxForge's press depths (index.css `--press-*`): by the size of the thing pressed.
enum PressDepth {
    /// A control roughly 28–80 pt across.
    static let small: CGFloat = 0.93

    /// A button or tile roughly 80–200 pt.
    static let medium: CGFloat = 0.97

    /// Anything wider: a full-width button, a card.
    static let large: CGFloat = 0.99

    /// No sink: a row, whose press is the wash alone.
    static let none: CGFloat = 1
}

/// The ink's wash over a pressed thing (Android `Theme.kt` `PressWash`).
let pressWashOpacity: Double = 0.07

/// NoxForge has no ripple. A pressed control sinks to [depth] over 140 ms (instantly with Reduce
/// Motion), and, with [wash], the ink washes over [shape] at .07 for as long as it is held, with no
/// fade. Rows use `depth: PressDepth.none`: the wash alone, as Android's default indication.
struct NoxiPressStyle<S: Shape>: ButtonStyle {
    var depth: CGFloat
    var wash: Bool
    var shape: S

    init(depth: CGFloat, wash: Bool, shape: S) {
        self.depth = depth
        self.wash = wash
        self.shape = shape
    }

    func makeBody(configuration: Configuration) -> some View {
        NoxiPressBody(label: configuration.label, isPressed: configuration.isPressed, depth: depth, wash: wash, shape: shape)
    }
}

extension NoxiPressStyle where S == Rectangle {
    init(depth: CGFloat = PressDepth.none, wash: Bool = true) {
        self.init(depth: depth, wash: wash, shape: Rectangle())
    }
}

extension ButtonStyle where Self == NoxiPressStyle<Rectangle> {
    /// A row's press: the wash over its rectangle, no sink.
    static var noxiRow: NoxiPressStyle<Rectangle> { NoxiPressStyle(depth: PressDepth.none, wash: true) }

    /// A sink to [depth], with or without the wash.
    static func noxiPress(depth: CGFloat, wash: Bool = false) -> NoxiPressStyle<Rectangle> {
        NoxiPressStyle(depth: depth, wash: wash)
    }
}

private struct NoxiPressBody<Label: View, S: Shape>: View {
    let label: Label
    let isPressed: Bool
    let depth: CGFloat
    let wash: Bool
    let shape: S
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        label
            .contentShape(shape)
            .overlay(shape.fill(Graphite.ink.opacity(wash && isPressed ? pressWashOpacity : 0)).allowsHitTesting(false))
            // The wash comes and goes at once; only the sink is animated.
            .animation(nil, value: isPressed)
            .scaleEffect(isPressed ? depth : 1)
            .animation(Motion.respecting(reduceMotion, Motion.press), value: isPressed)
    }
}

/// The root of the app's look: Graphite, dark only (PARITY L1), the accent as the tint, IBM Plex
/// Sans body text in the ink.
struct NoxiThemeModifier: ViewModifier {
    func body(content: Content) -> some View {
        content
            .preferredColorScheme(.dark)
            .tint(Graphite.accent)
            .foregroundStyle(Graphite.ink)
            .font(NoxiTextStyle.body.font)
    }
}

extension View {
    /// Applies Graphite, dark only, at the root of the app (`NoxiVisionTheme`).
    func noxiTheme() -> some View {
        modifier(NoxiThemeModifier())
    }
}
