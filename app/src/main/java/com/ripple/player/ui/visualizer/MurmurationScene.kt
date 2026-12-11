package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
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
    /** Apparent size: the flock has depth, so some birds are nearer than others. */
    private val near = FloatArray(count) { 0.6f + 0.7f * rnd.next() }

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
    private val hawk = Path()
    private val reeds = Path()
    private val reedX = FloatArray(70) { rnd.next() }
    private val reedH = FloatArray(70) { 0.06f + 0.14f * rnd.next() }
    private val reedHead = BooleanArray(70) { rnd.next() < 0.35f }

    /** Dusk sky with lit cloud, hazy hills, a line of trees, and marsh water mirroring the sky. */
    private val sceneArt = Backdrop(0.5f) { c, bw, bh -> paintScene(c, bw, bh) }

    private fun skyAt(u: Float, v: Float, aspectU: Float): Int {
        var col = when {
            v < 0.45f -> mixRgb(0xFF1B2440.toInt(), 0xFF55506F.toInt(), v / 0.45f)
            v < 0.7f -> mixRgb(0xFF55506F.toInt(), 0xFFC88A6E.toInt(), (v - 0.45f) / 0.25f)
            else -> mixRgb(0xFFC88A6E.toInt(), 0xFFF2B47A.toInt(), ((v - 0.7f) / 0.12f).coerceAtMost(1f))
        }
        // Layers of thin cloud, edges lit by the sun low on the right.
        val n = Noise.fbm(u * 2.5f * aspectU + Noise.fbm(u * 2f, v * 2f, 4, 2), v * 7f, 5, 5)
        val dens = smooth(0.5f, 0.72f, n) * smooth(0.08f, 0.3f, v) * (1f - smooth(0.68f, 0.78f, v))
        if (dens > 0f) {
            val dx = u - 0.7f
            val dy = v - 0.8f
            val glow = kotlin.math.exp(-(dx * dx + dy * dy) * 6f)
            col = mixRgb(col, mixRgb(0xFF3E3550.toInt(), 0xFFFFC48E.toInt(), (v * 0.7f + glow * 0.6f).coerceIn(0f, 1f)), dens * 0.75f)
        }
        return col
    }

    private fun paintScene(c: Canvas, bw: Int, bh: Int) {
        val a = bw / bh.toFloat()
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            val hill = 0.79f - 0.03f * Noise.fbm(u * 3f, 0.4f, 31, 3)
            val trees = 0.805f - 0.03f * Noise.fbm(u * 6f * a, 0.8f, 32, 4) - 0.035f * smooth(0.45f, 0.8f, Noise.fbm(u * 3f * a, 0.3f, 33, 2)) * (0.6f + 0.6f * Noise.fbm(u * 40f * a, 0.5f, 36, 3))
            when {
                v < hill -> skyAt(u, v, a)
                v < trees -> mixRgb(skyAt(u, hill, a), 0xFF5C4660.toInt(), 0.7f) // hills in haze
                v < WATER -> {
                    val leaf = Noise.fbm(u * 80f, v * 80f, 34, 2)
                    mixRgb(0xFF18121E.toInt(), 0xFF2A2030.toInt(), leaf * 0.7f)
                }
                else -> {
                    // Still marsh water: the sky mirrored, darker, broken by faint ripples.
                    val mv = 2f * WATER - v + (Noise.value(u * 30f, v * 400f, 35) - 0.5f) * 0.01f
                    val sky = if (mv < trees) skyAt(u, mv.coerceAtLeast(0f), a) else 0xFF18121E.toInt()
                    val k = (v - WATER) / (1f - WATER)
                    mixRgb(sky, 0xFF141019.toInt(), 0.35f + 0.4f * k)
                }
            }
        }, 0f, 0f, null)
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

        val sun = Offset(w * 0.7f, h * 0.78f)
        val art = sceneArt.get(w, h)
        if (art != null) drawBitmapRect(art, 0f, 0f, w, h) else drawRect(Color(0xFF55506F))
        // The sun sinking into haze behind the trees, glowing with the music.
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFFFD49A).copy(alpha = 0.35f + 0.2f * f.energy), Color.Transparent), center = sun, radius = h * 0.3f),
            radius = h * 0.3f, center = sun, blendMode = BlendMode.Plus,
        )
        drawCircle(
            Brush.verticalGradient(listOf(Color(0xFFFFEAC4), Color(0xFFFFB574)), startY = sun.y - h * 0.035f, endY = sun.y + h * 0.035f),
            radius = h * 0.035f, center = sun,
        )
        // Trees standing in front of the lower part of the sun.
        val art2 = art
        if (art2 != null) {
            val top = sun.y + h * 0.005f
            drawIntoCanvas {
                val src = android.graphics.Rect(0, (top / h * art2.height).toInt(), art2.width, art2.height)
                it.nativeCanvas.drawBitmap(art2, src, android.graphics.RectF(0f, top, w, h), null)
            }
        }
        // Its path on the water.
        drawRect(
            Brush.horizontalGradient(listOf(Color(0x00FFC88E), Color(0x55FFC88E), Color(0x00FFC88E)), startX = sun.x - h * 0.05f, endX = sun.x + h * 0.05f),
            topLeft = Offset(sun.x - h * 0.05f, h * WATER), size = androidx.compose.ui.geometry.Size(h * 0.1f, h * (1f - WATER)),
            blendMode = BlendMode.Plus,
        )

        val unit = h / 600f
        birdPaint.strokeWidth = 1.3f * unit
        for (i in 0 until count) {
            val sp = sqrt(vx[i] * vx[i] + vy[i] * vy[i]) + 1e-6f
            // Wings lie across the direction of flight.
            val px = -vy[i] / sp
            val py = vx[i] / sp
            val span = unit * (0.9f + 1.4f * abs(sin(t * 13f + flap[i]))) * (1f - 0.65f * bank[i]) * near[i]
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

        // Reeds in the foreground, bending in the breeze and with the bass.
        reeds.reset()
        for (k in reedX.indices) {
            val bx = reedX[k] * w
            val top = h * (1f - reedH[k])
            val sway = (0.01f * sin(t * 0.8f + reedX[k] * 9f) + 0.015f * f.bass * sin(t * 2f + k)) * h
            reeds.moveTo(bx, h)
            reeds.quadraticBezierTo(bx, h - reedH[k] * h * 0.5f, bx + sway, top)
            if (reedHead[k]) {
                // A bulrush head: a dark cylinder near the top of the stem.
                reeds.moveTo(bx + sway * 0.85f, top + reedH[k] * h * 0.12f)
                reeds.lineTo(bx + sway * 0.95f, top + reedH[k] * h * 0.03f)
            }
        }
        drawPath(reeds, Color(0xFF0E0A12), style = Stroke(width = unit * 1.6f, cap = StrokeCap.Round))
        for (k in reedX.indices) if (reedHead[k]) {
            val bx = reedX[k] * w
            val top = h * (1f - reedH[k])
            val sway = (0.01f * sin(t * 0.8f + reedX[k] * 9f) + 0.015f * f.bass * sin(t * 2f + k)) * h
            drawLine(
                Color(0xFF1A1016), Offset(bx + sway * 0.85f, top + reedH[k] * h * 0.14f), Offset(bx + sway * 0.96f, top + reedH[k] * h * 0.03f),
                strokeWidth = unit * 5f, cap = StrokeCap.Round,
            )
        }
    }

    private companion object {
        const val WATER = 0.83f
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
