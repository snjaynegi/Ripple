package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Night sky over mountains with aurora curtains. Each curtain is a folded ribbon of light: its
 * height follows the spectrum, it glows brightest where it folds edge-on (as real aurorae do),
 * the lower hem is the sharpest part, and hits send bright surges running along it. Light adds
 * up (additive blending) the way overlapping aurora layers do.
 */
class AuroraScene(private val columns: Int) : Scene {
    private class Curtain(
        val base: Float, val low: Color, val high: Color,
        val offset: Float, val speed: Float, val scale: Float, val alpha: Float, val shift: Float,
    )

    private val curtains = listOf(
        Curtain(0.62f, Color(0xFF2BFF9E), Color(0xFF7A5CFF), 0.0f, 0.22f, 1.00f, 0.95f, 0.00f),
        Curtain(0.55f, Color(0xFF32E8D8), Color(0xFFFF4FD8), 2.1f, 0.17f, 0.85f, 0.70f, 0.31f),
        Curtain(0.48f, Color(0xFF7DFF8A), Color(0xFF4A6BFF), 4.4f, 0.12f, 0.70f, 0.45f, 0.63f),
    )

    private val rnd = FastRandom(11)
    private val starCount = 170
    private val starX = FloatArray(starCount) { rnd.next() }
    private val starY = FloatArray(starCount) { rnd.next().pow(1.3f) * 0.75f }
    private val starSize = FloatArray(starCount) { 0.6f + 1.4f * rnd.next() * rnd.next() }
    private val starPhase = FloatArray(starCount) { rnd.next() * 6.28f }

    private val ridgeFar = FloatArray(65) { i ->
        val x = i / 64f
        0.79f - 0.06f * (0.5f + 0.5f * sin(x * 5.3f + 1f)) - 0.035f * sin(x * 13.7f + 0.4f).let { it * it }
    }
    private val ridgeNear = FloatArray(65) { i ->
        val x = i / 64f
        0.87f - 0.05f * (0.5f + 0.5f * sin(x * 3.1f + 2.2f)) - 0.025f * abs(sin(x * 17.3f))
    }

    private val pulses = ArrayList<FloatArray>() // [x, age, strength, dir]
    private var meteor: FloatArray? = null        // [x, y, vx, vy, life]
    private var meteorCooldown = 4f

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        if (f.bassHit > 0.2f) pulses += floatArrayOf(0.2f + 0.6f * rnd.next(), 0f, f.bassHit, if (rnd.next() < 0.5f) -1f else 1f)
        if (f.midHit > 0.3f) pulses += floatArrayOf(rnd.next(), 0f, f.midHit * 0.5f, if (rnd.next() < 0.5f) -1f else 1f)
        val it = pulses.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p[1] += dt
            if (p[1] > 2.5f) it.remove()
        }

        meteorCooldown -= dt
        if (meteor == null && meteorCooldown <= 0f && f.trebleHit > 0.5f) {
            meteor = floatArrayOf(0.2f + 0.7f * rnd.next(), 0.05f + 0.2f * rnd.next(), -0.5f - 0.3f * rnd.next(), 0.25f, 0.9f)
            meteorCooldown = 5f + 6f * rnd.next()
        }
        meteor?.let { m ->
            m[0] += m[2] * dt
            m[1] += m[3] * dt
            m[4] -= dt
            if (m[4] <= 0f) meteor = null
        }
    }

    private fun pulseAt(x: Float): Float {
        var s = 0f
        for (p in pulses) {
            val cx = p[0] + p[3] * p[1] * 0.35f
            val d = (x - cx) / 0.09f
            s += p[2] * exp(-d * d) * exp(-p[1] * 1.6f)
        }
        return s
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height

        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF02040B), 0.55f to Color(0xFF081330), 1f to Color(0xFF13254D),
                startY = 0f, endY = h,
            ),
        )

        for (i in 0 until starCount) {
            val tw = 0.5f + 0.5f * sin(t * (1.3f + starSize[i]) + starPhase[i])
            val a = (0.25f + 0.6f * tw) * (0.7f + 0.5f * f.treble)
            drawCircle(Color.White.copy(alpha = a.coerceAtMost(1f)), radius = starSize[i], center = Offset(starX[i] * w, starY[i] * h))
        }

        meteor?.let { m ->
            val head = Offset(m[0] * w, m[1] * h)
            val tail = Offset((m[0] - m[2] * 0.12f) * w, (m[1] - m[3] * 0.12f) * h)
            drawLine(
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * m[4]), Color.Transparent), start = head, end = tail),
                head, tail, strokeWidth = 2f, cap = StrokeCap.Round,
            )
        }

        val colW = w / columns
        for ((li, c) in curtains.withIndex()) {
            for (i in 0 until columns) {
                val x = i / (columns - 1f)
                val phase = t * c.speed + c.offset
                val foldArg = x * 9f + phase
                val dx = 0.025f * sin(foldArg) + 0.012f * sin(x * 23f - phase * 1.3f)
                // Where the ribbon turns edge-on (fold slope ~ 0) we look through more of it.
                val edgeOn = 0.5f + 0.5f * (1f - abs(cos(foldArg)))
                val base = c.base + 0.045f * sin(x * 3.3f + t * 0.12f + c.offset)
                val u = abs(((x + c.shift) % 1f) - 0.5f) * 2f
                val v = f.band(u * 0.9f)
                val height = (0.10f + 0.34f * v + 0.06f * f.energy) * c.scale * h
                val a = ((0.16f + 0.62f * v + pulseAt(x)) * edgeOn * c.alpha).coerceIn(0f, 1f)
                if (a < 0.01f) continue
                val px = (x + dx) * w
                val by = base * h
                drawLine(
                    brush = Brush.verticalGradient(
                        0f to c.low.copy(alpha = a), 0.3f to c.low.copy(alpha = a * 0.55f), 1f to c.high.copy(alpha = 0f),
                        startY = by, endY = by - height,
                    ),
                    start = Offset(px, by), end = Offset(px, by - height),
                    strokeWidth = colW * 1.8f, blendMode = BlendMode.Plus,
                )
                drawLine(
                    color = c.low.copy(alpha = a * 0.45f),
                    start = Offset(px, by + h * 0.004f), end = Offset(px, by - h * 0.012f),
                    strokeWidth = colW * 1.8f, blendMode = BlendMode.Plus,
                )
            }
            if (li == 0) {
                // A faint glow on the horizon from the brightest curtain.
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, c.low.copy(alpha = 0.05f + 0.10f * f.energy)),
                        startY = h * 0.55f, endY = h * 0.85f,
                    ),
                    blendMode = BlendMode.Plus,
                )
            }
        }

        drawRidge(ridgeFar, Color(0xFF0C1328))
        drawRidge(ridgeNear, Color(0xFF04060D))
    }

    private fun DrawScope.drawRidge(ridge: FloatArray, color: Color) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(0f, h)
            for (i in ridge.indices) lineTo(i / (ridge.size - 1f) * w, ridge[i] * h)
            lineTo(w, h)
            close()
        }
        drawPath(path, color)
    }
}
