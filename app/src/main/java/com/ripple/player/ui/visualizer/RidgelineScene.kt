package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The last few seconds of the song as mountain ranges at dusk. Every 80 ms the spectrum becomes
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

    private val skyArt = Backdrop(0.5f) { c, bw, bh -> paintSky(c, bw, bh) }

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
        sinceSample += dt
        while (sinceSample >= INTERVAL) {
            sinceSample -= INTERVAL
            sample(f)
        }
    }

    private fun paintSky(c: Canvas, bw: Int, bh: Int) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            var col = when {
                v < 0.45f -> mixRgb(0xFF0A0818.toInt(), 0xFF2A1A45.toInt(), v / 0.45f)
                v < 0.8f -> mixRgb(0xFF2A1A45.toInt(), 0xFF7A3E6A.toInt(), (v - 0.45f) / 0.35f)
                else -> mixRgb(0xFF7A3E6A.toInt(), 0xFFF2996B.toInt(), (v - 0.8f) / 0.2f)
            }
            if (v < 0.4f && cellRand(i, j, 7) > 0.996f) col = mixRgb(col, 0xFFFFFFFF.toInt(), (0.4f - v) * 2f)
            // Wisps of cloud lit from below by the setting sun.
            val n = Noise.fbm(u * 3f + Noise.fbm(u, v * 2f, 2, 2), v * 10f, 6, 5)
            val dens = smooth(0.52f, 0.75f, n) * smooth(0.25f, 0.55f, v) * (1f - smooth(0.85f, 1f, v))
            if (dens > 0f) {
                val toSun = 1f - (abs(u - 0.5f) * 1.8f).coerceAtMost(1f)
                val lit = (v * 0.9f + toSun * 0.3f).coerceIn(0f, 1f)
                col = mixRgb(col, mixRgb(0xFF3A2440.toInt(), 0xFFFFB487.toInt(), lit), dens * 0.8f)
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

        val sky = skyArt.get(w, horizon)
        if (sky != null) drawBitmapRect(sky, 0f, 0f, w, horizon + 1f) else drawRect(Color(0xFF2A1A45), size = Size(w, horizon))

        val sunR = min(w, h) * 0.09f * (1f + 0.08f * f.bass)
        val sun = Offset(cx, horizon - sunR * 0.15f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x77FFB37A), Color(0x22FF8A60), Color.Transparent), center = sun, radius = sunR * 5f),
            radius = sunR * 5f, center = sun, blendMode = BlendMode.Plus,
        )
        drawCircle(
            Brush.verticalGradient(listOf(Color(0xFFFFEBC6), Color(0xFFFF9A6A)), startY = sun.y - sunR, endY = sun.y + sunR),
            radius = sunR, center = sun,
        )

        // Distant land below the horizon, lost in haze.
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFFB27A8E), Color(0xFF6E4A70)), startY = horizon, endY = horizon + h * 0.12f),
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
                val topCol = withAlpha(mixRgb(0xFF1C1428.toInt(), 0xFF8C5C80.toInt(), haze), appear)
                val botCol = withAlpha(mixRgb(0xFF0B0814.toInt(), 0xFF5A3A62.toInt(), haze), appear)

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
                val rimA = 0.55f * (1f - haze) * appear
                n = 0
                for (q in 0 until points) {
                    val u = q / (points - 1f) * 2f - 1f
                    val x = cx + u * halfW
                    val y = baseY - row[q] * amp
                    val col = withAlpha(0xFFFFC49A.toInt(), rimA * (1f - u * u))
                    verts[2 * n] = x; verts[2 * n + 1] = y - rimW * 0.3f; colors[n] = col; n++
                    verts[2 * n] = x; verts[2 * n + 1] = y + rimW; colors[n] = withAlpha(0xFFFFC49A.toInt(), 0f); n++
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
                val mistCol = withAlpha(0xFFC995A9.toInt(), 0.34f * (1f - depth * 0.5f) * appear)
                val mb = baseY + h * 0.01f
                mist[0] = 0f; mist[1] = mistTop; mist[2] = w; mist[3] = mistTop; mist[4] = 0f; mist[5] = mb; mist[6] = w; mist[7] = mb
                mistColors[0] = 0x00C995A9; mistColors[1] = 0x00C995A9; mistColors[2] = mistCol; mistColors[3] = mistCol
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
