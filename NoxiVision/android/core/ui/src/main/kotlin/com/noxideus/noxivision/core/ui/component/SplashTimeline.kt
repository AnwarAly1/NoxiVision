package com.noxideus.noxivision.core.ui.component

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing

/*
 * The splash's timeline, as the owner's design plays it (logo/NoxiVision Splash.html, 2026-12-06):
 * every value the screen draws, as a function of the time since the animation began. Pure, so a
 * test can check any moment and a screenshot can freeze one.
 */

/** The design waits this long after the screen appears before anything moves. */
internal const val SPLASH_START_MS = 250L

/** The status reaches its last step and the bar is full, counted from the start. */
internal const val SPLASH_READY_MS = 4_300L

/** How long "Ready" stays before the splash hands over (not in the design, which loops or stops). */
internal const val SPLASH_HOLD_MS = 400L

/** From the screen appearing to the splash handing over to the app. */
const val SPLASH_END_MS = SPLASH_START_MS + SPLASH_READY_MS + SPLASH_HOLD_MS

/** When each status line takes over: "Waking up", "Pairing glasses", "Linking …", "Ready". */
internal val SPLASH_STEP_MS = longArrayOf(0L, 1_700L, 3_000L, SPLASH_READY_MS)

/** The design's default curve, `cubic-bezier(.2,.7,.2,1)`. */
private val Ease = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)

/** A spring that overshoots, `cubic-bezier(.3,1.5,.5,1)`. */
private val Spring = CubicBezierEasing(0.3f, 1.5f, 0.5f, 1f)

/** The trace and the comet, `cubic-bezier(.6,0,.3,1)`. */
private val Draw = CubicBezierEasing(0.6f, 0f, 0.3f, 1f)

/** CSS `ease-in-out` and `ease-out`. */
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/**
 * One Web Animations effect: [delay], then [duration] (forever with [repeat]). Its [easing] bends the
 * whole iteration and the keyframes between are linear, as in the design's `el.animate(…, {easing})`.
 * Before it starts it holds its first keyframe ([backwards]) and after it ends its last ([forwards]);
 * otherwise it has no say and another value applies.
 */
internal class Effect(
    private val delay: Long,
    private val duration: Long,
    private val easing: Easing = Ease,
    private val repeat: Boolean = false,
    private val backwards: Boolean = true,
    private val forwards: Boolean = true,
) {
    /** The eased progress at [t], or null where the effect has no say. Past 0 or 1 when a spring overshoots. */
    fun progress(t: Long): Float? {
        val local = t - delay
        val raw = when {
            local < 0 -> if (backwards) 0f else return null
            repeat -> (local % duration).toFloat() / duration
            local < duration -> local.toFloat() / duration
            else -> if (forwards) 1f else return null
        }
        return easing.transform(raw)
    }

    /** From [from] to [to]. */
    fun value(t: Long, from: Float, to: Float): Float? = progress(t)?.let { from + (to - from) * it }

    /** Through [values] at [offsets] (0 first, 1 last). Past either end the nearest pair runs on. */
    fun value(t: Long, offsets: FloatArray, values: FloatArray): Float? = progress(t)?.let { keyframes(it, offsets, values) }
}

internal fun keyframes(p: Float, offsets: FloatArray, values: FloatArray): Float {
    require(offsets.size == values.size && offsets.size >= 2)
    var i = 0
    while (i < offsets.size - 2 && p > offsets[i + 1]) i++
    val span = offsets[i + 1] - offsets[i]
    val f = if (span == 0f) 1f else (p - offsets[i]) / span
    return values[i] + (values[i + 1] - values[i]) * f
}

/**
 * Everything the splash draws at one moment. Fractions of the logo's box unless marked: `Shift` moves
 * down by that share of the box's height, `X` and `Top` are positions in the box.
 */
internal data class SplashFrame(
    val glowAlpha: Float = 0f,
    val glowScale: Float = 0.55f,
    val bracketsAlpha: Float = 0f,
    val bracketsScale: Float = 1.18f,
    /** The trace runs from the path's start to this share of it. */
    val traceEnd: Float = 0f,
    val traceAlpha: Float = 1f,
    /** The comet is the stretch of the path between these shares. */
    val cometStart: Float = 0f,
    val cometEnd: Float = 0f,
    val cometAlpha: Float = 1f,
    val scanTop: Float = -0.02f,
    val scanAlpha: Float = 0f,
    val infAlpha: Float = 0f,
    val infScale: Float = 0.9f,
    /** dp, as CSS `blur()`: a standard deviation. */
    val infBlur: Float = 10f,
    val infBrightness: Float = 2f,
    val mascotAlpha: Float = 0f,
    val mascotShift: Float = -0.45f,
    val mascotScaleX: Float = 0.5f,
    val mascotScaleY: Float = 0.5f,
    val mascotBrightness: Float = 1f,
    val mascotSaturation: Float = 1f,
    val exclAlpha: Float = 0f,
    val exclScale: Float = 0f,
    val exclRotation: Float = -35f,
    val exclPulse: Float = 1f,
    val noxiAlpha: Float = 0f,
    val noxiShift: Float = 0.14f,
    val noxiBlur: Float = 6f,
    val visionAlpha: Float = 0f,
    val visionShift: Float = 0.14f,
    val visionBlur: Float = 6f,
    /** The sheen band's middle, in box widths from the box's left edge: −1.5 (off left) to 2.5 (off right). */
    val sheenX: Float = -1.5f,
    val sheenAlpha: Float = 0.9f,
    val fullAlpha: Float = 0f,
    val statusAlpha: Float = 0f,
    /** dp. */
    val statusShift: Float = 8f,
    val barScale: Float = 0f,
) {
    companion object {
        /** Before the animation begins: only the ground, its dots and its vignette. */
        val Before = SplashFrame(glowAlpha = 0f)
    }
}

private val glowIn = Effect(0, 1_400)
private val glowPulse = Effect(1_400, 3_600, EaseInOut, repeat = true)
private val bracketsIn = Effect(100, 900)
private val trace = Effect(150, 1_100, Draw)
private val traceOut = Effect(1_300, 400, backwards = false)
private val comet = Effect(150, 1_100, Draw)
private val cometOut = Effect(1_250, 250, backwards = false)
private val scan = Effect(1_050, 700, EaseInOut)
private val infIn = Effect(1_100, 650, Spring)
private val mascotIn = Effect(1_500, 700, EaseOut)
private val mascotIdle = Effect(2_600, 2_200, EaseInOut, repeat = true)
private val exclIn = Effect(2_050, 450)
private val exclIdle = Effect(2_600, 2_200, EaseInOut, repeat = true)
private val noxiIn = Effect(1_750, 600, Spring)
private val visionIn = Effect(1_880, 600, Spring)
private val sheen = Effect(2_500, 3_800, LinearEasing, repeat = true)
private val fullIn = Effect(2_550, 10)
private val statusIn = Effect(600, 600)
private val bar = Effect(700, 3_600, EaseInOut)

private val ScanOffsets = floatArrayOf(0f, 0.2f, 0.8f, 1f)
private val MascotOffsets = floatArrayOf(0f, 0.55f, 0.78f, 1f)
private val ExclOffsets = floatArrayOf(0f, 0.6f, 1f)
private val IdleOffsets = floatArrayOf(0f, 0.5f, 1f)
private val PulseOffsets = floatArrayOf(0f, 0.12f, 0.3f, 1f)
private val SheenOffsets = floatArrayOf(0f, 0.28f, 1f)
private val BarOffsets = floatArrayOf(0f, 0.3f, 0.7f, 1f)

/** The frame [t] ms after the animation began; [SplashFrame.Before] before it. */
internal fun splashFrame(t: Long): SplashFrame {
    if (t < 0) return SplashFrame.Before
    val cometHead = comet.value(t, 0.05f, -0.95f)!!
    return SplashFrame(
        // The pulse comes later and holds its first value before it starts, so it sets the opacity
        // throughout; the first effect only scales, as a browser composites the two.
        glowAlpha = glowPulse.value(t, IdleOffsets, floatArrayOf(1f, 0.7f, 1f))!!,
        glowScale = glowIn.value(t, 0.55f, 1f)!!,
        bracketsAlpha = bracketsIn.value(t, 0f, 1f)!!,
        bracketsScale = bracketsIn.value(t, 1.18f, 1f)!!,
        traceEnd = 1f - trace.value(t, 1f, 0f)!!,
        traceAlpha = traceOut.value(t, 1f, 0f) ?: 1f,
        // A dash 0.05 long, its offset running from 0.05 to −0.95 along a path of length 1.
        cometStart = (-cometHead).coerceIn(0f, 1f),
        cometEnd = (0.05f - cometHead).coerceIn(0f, 1f),
        cometAlpha = cometOut.value(t, 1f, 0f) ?: 1f,
        scanTop = scan.value(t, -0.02f, 1.02f)!!,
        scanAlpha = scan.value(t, ScanOffsets, floatArrayOf(0f, 1f, 1f, 0f))!!,
        infAlpha = infIn.value(t, 0f, 1f)!!.coerceIn(0f, 1f),
        infScale = infIn.value(t, 0.9f, 1f)!!,
        infBlur = infIn.value(t, 10f, 0f)!!.coerceAtLeast(0f),
        infBrightness = infIn.value(t, 2f, 1f)!!,
        mascotAlpha = mascotIn.value(t, MascotOffsets, floatArrayOf(0f, 1f, 1f, 1f))!!,
        mascotShift = mascotIn.value(t, MascotOffsets, floatArrayOf(-0.45f, 0.02f, -0.015f, 0f))!!,
        mascotScaleX = mascotIn.value(t, MascotOffsets, floatArrayOf(0.5f, 1.1f, 0.96f, 1f))!!,
        mascotScaleY = mascotIn.value(t, MascotOffsets, floatArrayOf(0.5f, 0.9f, 1.05f, 1f))!!,
        mascotBrightness = mascotIdle.value(t, IdleOffsets, floatArrayOf(1f, 1.14f, 1f))!!,
        mascotSaturation = mascotIdle.value(t, IdleOffsets, floatArrayOf(1f, 1.15f, 1f))!!,
        exclAlpha = exclIn.value(t, ExclOffsets, floatArrayOf(0f, 1f, 1f))!!,
        exclScale = exclIn.value(t, ExclOffsets, floatArrayOf(0f, 1.3f, 1f))!!,
        exclRotation = exclIn.value(t, ExclOffsets, floatArrayOf(-35f, 6f, 0f))!!,
        exclPulse = exclIdle.value(t, PulseOffsets, floatArrayOf(1f, 1.14f, 1f, 1f))!!,
        noxiAlpha = noxiIn.value(t, 0f, 1f)!!.coerceIn(0f, 1f),
        noxiShift = noxiIn.value(t, 0.14f, 0f)!!,
        noxiBlur = noxiIn.value(t, 6f, 0f)!!.coerceAtLeast(0f),
        visionAlpha = visionIn.value(t, 0f, 1f)!!.coerceIn(0f, 1f),
        visionShift = visionIn.value(t, 0.14f, 0f)!!,
        visionBlur = visionIn.value(t, 6f, 0f)!!.coerceAtLeast(0f),
        // `background-position` 150 % to −50 % of a gradient three boxes wide.
        sheenX = sheen.value(t, SheenOffsets, floatArrayOf(-1.5f, 2.5f, 2.5f))!!,
        sheenAlpha = 0.9f,
        fullAlpha = fullIn.value(t, 0f, 1f)!!,
        statusAlpha = statusIn.value(t, 0f, 1f)!!,
        statusShift = statusIn.value(t, 8f, 0f)!!,
        barScale = bar.value(t, BarOffsets, floatArrayOf(0f, 0.35f, 0.7f, 1f))!!,
    )
}

/** Which status line shows [t] ms after the animation began. */
internal fun splashStep(t: Long): Int = SPLASH_STEP_MS.indexOfLast { t >= it }.coerceAtLeast(0)
