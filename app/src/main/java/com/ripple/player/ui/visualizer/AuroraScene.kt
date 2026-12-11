package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Aurora over a mountain lake, as it looks in long-exposure photos. Curtains are green at the
 * bottom where oxygen glows lowest, fade to a dim red at the top, and are made of fine vertical
 * rays that drift and flicker. Their height follows the spectrum; bass hits send bright surges
 * along the lower hem, which flushes pink-violet the way an intense aurora's edge does. The lake
 * mirrors it all, below snowy peaks and a dark line of spruce trees.
 */
class AuroraScene(private val columns: Int) : Scene {
    private class Curtain(
        val base: Float, val offset: Float, val speed: Float, val scale: Float, val alpha: Float, val shift: Float,
    )

    private val curtains = listOf(
        Curtain(0.52f, 0.0f, 0.20f, 1.00f, 0.95f, 0.00f),
        Curtain(0.46f, 2.1f, 0.15f, 0.80f, 0.60f, 0.31f),
        Curtain(0.41f, 4.4f, 0.11f, 0.62f, 0.38f, 0.63f),
    )

    private val rnd = FastRandom(11)
    private val starCount = 46
    private val starX = FloatArray(starCount) { rnd.next() }
    private val starY = FloatArray(starCount) { rnd.next().pow(1.4f) * 0.55f }
    private val starSize = FloatArray(starCount) { 0.7f + 1.2f * rnd.next() * rnd.next() }
    private val starPhase = FloatArray(starCount) { rnd.next() * 6.28f }

    private val pulses = ArrayList<FloatArray>() // [x, age, strength, dir]
    private var meteor: FloatArray? = null        // [x, y, vx, vy, life]
    private var meteorCooldown = 4f
    private var flush = 0f

    private val skyArt = Backdrop(0.5f) { c, bw, bh -> paintSky(c, bw, bh) }
    private val landArt = Backdrop(0.5f) { c, bw, bh -> paintLand(c, bw, bh) }
    private val treeArt = Backdrop(0.5f) { c, bw, bh -> paintTrees(c, bw, bh) }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        if (f.bassHit > 0.2f) {
            pulses += floatArrayOf(0.2f + 0.6f * rnd.next(), 0f, f.bassHit, if (rnd.next() < 0.5f) -1f else 1f)
            flush = (flush + f.bassHit).coerceAtMost(1f)
        }
        if (f.midHit > 0.3f) pulses += floatArrayOf(rnd.next(), 0f, f.midHit * 0.5f, if (rnd.next() < 0.5f) -1f else 1f)
        flush *= exp(-dt * 2.2f)
        val it = pulses.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p[1] += dt
            if (p[1] > 2.5f) it.remove()
        }

        meteorCooldown -= dt
        if (meteor == null && meteorCooldown <= 0f && f.trebleHit > 0.5f) {
            meteor = floatArrayOf(0.2f + 0.7f * rnd.next(), 0.04f + 0.15f * rnd.next(), -0.5f - 0.3f * rnd.next(), 0.22f, 0.8f)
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

    // ---- Painted once per size ----

    private fun ridge(u: Float, seed: Int, top: Float, height: Float, rough: Float): Float {
        // Sharp-ish peaks: folded noise gives ridges rather than round hills.
        val n = 1f - abs(Noise.fbm(u * 2.2f, 0.5f, seed, 5) * 2f - 1f)
        val detail = Noise.fbm(u * 18f, 1.5f, seed + 9, 3)
        return top + height * (1f - n.pow(1.6f)) + rough * (detail - 0.5f)
    }

    private fun paintSky(c: Canvas, bw: Int, bh: Int) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            var col = if (v < 0.5f) mixRgb(0xFF02040B.toInt(), 0xFF071229.toInt(), v / 0.5f)
            else mixRgb(0xFF071229.toInt(), 0xFF0E2140.toInt(), ((v - 0.5f) / 0.25f).coerceAtMost(1f))
            // The Milky Way: a faint, dusty band across the sky.
            val along = (u * 0.8f + v * 0.9f)
            val across = (v - u * 0.55f - 0.05f)
            val band = exp(-across * across / 0.012f)
            val dust = Noise.fbm(along * 6f, across * 14f, 3, 5)
            col = mixRgb(col, 0xFF8090B8.toInt(), band * (0.10f + 0.22f * smooth(0.45f, 0.8f, dust)))
            col = mixRgb(col, 0xFF02040B.toInt(), band * 0.35f * smooth(0.55f, 0.75f, Noise.fbm(along * 10f, across * 20f, 8, 4)))
            // Countless faint stars, more along the Milky Way.
            val r = cellRand(i, j, 51)
            if (r > 0.994f - band * 0.01f) col = mixRgb(col, 0xFFEFF3FF.toInt(), (r - 0.984f) * 40f * (0.4f + 0.6f * cellRand(j, i, 5)))
            col
        }, 0f, 0f, null)
    }

    /** Mountains with snow, the lake, and the mountains' reflection in it. */
    private fun paintLand(c: Canvas, bw: Int, bh: Int) {
        val far = FloatArray(bw) { ridge(it / bw.toFloat(), 21, 0.52f, 0.14f, 0.012f) }
        val near = FloatArray(bw) { ridge(it / bw.toFloat() + 3.7f, 33, 0.62f, 0.07f, 0.01f) }
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            var v = j / bh.toFloat()
            var mirror = false
            if (v > LAKE) {
                // Mirror image, slightly broken up by ripples on the water.
                mirror = true
                v = 2f * LAKE - v + (Noise.value(u * 40f, v * 300f, 7) - 0.5f) * 0.003f
            }
            val col: Int = when {
                v >= near[i] -> {
                    // Nearer, lower slopes: dark forest, a faint rim of light along the crest.
                    val rock = Noise.fbm(u * 60f, v * 80f, 12, 3)
                    val rim = smooth(0.006f, 0f, v - near[i])
                    mixRgb(mixRgb(0xFF05080F.toInt(), 0xFF0B1220.toInt(), rock), 0xFF2D4A52.toInt(), rim * 0.6f)
                }
                v >= far[i] -> {
                    val rock = Noise.fbm(u * 26f, v * 30f, 15, 4)
                    val gully = Noise.fbm(u * 22f, v * 6f, 18, 3)
                    val snow = smooth(0.035f, 0f, v - far[i] - 0.01f * gully) * smooth(0.45f, 0.65f, rock * 0.6f + gully * 0.5f)
                    // Snow faintly lit green by the aurora; the rest is shadowed rock.
                    mixRgb(mixRgb(0xFF0B1322.toInt(), 0xFF16223A.toInt(), rock), 0xFF6E9C97.toInt(), snow * 0.7f)
                }
                else -> 0 // sky shows through
            }
            if (mirror) {
                val water = mixRgb(0xFF050A14.toInt(), 0xFF0A1830.toInt(), 1f - (j / bh.toFloat() - LAKE) / (1f - LAKE))
                if (col == 0) withAlpha(water, 0.7f) else mixRgb(water, col, 0.45f)
            } else col
        }, 0f, 0f, null)
    }

    /** A shore of spruce trees in the foreground. */
    private fun paintTrees(c: Canvas, bw: Int, bh: Int) {
        val top = FloatArray(bw) { SHORE + 0.02f * Noise.fbm(it / bw.toFloat() * 4f, 0.2f, 44, 3) }
        // Spruce: narrow triangles with ragged sides.
        val rand = FastRandom(23)
        var x = 0f
        while (x < 1f) {
            val tw = 0.012f + 0.02f * rand.next()
            val th = 0.05f + 0.11f * rand.next() * (0.6f + 0.8f * abs(x - 0.5f))
            val cx = ((x + tw / 2) * bw).toInt()
            val base = top[cx.coerceIn(0, bw - 1)]
            val apex = base - th
            val half = tw * bw
            for (k in (cx - half.toInt()).coerceAtLeast(0)..(cx + half.toInt()).coerceAtMost(bw - 1)) {
                val d = abs(k - cx) / half
                val rag = 0.012f * Noise.value(k * 0.9f, x * 50f, 5)
                val y = apex + th * d * 1.05f + rag
                if (y < top[k]) top[k] = y
            }
            x += tw * (0.5f + 0.6f * rand.next())
        }
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val v = j / bh.toFloat()
            if (v < top[i]) 0 else mixRgb(0xFF02040A.toInt(), 0xFF060A12.toInt(), Noise.value(i * 0.3f, j * 0.3f, 2))
        }, 0f, 0f, null)
    }

    // ---- Every frame ----

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height

        val sky = skyArt.get(w, h)
        if (sky != null) drawBitmapRect(sky, 0f, 0f, w, h) else drawRect(Color(0xFF040917))

        for (i in 0 until starCount) {
            val tw = 0.5f + 0.5f * sin(t * (1.3f + starSize[i]) + starPhase[i])
            val a = (0.3f + 0.6f * tw) * (0.75f + 0.4f * f.treble)
            val p = Offset(starX[i] * w, starY[i] * h)
            drawCircle(Color(0xFFDDE6FF).copy(alpha = (a * 0.25f).coerceAtMost(1f)), radius = starSize[i] * 2.6f, center = p)
            drawCircle(Color.White.copy(alpha = a.coerceAtMost(1f)), radius = starSize[i] * 0.8f, center = p)
        }

        meteor?.let { m ->
            val head = Offset(m[0] * w, m[1] * h)
            val tail = Offset((m[0] - m[2] * 0.14f) * w, (m[1] - m[3] * 0.14f) * h)
            drawLine(
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * m[4]), Color.Transparent), start = head, end = tail),
                head, tail, strokeWidth = 1.6f, cap = StrokeCap.Round,
            )
        }

        drawCurtains(f, t, w, h, step = 1, fade = 1f)

        val land = landArt.get(w, h)
        if (land != null) drawBitmapRect(land, 0f, 0f, w, h)

        // The aurora mirrored in the lake: flipped about the waterline, dimmer and a little softer.
        val lake = LAKE * h
        clipRect(0f, lake, w, h) {
            withTransform({ scale(1f, -1f, Offset(0f, lake)) }) {
                drawCurtains(f, t, w, h, step = 3, fade = 0.42f, only = 0)
            }
        }
        // Light glancing off small ripples.
        for (k in 0 until 14) {
            val y = lake + (SHORE * h - lake) * ((k + 0.5f) / 14f)
            val x = w * (0.5f + 0.45f * sin(k * 2.7f + t * 0.15f))
            val len = w * (0.03f + 0.05f * (k / 14f))
            drawLine(
                Color(0xFF7DFFC0).copy(alpha = 0.05f + 0.07f * f.energy), Offset(x - len, y), Offset(x + len, y),
                strokeWidth = 1f + k * 0.08f, blendMode = BlendMode.Plus,
            )
        }

        val trees = treeArt.get(w, h)
        if (trees != null) drawBitmapRect(trees, 0f, 0f, w, h)
        else drawRect(Color(0xFF02040A), topLeft = Offset(0f, SHORE * h), size = Size(w, h - SHORE * h))
    }

    private fun DrawScope.drawCurtains(f: AudioFrame, t: Float, w: Float, h: Float, step: Int, fade: Float, only: Int = -1) {
        val colW = w / columns
        for ((li, c) in curtains.withIndex()) {
            if (only >= 0 && li != only) continue
            var i = 0
            while (i < columns) {
                val x = i / (columns - 1f)
                val phase = t * c.speed + c.offset
                val foldArg = x * 9f + phase
                val dx = 0.025f * sin(foldArg) + 0.012f * sin(x * 23f - phase * 1.3f)
                // Where the ribbon turns edge-on we look through more of it, so it is brighter.
                val edgeOn = 0.5f + 0.5f * (1f - abs(cos(foldArg)))
                // Fine rays: each column flickers and drifts on its own.
                val ray = 0.6f + 0.4f * Noise.value(x * 45f + t * 0.5f, t * 0.6f + li * 9f, 31 + li)
                val base = c.base + 0.04f * sin(x * 3.3f + t * 0.12f + c.offset)
                val u = abs(((x + c.shift) % 1f) - 0.5f) * 2f
                val v = f.band(u * 0.9f)
                val pulse = pulseAt(x)
                val height = (0.12f + 0.30f * v + 0.06f * f.energy) * c.scale * h * (0.75f + 0.4f * ray)
                val a = ((0.14f + 0.6f * v + pulse) * edgeOn * c.alpha * ray * fade).coerceIn(0f, 1f)
                i += step
                if (a < 0.01f) continue
                val px = (x + dx) * w
                val by = base * h
                drawLine(
                    brush = Brush.verticalGradient(
                        0f to GREEN.copy(alpha = a),
                        0.18f to GREEN.copy(alpha = a * 0.75f),
                        0.55f to lerp(GREEN, RED, 0.6f).copy(alpha = a * 0.28f),
                        1f to RED.copy(alpha = 0f),
                        startY = by, endY = by - height,
                    ),
                    start = Offset(px, by), end = Offset(px, by - height),
                    strokeWidth = colW * 2.4f * step, blendMode = BlendMode.Plus,
                )
                if (fade < 1f) continue
                // The lower hem: the sharpest, brightest part, flushing pink-violet on strong beats.
                val hem = lerp(HEM, PINK, (pulse * 0.8f + flush * 0.5f).coerceIn(0f, 1f))
                drawLine(
                    Brush.verticalGradient(
                        listOf(hem.copy(alpha = 0f), hem.copy(alpha = a * 0.7f), GREEN.copy(alpha = a * 0.4f)),
                        startY = by + h * 0.008f, endY = by - h * 0.02f,
                    ),
                    start = Offset(px, by + h * 0.008f), end = Offset(px, by - h * 0.02f),
                    strokeWidth = colW * 2.4f * step, blendMode = BlendMode.Plus,
                )
            }
            if (li == 0 && fade >= 1f) {
                // Green airglow over the mountains from the brightest curtain.
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, GREEN.copy(alpha = 0.04f + 0.09f * f.energy), Color.Transparent),
                        startY = h * 0.42f, endY = h * LAKE,
                    ),
                    topLeft = Offset(0f, h * 0.42f), size = Size(w, h * (LAKE - 0.42f)),
                    blendMode = BlendMode.Plus,
                )
            }
        }
    }

    private companion object {
        const val LAKE = 0.70f   // waterline at the foot of the mountains
        const val SHORE = 0.88f  // where the foreground trees stand
        val GREEN = Color(0xFF4DFF9A)
        val RED = Color(0xFFFF4A6A)
        val HEM = Color(0xFFB4FFD2)
        val PINK = Color(0xFFFF6FD0)
    }
}
