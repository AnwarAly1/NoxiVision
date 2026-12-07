import SwiftUI

/// What a tap on the shutter does (Android `feature/session` `MainButton`, case for case).
enum ShutterAction: Equatable {
    /// Not configured: open Settings.
    case setup
    /// Disconnected or token rejected: connect.
    case connect
    /// Connecting: a spinner, no action.
    case connecting
    /// Waiting to reconnect: retry now.
    case retry
    /// Connected and idle: talk.
    case talk
    /// The microphone is live: stop listening.
    case listening
    /// Waiting for Claude's reply: stop waiting.
    case cancel
    /// Claude is speaking: stop the reply and talk.
    case speaking
}

/// The shutter (DESIGN.md §1 "Signature", §9; Android `SessionDeck` `Shutter`): one round control that
/// always says what a tap will do. 80 pt: a 3 pt ink ring around a 64 pt disc. The accent with a
/// glyph to start something (talk, connect, retry, set up), danger with one growing ring while the
/// microphone is live, surface 3 with Stop or a spinner while Claude speaks or is awaited. Its colour
/// and glyph change at once. A tap does what it says; holding it (0.4 s) while talk, listening or
/// speaking calls [onHoldStart], and letting go [onHoldEnd] (PARITY E3); holding any other state
/// acts as a tap.
struct Shutter: View {
    let action: ShutterAction
    var micAvailable: Bool
    let onTap: (ShutterAction) -> Void
    var onHoldStart: () -> Void
    var onHoldEnd: () -> Void
    @State private var pressed = false
    @State private var gesture = ShutterGesture()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(
        _ action: ShutterAction,
        micAvailable: Bool = true,
        onTap: @escaping (ShutterAction) -> Void,
        onHoldStart: @escaping () -> Void = {},
        onHoldEnd: @escaping () -> Void = {}
    ) {
        self.action = action
        self.micAvailable = micAvailable
        self.onTap = onTap
        self.onHoldStart = onHoldStart
        self.onHoldEnd = onHoldEnd
    }

    private static let size: CGFloat = 80
    private static let ring: CGFloat = 3
    /// Between the ring and the disc: 80 − 2 × (3 + 5) leaves the 64 pt disc.
    private static let gap: CGFloat = 5
    private static let disc: CGFloat = size - 2 * (ring + gap)

    var body: some View {
        // The gesture outlives state changes (talk becomes listening while held): it reads the latest.
        let _ = gesture.update(action: action, onTap: onTap, onHoldStart: onHoldStart, onHoldEnd: onHoldEnd)
        ZStack {
            if action == .listening {
                ShutterPulse(color: Graphite.danger)
            }
            ZStack {
                Circle()
                    .strokeBorder(ringColor, lineWidth: Self.ring)
                ZStack {
                    Circle().fill(discColor)
                    glyph
                }
                .frame(width: Self.disc, height: Self.disc)
                .contentShape(Circle())
                .gesture(press)
            }
            .frame(width: Self.size, height: Self.size)
            .scaleEffect(pressed ? PressDepth.small : 1)
            .animation(Motion.respecting(reduceMotion, Motion.press), value: pressed)
        }
        .frame(width: Self.size, height: Self.size)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(description)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { onTap(action) }
    }

    private var press: some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { drag in
                if !pressed {
                    pressed = true
                    gesture.begin()
                }
                let inside = CGRect(x: 0, y: 0, width: Self.disc, height: Self.disc).contains(drag.location)
                if !inside { gesture.leave() }
            }
            .onEnded { _ in
                pressed = false
                gesture.end()
            }
    }

    private var discColor: Color {
        switch action {
        case .talk, .setup, .connect, .retry: return Graphite.accent
        case .listening: return Graphite.danger
        case .speaking, .cancel, .connecting: return Graphite.surface3
        }
    }

    private var contentColor: Color {
        switch action {
        case .speaking, .cancel, .connecting: return Graphite.ink
        default: return Graphite.onAccent
        }
    }

    private var ringColor: Color {
        action == .listening ? Graphite.danger : Graphite.ink
    }

    @ViewBuilder
    private var glyph: some View {
        switch action {
        case .connecting, .cancel:
            NoxiSpinner(color: contentColor, track: Graphite.label4, lineWidth: 3, size: 28)
        case .speaking:
            RoundedRectangle(cornerRadius: 5, style: .circular)
                .fill(contentColor)
                .frame(width: 22, height: 22)
        case .setup:
            NoxiIconView(.settings, size: 30).foregroundStyle(contentColor)
        case .connect:
            NoxiIconView(.power, size: 30).foregroundStyle(contentColor)
        case .retry:
            NoxiIconView(.sync, size: 30).foregroundStyle(contentColor)
        case .listening:
            NoxiIconView(.micFilled, size: 30).foregroundStyle(contentColor)
        case .talk:
            NoxiIconView(micAvailable ? .mic : .micOff, size: 30).foregroundStyle(contentColor)
        }
    }

    private var description: String {
        switch action {
        case .setup: return NoxiStrings.sessionActionOpenSettings
        case .connect: return NoxiStrings.sessionActionConnect
        case .connecting: return NoxiStrings.sessionMainConnecting
        case .retry: return NoxiStrings.sessionActionRetryNow
        case .talk: return micAvailable ? NoxiStrings.sessionMainTalk : NoxiStrings.sessionMainMicUnavailable
        case .listening: return NoxiStrings.sessionMainListening
        case .cancel: return NoxiStrings.sessionMainCancel
        case .speaking: return NoxiStrings.sessionMainSpeaking
        }
    }
}

/// Tap and hold on the shutter, as Compose's `detectTapGestures`: a release before 0.4 s is a tap,
/// unless the finger left the disc first; a long press starts a hold (or acts as a tap) and the
/// release ends the hold.
private final class ShutterGesture {
    private var action: ShutterAction = .talk
    private var onTap: (ShutterAction) -> Void = { _ in }
    private var onHoldStart: () -> Void = {}
    private var onHoldEnd: () -> Void = {}
    private var timer: DispatchWorkItem?
    private var longPressed = false
    private var holding = false
    private var cancelled = false

    /// Android's long-press timeout.
    private static let longPress: TimeInterval = 0.4

    func update(
        action: ShutterAction,
        onTap: @escaping (ShutterAction) -> Void,
        onHoldStart: @escaping () -> Void,
        onHoldEnd: @escaping () -> Void
    ) {
        self.action = action
        self.onTap = onTap
        self.onHoldStart = onHoldStart
        self.onHoldEnd = onHoldEnd
    }

    func begin() {
        timer?.cancel()
        longPressed = false
        holding = false
        cancelled = false
        let work = DispatchWorkItem { [weak self] in self?.longPressFired() }
        timer = work
        DispatchQueue.main.asyncAfter(deadline: .now() + Self.longPress, execute: work)
    }

    /// The finger left the disc: before a long press, nothing happens at the release.
    func leave() {
        guard !longPressed else { return }
        cancelled = true
        timer?.cancel()
    }

    func end() {
        timer?.cancel()
        timer = nil
        if holding {
            holding = false
            onHoldEnd()
        } else if !longPressed, !cancelled, action != .connecting {
            onTap(action)
        }
    }

    private func longPressFired() {
        guard !cancelled else { return }
        longPressed = true
        switch action {
        case .talk, .listening, .speaking:
            holding = true
            onHoldStart()
        case .connecting:
            break
        default:
            onTap(action)
        }
    }
}

/// One ring that grows by 15 % and fades out every 1.2 s while listening (iOS; Android `PulseRing`).
/// Still, at its first frame, with Reduce Motion.
private struct ShutterPulse: View {
    let color: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.animation(minimumInterval: nil, paused: reduceMotion)) { timeline in
            let t = reduceMotion ? 0 : timeline.date.timeIntervalSinceReferenceDate
            let progress = CubicBezierEasing.linearOutSlowIn.transform(t.truncatingRemainder(dividingBy: 1.2) / 1.2)
            Circle()
                .stroke(color.opacity(0.3 * (1 - progress)), lineWidth: 3)
                .frame(width: 80 * (1 + 0.15 * progress), height: 80 * (1 + 0.15 * progress))
        }
        .frame(width: 80, height: 80)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
