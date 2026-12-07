import Foundation

/*
 * The splash's timeline, as the owner's design plays it (logo/NoxiVision Splash.html, 2026-12-06;
 * Android `component/SplashTimeline.kt`): every value the screen draws, as a function of the time
 * since the animation began. Pure (Foundation only), so it can be checked at any moment and a
 * preview can freeze one.
 */

/// The design waits this long after the screen appears before anything moves.
let splashStartMs: Int64 = 250

/// The status reaches its last step and the bar is full, counted from the start.
let splashReadyMs: Int64 = 4_300

/// How long "Ready" stays before the splash hands over (not in the design, which loops or stops).
let splashHoldMs: Int64 = 400

/// From the screen appearing to the splash handing over to the app.
let splashEndMs: Int64 = splashStartMs + splashReadyMs + splashHoldMs

/// The splash fades into the app over this long (Android `MainActivity.SPLASH_FADE_MS`).
let splashFadeMs: Int64 = 400

/// When each status line takes over: "Waking up", "Pairing glasses", "Linking …", "Ready".
let splashStepMs: [Int64] = [0, 1_700, 3_000, splashReadyMs]

/// A CSS / Compose `cubic-bezier(x1, y1, x2, y2)`: x solved for the curve's parameter, then y. Past
/// 0 or 1 when a control point is (a spring that overshoots). Fractions outside 0…1 pass through, as
/// Compose's `CubicBezierEasing` does.
struct CubicBezierEasing {
    let x1: Double
    let y1: Double
    let x2: Double
    let y2: Double

    init(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double) {
        self.x1 = x1
        self.y1 = y1
        self.x2 = x2
        self.y2 = y2
    }

    func transform(_ fraction: Double) -> Double {
        guard fraction > 0, fraction < 1 else { return fraction }
        return sample(solveCurve(fraction), 3 * y1, 3 * (y2 - y1) - 3 * y1)
    }

    /// One coordinate at parameter t, from its two control values (as cx = 3·p1, bx = 3·(p2 − p1) − cx).
    private func sample(_ t: Double, _ c: Double, _ b: Double) -> Double {
        let a = 1 - c - b
        return ((a * t + b) * t + c) * t
    }

    /// The parameter where x reaches [x]: Newton first, bisection if it strays.
    private func solveCurve(_ x: Double) -> Double {
        let cx = 3 * x1
        let bx = 3 * (x2 - x1) - cx
        let ax = 1 - cx - bx
        var t = x
        for _ in 0..<8 {
            let error = sample(t, cx, bx) - x
            if abs(error) < 1e-7 { return t }
            let slope = (3 * ax * t + 2 * bx) * t + cx
            if abs(slope) < 1e-6 { break }
            t -= error / slope
        }
        var low = 0.0
        var high = 1.0
        t = x
        while low < high {
            let value = sample(t, cx, bx)
            if abs(value - x) < 1e-7 { return t }
            if x > value { low = t } else { high = t }
            t = (high - low) / 2 + low
            if high - low < 1e-9 { break }
        }
        return t
    }

    /// CSS `ease-in-out`.
    static let easeInOut = CubicBezierEasing(0.42, 0, 0.58, 1)
    /// CSS `ease-out`.
    static let easeOut = CubicBezierEasing(0, 0, 0.58, 1)
    /// Compose's `LinearOutSlowInEasing`.
    static let linearOutSlowIn = CubicBezierEasing(0, 0, 0.2, 1)
}

/// How an effect bends its iteration.
enum SplashEasing {
    case linear
    case bezier(CubicBezierEasing)

    func transform(_ fraction: Double) -> Double {
        switch self {
        case .linear: return fraction
        case .bezier(let curve): return curve.transform(fraction)
        }
    }

    /// The design's default curve, `cubic-bezier(.2, .7, .2, 1)`.
    static let ease = SplashEasing.bezier(CubicBezierEasing(0.2, 0.7, 0.2, 1))
    /// A spring that overshoots, `cubic-bezier(.3, 1.5, .5, 1)`.
    static let spring = SplashEasing.bezier(CubicBezierEasing(0.3, 1.5, 0.5, 1))
    /// The trace and the comet, `cubic-bezier(.6, 0, .3, 1)`.
    static let draw = SplashEasing.bezier(CubicBezierEasing(0.6, 0, 0.3, 1))
    static let easeInOut = SplashEasing.bezier(.easeInOut)
    static let easeOut = SplashEasing.bezier(.easeOut)
}

/// One Web Animations effect: [delay], then [duration] (forever with [repeats]). Its [easing] bends
/// the whole iteration and the keyframes between are linear, as in the design's
/// `el.animate(…, {easing})`. Before it starts it holds its first keyframe ([backwards]) and after it
/// ends its last ([forwards]); otherwise it has no say and another value applies.
struct SplashEffect {
    let delay: Int64
    let duration: Int64
    var easing: SplashEasing = .ease
    var repeats: Bool = false
    var backwards: Bool = true
    var forwards: Bool = true

    /// The eased progress at [t], or nil where the effect has no say.
    func progress(_ t: Int64) -> Double? {
        let local = t - delay
        let raw: Double
        if local < 0 {
            guard backwards else { return nil }
            raw = 0
        } else if repeats {
            raw = Double(local % duration) / Double(duration)
        } else if local < duration {
            raw = Double(local) / Double(duration)
        } else {
            guard forwards else { return nil }
            raw = 1
        }
        return easing.transform(raw)
    }

    /// From [from] to [to].
    func value(_ t: Int64, from: Double, to: Double) -> Double? {
        progress(t).map { from + (to - from) * $0 }
    }

    /// Through [values] at [offsets] (0 first, 1 last). Past either end the nearest pair runs on.
    func value(_ t: Int64, offsets: [Double], values: [Double]) -> Double? {
        progress(t).map { splashKeyframes($0, offsets: offsets, values: values) }
    }
}

func splashKeyframes(_ p: Double, offsets: [Double], values: [Double]) -> Double {
    precondition(offsets.count == values.count && offsets.count >= 2)
    var i = 0
    while i < offsets.count - 2 && p > offsets[i + 1] { i += 1 }
    let span = offsets[i + 1] - offsets[i]
    let f = span == 0 ? 1 : (p - offsets[i]) / span
    return values[i] + (values[i + 1] - values[i]) * f
}

/// Everything the splash draws at one moment. Fractions of the logo's box unless marked: `Shift`
/// moves down by that share of the box's height, `X` and `Top` are positions in the box.
struct SplashFrame: Equatable {
    var glowAlpha: Double = 0
    var glowScale: Double = 0.55
    var bracketsAlpha: Double = 0
    var bracketsScale: Double = 1.18
    /// The trace runs from the path's start to this share of it.
    var traceEnd: Double = 0
    var traceAlpha: Double = 1
    /// The comet is the stretch of the path between these shares.
    var cometStart: Double = 0
    var cometEnd: Double = 0
    var cometAlpha: Double = 1
    var scanTop: Double = -0.02
    var scanAlpha: Double = 0
    var infAlpha: Double = 0
    var infScale: Double = 0.9
    /// Points, as CSS `blur()`: a standard deviation.
    var infBlur: Double = 10
    var infBrightness: Double = 2
    var mascotAlpha: Double = 0
    var mascotShift: Double = -0.45
    var mascotScaleX: Double = 0.5
    var mascotScaleY: Double = 0.5
    var mascotBrightness: Double = 1
    var mascotSaturation: Double = 1
    var exclAlpha: Double = 0
    var exclScale: Double = 0
    var exclRotation: Double = -35
    var exclPulse: Double = 1
    var noxiAlpha: Double = 0
    var noxiShift: Double = 0.14
    var noxiBlur: Double = 6
    var visionAlpha: Double = 0
    var visionShift: Double = 0.14
    var visionBlur: Double = 6
    /// The sheen band's middle, in box widths from the box's left edge: −1.5 (off left) to 2.5 (off right).
    var sheenX: Double = -1.5
    var sheenAlpha: Double = 0.9
    var fullAlpha: Double = 0
    var statusAlpha: Double = 0
    /// Points.
    var statusShift: Double = 8
    var barScale: Double = 0

    /// Before the animation begins: only the ground, its dots and its vignette.
    static let before = SplashFrame()
}

private enum SplashEffects {
    static let glowIn = SplashEffect(delay: 0, duration: 1_400)
    static let glowPulse = SplashEffect(delay: 1_400, duration: 3_600, easing: .easeInOut, repeats: true)
    static let bracketsIn = SplashEffect(delay: 100, duration: 900)
    static let trace = SplashEffect(delay: 150, duration: 1_100, easing: .draw)
    static let traceOut = SplashEffect(delay: 1_300, duration: 400, backwards: false)
    static let comet = SplashEffect(delay: 150, duration: 1_100, easing: .draw)
    static let cometOut = SplashEffect(delay: 1_250, duration: 250, backwards: false)
    static let scan = SplashEffect(delay: 1_050, duration: 700, easing: .easeInOut)
    static let infIn = SplashEffect(delay: 1_100, duration: 650, easing: .spring)
    static let mascotIn = SplashEffect(delay: 1_500, duration: 700, easing: .easeOut)
    static let mascotIdle = SplashEffect(delay: 2_600, duration: 2_200, easing: .easeInOut, repeats: true)
    static let exclIn = SplashEffect(delay: 2_050, duration: 450)
    static let exclIdle = SplashEffect(delay: 2_600, duration: 2_200, easing: .easeInOut, repeats: true)
    static let noxiIn = SplashEffect(delay: 1_750, duration: 600, easing: .spring)
    static let visionIn = SplashEffect(delay: 1_880, duration: 600, easing: .spring)
    static let sheen = SplashEffect(delay: 2_500, duration: 3_800, easing: .linear, repeats: true)
    static let fullIn = SplashEffect(delay: 2_550, duration: 10)
    static let statusIn = SplashEffect(delay: 600, duration: 600)
    static let bar = SplashEffect(delay: 700, duration: 3_600, easing: .easeInOut)

    static let scanOffsets: [Double] = [0, 0.2, 0.8, 1]
    static let mascotOffsets: [Double] = [0, 0.55, 0.78, 1]
    static let exclOffsets: [Double] = [0, 0.6, 1]
    static let idleOffsets: [Double] = [0, 0.5, 1]
    static let pulseOffsets: [Double] = [0, 0.12, 0.3, 1]
    static let sheenOffsets: [Double] = [0, 0.28, 1]
    static let barOffsets: [Double] = [0, 0.3, 0.7, 1]
}

private func clamp(_ value: Double, _ low: Double, _ high: Double) -> Double {
    min(max(value, low), high)
}

/// The frame [t] ms after the animation began; `SplashFrame.before` before it.
func splashFrame(_ t: Int64) -> SplashFrame {
    if t < 0 { return .before }
    typealias E = SplashEffects
    // Every effect below fills backwards, so these always have a value.
    func v(_ effect: SplashEffect, _ from: Double, _ to: Double) -> Double { effect.value(t, from: from, to: to) ?? from }
    func k(_ effect: SplashEffect, _ offsets: [Double], _ values: [Double]) -> Double {
        effect.value(t, offsets: offsets, values: values) ?? values[0]
    }
    let cometHead = v(E.comet, 0.05, -0.95)
    var f = SplashFrame()
    // The pulse comes later and holds its first value before it starts, so it sets the opacity
    // throughout; the first effect only scales, as a browser composites the two.
    f.glowAlpha = k(E.glowPulse, E.idleOffsets, [1, 0.7, 1])
    f.glowScale = v(E.glowIn, 0.55, 1)
    f.bracketsAlpha = v(E.bracketsIn, 0, 1)
    f.bracketsScale = v(E.bracketsIn, 1.18, 1)
    f.traceEnd = 1 - v(E.trace, 1, 0)
    f.traceAlpha = E.traceOut.value(t, from: 1, to: 0) ?? 1
    // A dash 0.05 long, its offset running from 0.05 to −0.95 along a path of length 1.
    f.cometStart = clamp(-cometHead, 0, 1)
    f.cometEnd = clamp(0.05 - cometHead, 0, 1)
    f.cometAlpha = E.cometOut.value(t, from: 1, to: 0) ?? 1
    f.scanTop = v(E.scan, -0.02, 1.02)
    f.scanAlpha = k(E.scan, E.scanOffsets, [0, 1, 1, 0])
    f.infAlpha = clamp(v(E.infIn, 0, 1), 0, 1)
    f.infScale = v(E.infIn, 0.9, 1)
    f.infBlur = max(0, v(E.infIn, 10, 0))
    f.infBrightness = v(E.infIn, 2, 1)
    f.mascotAlpha = k(E.mascotIn, E.mascotOffsets, [0, 1, 1, 1])
    f.mascotShift = k(E.mascotIn, E.mascotOffsets, [-0.45, 0.02, -0.015, 0])
    f.mascotScaleX = k(E.mascotIn, E.mascotOffsets, [0.5, 1.1, 0.96, 1])
    f.mascotScaleY = k(E.mascotIn, E.mascotOffsets, [0.5, 0.9, 1.05, 1])
    f.mascotBrightness = k(E.mascotIdle, E.idleOffsets, [1, 1.14, 1])
    f.mascotSaturation = k(E.mascotIdle, E.idleOffsets, [1, 1.15, 1])
    f.exclAlpha = k(E.exclIn, E.exclOffsets, [0, 1, 1])
    f.exclScale = k(E.exclIn, E.exclOffsets, [0, 1.3, 1])
    f.exclRotation = k(E.exclIn, E.exclOffsets, [-35, 6, 0])
    f.exclPulse = k(E.exclIdle, E.pulseOffsets, [1, 1.14, 1, 1])
    f.noxiAlpha = clamp(v(E.noxiIn, 0, 1), 0, 1)
    f.noxiShift = v(E.noxiIn, 0.14, 0)
    f.noxiBlur = max(0, v(E.noxiIn, 6, 0))
    f.visionAlpha = clamp(v(E.visionIn, 0, 1), 0, 1)
    f.visionShift = v(E.visionIn, 0.14, 0)
    f.visionBlur = max(0, v(E.visionIn, 6, 0))
    // `background-position` 150 % to −50 % of a gradient three boxes wide.
    f.sheenX = k(E.sheen, E.sheenOffsets, [-1.5, 2.5, 2.5])
    f.sheenAlpha = 0.9
    f.fullAlpha = v(E.fullIn, 0, 1)
    f.statusAlpha = v(E.statusIn, 0, 1)
    f.statusShift = v(E.statusIn, 8, 0)
    f.barScale = k(E.bar, E.barOffsets, [0, 0.35, 0.7, 1])
    return f
}

/// Which status line shows [t] ms after the animation began.
func splashStep(_ t: Int64) -> Int {
    max(0, splashStepMs.lastIndex { t >= $0 } ?? 0)
}
