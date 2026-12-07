import SwiftUI
import UIKit

/// The splash's ground, darker than Graphite's, as the design has it; the app icon's too (asset
/// `SplashGround`, for the launch screen).
let splashGround = Color(noxiHex: 0x0B0C11)

// The design's oranges, from its oklch values. The splash is the one place gradients, orange and
// tracked capitals are allowed (DESIGN.md §12); nothing else borrows them.
private let glowInk = Color(noxiHex: 0xFF7716) // oklch(0.72 0.19 48)
private let traceInk = Color(noxiHex: 0xFF9639) // oklch(0.78 0.17 55)
private let scanInk = Color(noxiHex: 0xFFA156) // oklch(0.8 0.15 55)
private let barInk = Color(noxiHex: 0xFF8726) // oklch(0.75 0.18 52)
private let cometInk = Color(noxiHex: 0xFFF6EC)

/// The design's four status lines. The third names Claude Code, or Claude when the app talks to the
/// Gateway (Android `splashSteps`).
func splashSteps(gateway: Bool) -> [String] {
    [
        NoxiStrings.splashWaking,
        NoxiStrings.splashGlasses,
        NoxiStrings.splashLinking(gateway ? NoxiStrings.splashClaude : NoxiStrings.splashClaudeCode),
        NoxiStrings.splashReady,
    ]
}

/// The launch splash, the owner's design of 2026-12-06 (android/design/DECISIONS.md; Android
/// `component/Splash.kt`): on a dotted ground inside viewfinder brackets, an orange stroke traces the
/// ∞, the ∞ resolves, the mascot drops in, "Noxi" and "Vision" rise, and a sheen crosses the logo,
/// while the status walks through [steps]. It calls [onFinished] `splashEndMs` after it appears, or
/// at a tap. [frozenAtMs] holds it at that moment, for a preview. Show it with `.noxiLaunchSplash`.
struct NoxiSplash: View {
    let steps: [String]
    let onFinished: () -> Void
    var frozenAtMs: Int64?
    @State private var start = Date()
    @State private var finished = false

    init(steps: [String], onFinished: @escaping () -> Void, frozenAtMs: Int64? = nil) {
        precondition(steps.count == splashStepMs.count, "The splash has \(splashStepMs.count) status lines")
        self.steps = steps
        self.onFinished = onFinished
        self.frozenAtMs = frozenAtMs
    }

    var body: some View {
        GeometryReader { proxy in
            ZStack {
                Canvas { context, size in
                    SplashDrawing.ground(&context, size: size)
                }
                TimelineView(.animation(minimumInterval: nil, paused: frozenAtMs != nil)) { timeline in
                    let elapsed = frozenAtMs ?? Int64(timeline.date.timeIntervalSince(start) * 1000)
                    let frame = splashFrame(elapsed - splashStartMs)
                    let status = steps[splashStep(elapsed - splashStartMs)]
                    ZStack(alignment: .bottom) {
                        Canvas { context, size in
                            SplashDrawing.glowAndBrackets(&context, size: size, frame: frame)
                            SplashDrawing.trace(&context, size: size, frame: frame)
                            SplashDrawing.logo(&context, size: size, frame: frame)
                            SplashDrawing.scan(&context, size: size, frame: frame)
                        }
                        SplashStatus(text: status, frame: frame, barWidth: min(220, proxy.size.width * 0.5))
                            .padding(.bottom, max(48, proxy.size.height * 0.07))
                    }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(NoxiStrings.brandName). \(status)")
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction { finish() }
                    .accessibilityAction(named: NoxiStrings.splashSkip) { finish() }
                }
            }
        }
        .background(splashGround)
        .ignoresSafeArea()
        .contentShape(Rectangle())
        .onTapGesture { finish() }
        .task {
            guard frozenAtMs == nil else { return }
            try? await Task.sleep(nanoseconds: UInt64(splashEndMs) * 1_000_000)
            if !Task.isCancelled { finish() }
        }
    }

    private func finish() {
        guard !finished else { return }
        finished = true
        onFinished()
    }
}

/// The bar that fills over the splash and the status line under it, in DM Mono capitals.
private struct SplashStatus: View {
    let text: String
    let frame: SplashFrame
    let barWidth: CGFloat

    var body: some View {
        VStack(spacing: 14) {
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.1))
                Capsule().fill(barInk)
                    .frame(width: barWidth * CGFloat(frame.barScale))
            }
            .frame(width: barWidth, height: 2)
            HStack(spacing: 10) {
                Circle()
                    .fill(barInk)
                    .frame(width: 6, height: 6)
                    .background {
                        // `box-shadow: 0 0 8px` in the glow colour, then the dot.
                        Circle()
                            .fill(
                                RadialGradient(
                                    stops: [
                                        .init(color: glowInk, location: 0),
                                        .init(color: glowInk.opacity(0.7), location: 0.27),
                                        .init(color: glowInk.opacity(0), location: 1),
                                    ],
                                    center: .center,
                                    startRadius: 0,
                                    endRadius: 11
                                )
                            )
                            .frame(width: 22, height: 22)
                    }
                Text(text.uppercased())
                    .font(NoxiFont.mono(size: 12))
                    .tracking(12 * 0.14)
                    .foregroundStyle(Color.white.opacity(0.62))
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .opacity(frame.statusAlpha)
        .offset(y: CGFloat(frame.statusShift))
    }
}

/// The splash's drawing, layer by layer, in a `Canvas`.
private enum SplashDrawing {
    /// The logo's box: 80 % of the width at most 560 pt, centred, in the logo's proportions.
    static func logoBox(_ size: CGSize) -> CGRect {
        let width = min(size.width * 0.8, 560, size.height * 0.85)
        let height = width / noxiLogoAspect
        return CGRect(x: (size.width - width) / 2, y: (size.height - height) / 2, width: width, height: height)
    }

    static func point(_ box: CGRect, _ x: CGFloat, _ y: CGFloat) -> CGPoint {
        CGPoint(x: box.minX + box.width * x, y: box.minY + box.height * y)
    }

    /// The ground's dots, every 22 pt, and the vignette that darkens the edges.
    static func ground(_ context: inout GraphicsContext, size: CGSize) {
        let step: CGFloat = 22
        let radius: CGFloat = 1.15
        var dots = Path()
        var y = step / 2
        while y < size.height {
            var x = step / 2
            while x < size.width {
                dots.addEllipse(in: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2))
                x += step
            }
            y += step
        }
        context.fill(dots, with: .color(Color.white.opacity(0.06)))
        // `radial-gradient(ellipse at center, transparent 35%, ground 85%)`: the ellipse reaches the corners.
        guard size.width > 0, size.height > 0 else { return }
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let rx = size.width / 2 * 1.41421
        let squash = size.height / size.width
        var vignette = context
        vignette.translateBy(x: center.x, y: center.y)
        vignette.scaleBy(x: 1, y: squash)
        vignette.translateBy(x: -center.x, y: -center.y)
        vignette.fill(
            Path(CGRect(x: 0, y: center.y - center.y / squash, width: size.width, height: size.height / squash)),
            with: .radialGradient(
                Gradient(stops: [
                    .init(color: splashGround.opacity(0), location: 0.35),
                    .init(color: splashGround, location: 0.85),
                ]),
                center: center,
                startRadius: 0,
                endRadius: rx
            )
        )
    }

    /// The warm glow behind the logo and the viewfinder brackets around it.
    static func glowAndBrackets(_ context: inout GraphicsContext, size: CGSize, frame f: SplashFrame) {
        let center = CGPoint(x: size.width / 2, y: size.height / 2)
        let vmin = min(size.width, size.height)
        if f.glowAlpha > 0 {
            let radius = vmin * 0.6 * CGFloat(f.glowScale)
            var glow = context
            glow.opacity = f.glowAlpha
            glow.fill(
                Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)),
                with: .radialGradient(
                    Gradient(stops: [
                        .init(color: glowInk.opacity(0.32), location: 0),
                        .init(color: glowInk.opacity(0.08), location: 0.55),
                        .init(color: glowInk.opacity(0), location: 1),
                    ]),
                    center: center,
                    startRadius: 0,
                    endRadius: radius
                )
            )
        }
        if f.bracketsAlpha > 0 {
            let width = min(size.width * 0.92, 680, size.height)
            let box = CGRect(x: center.x - width / 2, y: center.y - width * 3 / 8, width: width, height: width * 3 / 4)
            let arm: CGFloat = 26
            let line: CGFloat = 2
            var brackets = context
            brackets.translateBy(x: center.x, y: center.y)
            brackets.scaleBy(x: CGFloat(f.bracketsScale), y: CGFloat(f.bracketsScale))
            brackets.translateBy(x: -center.x, y: -center.y)
            var path = Path()
            let corners: [(CGFloat, CGFloat, CGFloat, CGFloat)] = [
                (box.minX, box.minY, 1, 1),
                (box.maxX, box.minY, -1, 1),
                (box.minX, box.maxY, 1, -1),
                (box.maxX, box.maxY, -1, -1),
            ]
            for (x, y, dx, dy) in corners {
                path.addRect(CGRect(x: min(x, x + dx * arm), y: min(y, y + dy * line), width: arm, height: line))
                path.addRect(CGRect(x: min(x, x + dx * line), y: min(y, y + dy * arm), width: line, height: arm))
            }
            brackets.fill(path, with: .color(Color.white.opacity(0.28 * f.bracketsAlpha)))
        }
    }

    /// The ∞'s centre line in the logo box.
    static func tracePath(_ box: CGRect) -> Path {
        let scale = box.width / logoSourceWidth
        var path = Path()
        path.move(to: CGPoint(x: box.minX + tracePoints[0] * scale, y: box.minY + tracePoints[1] * scale))
        var i = 2
        while i + 1 < tracePoints.count {
            path.addLine(to: CGPoint(x: box.minX + tracePoints[i] * scale, y: box.minY + tracePoints[i + 1] * scale))
            i += 2
        }
        return path
    }

    /// The orange stroke that draws the ∞, the white comet at its head, and the design's two orange
    /// glows around both (`drop-shadow(0 0 10px)`, `drop-shadow(0 0 24px)` at 60 %).
    static func trace(_ context: inout GraphicsContext, size: CGSize, frame f: SplashFrame) {
        let box = logoBox(size)
        let scale = box.width / logoSourceWidth
        let path = tracePath(box)
        func stroke(_ from: Double, _ to: Double, _ ink: Color, _ width: CGFloat, _ alpha: Double) {
            guard to - from > 0, alpha > 0 else { return }
            let piece = path.trimmedPath(from: CGFloat(from), to: CGFloat(to))
            // A CSS shadow blur b is a standard deviation of b / 2. The wide glow alone first, then
            // the near glow with the stroke, so the stroke is drawn once.
            let style = StrokeStyle(lineWidth: width * scale, lineCap: .round, lineJoin: .round)
            var wide = context
            wide.addFilter(.shadow(color: glowInk.opacity(0.6 * alpha), radius: 12, options: .shadowOnly))
            wide.stroke(piece, with: .color(ink.opacity(alpha)), style: style)
            var near = context
            near.addFilter(.shadow(color: glowInk.opacity(alpha), radius: 5))
            near.stroke(piece, with: .color(ink.opacity(alpha)), style: style)
        }
        stroke(0, f.traceEnd, traceInk, 16, f.traceAlpha)
        stroke(f.cometStart, f.cometEnd, cometInk, 22, f.cometAlpha)
    }

    /// The logo, cut into the design's parts: the ∞, the mascot, its "!", "Noxi" and "Vision", each
    /// with its own entrance, the whole image over them once they are all in place, and the sheen.
    /// One layer, so the sheen's overlay blends with the logo alone.
    static func logo(_ context: inout GraphicsContext, size: CGSize, frame f: SplashFrame) {
        let box = logoBox(size)
        let logo = context.resolve(Image("NoxiLogo").interpolation(.high))
        context.drawLayer { layer in
            if f.fullAlpha > 0 {
                var full = layer
                full.opacity = f.fullAlpha
                full.draw(logo, in: box)
            }
            infinity(&layer, logo: logo, box: box, frame: f)
            mascot(&layer, logo: logo, box: box, frame: f)
            exclamation(&layer, logo: logo, box: box, frame: f)
            word(&layer, logo: logo, box: box, from: 0, to: wordmarkSplit, alpha: f.noxiAlpha, shift: f.noxiShift, blur: f.noxiBlur)
            word(&layer, logo: logo, box: box, from: wordmarkSplit, to: 1, alpha: f.visionAlpha, shift: f.visionShift, blur: f.visionBlur)
            sheen(&layer, logo: logo, box: box, frame: f)
        }
    }

    /// The logo drawn at CSS `brightness(b)`: once, then again over itself at b − 1 with
    /// plus-lighter, which multiplies its colour by b.
    static func drawBright(_ context: inout GraphicsContext, _ logo: GraphicsContext.ResolvedImage, in box: CGRect, brightness: Double) {
        context.draw(logo, in: box)
        if brightness > 1 {
            var extra = context
            extra.blendMode = .plusLighter
            extra.opacity = min(1, brightness - 1)
            extra.draw(logo, in: box)
        }
    }

    /// The ∞: the top 70 % without the mascot and its "!" (even-odd, as the design's clip-path),
    /// resolving from a bright blur.
    static func infinity(_ context: inout GraphicsContext, logo: GraphicsContext.ResolvedImage, box: CGRect, frame f: SplashFrame) {
        guard f.infAlpha > 0 else { return }
        var c = context
        c.opacity = f.infAlpha
        if f.infBlur >= 0.05 { c.addFilter(.blur(radius: CGFloat(f.infBlur))) }
        c.drawLayer { layer in
            let origin = point(box, 0.5, 0.5)
            layer.translateBy(x: origin.x, y: origin.y)
            layer.scaleBy(x: CGFloat(f.infScale), y: CGFloat(f.infScale))
            layer.translateBy(x: -origin.x, y: -origin.y)
            var clip = Path(CGRect(origin: point(box, 0, 0), size: CGSize(width: box.width, height: box.height * wordmarkTop)))
            clip.addPath(polygon(box, mascotPolygon))
            clip.addPath(polygon(box, exclPolygon))
            layer.clip(to: clip, style: FillStyle(eoFill: true))
            drawBright(&layer, logo, in: box, brightness: f.infBrightness)
        }
    }

    /// The mascot, dropping in and squashing as it lands, then breathing in brightness and colour.
    static func mascot(_ context: inout GraphicsContext, logo: GraphicsContext.ResolvedImage, box: CGRect, frame f: SplashFrame) {
        guard f.mascotAlpha > 0 else { return }
        var c = context
        c.opacity = f.mascotAlpha
        c.drawLayer { layer in
            let origin = point(box, 0.78, 0.34)
            layer.translateBy(x: 0, y: CGFloat(f.mascotShift) * box.height)
            layer.translateBy(x: origin.x, y: origin.y)
            layer.scaleBy(x: CGFloat(f.mascotScaleX), y: CGFloat(f.mascotScaleY))
            layer.translateBy(x: -origin.x, y: -origin.y)
            layer.clip(to: polygon(box, mascotPolygon))
            if f.mascotSaturation != 1 { layer.addFilter(.saturation(f.mascotSaturation)) }
            drawBright(&layer, logo, in: box, brightness: f.mascotBrightness)
        }
    }

    /// The mascot's "!", popping in with a twist, then pulsing.
    static func exclamation(_ context: inout GraphicsContext, logo: GraphicsContext.ResolvedImage, box: CGRect, frame f: SplashFrame) {
        guard f.exclAlpha > 0, f.exclScale > 0.001 else { return }
        var c = context
        c.opacity = f.exclAlpha
        c.drawLayer { layer in
            let origin = point(box, 0.87, 0.15)
            layer.translateBy(x: origin.x, y: origin.y)
            layer.rotate(by: .degrees(f.exclRotation))
            layer.scaleBy(x: CGFloat(f.exclScale * f.exclPulse), y: CGFloat(f.exclScale * f.exclPulse))
            layer.translateBy(x: -origin.x, y: -origin.y)
            layer.clip(to: polygon(box, exclPolygon))
            layer.draw(logo, in: box)
        }
    }

    /// "Noxi" or "Vision": the wordmark between [from] and [to] of the width, rising into place.
    static func word(
        _ context: inout GraphicsContext,
        logo: GraphicsContext.ResolvedImage,
        box: CGRect,
        from: CGFloat,
        to: CGFloat,
        alpha: Double,
        shift: Double,
        blur: Double
    ) {
        guard alpha > 0 else { return }
        var c = context
        c.opacity = alpha
        if blur >= 0.05 { c.addFilter(.blur(radius: CGFloat(blur))) }
        c.drawLayer { layer in
            layer.translateBy(x: 0, y: CGFloat(shift) * box.height)
            let a = point(box, from, wordmarkTop)
            let b = point(box, to, 1)
            layer.clip(to: Path(CGRect(x: a.x, y: a.y, width: b.x - a.x, height: b.y - a.y)))
            layer.draw(logo, in: box)
        }
    }

    /// A bright band crossing the logo every 3.8 s (`mix-blend-mode: overlay`, masked by the logo):
    /// it lights the orange and the greys, and leaves white white and black black.
    static func sheen(_ context: inout GraphicsContext, logo: GraphicsContext.ResolvedImage, box: CGRect, frame f: SplashFrame) {
        guard f.sheenX >= -1.3, f.sheenX <= 2.3 else { return }
        // `linear-gradient(105deg, …)` on an image three boxes wide, whose middle is at sheenX.
        let angle = 105.0 * Double.pi / 180
        let dx = CGFloat(sin(angle))
        let dy = CGFloat(-cos(angle))
        let length = 3 * box.width * abs(dx) + box.height * abs(dy)
        let middle = CGPoint(x: box.minX + CGFloat(f.sheenX) * box.width, y: box.midY)
        let half = CGPoint(x: dx * length / 2, y: dy * length / 2)
        var c = context
        c.opacity = f.sheenAlpha
        c.blendMode = .overlay
        c.drawLayer { band in
            band.fill(
                Path(box),
                with: .linearGradient(
                    Gradient(stops: [
                        .init(color: Color.white.opacity(0), location: 0.42),
                        .init(color: Color.white.opacity(0.95), location: 0.5),
                        .init(color: Color.white.opacity(0), location: 0.58),
                    ]),
                    startPoint: CGPoint(x: middle.x - half.x, y: middle.y - half.y),
                    endPoint: CGPoint(x: middle.x + half.x, y: middle.y + half.y)
                )
            )
            band.blendMode = .destinationIn
            band.draw(logo, in: box)
        }
    }

    /// The scan line that sweeps down the logo as the ∞ resolves, with its orange glow.
    static func scan(_ context: inout GraphicsContext, size: CGSize, frame f: SplashFrame) {
        guard f.scanAlpha > 0 else { return }
        let box = logoBox(size)
        let line: CGFloat = 2
        let left = box.minX - box.width * 0.06
        let right = box.maxX + box.width * 0.06
        let y = box.minY + box.height * CGFloat(f.scanTop)
        // `box-shadow: 0 0 18px 4px` at 55 %: the line's whole box, 4 pt larger, blurred.
        let spread: CGFloat = 4
        var glow = context
        glow.addFilter(.blur(radius: 9))
        glow.fill(
            Path(CGRect(x: left - spread, y: y - spread, width: right - left + spread * 2, height: line + spread * 2)),
            with: .color(glowInk.opacity(0.55 * f.scanAlpha))
        )
        var ink = context
        ink.opacity = f.scanAlpha
        ink.fill(
            Path(CGRect(x: left, y: y, width: right - left, height: line)),
            with: .linearGradient(
                Gradient(stops: [
                    .init(color: scanInk.opacity(0), location: 0),
                    .init(color: scanInk, location: 0.25),
                    .init(color: Color.white, location: 0.5),
                    .init(color: scanInk, location: 0.75),
                    .init(color: scanInk.opacity(0), location: 1),
                ]),
                startPoint: CGPoint(x: left, y: y),
                endPoint: CGPoint(x: right, y: y)
            )
        )
    }

    static func polygon(_ box: CGRect, _ points: [CGFloat]) -> Path {
        var path = Path()
        path.move(to: point(box, points[0], points[1]))
        var i = 2
        while i + 1 < points.count {
            path.addLine(to: point(box, points[i], points[i + 1]))
            i += 2
        }
        path.closeSubpath()
        return path
    }

    /// Where the design cuts the logo, in fractions of its box (its clip-paths).
    static let wordmarkTop: CGFloat = 0.7012
    static let wordmarkSplit: CGFloat = 0.4378

    static let mascotPolygon: [CGFloat] = [
        0.7427, 0.0566, 0.8482, 0.0566, 0.8560, 0.0977, 0.8769, 0.1367, 0.8808, 0.1953, 0.8977, 0.2832,
        0.8762, 0.3369, 0.7818, 0.3369, 0.7166, 0.2979, 0.6893, 0.2734, 0.6612, 0.2393, 0.6612, 0.0928,
        0.7166, 0.0928,
    ]

    static let exclPolygon: [CGFloat] = [
        0.8547, 0.0117, 0.9590, 0.0117, 0.9590, 0.1738, 0.8834, 0.1738, 0.8808, 0.1367, 0.8586, 0.1270,
    ]

    /// The logo image's width, the unit of `tracePoints`.
    static let logoSourceWidth: CGFloat = 1535

    /// The ∞'s centre line, from the design's SVG: from the crossing, round the right loop, then the left.
    static let tracePoints: [CGFloat] = [
        770, 416, 783.9, 433.1, 798, 450.2, 812.1, 467.2, 826.5, 484, 841.2, 500.6,
        856.3, 516.9, 871.9, 532.9, 887.9, 548.5, 904.6, 563.5, 922, 577.8, 940.1, 591.4,
        959, 604, 978.7, 615.4, 999.3, 625.5, 1020.8, 634, 1043.1, 640.6, 1066.2, 645.1,
        1089.9, 647.1, 1114.1, 646.4, 1138.6, 642.6, 1163, 635.3, 1187, 624.5, 1210.1, 609.9,
        1231.9, 591.5, 1251.6, 569.2, 1268.8, 543.5, 1282.9, 514.6, 1293.4, 483.3, 1299.8, 450.1,
        1302, 416, 1299.8, 381.9, 1293.4, 348.7, 1282.9, 317.4, 1268.8, 288.5, 1251.6, 262.8,
        1231.9, 240.5, 1210.1, 222.1, 1187, 207.5, 1163, 196.7, 1138.6, 189.4, 1114.1, 185.6,
        1089.9, 184.9, 1066.2, 186.9, 1043.1, 191.4, 1020.8, 198, 999.3, 206.5, 978.7, 216.6,
        959, 228, 940.1, 240.6, 922, 254.2, 904.6, 268.5, 887.9, 283.5, 871.9, 299.1,
        856.3, 315.1, 841.2, 331.4, 826.5, 348, 812.1, 364.8, 798, 381.8, 783.9, 398.9,
        770, 416, 756.1, 433.1, 742, 450.2, 727.9, 467.2, 713.5, 484, 698.8, 500.6,
        683.7, 516.9, 668.1, 532.9, 652.1, 548.5, 635.4, 563.5, 618, 577.8, 599.9, 591.4,
        581, 604, 561.3, 615.4, 540.7, 625.5, 519.2, 634, 496.9, 640.6, 473.8, 645.1,
        450.1, 647.1, 425.9, 646.4, 401.4, 642.6, 377, 635.3, 353, 624.5, 329.9, 609.9,
        308.1, 591.5, 288.4, 569.2, 271.2, 543.5, 257.1, 514.6, 246.6, 483.3, 240.2, 450.1,
        238, 416, 240.2, 381.9, 246.6, 348.7, 257.1, 317.4, 271.2, 288.5, 288.4, 262.8,
        308.1, 240.5, 329.9, 222.1, 353, 207.5, 377, 196.7, 401.4, 189.4, 425.9, 185.6,
        450.1, 184.9, 473.8, 186.9, 496.9, 191.4, 519.2, 198, 540.7, 206.5, 561.3, 216.6,
        581, 228, 599.9, 240.6, 618, 254.2, 635.4, 268.5, 652.1, 283.5, 668.1, 299.1,
        683.7, 315.1, 698.8, 331.4, 713.5, 348, 727.9, 364.8, 742, 381.8, 756.1, 398.9,
        770, 416,
    ]
}

// MARK: - Showing it

/// Whether to play the splash at this launch (Android `MainActivity.wantsSplash`): once per process,
/// not over a session that is already running ("Hey Claude" keeps one going), not when the app was
/// opened by a link (Meta AI's callback, a notification), and not with Reduce Motion on.
@MainActor
enum NoxiSplashGate {
    /// The splash has played in this process.
    static var played = false

    static func shouldPlay(sessionActive: Bool, openedByLink: Bool = false) -> Bool {
        !played && !sessionActive && !openedByLink && !UIAccessibility.isReduceMotionEnabled
    }
}

/// Plays the launch splash over the content while [isPresented], then fades it into the content
/// over 400 ms; the session starts underneath, so the connection is under way when it appears. Not
/// shown with Reduce Motion on (the binding is set false at once).
struct NoxiLaunchSplashModifier: ViewModifier {
    @Binding var isPresented: Bool
    let gateway: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content
            .overlay {
                if isPresented && !reduceMotion {
                    NoxiSplash(steps: splashSteps(gateway: gateway)) {
                        NoxiSplashGate.played = true
                        withAnimation(Motion.standard(duration: Double(splashFadeMs) / 1000)) {
                            isPresented = false
                        }
                    }
                    .transition(.asymmetric(insertion: .identity, removal: .opacity))
                }
            }
            .onAppear {
                if isPresented && reduceMotion { isPresented = false }
            }
    }
}

extension View {
    /// Plays the launch splash over this view while [isPresented]; [gateway] names Claude instead of
    /// Claude Code in its third status line.
    func noxiLaunchSplash(isPresented: Binding<Bool>, gateway: Bool) -> some View {
        modifier(NoxiLaunchSplashModifier(isPresented: isPresented, gateway: gateway))
    }
}
