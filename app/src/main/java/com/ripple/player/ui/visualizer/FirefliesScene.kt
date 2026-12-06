package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.ripple.player.audio.AudioFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fireflies over a meadow at night. Each firefly is an oscillator with its own rhythm, coupled
 * to the others the way real synchronous fireflies are (the Kuramoto model). In silence they
 * blink at random. While music plays, the coupling grows with its loudness and each beat makes
 * the ones about to flash go early, so the swarm gradually locks onto the rhythm and the whole
 * meadow pulses together. Quiet passages let it drift apart again.
 */
class FirefliesScene(private val count: Int) : Scene {
    private val rnd = FastRandom(21)
    private val homeX = FloatArray(count) { rnd.next() }
    private val homeY = FloatArray(count) { 0.34f + 0.5f * rnd.next() }
    private val depth = FloatArray(count) { 0.3f + 0.7f * rnd.next() }
    private val seed = FloatArray(count) { rnd.next() * TWO_PI }
    /** Where each firefly is in its cycle, 0..1; it flashes as the cycle wraps to 0. */
    private val phase = FloatArray(count) { rnd.next() }
    private val rate = FloatArray(count) { 0.5f + 0.22f * rnd.next() } // flashes per second

    private val starCount = 60
    private val starX = FloatArray(starCount) { rnd.next() }
    private val starY = FloatArray(starCount) { rnd.next() * rnd.next() * 0.45f }
    private val starR = FloatArray(starCount) { 0.5f + rnd.next() * 1.1f }

    private val treeLine = FloatArray(97) { i ->
        val x = i / 96f
        0.56f - 0.05f * (0.5f + 0.5f * sin(x * 4.1f + 0.7f)) -
            0.035f * abs(sin(x * 23f + 1.3f)) - 0.016f * abs(sin(x * 61f))
    }
    private val bladeCount = 120
    private val bladeX = FloatArray(bladeCount) { rnd.next() }
    private val bladeH = FloatArray(bladeCount) { 0.04f + 0.2f * rnd.next() * rnd.next() }
    private val bladeLean = FloatArray(bladeCount) { (rnd.next() - 0.5f) * 0.05f }
    private val trees = Path()
    private val grass = Path()

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        // Kuramoto order parameter: how in step the swarm is (r) and its average phase (mean).
        var cs = 0f
        var sn = 0f
        for (i in 0 until count) {
            val a = phase[i] * TWO_PI
            cs += cos(a)
            sn += sin(a)
        }
        cs /= count
        sn /= count
        val r = sqrt(cs * cs + sn * sn)
        val mean = atan2(sn, cs)

        val coupling = if (f.playing) 0.3f + 2.6f * f.energy else 0.06f
        val kick = if (f.playing) f.bassHit else 0f
        for (i in 0 until count) {
            var p = phase[i] + (rate[i] + coupling * r * sin(mean - phase[i] * TWO_PI) / TWO_PI) * dt
            // Phase response: a firefly that is nearly ready flashes as soon as it "sees" the beat.
            if (kick > 0.15f && p > 1f - 0.4f * kick) p = 1f
            if (p >= 1f) p -= p.toInt()
            phase[i] = p
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF03050E), 0.55f to Color(0xFF0A1428), 1f to Color(0xFF16243A),
                startY = 0f, endY = h * 0.6f,
            ),
        )
        for (i in 0 until starCount) {
            val a = 0.25f + 0.2f * sin(t * (0.8f + starR[i]) + i)
            drawCircle(Color.White.copy(alpha = a), radius = starR[i], center = Offset(starX[i] * w, starY[i] * h))
        }

        trees.reset()
        trees.moveTo(0f, h)
        for (i in treeLine.indices) trees.lineTo(i / (treeLine.size - 1f) * w, treeLine[i] * h)
        trees.lineTo(w, h)
        trees.close()
        drawPath(trees, Color(0xFF050A12))

        // The flashes light the meadow: the more fireflies flash at once, the brighter it gets.
        var lit = 0f
        for (i in 0 until count) lit += exp(-phase[i] * 10f)
        lit /= count
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Transparent, Color(0xFFB8F04A).copy(alpha = (0.35f * lit).coerceAtMost(0.22f))),
                startY = h * 0.45f, endY = h,
            ),
            blendMode = BlendMode.Plus,
        )

        val unit = size.minDimension / 360f
        for (i in 0 until count) {
            val b = exp(-phase[i] * 10f)
            val d = depth[i]
            val s = seed[i]
            val x = (homeX[i] + 0.035f * sin(t * 0.23f + s) + 0.015f * sin(t * 0.61f + s * 2f)) * w
            // A slight lift while glowing, like the rising flash stroke of real fireflies.
            val y = (homeY[i] + 0.03f * sin(t * 0.19f + s * 1.7f) - 0.01f * b) * h
            val c = Offset(x, y)
            val core = (0.8f + 1.4f * d) * unit
            if (b > 0.02f) {
                drawCircle(Color(0xFFC6F25A).copy(alpha = 0.2f * b * d), radius = core * 9f, center = c, blendMode = BlendMode.Plus)
                drawCircle(Color(0xFFE9FF9E).copy(alpha = 0.45f * b), radius = core * 3.2f, center = c, blendMode = BlendMode.Plus)
            }
            drawCircle(Color(0xFFF2FFB0).copy(alpha = (0.1f + 0.9f * b) * (0.5f + 0.5f * d)), radius = core, center = c)
        }

        // Grass in front, swaying in the breeze and pushed by the bass.
        grass.reset()
        val base = h * 1.01f
        val half = 0.006f * w
        for (k in 0 until bladeCount) {
            val bx = bladeX[k] * w
            val bh = bladeH[k] * h
            val sway = (0.012f * sin(t * 0.9f + bladeX[k] * 9f) +
                0.03f * f.bass * sin(t * 2.3f + bladeX[k] * 13f) + bladeLean[k]) * h
            grass.moveTo(bx - half, base)
            grass.quadraticBezierTo(bx - half * 0.3f + sway * 0.3f, base - bh * 0.6f, bx + sway, base - bh)
            grass.quadraticBezierTo(bx + half * 0.3f + sway * 0.3f, base - bh * 0.6f, bx + half, base)
            grass.close()
        }
        drawRect(Color(0xFF02040A), topLeft = Offset(0f, h * 0.965f))
        drawPath(grass, Color(0xFF02040A))
    }

    private companion object {
        const val TWO_PI = (2 * PI).toFloat()
    }
}
