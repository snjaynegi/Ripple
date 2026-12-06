package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.ripple.player.audio.AudioFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Glowing jellyfish in the deep sea. Each jelly listens to its own part of the spectrum (bass,
 * mids or highs): a hit there makes its bell squeeze, which pushes it forward, and it glows as
 * it pulses. Tentacles trail and ripple behind the motion, and drifting plankton sparkles when
 * the highs hit or a jelly pulses close by.
 */
class JellyfishScene(count: Int, private val snowCount: Int) : Scene {
    private class Jelly(
        var x: Float, var y: Float, val size: Float, val core: Color, val rim: Color,
        val band: Float, val seed: Float, var since: Float,
    ) {
        var vx = 0f
        var vy = 0f
        var angle = 0f
        var strength = 0.4f
    }

    private val rnd = FastRandom(17)
    private val palette = arrayOf(
        Color(0xFF6FE9FF) to Color(0xFFD2FAFF),
        Color(0xFFB08CFF) to Color(0xFFE6DAFF),
        Color(0xFFFF7FCF) to Color(0xFFFFD6F0),
        Color(0xFF6CFFC0) to Color(0xFFD5FFF0),
    )
    private val jellies = List(count) { i ->
        val (core, rim) = palette[i % palette.size]
        Jelly(
            x = 0.12f + 0.76f * rnd.next(), y = 0.15f + 0.8f * rnd.next(), size = 0.1f + 0.13f * rnd.next(),
            core = core, rim = rim, band = if (count > 1) i / (count - 1f) else 0.2f,
            seed = rnd.next() * 6.28f, since = rnd.next() * 3f,
        )
    }.sortedBy { it.size } // small ones are further away, so draw them first

    private val snowX = FloatArray(snowCount) { rnd.next() }
    private val snowY = FloatArray(snowCount) { rnd.next() }
    private val snowD = FloatArray(snowCount) { rnd.next() }
    private val snowGlow = FloatArray(snowCount)

    private val bell = Path()
    private val strand = Path()
    private val ray = Path()

    /** How squeezed the bell is, [since] seconds after a pulse started: quick squeeze, slow release. */
    private fun squeeze(since: Float): Float =
        if (since < 0.2f) (since / 0.2f).let { it * it * (3f - 2f * it) } else exp(-(since - 0.2f) * 3f)

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        for (j in jellies) {
            j.since += dt
            val hit = when {
                j.band < 0.34f -> f.bassHit
                j.band < 0.67f -> f.midHit
                else -> f.trebleHit
            }
            val musical = f.playing && hit > 0.2f && j.since > 0.75f
            if (musical || j.since > 3.4f) {
                j.since = 0f
                j.strength = if (musical) 0.5f + 0.5f * min(1f, hit + f.band(0.05f + j.band * 0.6f)) else 0.35f
            }
            if (j.since < 0.35f) {
                val thrust = 0.55f * j.strength
                j.vx += sin(j.angle) * thrust * dt
                j.vy -= cos(j.angle) * thrust * dt
            }
            val drag = exp(-1.4f * dt)
            j.vx *= drag
            j.vy *= drag
            j.vy += 0.01f * dt // slowly sinks between pulses

            var target = 0.35f * sin(t * 0.09f + j.seed)
            if (j.x < 0.12f) target = 0.5f else if (j.x > 0.88f) target = -0.5f
            j.angle += (target - j.angle) * min(1f, dt * 0.6f)
            j.x += j.vx * dt
            j.y += j.vy * dt
            if (j.y < -0.3f) {
                j.y = 1.3f
                j.x = 0.15f + 0.7f * rnd.next()
            }
        }

        val sparkle = if (f.playing) maxOf(f.trebleHit, f.midHit * 0.5f) else 0f
        for (i in 0 until snowCount) {
            snowY[i] += (0.006f + 0.012f * snowD[i]) * dt
            snowX[i] += 0.005f * sin(t * 0.3f + i) * dt
            if (snowY[i] > 1.02f) {
                snowY[i] = -0.02f
                snowX[i] = rnd.next()
            }
            snowGlow[i] *= exp(-2.5f * dt)
            if (sparkle > 0.3f && rnd.next() < 0.35f * sparkle) snowGlow[i] = 1f
            for (j in jellies) {
                if (j.since > 0.1f) continue
                val dx = snowX[i] - j.x
                val dy = snowY[i] - j.y
                if (dx * dx + dy * dy < j.size * j.size * 1.5f) snowGlow[i] = 1f
            }
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        val unit = size.minDimension
        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF07263F), 0.45f to Color(0xFF031223), 1f to Color(0xFF00040A),
                startY = 0f, endY = h,
            ),
        )
        // Faint light from the surface, slowly shifting.
        for (r in 0 until 4) {
            val x0 = w * (0.12f + 0.25f * r + 0.04f * sin(t * 0.05f + r * 1.7f))
            val spread = w * (0.1f + 0.04f * sin(t * 0.07f + r))
            ray.reset()
            ray.moveTo(x0 - w * 0.025f, 0f)
            ray.lineTo(x0 + w * 0.025f, 0f)
            ray.lineTo(x0 + spread + w * 0.06f, h * 0.85f)
            ray.lineTo(x0 + spread - w * 0.02f, h * 0.85f)
            ray.close()
            drawPath(
                ray,
                Brush.verticalGradient(listOf(Color(0xFF8FD8FF).copy(alpha = 0.06f), Color.Transparent), startY = 0f, endY = h * 0.85f),
                blendMode = BlendMode.Plus,
            )
        }

        drawSnow(far = true, w = w, h = h, unit = unit)
        for (j in jellies) drawJelly(j, t, w, h, unit)
        drawSnow(far = false, w = w, h = h, unit = unit)
    }

    private fun DrawScope.drawSnow(far: Boolean, w: Float, h: Float, unit: Float) {
        for (i in 0 until snowCount) {
            val d = snowD[i]
            if ((d < 0.5f) != far) continue
            val c = Offset(snowX[i] * w, snowY[i] * h)
            val r = unit * (0.0012f + 0.0022f * d)
            val g = snowGlow[i]
            if (g > 0.03f) {
                drawCircle(Color(0xFF7FF3FF).copy(alpha = 0.35f * g), radius = r * 5f, center = c, blendMode = BlendMode.Plus)
            }
            drawCircle(Color(0xFFBFEFFF).copy(alpha = 0.12f + 0.15f * d + 0.6f * g), radius = r, center = c)
        }
    }

    private fun DrawScope.drawJelly(j: Jelly, t: Float, w: Float, h: Float, unit: Float) {
        val c = (squeeze(j.since) * (0.6f + 0.6f * j.strength)).coerceAtMost(1f)
        val near = ((j.size - 0.1f) / 0.13f).coerceIn(0f, 1f)
        val ad = 0.5f + 0.5f * near
        val bw = j.size * w
        val a = bw * 0.5f * (1f - 0.24f * c)
        val bellH = bw * 0.62f * (1f + 0.14f * c)
        val top = -bellH
        // Sideways speed, relative to the jelly: tentacles trail away from it.
        val side = j.vx * cos(j.angle) + j.vy * sin(j.angle)
        val stroke = unit * 0.0018f

        withTransform({
            translate(j.x * w, j.y * h)
            rotate(j.angle * DEG, pivot = Offset.Zero)
        }) {
            val glowR = bw * 1.4f
            drawCircle(
                Brush.radialGradient(
                    listOf(j.core.copy(alpha = (0.08f + 0.22f * c) * ad), Color.Transparent),
                    center = Offset(0f, top * 0.4f), radius = glowR,
                ),
                radius = glowR, center = Offset(0f, top * 0.4f), blendMode = BlendMode.Plus,
            )

            // Tentacles around the rim, then thicker oral arms in the middle.
            val length = bw * 1.7f * (1f - 0.18f * c)
            for (k in 0 until TENTACLES) {
                val u = k / (TENTACLES - 1f)
                drawStrand(
                    startX = (u - 0.5f) * 2f * a * 0.92f, length = length * (0.85f + 0.3f * sin(k * 2.3f + j.seed)),
                    amp = bw * 0.07f, speed = 2.2f, phase = j.seed + k * 0.9f, side = side, bw = bw, t = t,
                    color = j.rim.copy(alpha = 0.3f * ad), width = stroke,
                )
            }
            for (k in 0 until 4) {
                drawStrand(
                    startX = (k - 1.5f) * a * 0.16f, length = length * 0.55f,
                    amp = bw * 0.1f, speed = 1.3f, phase = j.seed * 2f + k * 1.7f, side = side, bw = bw, t = t,
                    color = j.core.copy(alpha = 0.35f * ad), width = stroke * 3.5f,
                )
            }

            bell.reset()
            bell.moveTo(-a, 0f)
            bell.cubicTo(-a, top * 1.33f, a, top * 1.33f, a, 0f)
            val lobes = 8
            for (l in 0 until lobes) {
                val x0 = a - l * 2f * a / lobes
                val x1 = a - (l + 1) * 2f * a / lobes
                bell.quadraticBezierTo((x0 + x1) / 2f, bellH * 0.1f, x1, 0f)
            }
            bell.close()
            drawPath(
                bell,
                Brush.radialGradient(
                    listOf(j.core.copy(alpha = 0.55f * ad), j.core.copy(alpha = 0.2f * ad), j.rim.copy(alpha = 0.1f * ad)),
                    center = Offset(0f, top * 0.55f), radius = a * 1.25f,
                ),
            )
            drawPath(bell, j.rim.copy(alpha = (0.5f + 0.4f * c) * ad), style = Stroke(width = stroke * 1.4f))
            // The four rings inside the bell, as on a moon jelly.
            for (g in 0 until 4) {
                val ang = g * HALF_PI + HALF_PI / 2f
                drawCircle(
                    j.rim.copy(alpha = 0.3f * ad),
                    radius = a * 0.13f,
                    center = Offset(cos(ang) * a * 0.28f, top * 0.5f + sin(ang) * bellH * 0.16f),
                    style = Stroke(width = stroke),
                )
            }
        }
    }

    private fun DrawScope.drawStrand(
        startX: Float, length: Float, amp: Float, speed: Float, phase: Float,
        side: Float, bw: Float, t: Float, color: Color, width: Float,
    ) {
        strand.reset()
        strand.moveTo(startX, 0f)
        for (s in 1..SEGMENTS) {
            val q = s / SEGMENTS.toFloat()
            // The wave travels down the strand and grows towards the tip.
            val wave = sin(t * speed + phase - q * 5f) * amp * q
            val trail = -side * 6f * q * q * bw
            strand.lineTo(startX * (1f - 0.35f * q) + wave + trail, q * length)
        }
        drawPath(strand, color, style = Stroke(width = width), blendMode = BlendMode.Plus)
    }

    private companion object {
        const val TENTACLES = 9
        const val SEGMENTS = 12
        const val DEG = (180.0 / PI).toFloat()
        const val HALF_PI = (PI / 2).toFloat()
    }
}
