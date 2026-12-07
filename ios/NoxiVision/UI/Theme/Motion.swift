import SwiftUI
import UIKit

/// NoxForge's motion (DESIGN.md §7, Android `theme/Motion.kt`): three durations and two curves.
/// Motion answers an action; it never introduces, decorates or announces. Nothing fades in on
/// mount and nothing animates on scroll.
enum Motion {
    /// 140 ms: a control answering a press.
    static let answer: TimeInterval = 0.140

    /// 200 ms: a scrim, a toast, something appearing in place.
    static let fade: TimeInterval = 0.200

    /// 330 ms: a sheet rising, a page pushed.
    static let move: TimeInterval = 0.330

    /// Sheets and pushes: iOS's own curve, `cubic-bezier(.32, .72, 0, 1)`.
    static func arrive(duration: TimeInterval = move) -> Animation {
        .timingCurve(0.32, 0.72, 0, 1, duration: duration)
    }

    /// A value moving to a new one: `cubic-bezier(.2, .8, .2, 1)`.
    static func settle(duration: TimeInterval = answer) -> Animation {
        .timingCurve(0.2, 0.8, 0.2, 1, duration: duration)
    }

    /// Compose's default `tween` curve (FastOutSlowIn, `cubic-bezier(.4, 0, .2, 1)`), for the places
    /// the Android app animates with a plain `tween(ms)`: the press sink, the toast.
    static func standard(duration: TimeInterval) -> Animation {
        .timingCurve(0.4, 0, 0.2, 1, duration: duration)
    }

    /// The press sink: 140 ms, as Android's `rememberPressScale`.
    static let press = standard(duration: answer)

    /// True while the person has asked for less motion (Settings › Accessibility › Motion). The
    /// Android app follows the system animation scale; iOS has Reduce Motion.
    @MainActor static var reduceMotion: Bool { UIAccessibility.isReduceMotionEnabled }

    /// [animation], or nil (the change lands at once) when [reduceMotion] is on, as Android's
    /// animations do with the animation scale off.
    static func respecting(_ reduceMotion: Bool, _ animation: Animation) -> Animation? {
        reduceMotion ? nil : animation
    }
}

/// `withAnimation`, landing at once when Reduce Motion is on.
@MainActor
@discardableResult
func withNoxiAnimation<Result>(_ animation: Animation, _ body: () throws -> Result) rethrows -> Result {
    try withAnimation(Motion.respecting(Motion.reduceMotion, animation), body)
}

/// `.animation(_:value:)`, without the animation when Reduce Motion is on.
struct NoxiAnimationModifier<Value: Equatable>: ViewModifier {
    let animation: Animation
    let value: Value
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content.animation(Motion.respecting(reduceMotion, animation), value: value)
    }
}

extension View {
    /// Animates changes of [value] with [animation], or not at all when Reduce Motion is on.
    func noxiAnimation<Value: Equatable>(_ animation: Animation, value: Value) -> some View {
        modifier(NoxiAnimationModifier(animation: animation, value: value))
    }
}

/// Haptics answer state changes (DESIGN.md §11): a tick for a mode, a firm tap for Stop, a confirm
/// for Send.
@MainActor
enum NoxiHaptics {
    /// A mode picked.
    static func tick() {
        UISelectionFeedbackGenerator().selectionChanged()
    }

    /// Stop.
    static func firm() {
        UIImpactFeedbackGenerator(style: .rigid).impactOccurred()
    }

    /// Send.
    static func confirm() {
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }
}
