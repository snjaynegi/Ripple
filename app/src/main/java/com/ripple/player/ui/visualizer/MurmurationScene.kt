package com.ripple.player.ui.visualizer

import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A murmuration of starlings over fields at dusk. Every bird follows three local rules (keep
 * apart, match neighbours' heading, stay with the group), which is all it takes for the flock
 * to fold and stream like the real thing. The music steers it: loudness sets the pace, bass
 * pulls the flock tighter, mid hits move the roost it circles, and a strong kick sends a hawk
 * through, so the flock splits and ripples away from it.
 */
class MurmurationScene(private val count: Int) : Scene {
    private val rnd = FastRandom(9)

    /** World units: height is 1, width is [aspect]. */
    private var aspect = 1.4f
    private val x = FloatArray(count) { 0.7f + (rnd.next() - 0.5f) * 0.5f }
    private val y = FloatArray(count) { 0.36f + (rnd.next() - 0.5f) * 0.22f }
    private val vx = FloatArray(count) { 0.22f + 0.06f * rnd.next() }
    private val vy = FloatArray(count) { (rnd.next() - 0.5f) * 0.06f }
    private val bank = FloatArray(count)
    private val flap = FloatArray(count) { rnd.next() * 6.28f }

    // Uniform grid so each bird only looks at birds close by.
    private val cols = 48
    private val rows = 18
    private val cellStart = IntArray(cols * rows + 1)
    private val cursor = IntArray(cols * rows + 1)
    private val cellOf = IntArray(count)
    private val order = IntArray(count)

    private var hawkX = 0f
    private var hawkY = 0f
    private var hawkVx = 0f
    private var hawkVy = 0f
    private var hawkLife = 0f
    private var hawkCooldown = 3f
    private var drift = 0f
    private var centreX = 0.7f
    private var centreY = 0.36f

    private val segs = FloatArray(count * 4)
    private val birdPaint = Paint().apply {
        isAntiAlias = true
        strokeCap = Paint.Cap.ROUND
        color = 0xE6120E18.toInt()
    }
    private val hills = Path()
    private val hedge = Path()
    private val hawk = Path()

    private val hedgeLine = FloatArray(81) { i ->
        val x = i / 80f
        0.86f - 0.012f * abs(sin(x * 41f)) - 0.008f * abs(sin(x * 97f + 1f)) -
            0.05f * maxOf(0f, sin(x * 7.3f + 2f)).let { it * it * it * it }
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        buildGrid()

        val vmax = 0.3f + 0.24f * f.energy
        val vmin = 0.16f
        val align = 2.2f
        val cohesion = 0.9f + 1.8f * f.bass
        val tx = aspect * (0.5f + 0.28f * sin(t * 0.11f + drift))
        val ty = 0.34f + 0.12f * sin(t * 0.17f + drift * 1.4f)

        if (f.midHit > 0.35f) drift += (rnd.next() - 0.5f) * 1.6f
        hawkCooldown -= dt
        if (f.playing && f.bassHit > 0.5f && hawkLife <= 0f && hawkCooldown <= 0f) launchHawk()
        if (hawkLife > 0f) {
            hawkX += hawkVx * dt
            hawkY += hawkVy * dt
            hawkLife -= dt
        }

        for (i in 0 until count) {
            val c = cellOf[i]
            val cx = c % cols
            val cy = c / cols
            var n = 0
            var sumVx = 0f; var sumVy = 0f; var sumX = 0f; var sumY = 0f
            var sepX = 0f; var sepY = 0f
            scan@ for (gy in maxOf(0, cy - 1)..min(rows - 1, cy + 1)) {
                for (gx in maxOf(0, cx - 1)..min(cols - 1, cx + 1)) {
                    val cell = gy * cols + gx
                    for (k in cellStart[cell] until cellStart[cell + 1]) {
                        val j = order[k]
                        if (j == i) continue
                        val dx = x[i] - x[j]
                        val dy = y[i] - y[j]
                        val d2 = dx * dx + dy * dy
                        if (d2 < R2) {
                            n++
                            sumVx += vx[j]; sumVy += vy[j]; sumX += x[j]; sumY += y[j]
                            if (d2 < S2) {
                                val inv = 1f / (d2 + 1e-5f)
                                sepX += dx * inv; sepY += dy * inv
                            }
                            // Like real starlings, each bird only tracks a handful of neighbours.
                            if (n >= 10) break@scan
                        }
                    }
                }
            }
            var ax = sepX * SEPARATION
            var ay = sepY * SEPARATION
            if (n > 0) {
                ax += (sumVx / n - vx[i]) * align + (sumX / n - x[i]) * cohesion
                ay += (sumVy / n - vy[i]) * align + (sumY / n - y[i]) * cohesion
            }
            ax += (tx - x[i]) * PULL
            ay += (ty - y[i]) * PULL
            if (x[i] < MARGIN) ax += (MARGIN - x[i]) * WALL
            if (x[i] > aspect - MARGIN) ax -= (x[i] - aspect + MARGIN) * WALL
            if (y[i] < 0.07f) ay += (0.07f - y[i]) * WALL
            if (y[i] > 0.68f) ay -= (y[i] - 0.68f) * WALL
            if (hawkLife > 0f) {
                val dx = x[i] - hawkX
                val dy = y[i] - hawkY
                val d2 = dx * dx + dy * dy
                if (d2 < HAWK_R * HAWK_R) {
                    val d = sqrt(d2) + 1e-4f
                    val k = FLEE * (1f - d / HAWK_R) / d
                    ax += dx * k
                    ay += dy * k
                }
            }
            var nvx = vx[i] + ax * dt
            var nvy = vy[i] + ay * dt
            val sp = sqrt(nvx * nvx + nvy * nvy) + 1e-6f
            val clamped = sp.coerceIn(vmin, vmax)
            nvx *= clamped / sp
            nvy *= clamped / sp
            // How hard the bird is turning; banking birds show less wing, which makes the shimmer.
            val turn = abs(ax * nvy - ay * nvx) / (clamped * clamped)
            bank[i] += (min(1f, turn * 0.25f) - bank[i]) * min(1f, dt * 6f)
            vx[i] = nvx
            vy[i] = nvy
        }

        var mx = 0f
        var my = 0f
        for (i in 0 until count) {
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            mx += x[i]
            my += y[i]
        }
        centreX = mx / count
        centreY = my / count
    }

    private fun buildGrid() {
        cellStart.fill(0)
        for (i in 0 until count) {
            val cx = (x[i] / CELL).toInt().coerceIn(0, cols - 1)
            val cy = (y[i] / CELL).toInt().coerceIn(0, rows - 1)
            val c = cy * cols + cx
            cellOf[i] = c
            cellStart[c + 1]++
        }
        for (c in 1..cols * rows) cellStart[c] += cellStart[c - 1]
        cellStart.copyInto(cursor)
        for (i in 0 until count) order[cursor[cellOf[i]]++] = i
    }

    private fun launchHawk() {
        val fromLeft = rnd.next() < 0.5f
        hawkX = if (fromLeft) -0.1f else aspect + 0.1f
        hawkY = (centreY + (rnd.next() - 0.5f) * 0.3f).coerceIn(0.1f, 0.6f)
        val dx = centreX - hawkX
        val dy = centreY - hawkY
        val d = sqrt(dx * dx + dy * dy) + 1e-4f
        hawkVx = dx / d * HAWK_SPEED
        hawkVy = dy / d * HAWK_SPEED
        hawkLife = (aspect + 0.4f) / HAWK_SPEED
        hawkCooldown = 4f + 4f * rnd.next()
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        aspect = (w / h).coerceIn(0.4f, 3.4f)

        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF1B2440), 0.45f to Color(0xFF55506F), 0.7f to Color(0xFFC88A6E), 0.84f to Color(0xFFF2B47A),
                startY = 0f, endY = h * 0.86f,
            ),
        )
        val sun = Offset(w * 0.7f, h * 0.8f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFFFD49A).copy(alpha = 0.45f + 0.2f * f.energy), Color.Transparent), center = sun, radius = h * 0.32f),
            radius = h * 0.32f, center = sun,
        )
        drawCircle(Color(0xFFFFE2B5), radius = h * 0.05f, center = sun)

        hills.reset()
        hills.moveTo(0f, h)
        for (i in 0..40) {
            val u = i / 40f
            hills.lineTo(u * w, h * (0.8f - 0.025f * sin(u * 5.1f + 0.4f) - 0.015f * sin(u * 11f)))
        }
        hills.lineTo(w, h)
        hills.close()
        drawPath(hills, Color(0xFF4A3A52))

        hedge.reset()
        hedge.moveTo(0f, h)
        for (i in hedgeLine.indices) hedge.lineTo(i / (hedgeLine.size - 1f) * w, hedgeLine[i] * h)
        hedge.lineTo(w, h)
        hedge.close()
        drawPath(hedge, Color(0xFF15101A))

        val unit = h / 600f
        birdPaint.strokeWidth = 1.7f * unit
        for (i in 0 until count) {
            val sp = sqrt(vx[i] * vx[i] + vy[i] * vy[i]) + 1e-6f
            // Wings lie across the direction of flight.
            val px = -vy[i] / sp
            val py = vx[i] / sp
            val span = unit * (1.2f + 1.6f * abs(sin(t * 13f + flap[i]))) * (1f - 0.65f * bank[i])
            val bx = x[i] * h
            val by = y[i] * h
            segs[4 * i] = bx - px * span
            segs[4 * i + 1] = by - py * span
            segs[4 * i + 2] = bx + px * span
            segs[4 * i + 3] = by + py * span
        }
        drawIntoCanvas { it.nativeCanvas.drawLines(segs, 0, count * 4, birdPaint) }

        if (hawkLife > 0f) {
            val hx = hawkX * h
            val hy = hawkY * h
            val sp = sqrt(hawkVx * hawkVx + hawkVy * hawkVy)
            val dx = hawkVx / sp
            val dy = hawkVy / sp
            val s = unit * 9f
            val beat = 0.6f + 0.4f * sin(t * 9f)
            hawk.reset()
            hawk.moveTo(hx + dx * s * 0.6f, hy + dy * s * 0.6f)
            hawk.lineTo(hx - dx * s * 0.2f - dy * s * beat, hy - dy * s * 0.2f + dx * s * beat)
            hawk.lineTo(hx - dx * s * 0.5f, hy - dy * s * 0.5f)
            hawk.lineTo(hx - dx * s * 0.2f + dy * s * beat, hy - dy * s * 0.2f - dx * s * beat)
            hawk.close()
            drawPath(hawk, Color(0xFF0C0910))
        }
    }

    private companion object {
        const val CELL = 0.075f
        const val R2 = CELL * CELL
        const val S2 = 0.02f * 0.02f
        const val SEPARATION = 0.006f
        const val PULL = 0.25f
        const val MARGIN = 0.06f
        const val WALL = 8f
        const val HAWK_R = 0.15f
        const val HAWK_SPEED = 0.95f
        const val FLEE = 3.2f
    }
}
