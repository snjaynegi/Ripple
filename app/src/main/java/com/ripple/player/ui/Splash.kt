package com.ripple.player.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ripple.player.R
import kotlin.math.roundToInt

/** Ripple's logo: the mark (an R holding a play button, inside two ripples) and the name. */
internal object RippleLogo {
    private var mark: ImageBitmap? = null
    private var word: ImageBitmap? = null

    /** The name is drawn white, for the dark app; width over height. */
    const val WORD_ASPECT = 808f / 276f

    fun mark(context: Context): ImageBitmap = mark ?: load(context, R.drawable.ripple_mark).also { mark = it }
    fun word(context: Context): ImageBitmap = word ?: load(context, R.drawable.ripple_wordmark).also { word = it }

    private fun load(context: Context, id: Int): ImageBitmap {
        val bitmap = BitmapFactory.decodeResource(context.resources, id)
        // Drawn far smaller than its size in the header; mipmaps keep it smooth while it shrinks.
        bitmap.setHasMipMap(true)
        return bitmap.asImageBitmap()
    }
}

/**
 * The mark's parts, in pixels of the original logo picture. The drawable is the part of that
 * picture starting at [ORIGIN]; the parts are cut apart by these shapes, which run through the
 * empty gaps between them, so each part can move on its own while the logo builds.
 */
private object MarkGeo {
    val ORIGIN = IntOffset(240, 130)
    val SIZE = IntSize(750, 760)
    /** The drawn area of the mark. */
    val VISIBLE = Rect(257f, 151f, 972f, 872f)
    val BOWL_CENTRE = Offset(636f, 505f)
    val STEM_FOOT = Offset(522f, 878f)
    val TRI_CENTRE = Offset(690f, 518f)
    /** Where the bowl starts drawing: the stem's foot, in degrees clockwise from 3 o'clock. */
    const val SWEEP_FROM = 123f

    val arc: Path
    val bowl: Path
    val stem = polygon(462f, 405f, 583f, 405f, 583f, 880f, 462f, 880f)
    val tri = polygon(598f, 398f, 812f, 518f, 598f, 638f)

    init {
        // A line through the outer arc's two tips splits the arc (upper left) from the rest.
        val arcSide = polygon(-600f, 1960f, 395f, 792f, 868f, 232f, 1860f, -940f, -1000f, -1000f)
        val restSide = polygon(395f, 792f, 868f, 232f, 1860f, -940f, 1860f, 1960f, -600f, 1960f)
        val betweenArcAndRing = oval(636f, 500f, 300f, 265f)
        val aroundArc = oval(628f, 512f, 400f, 400f)
        arc = Path.combine(PathOperation.Intersect, arcSide, Path.combine(PathOperation.Difference, aroundArc, betweenArcAndRing))
        val ringAndLeg = Path.combine(PathOperation.Union, restSide, betweenArcAndRing)
        bowl = Path.combine(PathOperation.Difference, Path.combine(PathOperation.Difference, ringAndLeg, stem), tri)
    }

    private fun polygon(vararg p: Float) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        close()
    }

    private fun oval(cx: Float, cy: Float, rx: Float, ry: Float) =
        Path().apply { addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }
}

// ---------------------------------------------------------------- Timeline (ms)

private const val BUILT = 1650f        // every part of the logo is in place
private const val FLY_START = 2300f
private const val END = 3300f

private val Rise = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val Sweep = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)
private val Settle = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val Pop = CubicBezierEasing(0.3f, 0.6f, 0.3f, 1f)
private val Wipe = CubicBezierEasing(0.3f, 0.7f, 0.3f, 1f)
private val Spread = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f)
private val Fly = CubicBezierEasing(0.65f, 0f, 0.25f, 1f)

/** 0 → 1 over [start, start + duration] on the splash clock. */
private fun phase(t: Float, start: Float, duration: Float, easing: Easing = LinearEasing) =
    easing.transform(((t - start) / duration).coerceIn(0f, 1f))

/**
 * The opening animation. It plays each time the app is opened fresh (not when coming back to it):
 * the logo builds piece by piece, ripples spread, the name wipes in, then logo and name fly into
 * the header while the home screen fades up beneath. A tap skips straight to the flight.
 */
@Stable
internal class SplashState(active: Boolean) {
    var active by mutableStateOf(active)
    val clock = Animatable(if (active) 0f else END)

    /** Where the header shows the mark and the name (root coordinates): the flight's targets. */
    var markTarget: Rect? = null
    var wordTarget: Rect? = null

    /** 0 → 1 as the screens beneath fade up. Read it in a drawing or layer phase. */
    fun reveal(): Float = if (!active) 1f else phase(clock.value, 2700f, 550f, Settle)
}

internal val LocalSplash = staticCompositionLocalOf<SplashState?> { null }

@Composable
internal fun SplashOverlay(state: SplashState) {
    val context = LocalContext.current
    val mark = remember { RippleLogo.mark(context) }
    val word = remember { RippleLogo.word(context) }
    var skipped by remember { mutableStateOf(false) }

    LaunchedEffect(skipped) {
        val clock = state.clock
        if (skipped && clock.value < FLY_START) clock.snapTo(FLY_START)
        clock.animateTo(END, tween((END - clock.value).roundToInt(), easing = LinearEasing))
        state.active = false
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Ripple" }
            // Holds every touch while it plays; a tap skips ahead.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    skipped = true
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        drawSplash(state.clock.value, mark, word, state.markTarget, state.wordTarget)
    }
}

private fun DrawScope.drawSplash(t: Float, mark: ImageBitmap, word: ImageBitmap, markTarget: Rect?, wordTarget: Rect?) {
    val vis = MarkGeo.VISIBLE
    val markW = 170.dp.toPx()
    val markH = markW * vis.height / vis.width
    val home = Rect(Offset(size.width / 2 - markW / 2, size.height * 0.43f - markH / 2), Size(markW, markH))
    val wordH = 46.dp.toPx()
    val wordW = wordH * RippleLogo.WORD_ASPECT
    val wordHome = Rect(Offset(size.width / 2 - wordW / 2, home.bottom + 34.dp.toPx()), Size(wordW, wordH))

    // Soft violet light behind the logo.
    val glow = phase(t, 50f, 900f, Settle) * (1f - phase(t, FLY_START, 450f))
    if (glow > 0f) {
        val r = 325.dp.toPx() * (0.6f + 0.4f * phase(t, 50f, 900f, Settle))
        drawCircle(
            Brush.radialGradient(
                0f to Color(0x4DAA32F0), 0.38f to Color(0x1AFF3AA6), 0.68f to Color.Transparent,
                center = home.center, radius = r,
            ),
            radius = r, center = home.center, alpha = glow,
        )
    }

    val fm = phase(t, FLY_START, 680f, Fly)
    val markRect = if (markTarget != null) lerp(home, markTarget, fm) else home
    val markAlpha = if (markTarget != null) 1f else 1f - fm

    // Two rings spread from the bowl like a ripple on water.
    val s = markRect.height / vis.height
    val centre = Offset(markRect.left + (MarkGeo.BOWL_CENTRE.x - vis.left) * s, markRect.top + (MarkGeo.BOWL_CENTRE.y - vis.top) * s)
    for ((start, colour, width) in listOf(Triple(1080f, Color(0xFFC02CF0), 2.5f), Triple(1300f, Color(0xFFFF3AA6), 1.5f))) {
        val u = phase(t, start, 1300f, Spread)
        if (u <= 0f || u >= 1f) continue
        val a = if (u < 0.12f) 0.9f * u / 0.12f else 0.9f * (1f - (u - 0.12f) / 0.88f)
        drawCircle(colour, radius = 300f * s * (1f + 0.85f * u), center = centre, alpha = a, style = Stroke(width.dp.toPx()))
    }

    drawMark(mark, markRect, t, markAlpha)

    // The name wipes in from the left, then follows the mark up.
    val wipe = phase(t, 1420f, 550f, Wipe)
    if (wipe > 0f) {
        val fw = phase(t, FLY_START + 50f, 680f, Fly)
        val rect = if (wordTarget != null) lerp(wordHome, wordTarget, fw) else wordHome
        val a = if (wordTarget != null) wipe else wipe * (1f - fw)
        clipRect(rect.left, rect.top, rect.left + rect.width * wipe, rect.bottom) {
            drawWord(word, rect, a)
        }
    }
}

/** Draws the mark so its drawn area fills [dest]. Before [BUILT], [t] puts each part mid-build. */
internal fun DrawScope.drawMark(img: ImageBitmap, dest: Rect, t: Float = BUILT, alpha: Float = 1f) {
    if (alpha <= 0f) return
    val vis = MarkGeo.VISIBLE
    val s = dest.height / vis.height
    withTransform({
        translate(dest.left - vis.left * s, dest.top - vis.top * s)
        scale(s, s, pivot = Offset.Zero)
    }) {
        fun DrawScope.picture(a: Float) = drawImage(
            img, dstOffset = MarkGeo.ORIGIN, dstSize = MarkGeo.SIZE,
            alpha = a * alpha, filterQuality = FilterQuality.High,
        )

        if (t >= BUILT) {
            picture(1f)
            return@withTransform
        }
        // Outer arc: ripples out last.
        val arc = phase(t, 1020f, 600f, Settle)
        if (arc > 0f) withTransform({
            rotate(-14f * (1f - arc), MarkGeo.BOWL_CENTRE)
            scale(0.78f + 0.22f * arc, 0.78f + 0.22f * arc, MarkGeo.BOWL_CENTRE)
        }) { clipPath(MarkGeo.arc) { picture(arc) } }

        // Bowl and leg: drawn round from the stem's foot.
        val sweep = phase(t, 350f, 750f, Sweep) * 360f
        if (sweep > 0f) {
            val grow = 0.9f + 0.1f * phase(t, 350f, 800f, Settle)
            withTransform({ scale(grow, grow, MarkGeo.BOWL_CENTRE) }) {
                clipPath(MarkGeo.bowl) {
                    if (sweep >= 360f) picture(1f)
                    else clipPath(wedge(MarkGeo.BOWL_CENTRE, MarkGeo.SWEEP_FROM, sweep)) { picture(1f) }
                }
            }
        }

        // Stem: rises from its foot.
        val rise = phase(t, 100f, 450f, Rise)
        if (rise > 0f) withTransform({ scale(1f, rise, MarkGeo.STEM_FOOT) }) {
            clipPath(MarkGeo.stem) { picture(1f) }
        }

        // Play button: pops, overshooting a little.
        val u = phase(t, 900f, 420f, Pop)
        if (u > 0f) {
            val k = if (u < 0.65f) 1.22f * u / 0.65f else 1.22f - 0.22f * (u - 0.65f) / 0.35f
            withTransform({ scale(k, k, MarkGeo.TRI_CENTRE) }) {
                clipPath(MarkGeo.tri) { picture((u / 0.65f).coerceAtMost(1f)) }
            }
        }
    }
}

private fun wedge(centre: Offset, from: Float, sweep: Float) = Path().apply {
    moveTo(centre.x, centre.y)
    arcTo(Rect(centre, 1600f), from, sweep, forceMoveTo = false)
    close()
}

private fun DrawScope.drawWord(img: ImageBitmap, dest: Rect, alpha: Float) = drawImage(
    img,
    dstOffset = IntOffset(dest.left.roundToInt(), dest.top.roundToInt()),
    dstSize = IntSize(dest.width.roundToInt(), dest.height.roundToInt()),
    alpha = alpha,
    filterQuality = FilterQuality.High,
)

/** The mark beside the name, as the home header shows it. The splash lands exactly here. */
@Composable
internal fun RippleLockup(modifier: Modifier = Modifier) {
    val splash = LocalSplash.current
    val context = LocalContext.current
    val mark = remember { RippleLogo.mark(context) }
    val word = remember { RippleLogo.word(context) }
    val vis = MarkGeo.VISIBLE
    Row(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = "Ripple" }
            // Hidden while the splash draws it on its way here.
            .graphicsLayer { alpha = if (splash?.active == true) 0f else 1f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Canvas(
            Modifier
                .size(30.dp * (vis.width / vis.height), 30.dp)
                .onGloballyPositioned { splash?.markTarget = it.boundsInRoot() }
        ) { drawMark(mark, Rect(Offset.Zero, size)) }
        Canvas(
            Modifier
                .size(19.dp * RippleLogo.WORD_ASPECT, 19.dp)
                .onGloballyPositioned { splash?.wordTarget = it.boundsInRoot() }
        ) { drawWord(word, Rect(Offset.Zero, size), 1f) }
    }
}
