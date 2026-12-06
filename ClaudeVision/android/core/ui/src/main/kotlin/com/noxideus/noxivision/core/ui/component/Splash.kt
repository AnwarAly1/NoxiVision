package com.noxideus.noxivision.core.ui.component

import android.graphics.Paint as NativePaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The splash's ground, darker than Graphite's, as the design has it; the launcher icon's too. */
val SplashGround = Color(0xFF0B0C11)

// The design's oranges, from its oklch values.
private val Glow = Color(0xFFFF7716) // oklch(0.72 0.19 48)
private val TraceInk = Color(0xFFFF9639) // oklch(0.78 0.17 55)
private val ScanInk = Color(0xFFFFA156) // oklch(0.8 0.15 55)
private val BarInk = Color(0xFFFF8726) // oklch(0.75 0.18 52)
private val CometInk = Color(0xFFFFF6EC)

/** DM Mono 400 (SIL OFL 1.1, `assets/licenses/dm-mono-OFL.txt`): the design's status face. */
private val DmMono = FontFamily(Font(R.font.dm_mono_regular, FontWeight.Normal))

private val StatusStyle = TextStyle(fontFamily = DmMono, fontSize = 12.sp, lineHeight = 12.sp, letterSpacing = 0.14.em)

/**
 * The launch splash, the owner's design of 2026-12-06 (android/design/DECISIONS.md): on a dotted
 * ground inside viewfinder brackets, an orange stroke traces the ∞, the ∞ resolves, the mascot drops
 * in, "Noxi" and "Vision" rise, and a sheen crosses the logo, while the status walks through [steps].
 * It calls [onFinished] [SPLASH_END_MS] after it appears, or at a tap.
 *
 * [steps] are the four status lines in order. [frozenAtMs] holds it at that moment, for a picture.
 */
@Composable
fun NoxiSplash(
    steps: List<String>,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    frozenAtMs: Long? = null,
) {
    require(steps.size == SPLASH_STEP_MS.size) { "The splash has ${SPLASH_STEP_MS.size} status lines" }
    val elapsed = remember { mutableLongStateOf(frozenAtMs ?: 0L) }
    val finish by rememberUpdatedState(onFinished)
    if (frozenAtMs == null) {
        LaunchedEffect(Unit) {
            val start = withFrameMillis { it }
            do {
                val now = withFrameMillis { it } - start
                elapsed.longValue = now
            } while (now < SPLASH_END_MS)
            finish()
        }
    }
    val frame = remember { derivedStateOf { splashFrame(elapsed.longValue - SPLASH_START_MS) } }
    val step by remember { derivedStateOf { splashStep(elapsed.longValue - SPLASH_START_MS) } }
    val logo = ImageBitmap.imageResource(NoxiIcons.Logo)
    val status = steps[step]
    val name = stringResource(R.string.noxi_brand_name)
    val skip = stringResource(R.string.noxi_splash_skip)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(SplashGround)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = finish)
            .clearAndSetSemantics {
                contentDescription = "$name. $status"
                onClick(label = skip) {
                    finish()
                    true
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) { drawGround() }
        Canvas(Modifier.fillMaxSize()) { drawGlowAndBrackets(frame.value) }
        Box(Modifier.fillMaxSize().traceLayer(frame))
        LogoLayers(logo, frame)
        Box(Modifier.fillMaxSize().scanLayer(frame))
        Status(
            text = status,
            frame = frame,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = maxOf(48.dp, maxHeight * 0.07f)),
            barWidth = minOf(220.dp, maxWidth * 0.5f),
        )
    }
}

/** The design's four status lines. The third names Claude Code, or Claude when the app talks to the Gateway. */
@Composable
fun splashSteps(gateway: Boolean): List<String> = listOf(
    stringResource(R.string.noxi_splash_waking),
    stringResource(R.string.noxi_splash_glasses),
    stringResource(R.string.noxi_splash_linking, stringResource(if (gateway) R.string.noxi_splash_claude else R.string.noxi_splash_claude_code)),
    stringResource(R.string.noxi_splash_ready),
)

/** The logo's box: 80 % of the width at most 560 dp, centred, in the logo's proportions. */
private fun Density.logoBox(size: Size): Rect {
    val width = minOf(size.width * 0.8f, 560.dp.toPx(), size.height * 0.85f)
    val height = width / LOGO_ASPECT
    return Rect(Offset((size.width - width) / 2, (size.height - height) / 2), Size(width, height))
}

private fun Rect.at(x: Float, y: Float) = Offset(left + width * x, top + height * y)

/** A point of the box as a fraction of the whole layer, for a transform's origin. */
private fun Rect.origin(size: Size, x: Float, y: Float) = at(x, y).let { TransformOrigin(it.x / size.width, it.y / size.height) }

/** CSS `blur()` takes a standard deviation; Android's blur, a radius that Skia turns into one. */
private fun Density.cssBlur(sigmaDp: Float): RenderEffect? =
    if (sigmaDp < 0.05f) null else ((sigmaDp - 0.5f).coerceAtLeast(0.1f) / 0.57735f).dp.toPx().let { BlurEffect(it, it) }

/** The ground's dots, every 22 dp, and the vignette that darkens the edges. */
private fun DrawScope.drawGround() {
    val step = 22.dp.toPx()
    val dot = Color.White.copy(alpha = 0.06f)
    var y = step / 2
    while (y < size.height) {
        var x = step / 2
        while (x < size.width) {
            drawCircle(dot, radius = 1.15.dp.toPx(), center = Offset(x, y))
            x += step
        }
        y += step
    }
    // `radial-gradient(ellipse at center, transparent 35%, ground 85%)`: the ellipse reaches the corners.
    val rx = size.width / 2 * 1.41421f
    val squash = size.height / size.width
    withTransform({ scale(1f, squash, pivot = center) }) {
        drawRect(
            brush = Brush.radialGradient(0.35f to Color.Transparent, 0.85f to SplashGround, center = center, radius = rx),
            topLeft = Offset(0f, center.y - center.y / squash),
            size = Size(size.width, size.height / squash),
        )
    }
}

/** The warm glow behind the logo and the viewfinder brackets around it. */
private fun DrawScope.drawGlowAndBrackets(f: SplashFrame) {
    val vmin = minOf(size.width, size.height)
    if (f.glowAlpha > 0f) {
        val radius = vmin * 0.6f * f.glowScale
        drawCircle(
            brush = Brush.radialGradient(
                0f to Glow.copy(alpha = 0.32f),
                0.55f to Glow.copy(alpha = 0.08f),
                1f to Glow.copy(alpha = 0f),
                center = center,
                radius = radius,
            ),
            radius = radius,
            alpha = f.glowAlpha,
        )
    }
    if (f.bracketsAlpha > 0f) {
        val width = minOf(size.width * 0.92f, 680.dp.toPx(), size.height)
        val box = Rect(Offset(center.x - width / 2, center.y - width * 3 / 8), Size(width, width * 3 / 4))
        val arm = 26.dp.toPx()
        val line = 2.dp.toPx()
        val ink = Color.White.copy(alpha = 0.28f * f.bracketsAlpha)
        withTransform({ scale(f.bracketsScale, pivot = center) }) {
            for ((x, y, dx, dy) in listOf(
                Corner(box.left, box.top, 1f, 1f),
                Corner(box.right, box.top, -1f, 1f),
                Corner(box.left, box.bottom, 1f, -1f),
                Corner(box.right, box.bottom, -1f, -1f),
            )) {
                drawRect(ink, topLeft = Offset(minOf(x, x + dx * arm), minOf(y, y + dy * line)), size = Size(arm, line))
                drawRect(ink, topLeft = Offset(minOf(x, x + dx * line), minOf(y, y + dy * arm)), size = Size(line, arm))
            }
        }
    }
}

private data class Corner(val x: Float, val y: Float, val dx: Float, val dy: Float)

/**
 * The orange stroke that draws the ∞, the white comet at its head, and the design's two orange
 * glows around both (`drop-shadow(0 0 10px)`, `drop-shadow(0 0 24px)` at 60 %).
 */
private fun Modifier.traceLayer(frame: State<SplashFrame>) = drawWithCache {
    val box = logoBox(size)
    val scale = box.width / LOGO_SOURCE_WIDTH
    val path = Path().apply {
        moveTo(box.left + TracePoints[0] * scale, box.top + TracePoints[1] * scale)
        for (i in 2 until TracePoints.size step 2) lineTo(box.left + TracePoints[i] * scale, box.top + TracePoints[i + 1] * scale)
    }
    val measure = PathMeasure().apply { setPath(path, false) }
    val length = measure.length
    val piece = Path()
    // Shadow radius for a CSS shadow blur b: a standard deviation of b / 2.
    val near = (5f - 0.5f) / 0.57735f * density
    val far = (12f - 0.5f) / 0.57735f * density
    val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        style = NativePaint.Style.STROKE
        strokeCap = NativePaint.Cap.ROUND
        strokeJoin = NativePaint.Join.ROUND
    }
    fun DrawScope.stroke(from: Float, to: Float, ink: Color, width: Float, alpha: Float) {
        if (to - from <= 0f || alpha <= 0f) return
        piece.reset()
        measure.getSegment(from * length, to * length, piece, true)
        paint.strokeWidth = width * scale
        drawIntoCanvas { canvas ->
            for ((radius, glow) in listOf(far to Glow.copy(alpha = 0.6f * alpha), near to Glow.copy(alpha = alpha))) {
                paint.color = ink.copy(alpha = alpha).toArgb()
                paint.setShadowLayer(radius, 0f, 0f, glow.toArgb())
                canvas.nativeCanvas.drawPath(piece.asAndroidPath(), paint)
            }
        }
    }
    onDrawBehind {
        val f = frame.value
        stroke(0f, f.traceEnd, TraceInk, 16f, f.traceAlpha)
        stroke(f.cometStart, f.cometEnd, CometInk, 22f, f.cometAlpha)
    }
}

/**
 * The logo, cut into the design's parts: the ∞, the mascot, its "!", "Noxi" and "Vision", each with
 * its own entrance, the whole image over them once they are all in place, and the sheen. One
 * offscreen layer, so the sheen's overlay blends with the logo alone.
 */
@Composable
private fun LogoLayers(logo: ImageBitmap, frame: State<SplashFrame>) {
    Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        Canvas(Modifier.fillMaxSize()) {
            drawLogo(logo, logoBox(size), alpha = frame.value.fullAlpha)
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = frame.value
                    alpha = f.infAlpha
                    scaleX = f.infScale
                    scaleY = f.infScale
                    transformOrigin = logoBox(size).origin(size, 0.5f, 0.5f)
                    renderEffect = cssBlur(f.infBlur)
                }
                .drawWithCache {
                    val box = logoBox(size)
                    // The top 70 % without the mascot and its "!" (even-odd, as the design's clip-path).
                    val clip = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(box.at(0f, 0f), box.at(1f, WORDMARK_TOP)))
                        addPolygon(box, MascotPolygon)
                        addPolygon(box, ExclPolygon)
                    }
                    onDrawBehind {
                        clipPath(clip) { drawLogo(logo, box, filter = brightness(frame.value.infBrightness)) }
                    }
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = frame.value
                    val box = logoBox(size)
                    alpha = f.mascotAlpha
                    translationY = f.mascotShift * box.height
                    scaleX = f.mascotScaleX
                    scaleY = f.mascotScaleY
                    transformOrigin = box.origin(size, 0.78f, 0.34f)
                }
                .drawWithCache {
                    val box = logoBox(size)
                    val clip = Path().apply { addPolygon(box, MascotPolygon) }
                    onDrawBehind {
                        val f = frame.value
                        clipPath(clip) { drawLogo(logo, box, filter = idle(f.mascotBrightness, f.mascotSaturation)) }
                    }
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val f = frame.value
                    alpha = f.exclAlpha
                    scaleX = f.exclScale
                    scaleY = f.exclScale
                    rotationZ = f.exclRotation
                    transformOrigin = logoBox(size).origin(size, 0.87f, 0.15f)
                }
                .drawWithCache {
                    val box = logoBox(size)
                    val clip = Path().apply { addPolygon(box, ExclPolygon) }
                    onDrawBehind {
                        withTransform({ scale(frame.value.exclPulse, pivot = box.at(0.87f, 0.15f)) }) {
                            clipPath(clip) { drawLogo(logo, box) }
                        }
                    }
                },
        )
        WordLayer(logo, frame, from = 0f, to = WORDMARK_SPLIT, alpha = { it.noxiAlpha }, shift = { it.noxiShift }, blur = { it.noxiBlur })
        WordLayer(logo, frame, from = WORDMARK_SPLIT, to = 1f, alpha = { it.visionAlpha }, shift = { it.visionShift }, blur = { it.visionBlur })
        Canvas(Modifier.fillMaxSize()) { drawSheen(logo, logoBox(size), frame.value) }
    }
}

/** "Noxi" or "Vision": the wordmark between [from] and [to] of the width, rising into place. */
@Composable
private fun WordLayer(
    logo: ImageBitmap,
    frame: State<SplashFrame>,
    from: Float,
    to: Float,
    alpha: (SplashFrame) -> Float,
    shift: (SplashFrame) -> Float,
    blur: (SplashFrame) -> Float,
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val f = frame.value
                this.alpha = alpha(f)
                translationY = shift(f) * logoBox(size).height
                renderEffect = cssBlur(blur(f))
            }
            .drawInLogoBox { box ->
                val a = box.at(from, WORDMARK_TOP)
                val b = box.at(to, 1f)
                clipRect(a.x, a.y, b.x, b.y) { drawLogo(logo, box) }
            },
    )
}

private inline fun Modifier.drawInLogoBox(crossinline block: DrawScope.(Rect) -> Unit) = drawWithCache {
    val box = logoBox(size)
    onDrawBehind { block(box) }
}

/**
 * A bright band crossing the logo every 3.8 s (`mix-blend-mode: overlay`, masked by the logo): it
 * lights the orange and the greys, and leaves white white and black black.
 */
private fun DrawScope.drawSheen(logo: ImageBitmap, box: Rect, f: SplashFrame) {
    if (f.sheenX < -1.3f || f.sheenX > 2.3f) return
    // `linear-gradient(105deg, …)` on an image three boxes wide, whose middle is at sheenX.
    val angle = Math.toRadians(105.0)
    val dx = sin(angle).toFloat()
    val dy = -cos(angle).toFloat()
    val length = 3 * box.width * abs(dx) + box.height * abs(dy)
    val middle = Offset(box.left + f.sheenX * box.width, box.center.y)
    val half = Offset(dx * length / 2, dy * length / 2)
    val band = Brush.linearGradient(
        0.42f to Color.White.copy(alpha = 0f),
        0.5f to Color.White.copy(alpha = 0.95f),
        0.58f to Color.White.copy(alpha = 0f),
        start = middle - half,
        end = middle + half,
    )
    drawIntoCanvas { canvas ->
        canvas.saveLayer(box, Paint().apply { blendMode = BlendMode.Overlay; alpha = f.sheenAlpha })
        drawRect(band, topLeft = box.topLeft, size = box.size)
        drawLogo(logo, box, blend = BlendMode.DstIn)
        canvas.restore()
    }
}

/** The scan line that sweeps down the logo as the ∞ resolves, with its orange glow. */
private fun Modifier.scanLayer(frame: State<SplashFrame>) = drawWithCache {
    val box = logoBox(size)
    val line = 2.dp.toPx()
    val left = box.left - box.width * 0.06f
    val right = box.right + box.width * 0.06f
    val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG)
    // `box-shadow: 0 0 18px 4px` at 55 %: the line's whole box, 4 dp larger, blurred.
    val radius = (9f - 0.5f) / 0.57735f * density
    val spread = 4.dp.toPx()
    onDrawBehind {
        val f = frame.value
        if (f.scanAlpha <= 0f) return@onDrawBehind
        val y = box.top + box.height * f.scanTop
        drawIntoCanvas { canvas ->
            // A clear paint draws only its shadow, which keeps the shadow colour's own alpha.
            paint.color = android.graphics.Color.TRANSPARENT
            paint.setShadowLayer(radius, 0f, 0f, Glow.copy(alpha = 0.55f * f.scanAlpha).toArgb())
            canvas.nativeCanvas.drawRect(left - spread, y - spread, right + spread, y + line + spread, paint)
        }
        drawRect(
            brush = Brush.horizontalGradient(
                0f to ScanInk.copy(alpha = 0f),
                0.25f to ScanInk,
                0.5f to Color.White,
                0.75f to ScanInk,
                1f to ScanInk.copy(alpha = 0f),
                startX = left,
                endX = right,
            ),
            topLeft = Offset(left, y),
            size = Size(right - left, line),
            alpha = f.scanAlpha,
        )
    }
}

/** The bar that fills over the splash and the status line under it, in DM Mono capitals. */
@Composable
private fun Status(text: String, frame: State<SplashFrame>, barWidth: Dp, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.graphicsLayer {
            val f = frame.value
            alpha = f.statusAlpha
            translationY = f.statusShift.dp.toPx()
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(Modifier.width(barWidth).height(2.dp)) {
            val radius = CornerRadius(size.height)
            drawRoundRect(Color.White.copy(alpha = 0.1f), cornerRadius = radius)
            drawRoundRect(BarInk, size = Size(size.width * frame.value.barScale, size.height), cornerRadius = radius)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(6.dp)) {
                // `box-shadow: 0 0 8px` in the glow colour, then the dot.
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Glow,
                        0.27f to Glow.copy(alpha = 0.7f),
                        1f to Glow.copy(alpha = 0f),
                        center = center,
                        radius = size.minDimension / 2 + 8.dp.toPx(),
                    ),
                    radius = size.minDimension / 2 + 8.dp.toPx(),
                )
                drawCircle(BarInk)
            }
            Text(text = text.uppercase(), style = StatusStyle, color = Color.White.copy(alpha = 0.62f), maxLines = 1)
        }
    }
}

private fun DrawScope.drawLogo(
    logo: ImageBitmap,
    box: Rect,
    alpha: Float = 1f,
    filter: ColorFilter? = null,
    blend: BlendMode = BlendMode.SrcOver,
) {
    if (alpha <= 0f) return
    drawImage(
        image = logo,
        dstOffset = IntOffset(box.left.roundToInt(), box.top.roundToInt()),
        dstSize = IntSize(box.width.roundToInt(), box.height.roundToInt()),
        alpha = alpha,
        colorFilter = filter,
        blendMode = blend,
    )
}

/** CSS `brightness(b)`. */
private fun brightness(b: Float): ColorFilter? =
    if (b == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(b, b, b, 1f) })

/** CSS `brightness(b) saturate(s)`. */
private fun idle(b: Float, s: Float): ColorFilter? {
    if (b == 1f && s == 1f) return null
    val matrix = ColorMatrix().apply { setToSaturation(s) }
    matrix *= ColorMatrix().apply { setToScale(b, b, b, 1f) }
    return ColorFilter.colorMatrix(matrix)
}

private fun Path.addPolygon(box: Rect, points: FloatArray) {
    moveTo(box.left + box.width * points[0], box.top + box.height * points[1])
    for (i in 2 until points.size step 2) lineTo(box.left + box.width * points[i], box.top + box.height * points[i + 1])
    close()
}

/** Where the design cuts the logo, in fractions of its box (its clip-paths). */
private const val WORDMARK_TOP = 0.7012f
private const val WORDMARK_SPLIT = 0.4378f

private val MascotPolygon = floatArrayOf(
    0.7427f, 0.0566f, 0.8482f, 0.0566f, 0.8560f, 0.0977f, 0.8769f, 0.1367f, 0.8808f, 0.1953f, 0.8977f, 0.2832f,
    0.8762f, 0.3369f, 0.7818f, 0.3369f, 0.7166f, 0.2979f, 0.6893f, 0.2734f, 0.6612f, 0.2393f, 0.6612f, 0.0928f,
    0.7166f, 0.0928f,
)

private val ExclPolygon = floatArrayOf(
    0.8547f, 0.0117f, 0.9590f, 0.0117f, 0.9590f, 0.1738f, 0.8834f, 0.1738f, 0.8808f, 0.1367f, 0.8586f, 0.1270f,
)

/** The logo image's width, the unit of [TracePoints]. */
private const val LOGO_SOURCE_WIDTH = 1535f

/** The ∞'s centre line, from the design's SVG: from the crossing, round the right loop, then the left. */
private val TracePoints = floatArrayOf(
    770f, 416f, 783.9f, 433.1f, 798f, 450.2f, 812.1f, 467.2f, 826.5f, 484f, 841.2f, 500.6f,
    856.3f, 516.9f, 871.9f, 532.9f, 887.9f, 548.5f, 904.6f, 563.5f, 922f, 577.8f, 940.1f, 591.4f,
    959f, 604f, 978.7f, 615.4f, 999.3f, 625.5f, 1020.8f, 634f, 1043.1f, 640.6f, 1066.2f, 645.1f,
    1089.9f, 647.1f, 1114.1f, 646.4f, 1138.6f, 642.6f, 1163f, 635.3f, 1187f, 624.5f, 1210.1f, 609.9f,
    1231.9f, 591.5f, 1251.6f, 569.2f, 1268.8f, 543.5f, 1282.9f, 514.6f, 1293.4f, 483.3f, 1299.8f, 450.1f,
    1302f, 416f, 1299.8f, 381.9f, 1293.4f, 348.7f, 1282.9f, 317.4f, 1268.8f, 288.5f, 1251.6f, 262.8f,
    1231.9f, 240.5f, 1210.1f, 222.1f, 1187f, 207.5f, 1163f, 196.7f, 1138.6f, 189.4f, 1114.1f, 185.6f,
    1089.9f, 184.9f, 1066.2f, 186.9f, 1043.1f, 191.4f, 1020.8f, 198f, 999.3f, 206.5f, 978.7f, 216.6f,
    959f, 228f, 940.1f, 240.6f, 922f, 254.2f, 904.6f, 268.5f, 887.9f, 283.5f, 871.9f, 299.1f,
    856.3f, 315.1f, 841.2f, 331.4f, 826.5f, 348f, 812.1f, 364.8f, 798f, 381.8f, 783.9f, 398.9f,
    770f, 416f, 756.1f, 433.1f, 742f, 450.2f, 727.9f, 467.2f, 713.5f, 484f, 698.8f, 500.6f,
    683.7f, 516.9f, 668.1f, 532.9f, 652.1f, 548.5f, 635.4f, 563.5f, 618f, 577.8f, 599.9f, 591.4f,
    581f, 604f, 561.3f, 615.4f, 540.7f, 625.5f, 519.2f, 634f, 496.9f, 640.6f, 473.8f, 645.1f,
    450.1f, 647.1f, 425.9f, 646.4f, 401.4f, 642.6f, 377f, 635.3f, 353f, 624.5f, 329.9f, 609.9f,
    308.1f, 591.5f, 288.4f, 569.2f, 271.2f, 543.5f, 257.1f, 514.6f, 246.6f, 483.3f, 240.2f, 450.1f,
    238f, 416f, 240.2f, 381.9f, 246.6f, 348.7f, 257.1f, 317.4f, 271.2f, 288.5f, 288.4f, 262.8f,
    308.1f, 240.5f, 329.9f, 222.1f, 353f, 207.5f, 377f, 196.7f, 401.4f, 189.4f, 425.9f, 185.6f,
    450.1f, 184.9f, 473.8f, 186.9f, 496.9f, 191.4f, 519.2f, 198f, 540.7f, 206.5f, 561.3f, 216.6f,
    581f, 228f, 599.9f, 240.6f, 618f, 254.2f, 635.4f, 268.5f, 652.1f, 283.5f, 668.1f, 299.1f,
    683.7f, 315.1f, 698.8f, 331.4f, 713.5f, 348f, 727.9f, 364.8f, 742f, 381.8f, 756.1f, 398.9f,
    770f, 416f,
)
