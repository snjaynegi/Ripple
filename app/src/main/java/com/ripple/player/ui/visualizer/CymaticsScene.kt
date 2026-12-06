package com.ripple.player.ui.visualizer

import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ripple.player.audio.AudioFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A Chladni plate: sand on a vibrating metal plate. Where the plate moves, grains get shaken
 * about; on the still nodal lines they come to rest, so the sand draws the plate's mode shape.
 * The mode follows the music's spectral centroid, so brighter passages draw finer, busier
 * figures. Changing mode scatters the sand and it resettles, and kicks make the whole bed jump.
 */
class CymaticsScene(private val count: Int) : Scene {
    private val rnd = FastRandom(3)
    private val xs = FloatArray(count) { rnd.next() }
    private val ys = FloatArray(count) { rnd.next() }
    private val pts = FloatArray(count * 2)

    private var mode = 4
    private var prevMode = 4
    private var blend = 1f
    private var candidate = 4
    private var candidateFor = 0f
    private var sinceChange = 0f
    private var flash = 0f

    private val grain = Paint().apply {
        isAntiAlias = true
        strokeCap = Paint.Cap.ROUND
    }
    private val label = Paint().apply {
        isAntiAlias = true
        color = 0x66FFFFFF
    }

    // Gradient of the last chladniGrad() call, divided by pi (avoids allocating a pair per grain).
    private var gradX = 0f
    private var gradY = 0f

    init {
        // Let the sand settle before the first frame so the plate never opens as noise.
        repeat(120) { step(drift = 0.02f, jitter = 0.002f) }
    }

    /** Plate displacement for mode (m, n) at (x, y); its gradient lands in [gradX]/[gradY]. */
    private fun chladniGrad(m: Int, n: Int, x: Float, y: Float): Float {
        val px = PI_F * x
        val py = PI_F * y
        val cnx = cos(n * px); val cmx = cos(m * px)
        val cny = cos(n * py); val cmy = cos(m * py)
        val snx = sin(n * px); val smx = sin(m * px)
        val sny = sin(n * py); val smy = sin(m * py)
        gradX = -n * snx * cmy + m * smx * cny
        gradY = -m * cnx * smy + n * cmx * sny
        return cnx * cmy - cmx * cny
    }

    /**
     * Moves every grain. [drift]: grains slide downhill on the plate's motion (gradient of v^2),
     * which is what carries real sand onto the still nodal lines and makes them crisp.
     * [jitter]: random hops in proportion to how hard the plate moves there, the visible shaking.
     */
    private fun step(drift: Float, jitter: Float) {
        val a = MODES[mode]
        val b = MODES[prevMode]
        val k = if (blend >= 1f) 1f else blend * blend * (3f - 2f * blend)
        val norm = 1f / (a[0] * a[0] + a[1] * a[1])
        for (i in 0 until count) {
            val x = xs[i]
            val y = ys[i]
            var v = chladniGrad(a[0], a[1], x, y)
            var gx = gradX
            var gy = gradY
            if (k < 1f) {
                val v2 = chladniGrad(b[0], b[1], x, y)
                v = v * k + v2 * (1f - k)
                gx = gx * k + gradX * (1f - k)
                gy = gy * k + gradY * (1f - k)
            }
            val hop = jitter * abs(v) * 0.5f
            xs[i] = (x - drift * v * gx * norm + (rnd.next() - 0.5f) * 2f * hop).coerceIn(0f, 1f)
            ys[i] = (y - drift * v * gy * norm + (rnd.next() - 0.5f) * 2f * hop).coerceIn(0f, 1f)
        }
    }

    private fun switchTo(m: Int) {
        if (m == mode) return
        prevMode = mode
        mode = m
        blend = 0f
        sinceChange = 0f
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        sinceChange += dt
        if (f.playing && f.energy > 0.02f) {
            val target = (f.brightness * 2.2f * (MODES.size - 1)).roundToInt().coerceIn(0, MODES.size - 1)
            if (target != candidate) {
                candidate = target
                candidateFor = 0f
            } else {
                candidateFor += dt
            }
            when {
                candidate != mode && candidateFor > 0.7f && sinceChange > 2.5f -> switchTo(candidate)
                // Keep long steady passages evolving: step to a neighbouring figure on a strong kick.
                sinceChange > 14f && f.bassHit > 0.4f ->
                    switchTo(if (mode + 1 < MODES.size) mode + 1 else mode - 1)
            }
        }
        if (blend < 1f) blend = min(1f, blend + dt / 1.2f)

        // A mode change scatters the bed, then it resettles into the new figure.
        val scatter = if (blend < 1f) 0.015f * (1f - blend) else 0f
        step(
            drift = if (f.playing) 0.012f else 0.006f,
            jitter = 0.0005f + 0.006f * f.energy + 0.02f * f.bassHit + scatter,
        )
        flash = maxOf(flash * 0.9f, f.bassHit)
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        drawRect(Color(0xFF07080C))
        val side = min(size.width, size.height) * 0.9f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)

        drawRoundRect(
            Brush.radialGradient(listOf(Color(0xFF2A2C37), Color(0xFF111219)), center = c, radius = side * 0.75f),
            topLeft = Offset(left, top), size = Size(side, side), cornerRadius = CornerRadius(side * 0.035f),
        )
        drawRoundRect(
            Color(0xFF3B3E4C), topLeft = Offset(left, top), size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.035f), style = Stroke(width = 1.5f),
        )

        for (i in 0 until count) {
            pts[2 * i] = left + xs[i] * side
            pts[2 * i + 1] = top + ys[i] * side
        }
        val glow = (flash * 25f).toInt()
        grain.strokeWidth = side / 240f
        grain.color = android.graphics.Color.argb(225 + glow.coerceAtMost(30), 232, 218 + glow.coerceAtMost(30) / 2, 186 + glow)
        val m = MODES[mode]
        label.textSize = side * 0.032f
        // The mode goes under the plate, and only where there is room (not in small previews).
        val below = size.height - (top + side)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawPoints(pts, 0, count * 2, grain)
            if (below > label.textSize * 2.5f) {
                canvas.nativeCanvas.drawText("Mode  m ${m[0]} · n ${m[1]}", left, top + side + label.textSize * 1.8f, label)
            }
        }
        // The bolt the plate is mounted on, as on a real Chladni rig.
        drawCircle(Color(0xFF4A4E5E), radius = side * 0.016f, center = c)
        drawCircle(Color(0xFF6B7084), radius = side * 0.007f, center = c)
    }

    private companion object {
        const val PI_F = PI.toFloat()
        /** (m, n) pairs, roughly from coarse to fine figures. m != n, or the plate would be still. */
        val MODES = arrayOf(
            intArrayOf(1, 2), intArrayOf(1, 3), intArrayOf(2, 3), intArrayOf(1, 4), intArrayOf(3, 4),
            intArrayOf(2, 5), intArrayOf(1, 5), intArrayOf(3, 5), intArrayOf(4, 5), intArrayOf(2, 7),
            intArrayOf(3, 7), intArrayOf(5, 6), intArrayOf(4, 7), intArrayOf(5, 7), intArrayOf(6, 7),
        )
    }
}
