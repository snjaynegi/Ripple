package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The last few seconds of the song as a mountain landscape at dusk. Every 80 ms the spectrum
 * becomes a new ridge in the foreground (bass in the middle as the peaks, treble out on the
 * flanks); older ridges recede toward the horizon in true perspective and fade into haze, so
 * the shape of a drop or chorus can be read in the land behind it. The sun swells with the bass.
 */
class RidgelineScene(private val rows: Int) : Scene {
    private val points = 56
    private val history = Array(rows) { FloatArray(points) }
    private var head = 0
    private var sinceSample = 0f
    private var counter = 0

    private val rnd = FastRandom(23)
    private val starX = FloatArray(60) { rnd.next() }
    private val starY = FloatArray(60) { rnd.next() * 0.3f }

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
            val hill = 0.03f + 0.06f * (0.5f + 0.5f * sin(j * 0.45f + counter * 0.13f)) *
                (0.5f + 0.5f * sin(j * 0.17f - counter * 0.07f + 1.3f))
            val spec = f?.band(u * 0.9f) ?: 0f
            // Peaks taper toward the flanks so the range reads as mountains, not a bar chart.
            row[j] = hill + spec * 0.85f * (1f - 0.35f * u)
        }
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        sinceSample += dt
        while (sinceSample >= INTERVAL) {
            sinceSample -= INTERVAL
            sample(f)
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.40f
        val front = h * 1.02f
        val cx = w / 2f

        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF0A0818), 0.45f to Color(0xFF2A1A45), 0.8f to Color(0xFF7A3E6A), 1f to Color(0xFFF2996B),
                startY = 0f, endY = horizon,
            ),
        )
        for (i in starX.indices) {
            val a = 0.2f + 0.3f * (0.5f + 0.5f * sin(t * 1.7f + i))
            drawCircle(Color.White.copy(alpha = a), radius = 1f, center = Offset(starX[i] * w, starY[i] * h))
        }

        val sunR = min(w, h) * 0.11f * (1f + 0.08f * f.bass)
        val sun = Offset(cx, horizon - sunR * 0.15f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x88FFB37A), Color.Transparent), center = sun, radius = sunR * 3.2f),
            radius = sunR * 3.2f, center = sun,
        )
        drawCircle(
            Brush.verticalGradient(listOf(Color(0xFFFFE2B0), Color(0xFFFF8E62)), startY = sun.y - sunR, endY = sun.y + sunR),
            radius = sunR, center = sun,
        )

        val frac = sinceSample / INTERVAL
        val stroke = min(w, h) * 0.004f
        for (k in rows - 1 downTo 0) {
            val row = history[(head - k + rows) % rows]
            val depth = (k + frac) / rows
            val z = 1f + (k + frac) * 0.32f
            val baseY = horizon + (front - horizon) / z
            val halfW = w * 0.95f / z.pow(0.8f)
            val amp = h * 0.55f / z

            fun trace(path: Path) {
                var px = cx - halfW
                var py = baseY - row[0] * amp
                path.moveTo(0f, baseY)
                path.lineTo(px, py)
                for (j in 1 until points) {
                    val x = cx + (j / (points - 1f) * 2f - 1f) * halfW
                    val y = baseY - row[j] * amp
                    path.quadraticBezierTo(px, py, (px + x) / 2f, (py + y) / 2f)
                    px = x
                    py = y
                }
                path.lineTo(px, py)
                path.lineTo(w, baseY)
            }
            val ridge = Path().also { trace(it) }
            val fill = Path().also {
                trace(it)
                it.lineTo(w, h)
                it.lineTo(0f, h)
                it.close()
            }
            // The newest ridge fades in instead of popping into the foreground.
            val appear = if (k == 0) (frac * 2.5f).coerceAtMost(1f) else 1f
            val haze = depth.pow(0.75f)
            drawPath(fill, lerp(Color(0xFF0B0816), Color(0xFF4A2F5E), haze), alpha = appear)
            drawPath(
                ridge,
                lerp(Color(0xFFFFB38A), Color(0xFFB08AD8), haze).copy(alpha = (1f - depth).pow(0.6f) * 0.95f),
                alpha = appear,
                style = Stroke(width = stroke / sqrt(z) + 0.8f),
            )
        }
    }

    private companion object {
        const val INTERVAL = 0.08f
    }
}
