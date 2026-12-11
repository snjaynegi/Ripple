package com.ripple.player.ui.visualizer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.ripple.player.audio.AudioFrame
import com.ripple.player.ui.theme.RippleCyan
import com.ripple.player.ui.theme.RippleViolet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * Mirrored spectrum ring around the artwork, lit like neon: every bar has a soft glow and a
 * bright core, peaks hang for a moment and drift back, and bass hits send out glowing
 * shockwaves and a spray of sparks from the loudest bars. A slow halo of light turns behind it.
 */
class HaloScene(private val drawDisc: Boolean) : Scene {
    private val rings = ArrayList<FloatArray>() // [age, strength]
    private var peaks = FloatArray(0)
    private var pulse = 0f

    private val rnd = FastRandom(5)
    private val sparkAngle = FloatArray(MAX_SPARKS)
    private val sparkDist = FloatArray(MAX_SPARKS)
    private val sparkSpeed = FloatArray(MAX_SPARKS)
    private val sparkLife = FloatArray(MAX_SPARKS)
    private val sparkHue = FloatArray(MAX_SPARKS)

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        if (f.bassHit > 0.2f) {
            rings += floatArrayOf(0f, f.bassHit)
            pulse = 1f
            emitSparks(f)
        }
        pulse *= exp(-dt * 5f)
        val it = rings.iterator()
        while (it.hasNext()) {
            val r = it.next()
            r[0] += dt
            if (r[0] > LIFE) it.remove()
        }
        if (peaks.size != f.bandCount) peaks = FloatArray(f.bandCount)
        for (i in 0 until f.bandCount) {
            val v = f.bands[i]
            peaks[i] = if (v > peaks[i]) v else max(0f, peaks[i] - dt * 0.35f)
        }
        for (i in 0 until MAX_SPARKS) if (sparkLife[i] > 0f) {
            sparkLife[i] -= dt
            sparkDist[i] += sparkSpeed[i] * dt
            sparkSpeed[i] *= exp(-dt * 1.5f)
        }
    }

    /** Sparks leave from the loudest bars, on both sides of the ring. */
    private fun emitSparks(f: AudioFrame) {
        var made = 0
        for (i in 0 until MAX_SPARKS) {
            if (made >= 14) break
            if (sparkLife[i] > 0f) continue
            val band = (rnd.next() * f.bandCount).toInt().coerceIn(0, f.bandCount - 1)
            if (f.bands[band] < 0.25f && rnd.next() > 0.3f) continue
            val u = (band + 0.5f) / f.bandCount
            val side = if (rnd.next() < 0.5f) 1 else -1
            sparkAngle[i] = (-PI / 2 + side * u * PI).toFloat()
            sparkDist[i] = 1f + f.bands[band]
            sparkSpeed[i] = 0.6f + rnd.next() * 1.2f
            sparkLife[i] = 0.6f + rnd.next() * 0.5f
            sparkHue[i] = u
            made++
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val c = center
        val unit = size.minDimension
        val base = unit * 0.29f
        val maxLen = unit * 0.19f
        val stroke = unit * 0.011f
        val energy = f.energy

        // Backdrop: a deep glow that breathes with the music, and slow turning light.
        rotate(t * 6f, pivot = c) {
            for (k in 0 until 6) {
                val a = k * 60f
                rotate(a, pivot = c) {
                    drawArc(
                        brush = Brush.radialGradient(
                            listOf(RippleViolet.copy(alpha = 0.05f + 0.06f * energy), Color.Transparent),
                            center = c, radius = unit * 0.5f,
                        ),
                        startAngle = 0f, sweepAngle = 18f, useCenter = true,
                        topLeft = Offset(c.x - unit * 0.5f, c.y - unit * 0.5f),
                        size = androidx.compose.ui.geometry.Size(unit, unit),
                        blendMode = BlendMode.Plus,
                    )
                }
            }
        }
        val glowR = base + maxLen * (0.7f + energy)
        drawCircle(
            Brush.radialGradient(
                listOf(RippleViolet.copy(alpha = 0.18f + 0.35f * energy), RippleCyan.copy(alpha = 0.06f), Color.Transparent),
                center = c, radius = glowR,
            ),
            radius = glowR, center = c, blendMode = BlendMode.Plus,
        )

        // A thin outer ring of ticks, turning slowly the other way.
        val outer = base + maxLen * 1.25f
        rotate(-t * 4f, pivot = c) {
            drawCircle(Color.White.copy(alpha = 0.06f + 0.08f * energy), radius = outer, center = c, style = Stroke(unit * 0.0025f))
            for (k in 0 until 72) {
                val a = k * TAU / 72
                val long = k % 6 == 0
                val r0 = outer - (if (long) unit * 0.018f else unit * 0.008f)
                drawLine(
                    Color.White.copy(alpha = if (long) 0.22f else 0.1f),
                    Offset(c.x + cos(a) * r0, c.y + sin(a) * r0), Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                    strokeWidth = unit * 0.002f,
                )
            }
        }

        // Shockwaves.
        for (r in rings) {
            val k = r[0] / LIFE
            val rad = base + maxLen * (0.15f + 1.6f * k)
            val a = (1f - k) * (1f - k) * r[1]
            drawCircle(RippleCyan.copy(alpha = 0.18f * a), radius = rad, center = c, style = Stroke(width = stroke * 4f * (1.4f - k)), blendMode = BlendMode.Plus)
            drawCircle(Color.White.copy(alpha = 0.5f * a), radius = rad, center = c, style = Stroke(width = stroke * 0.6f * (1.4f - k)), blendMode = BlendMode.Plus)
        }

        // Bars mirrored left/right: bass at the top, treble at the bottom. Glow, core, then peak dot.
        val n = f.bandCount
        val inner = base * (1f + 0.025f * pulse)
        for (pass in 0..2) {
            for (i in 0 until n) {
                val v = f.bands[i]
                val u = (i + 0.5f) / n
                val color = barColor(u)
                val len = 2f + maxLen * v
                for (side in SIDES) {
                    val angle = (-PI / 2 + side * u * PI).toFloat()
                    val dx = cos(angle)
                    val dy = sin(angle)
                    when (pass) {
                        0 -> drawLine(
                            color.copy(alpha = 0.10f + 0.25f * v),
                            Offset(c.x + dx * inner, c.y + dy * inner), Offset(c.x + dx * (inner + len), c.y + dy * (inner + len)),
                            strokeWidth = stroke * 3.2f, cap = StrokeCap.Round, blendMode = BlendMode.Plus,
                        )
                        1 -> drawLine(
                            Brush.linearGradient(
                                listOf(color.copy(alpha = 0.55f + 0.45f * v), lerp(color, Color.White, 0.55f * v)),
                                start = Offset(c.x + dx * inner, c.y + dy * inner), end = Offset(c.x + dx * (inner + len), c.y + dy * (inner + len)),
                            ),
                            Offset(c.x + dx * inner, c.y + dy * inner), Offset(c.x + dx * (inner + len), c.y + dy * (inner + len)),
                            strokeWidth = stroke, cap = StrokeCap.Round,
                        )
                        else -> if (peaks.size == n && peaks[i] > 0.05f) {
                            val pr = inner + 2f + maxLen * peaks[i] + stroke * 1.6f
                            drawCircle(lerp(color, Color.White, 0.6f).copy(alpha = 0.85f), radius = stroke * 0.42f, center = Offset(c.x + dx * pr, c.y + dy * pr))
                        }
                    }
                }
            }
        }

        // Sparks.
        for (i in 0 until MAX_SPARKS) if (sparkLife[i] > 0f) {
            val a = (sparkLife[i] / 1.1f).coerceIn(0f, 1f)
            val r = base + maxLen * sparkDist[i]
            val p = Offset(c.x + cos(sparkAngle[i]) * r, c.y + sin(sparkAngle[i]) * r)
            val col = barColor(sparkHue[i])
            drawCircle(col.copy(alpha = 0.25f * a), radius = stroke * 0.9f, center = p, blendMode = BlendMode.Plus)
            drawCircle(Color.White.copy(alpha = 0.9f * a), radius = stroke * 0.28f, center = p)
        }

        // A ring of light hugging the artwork, pulsing on the bass.
        drawCircle(
            RippleViolet.copy(alpha = 0.25f + 0.45f * pulse), radius = base * 0.92f, center = c,
            style = Stroke(width = stroke * (1.2f + 2.5f * pulse)), blendMode = BlendMode.Plus,
        )

        if (drawDisc) {
            // Stand-in for the album art in picker previews.
            drawCircle(
                brush = Brush.linearGradient(listOf(RippleViolet.copy(alpha = 0.8f), RippleCyan.copy(alpha = 0.6f))),
                radius = unit * 0.26f,
                center = c,
            )
        }
    }

    /** Violet in the bass, cyan in the mids, a warm pink at the very top. */
    private fun barColor(u: Float): Color =
        if (u < 0.7f) lerp(RippleViolet, RippleCyan, u / 0.7f) else lerp(RippleCyan, HIGH, (u - 0.7f) / 0.3f)

    private companion object {
        const val LIFE = 1.1f
        const val MAX_SPARKS = 60
        const val TAU = (2 * PI).toFloat()
        val SIDES = intArrayOf(1, -1)
        val HIGH = Color(0xFFFF8AD8)
    }
}
