package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Time of day for Ridgeline. [AUTO] follows the phone's clock. */
enum class RidgelineTime(val title: String) {
    AUTO("Auto"), MORNING("Morning"), EVENING("Evening"), NIGHT("Night");

    /** The time to actually draw: AUTO becomes morning 5-11, evening 11-20, night otherwise. */
    fun resolve(): RidgelineTime = if (this != AUTO) this else {
        val hour = java.time.LocalTime.now().hour
        when (hour) { in 5..10 -> MORNING; in 11..19 -> EVENING; else -> NIGHT }
    }

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** Colours and lights for one time of day. */
private class RidgeLook(
    val sky: IntArray, val skyAt: FloatArray, val cloudLo: Int, val cloudHi: Int, val cloudA: Float,
    val stars: Float, val milkyWay: Boolean,
    val sunTop: Int, val sunBottom: Int, val glow: Int, val sunY: Float, val sunR: Float, val sunX: Float, val moon: Boolean,
    val haze0: Int, val haze1: Int, val nearTop: Int, val nearBottom: Int, val farTop: Int, val farBottom: Int,
    val rim: Int, val mist: Int, val mistA: Float,
)

private fun lookFor(time: RidgelineTime): RidgeLook = when (time) {
    // Morning: cool blue sky warming to pink and gold, pink alpenglow on the crests, thick valley fog.
    RidgelineTime.MORNING -> RidgeLook(
        intArrayOf(0xFF4A6AA8.toInt(), 0xFF9FA6CF.toInt(), 0xFFE9B8C4.toInt(), 0xFFFFD9B0.toInt()), floatArrayOf(0f, 0.45f, 0.78f, 1f),
        rgb(150, 140, 175), rgb(255, 214, 214), 0.8f, 0f, false,
        0xFFFFFBE8.toInt(), 0xFFFFE0A8.toInt(), 0xFFFFE1B4.toInt(), 0.335f, 0.075f, 0.5f, false,
        0xFFD9C2D4.toInt(), 0xFFA891B4.toInt(), 0xFF2D3654.toInt(), 0xFF1A2038.toInt(), 0xFFC7B6CF.toInt(), 0xFFA593B6.toInt(),
        0xFFFFC4CE.toInt(), 0xFFECF0FA.toInt(), 0.5f,
    )
    // Night: moon and Milky Way, silver moonlight on the crests, dark ranges, thin blue mist.
    RidgelineTime.NIGHT -> RidgeLook(
        intArrayOf(0xFF01030A.toInt(), 0xFF06102A.toInt(), 0xFF17284A.toInt()), floatArrayOf(0f, 0.5f, 1f),
        rgb(10, 16, 32), rgb(120, 140, 170), 0.6f, 1f, true,
        0xFFF4F2E6.toInt(), 0xFFCFD3D6.toInt(), 0xFFAABEE6.toInt(), 0.16f, 0.045f, 0.68f, true,
        0xFF33416A.toInt(), 0xFF1C2744.toInt(), 0xFF070A14.toInt(), 0xFF020309.toInt(), 0xFF34426A.toInt(), 0xFF1D2848.toInt(),
        0xFFAAC3FF.toInt(), 0xFF5A6E96.toInt(), 0.3f,
    )
    // Evening: purple dusk, an orange sun on the horizon and warm rim light.
    else -> RidgeLook(
        intArrayOf(0xFF0A0818.toInt(), 0xFF2A1A45.toInt(), 0xFF7A3E6A.toInt(), 0xFFF2996B.toInt()), floatArrayOf(0f, 0.45f, 0.8f, 1f),
        rgb(58, 36, 64), rgb(255, 180, 135), 0.8f, 0.5f, false,
        0xFFFFEBC6.toInt(), 0xFFFF9A6A.toInt(), 0xFFFFB37A.toInt(), 0.39f, 0.09f, 0.5f, false,
        0xFFB27A8E.toInt(), 0xFF6E4A70.toInt(), 0xFF1C1428.toInt(), 0xFF0B0814.toInt(), 0xFF8C5C80.toInt(), 0xFF5A3A62.toInt(),
        0xFFFFC49A.toInt(), 0xFFC995A9.toInt(), 0.34f,
    )
}

/**
 * The last few seconds of the song as mountain ranges, at morning, evening or night. Every 80 ms the spectrum becomes
 * a new ridge in the foreground (bass in the middle as the peaks, treble out on the flanks);
 * older ridges recede toward the horizon and fade into haze, so a drop or chorus can be read in
 * the land behind it. Ridges are rough like rock, mist pools in the valleys between them, the
 * low sun rims each crest, and the nearest ones carry spruce trees. The sun swells with the bass.
 */
class RidgelineScene(private val rows: Int) : Scene {
    private val points = 84
    private val history = Array(rows) { FloatArray(points) }
    private var head = 0
    private var sinceSample = 0f
    private var counter = 0

    /** Chosen time of day; AUTO follows the clock. */
    var time: RidgelineTime = RidgelineTime.AUTO
    private var shown = RidgelineTime.EVENING
    private var look = lookFor(shown)
    private var checkIn = 0f
    private val skies = HashMap<RidgelineTime, Backdrop>()
    private fun skyArt(t: RidgelineTime) = skies.getOrPut(t) { val l = lookFor(t); Backdrop(0.5f) { c, bw, bh -> paintSky(c, bw, bh, l) } }
    private val twinkleX = FloatArray(50) { Noise.value(it * 7.1f, 1f, 81) }
    private val twinkleY = FloatArray(50) { Noise.value(it * 3.7f, 2f, 82) * 0.32f }

    init {
        // Start from quiet foothills rather than a flat plain.
        repeat(rows) { sample(null) }
    }

    private fun sample(f: AudioFrame?) {
        head = (head + 1) % rows
        counter++
        val row = history[head]
        for (j in 0 until points) {
            val u = abs(j / (points - 1f) * 2f - 1f)
            val hill = 0.03f + 0.06f * (0.5f + 0.5f * sin(j * 0.27f + counter * 0.13f)) *
                (0.5f + 0.5f * sin(j * 0.1f - counter * 0.07f + 1.3f))
            val spec = f?.band(u * 0.9f) ?: 0f
            // Peaks taper toward the flanks so the range reads as mountains, not a bar chart.
            val shape = hill + spec * 0.85f * (1f - 0.35f * u)
            // Rock: jagged detail at two scales, stronger on the high ground.
            val rock = (Noise.value(j * 0.55f, counter * 0.45f, 3) - 0.5f) * 0.06f +
                (Noise.value(j * 1.7f, counter * 1.3f, 4) - 0.5f) * 0.025f
            row[j] = (shape + rock * (0.5f + shape * 2f)).coerceAtLeast(0.01f)
        }
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        checkIn -= dt
        if (checkIn <= 0f || (time != RidgelineTime.AUTO && time != shown)) {
            checkIn = 30f
            val now = time.resolve()
            if (now != shown) { shown = now; look = lookFor(now) }
        }
        sinceSample += dt
        while (sinceSample >= INTERVAL) {
            sinceSample -= INTERVAL
            sample(f)
        }
    }

    private fun paintSky(c: Canvas, bw: Int, bh: Int, l: RidgeLook) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            var k = 1
            while (k < l.skyAt.size - 1 && v > l.skyAt[k]) k++
            var col = mixRgb(l.sky[k - 1], l.sky[k], (v - l.skyAt[k - 1]) / (l.skyAt[k] - l.skyAt[k - 1]))
            if (l.stars > 0f && v < 0.8f) {
                val r = cellRand(i, j, 7)
                if (r > 0.996f - 0.004f * l.stars) col = mixRgb(col, 0xFFFFFFFF.toInt(), (r - 0.99f) * 60f * l.stars * (1f - v))
            }
            if (l.milkyWay) {
                // A faint, dusty band of the Milky Way rising from the horizon.
                val across = v - (0.9f - u * 0.9f)
                val band = kotlin.math.exp(-across * across / 0.02f)
                col = mixRgb(col, rgb(120, 135, 175), band * 0.28f * Noise.fbm(u * 6f, v * 9f, 3, 4))
            }
            // Wisps of cloud, lit from the side of the sun or moon.
            val n = Noise.fbm(u * 3f + Noise.fbm(u, v * 2f, 2, 2), v * 10f, 6, 5)
            val dens = smooth(0.52f, 0.75f, n) * smooth(0.2f, 0.5f, v) * (1f - smooth(0.88f, 1f, v))
            if (dens > 0f) {
                val toSun = 1f - (abs(u - l.sunX) * 1.8f).coerceAtMost(1f)
                val lit = (if (l.moon) toSun * 0.8f else v * 0.85f + toSun * 0.3f).coerceIn(0f, 1f)
                col = mixRgb(col, mixRgb(l.cloudLo, l.cloudHi, lit), dens * l.cloudA)
            }
            col
        }, 0f, 0f, null)
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.40f
        val front = h * 1.02f
        val cx = w / 2f

        val l = look
        val sky = skyArt(shown).get(w, horizon)
        if (sky != null) drawBitmapRect(sky, 0f, 0f, w, horizon + 1f) else drawRect(Color(l.sky[1]), size = Size(w, horizon))
        if (l.stars > 0f) for (i in twinkleX.indices) {
            val a = (0.25f + 0.45f * (0.5f + 0.5f * sin(t * 2f + i * 1.7f))) * (0.6f + 0.6f * f.trebleHit) * l.stars
            drawCircle(Color.White.copy(alpha = a.coerceAtMost(1f)), radius = 1.1f + (i % 3) * 0.4f, center = Offset(twinkleX[i] * w, twinkleY[i] * h))
        }

        // The sun (or moon), swelling a little with the bass.
        val sunR = min(w, h) * l.sunR * (1f + 0.08f * f.bass)
        val sun = Offset(w * l.sunX, h * l.sunY)
        val glow = Color(l.glow)
        drawCircle(
            Brush.radialGradient(listOf(glow.copy(alpha = if (l.moon) 0.3f else 0.45f), glow.copy(alpha = 0.12f), Color.Transparent), center = sun, radius = sunR * 5.5f),
            radius = sunR * 5.5f, center = sun, blendMode = BlendMode.Plus,
        )
        clipRect(0f, 0f, w, horizon) {
            drawCircle(
                Brush.verticalGradient(listOf(Color(l.sunTop), Color(l.sunBottom)), startY = sun.y - sunR, endY = sun.y + sunR),
                radius = sunR, center = sun,
            )
            if (l.moon) {
                // Grey seas on the moon's face.
                for (m in 0 until 3) {
                    val mx = floatArrayOf(-0.3f, 0.25f, -0.05f)[m]
                    val my = floatArrayOf(-0.2f, 0.1f, 0.35f)[m]
                    val mr = floatArrayOf(0.28f, 0.22f, 0.18f)[m]
                    drawCircle(Color(0x59969BA0), radius = sunR * mr, center = Offset(sun.x + mx * sunR, sun.y + my * sunR))
                }
            }
        }

        // Distant land below the horizon, lost in haze.
        drawRect(
            Brush.verticalGradient(listOf(Color(l.haze0), Color(l.haze1), Color(l.nearBottom)), startY = horizon, endY = h),
            topLeft = Offset(0f, horizon), size = Size(w, h - horizon),
        )

        val frac = sinceSample / INTERVAL
        val stroke = min(w, h) * 0.003f
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (k in rows - 1 downTo 0) {
                val row = history[(head - k + rows) % rows]
                val depth = (k + frac) / rows
                val z = 1f + (k + frac) * 0.32f
                val baseY = horizon + (front - horizon) / z
                val halfW = w * 0.95f / z.pow(0.8f)
                val amp = h * 0.55f / z
                // Each ridge only needs filling down to where the next nearer one stands; that one covers the rest.
                val bottom = if (k <= 1) h else min(h, horizon + (front - horizon) / (1f + (k - 1 + frac) * 0.32f) + 2f)
                // The newest ridge fades in instead of popping into the foreground.
                val appear = if (k == 0) (frac * 2.5f).coerceAtMost(1f) else 1f
                val haze = depth.pow(0.7f)
                // Aerial perspective: far ranges take on the colour of the sky; near ones are dark.
                val topCol = withAlpha(mixRgb(l.nearTop, l.farTop, haze), appear)
                val botCol = withAlpha(mixRgb(l.nearBottom, l.farBottom, haze), appear)

                // The ridge as a strip of triangles from crest to bottom: cheap to draw, shaded per vertex.
                var n = 0
                fun put(x: Float, y: Float) {
                    verts[2 * n] = x; verts[2 * n + 1] = y; colors[n] = topCol; n++
                    verts[2 * n] = x; verts[2 * n + 1] = bottom; colors[n] = botCol; n++
                }
                put(0f, baseY)
                for (q in 0 until points) put(cx + (q / (points - 1f) * 2f - 1f) * halfW, baseY - row[q] * amp)
                put(w, baseY)
                nc.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLE_STRIP, n * 2, verts, 0, null, 0, colors, 0, null, 0, 0, vertPaint)

                // Backlit rim along the crest, strongest nearest the sun: a thin strip just under the crest.
                val rimW = stroke / sqrt(z) + 0.8f
                val rimA = 0.6f * (1f - haze) * appear
                val rimC = l.sunX * 2f - 1f
                n = 0
                for (q in 0 until points) {
                    val u = q / (points - 1f) * 2f - 1f
                    val x = cx + u * halfW
                    val y = baseY - row[q] * amp
                    val off = (u - rimC) / 1.3f
                    val col = withAlpha(l.rim, rimA * (1f - off * off).coerceAtLeast(0f))
                    verts[2 * n] = x; verts[2 * n + 1] = y - rimW * 0.3f; colors[n] = col; n++
                    verts[2 * n] = x; verts[2 * n + 1] = y + rimW; colors[n] = withAlpha(l.rim, 0f); n++
                }
                nc.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLE_STRIP, n * 2, verts, 0, null, 0, colors, 0, null, 0, 0, vertPaint)

                if (k < 4) {
                    // Spruce tops along the crest of the nearest ridges.
                    var tn = 0
                    for (q in 1 until points - 1) {
                        if (Noise.value(q * 3.1f, 0.5f, 77) < 0.45f) continue
                        val x = cx + (q / (points - 1f) * 2f - 1f) * halfW
                        val y = baseY - row[q] * amp + 1f
                        val th = amp * (0.025f + 0.03f * Noise.value(q * 1.3f, 2f, 5))
                        val tw = th * 0.32f
                        treeVerts[2 * tn] = x - tw; treeVerts[2 * tn + 1] = y; treeColors[tn++] = topCol
                        treeVerts[2 * tn] = x; treeVerts[2 * tn + 1] = y - th; treeColors[tn++] = topCol
                        treeVerts[2 * tn] = x + tw; treeVerts[2 * tn + 1] = y; treeColors[tn++] = topCol
                    }
                    if (tn > 0) nc.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, tn * 2, treeVerts, 0, null, 0, treeColors, 0, null, 0, 0, vertPaint)
                }

                // Mist pooled in the valley in front of this ridge.
                val mistTop = baseY - amp * 0.22f
                val mistCol = withAlpha(l.mist, l.mistA * (1f - depth * 0.5f) * appear)
                val mb = baseY + h * 0.01f
                mist[0] = 0f; mist[1] = mistTop; mist[2] = w; mist[3] = mistTop; mist[4] = 0f; mist[5] = mb; mist[6] = w; mist[7] = mb
                mistColors[0] = withAlpha(l.mist, 0f); mistColors[1] = mistColors[0]; mistColors[2] = mistCol; mistColors[3] = mistCol
                nc.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLE_STRIP, 8, mist, 0, null, 0, mistColors, 0, null, 0, 0, vertPaint)
            }
        }
    }

    private val verts = FloatArray((points + 2) * 4)
    private val colors = IntArray((points + 2) * 2)
    private val mist = FloatArray(8)
    private val mistColors = IntArray(4)
    private val treeVerts = FloatArray(points * 6)
    private val treeColors = IntArray(points * 3)
    private val vertPaint = android.graphics.Paint()

    private companion object {
        const val INTERVAL = 0.08f
    }
}
