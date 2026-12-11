package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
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

    private val bladeCount = 170
    private val bladeX = FloatArray(bladeCount) { rnd.next() }
    private val bladeH = FloatArray(bladeCount) { 0.03f + 0.2f * rnd.next() * rnd.next() }
    private val bladeLean = FloatArray(bladeCount) { (rnd.next() - 0.5f) * 0.06f }
    private val bladeW = FloatArray(bladeCount) { 0.5f + rnd.next() }
    // Wild flowers on tall stems: [x, height, head size]
    private val flowers = Array(7) { floatArrayOf(rnd.next(), 0.14f + 0.1f * rnd.next(), 0.6f + 0.6f * rnd.next()) }

    /** Night sky, a forest edge of broadleaf crowns and spruce, mist at its foot, and the meadow. */
    private val sceneArt = Backdrop(0.5f) { c, bw, bh -> paintScene(c, bw, bh) }

    private fun treeTop(u: Float): Float {
        // Broad, lumpy crowns of broadleaf trees...
        var top = 0.50f - 0.07f * Noise.fbm(u * 3f, 0.3f, 61, 3) - 0.05f * Noise.fbm(u * 11f, 0.7f, 62, 3)
        // ...broken here and there by the spire of a spruce.
        val cell = (u * 9f).toInt()
        if (cellRand(cell, 1, 63) > 0.55f) {
            val cxu = (cell + 0.3f + 0.4f * cellRand(cell, 2, 64)) / 9f
            val d = abs(u - cxu) * 9f
            val spire = 0.43f - 0.06f * cellRand(cell, 3, 65) + d * 0.5f
            if (spire < top) top = spire
        }
        return top
    }

    private fun paintScene(c: Canvas, bw: Int, bh: Int) {
        val tops = FloatArray(bw) { treeTop(it / bw.toFloat()) }
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            val leafEdge = (Noise.fbm(u * 70f, v * 70f, 66, 3) - 0.5f) * 0.03f
            when {
                v < tops[i] + leafEdge -> {
                    var col = if (v < 0.33f) mixRgb(0xFF03050E.toInt(), 0xFF0A1428.toInt(), v / 0.33f)
                    else mixRgb(0xFF0A1428.toInt(), 0xFF17263C.toInt(), (v - 0.33f) / 0.2f)
                    val r = cellRand(i, j, 67)
                    if (r > 0.992f) col = mixRgb(col, 0xFFEAF0FF.toInt(), (r - 0.985f) * 50f * (1f - v * 1.4f).coerceAtLeast(0f))
                    col
                }
                v < MEADOW -> {
                    // Inside the wood: almost black, with a hint of leaf texture.
                    val leaf = Noise.fbm(u * 90f, v * 90f, 68, 2)
                    var col = mixRgb(0xFF03060B.toInt(), 0xFF0A1218.toInt(), leaf * 0.6f)
                    // Mist lying along the foot of the trees.
                    col = mixRgb(col, 0xFF22324A.toInt(), smooth(MEADOW - 0.09f, MEADOW, v) * 0.45f * (0.7f + 0.6f * Noise.fbm(u * 4f, v * 8f, 69, 3)))
                    col
                }
                else -> {
                    // Meadow: fine vertical grass texture, darker toward the viewer.
                    val k = (v - MEADOW) / (1f - MEADOW)
                    val g = Noise.value(u * (220f + 300f * k), v * 18f, 70)
                    var col = mixRgb(0xFF0E1C22.toInt(), 0xFF050B0C.toInt(), k)
                    col = mixRgb(col, if (g > 0.5f) 0xFF1B3028.toInt() else 0xFF020506.toInt(), abs(g - 0.5f) * 0.7f)
                    col = mixRgb(col, 0xFF22324A.toInt(), (1f - smooth(0f, 0.12f, k)) * 0.4f)
                    col
                }
            }
        }, 0f, 0f, null)
    }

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
        val art = sceneArt.get(w, h)
        if (art != null) drawBitmapRect(art, 0f, 0f, w, h) else drawRect(Color(0xFF050A12))

        // The flashes light the meadow: the more fireflies flash at once, the brighter it gets.
        var lit = 0f
        for (i in 0 until count) lit += exp(-phase[i] * 14f)
        lit /= count
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Transparent, Color(0xFFB8F04A).copy(alpha = (0.3f * lit).coerceAtMost(0.16f))),
                startY = h * 0.45f, endY = h,
            ),
            blendMode = BlendMode.Plus,
        )

        val unit = size.minDimension / 360f
        for (i in 0 until count) {
            // A real flash is brief (about a tenth of a second) and the insect is all but invisible between.
            val b = exp(-phase[i] * 14f)
            val d = depth[i]
            val s = seed[i]
            val x = (homeX[i] + 0.035f * sin(t * 0.23f + s) + 0.015f * sin(t * 0.61f + s * 2f)) * w
            // A slight lift while glowing, like the rising flash stroke of real fireflies.
            val y = (homeY[i] + 0.03f * sin(t * 0.19f + s * 1.7f) - 0.01f * b) * h
            val c = Offset(x, y)
            val core = (0.8f + 1.4f * d) * unit
            if (b > 0.02f) {
                // Soft glow built from a few faint layers, so it has no visible edge.
                for (g in 1..4) drawCircle(Color(0xFFC6F25A).copy(alpha = 0.035f * b * d), radius = core * (3f + 2.4f * g), center = c, blendMode = BlendMode.Plus)
                drawCircle(Color(0xFFE2FF7A).copy(alpha = 0.5f * b), radius = core * 2.4f, center = c, blendMode = BlendMode.Plus)
            }
            drawCircle(Color(0xFFF4FFB8).copy(alpha = (0.1f + 0.9f * b) * (0.5f + 0.5f * d)), radius = core, center = c)
        }

        // Grass in front, swaying in the breeze and pushed by the bass. Each blade is three
        // triangles tapering to a tip, sent to the GPU in one batch.
        val base = h * 1.01f
        var n = 0
        fun v(x: Float, y: Float) { gv[2 * n] = x; gv[2 * n + 1] = y; n++ }
        fun blade(bx: Float, half: Float, bh: Float, sway: Float) {
            val mx = bx + sway * 0.35f
            val my = base - bh * 0.55f
            val tx = bx + sway
            val ty = base - bh
            v(bx - half, base); v(bx + half, base); v(mx - half * 0.6f, my)
            v(bx + half, base); v(mx + half * 0.6f, my); v(mx - half * 0.6f, my)
            v(mx - half * 0.6f, my); v(mx + half * 0.6f, my); v(tx, ty)
        }
        for (k in 0 until bladeCount) {
            val sway = (0.012f * sin(t * 0.9f + bladeX[k] * 9f) +
                0.03f * f.bass * sin(t * 2.3f + bladeX[k] * 13f) + bladeLean[k]) * h
            blade(bladeX[k] * w, 0.004f * w * bladeW[k], bladeH[k] * h, sway)
        }
        // Tall stems with flower heads (like yarrow), swaying a little slower than the grass.
        val heads = ArrayList<Offset>(flowers.size)
        for (fl in flowers) {
            val sway = (0.015f * sin(t * 0.7f + fl[0] * 7f) + 0.02f * f.bass * sin(t * 1.9f + fl[0] * 11f)) * h
            blade(fl[0] * w, 1.3f, fl[1] * h, sway)
            heads += Offset(fl[0] * w + sway, base - fl[1] * h)
        }
        drawRect(Color(0xFF02040A), topLeft = Offset(0f, h * 0.965f))
        drawIntoCanvas {
            it.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, n * 2, gv, 0, null, 0, null, 0, null, 0, 0, grassPaint)
        }
        for ((fi, hd) in heads.withIndex()) {
            val r = 0.012f * w * flowers[fi][2]
            for (q in 0 until 9) {
                val a = q * 0.7f
                val ring = (q % 3) * 0.5f
                drawCircle(Color(0xFF02040A), radius = r * 0.35f, center = Offset(hd.x + cos(a) * r * ring, hd.y + sin(a) * r * 0.4f * ring))
            }
        }
    }

    private val gv = FloatArray((bladeCount + 8) * 18)
    private val grassPaint = android.graphics.Paint().apply { color = 0xFF02040A.toInt(); isAntiAlias = true }

    private companion object {
        const val MEADOW = 0.6f
        const val TWO_PI = (2 * PI).toFloat()
    }
}
