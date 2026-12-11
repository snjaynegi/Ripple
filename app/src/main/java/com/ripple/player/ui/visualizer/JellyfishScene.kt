package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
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
    // Moon jellies: a milky, faintly tinted bell (rim) and coloured gonads (core).
    private val palette = arrayOf(
        Color(0xFFB79CFF) to Color(0xFFD6E9FF),
        Color(0xFFFF8FB8) to Color(0xFFFFE0EA),
        Color(0xFFFFA27A) to Color(0xFFFFE8D6),
        Color(0xFF9F7BFF) to Color(0xFFE6DCFF),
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
    private val fringe = Path()
    private val arm = Path()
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
        val ad = 0.55f + 0.45f * near
        val bw = j.size * w
        // A moon jelly's bell is a wide saucer; squeezing narrows and deepens it.
        val a = bw * 0.5f * (1f - 0.2f * c)
        val bellH = bw * 0.4f * (1f + 0.3f * c)
        val top = -bellH
        // Sideways speed, relative to the jelly: tentacles trail away from it.
        val side = j.vx * cos(j.angle) + j.vy * sin(j.angle)
        val stroke = unit * 0.0016f

        withTransform({
            translate(j.x * w, j.y * h)
            rotate(j.angle * DEG, pivot = Offset.Zero)
        }) {
            // Light caught in the body as it pulses.
            val glowR = bw * 1.1f
            drawCircle(
                Brush.radialGradient(
                    listOf(j.rim.copy(alpha = (0.03f + 0.1f * c) * ad), Color.Transparent),
                    center = Offset(0f, top * 0.4f), radius = glowR,
                ),
                radius = glowR, center = Offset(0f, top * 0.4f), blendMode = BlendMode.Plus,
            )

            // Oral arms: four short, frilled ribbons hanging from the centre.
            val armLen = bw * 0.75f * (1f - 0.15f * c)
            for (k in 0 until 4) {
                val x0 = (k - 1.5f) * a * 0.12f
                val ph = j.seed * 2f + k * 1.7f
                arm.reset()
                val segs = 14
                for (s2 in 0..segs) {
                    val q = s2 / segs.toFloat()
                    val cx = x0 * (1f + 0.6f * q) + sin(t * 1.3f + ph - q * 4f) * bw * 0.06f * q - side * 4f * q * q * bw
                    val wid = bw * (0.05f * (1f - q * 0.7f)) * (1f + 0.35f * sin(q * 28f + t * 2f + ph))
                    if (s2 == 0) arm.moveTo(cx - wid, 0f) else arm.lineTo(cx - wid, q * armLen)
                }
                for (s2 in segs downTo 0) {
                    val q = s2 / segs.toFloat()
                    val cx = x0 * (1f + 0.6f * q) + sin(t * 1.3f + ph - q * 4f) * bw * 0.06f * q - side * 4f * q * q * bw
                    val wid = bw * (0.05f * (1f - q * 0.7f)) * (1f + 0.35f * sin(q * 28f + t * 2f + ph + 1.5f))
                    arm.lineTo(cx + wid, q * armLen)
                }
                arm.close()
                drawPath(arm, j.rim.copy(alpha = 0.16f * ad), blendMode = BlendMode.Plus)
                drawPath(arm, j.rim.copy(alpha = 0.3f * ad), style = Stroke(width = stroke * 0.8f), blendMode = BlendMode.Plus)
            }

            // The fringe: many fine, short tentacles all around the margin.
            fringe.reset()
            val fl = bw * 0.38f * (1f - 0.25f * c)
            for (k in 0 until FRINGE) {
                val u = k / (FRINGE - 1f)
                val x0 = (u - 0.5f) * 2f * a
                val len = fl * (0.7f + 0.5f * Noise.value(k * 1.7f, j.seed, 9))
                fringe.moveTo(x0, bellH * 0.04f)
                for (s2 in 1..6) {
                    val q = s2 / 6f
                    val wave = sin(t * 2.4f + j.seed + k * 0.5f - q * 4f) * bw * 0.025f * q
                    fringe.lineTo(x0 * (1f + 0.08f * q) + wave - side * 5f * q * q * bw, bellH * 0.04f + q * len)
                }
            }
            drawPath(fringe, j.rim.copy(alpha = 0.22f * ad), style = Stroke(width = stroke * 0.55f), blendMode = BlendMode.Plus)

            // The bell: clear in the middle, milky toward its edges, as backlit jellies look.
            bell.reset()
            bell.moveTo(-a, 0f)
            bell.cubicTo(-a * 1.02f, top * 0.9f, -a * 0.55f, top * 1.32f, 0f, top * 1.32f)
            bell.cubicTo(a * 0.55f, top * 1.32f, a * 1.02f, top * 0.9f, a, 0f)
            val lobes = 8
            for (l in 0 until lobes) {
                val x0 = a - l * 2f * a / lobes
                val x1 = a - (l + 1) * 2f * a / lobes
                bell.quadraticBezierTo((x0 + x1) / 2f, bellH * 0.09f, x1, 0f)
            }
            bell.close()
            drawPath(
                bell,
                Brush.radialGradient(
                    listOf(j.rim.copy(alpha = 0.06f * ad), j.rim.copy(alpha = 0.14f * ad), j.rim.copy(alpha = 0.38f * ad)),
                    center = Offset(0f, top * 0.35f), radius = a * 1.05f,
                ),
            )
            // Radial canals running from the centre out to the margin.
            for (k in 0 until 16) {
                val u = (k + 0.5f) / 16f
                val ex = (u - 0.5f) * 2f * a * 0.96f
                val mid = Offset(ex * 0.55f, top * (0.55f + 0.4f * (1f - abs1(u * 2f - 1f))))
                strand.reset()
                strand.moveTo(0f, top * 0.42f)
                strand.quadraticBezierTo(mid.x, mid.y, ex, bellH * 0.02f)
                drawPath(strand, j.rim.copy(alpha = 0.12f * ad), style = Stroke(width = stroke * 0.6f))
            }
            // Four horseshoe-shaped gonads, seen through the bell in perspective.
            for (g in 0 until 4) {
                val ang = g * HALF_PI + HALF_PI / 2f
                val gc = Offset(cos(ang) * a * 0.3f, top * 0.42f + sin(ang) * bellH * 0.13f)
                val gr = a * 0.17f
                rotate(ang * DEG + 90f, pivot = gc) {
                    drawArc(
                        j.core.copy(alpha = (0.32f + 0.2f * c) * ad), startAngle = 200f, sweepAngle = 280f, useCenter = false,
                        topLeft = Offset(gc.x - gr, gc.y - gr * 0.5f), size = Size(gr * 2f, gr),
                        style = Stroke(width = a * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    )
                }
            }
            // A bright, glassy rim and a sheen of light from the surface on the top.
            drawPath(bell, j.rim.copy(alpha = (0.45f + 0.35f * c) * ad), style = Stroke(width = stroke * 1.2f))
            drawArc(
                Color.White.copy(alpha = 0.22f * ad), startAngle = 205f, sweepAngle = 60f, useCenter = false,
                topLeft = Offset(-a * 0.8f, top * 1.25f), size = Size(a * 1.6f, bellH * 1.6f),
                style = Stroke(width = stroke * 2.5f),
            )
            // Sense organs: eight tiny points in the notches of the margin.
            for (l in 0 until 8) {
                val x = a - (l + 0.5f) * 2f * a / 8
                drawCircle(Color(0xFFFFF3D0).copy(alpha = 0.6f * ad), radius = stroke * 1.2f, center = Offset(x, bellH * 0.06f))
            }
        }
    }

    private fun abs1(v: Float) = if (v < 0) -v else v

    private companion object {
        const val FRINGE = 48
        const val DEG = (180.0 / PI).toFloat()
        const val HALF_PI = (PI / 2).toFloat()
    }
}
