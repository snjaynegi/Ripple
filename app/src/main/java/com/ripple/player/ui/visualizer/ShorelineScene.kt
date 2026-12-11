package com.ripple.player.ui.visualizer

import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.ripple.player.audio.AudioFrame
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * A beach at dusk seen from the sand. Waves are born at the horizon, grow as they approach
 * (perspective), break into foam, run up the beach, slide back and leave wet sand behind.
 * Bass sets each wave's size and can call in an extra set; the spectrum ripples the crests;
 * treble throws spray off the breaking lips; the sun's glitter shimmers with the highs.
 */
class ShorelineScene : Scene {
    private class Wave(val amp: Float, val phase: Float, val speed: Float) {
        var p = 0f          // 0 = horizon, 1 = reaches the shore
        var swash = -1f     // < 0 while at sea, then 0..1 run-up and backwash
        var wetDone = false
    }

    private val rnd = FastRandom(7)
    private val waves = ArrayList<Wave>()
    private val wet = ArrayList<FloatArray>() // [reach, age, phase]
    private var spawnIn = 0f
    private var sinceSpawn = 10f
    private var time = 0f

    private val maxSpray = 280
    private val sx = FloatArray(maxSpray)
    private val sy = FloatArray(maxSpray)
    private val svx = FloatArray(maxSpray)
    private val svy = FloatArray(maxSpray)
    private val life = FloatArray(maxSpray)
    private var cursor = 0

    // Painted once per size: a dusk sky with lit clouds, and fine-grained sand with ripple marks.
    private val skyArt = Backdrop(0.5f) { c, bw, bh -> paintSky(c, bw, bh) }
    private val sandArt = Backdrop(0.5f) { c, bw, bh -> paintSand(c, bw, bh) }
    private val seaArt = Backdrop(0.5f) { c, bw, bh -> paintSea(c, bw, bh) }

    // A few gulls gliding far off: [x, y, speed, phase, size]
    private val gulls = Array(3) { floatArrayOf(rnd.next(), 0.05f + 0.07f * rnd.next(), 0.012f + 0.01f * rnd.next(), rnd.next() * 6.28f, 0.7f + 0.5f * rnd.next()) }

    init {
        // Start with a sea already in motion rather than an empty one.
        for (p in floatArrayOf(0.15f, 0.45f, 0.78f)) {
            waves += Wave(0.35f + 0.2f * rnd.next(), rnd.next() * 6.28f, 0.16f).also { it.p = p }
        }
        spawnIn = 1.5f
    }

    private fun paintSky(c: Canvas, bw: Int, bh: Int) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            var col = if (v < 0.55f) mixRgb(0xFF0B1026.toInt(), 0xFF2E2A57.toInt(), v / 0.55f)
            else mixRgb(0xFF2E2A57.toInt(), 0xFFE39A7B.toInt(), (v - 0.55f) / 0.45f)
            // Faint stars high up where the sky is still dark.
            if (v < 0.5f && cellRand(i, j, 91) > 0.993f) col = mixRgb(col, 0xFFFFFFFF.toInt(), (0.5f - v) * 1.6f * cellRand(j, i, 3))
            // Long, thin evening clouds, lit pink and gold from below by the low sun.
            val warp = Noise.fbm(u * 2f, v * 3f, 41, 3)
            val n = Noise.fbm(u * 2.6f + warp * 0.8f, v * 11f, 17, 5)
            val band = smooth(0.18f, 0.4f, v) * (1f - smooth(0.82f, 0.97f, v))
            val dens = smooth(0.5f, 0.72f, n) * band
            if (dens > 0f) {
                val toSun = 1f - (abs(u - 0.5f) * 1.6f).coerceAtMost(1f)
                val under = Noise.fbm(u * 5f, v * 18f + 3f, 77, 3)
                val lit = (v * 0.8f + toSun * 0.35f + (under - 0.5f) * 0.5f).coerceIn(0f, 1f)
                val cloud = mixRgb(0xFF2A2547.toInt(), if (lit > 0.6f) 0xFFFFC79A.toInt() else 0xFFC0708A.toInt(), lit)
                col = mixRgb(col, cloud, dens * 0.85f)
            }
            col
        }, 0f, 0f, null)
    }

    private fun paintSea(c: Canvas, bw: Int, bh: Int) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            val d = v.pow(0.6f)
            var col = if (v < 0.22f) mixRgb(0xFF443F6E.toInt(), 0xFF1D4B6C.toInt(), v / 0.22f)
            else mixRgb(0xFF1D4B6C.toInt(), 0xFF1C8A8C.toInt(), (v - 0.22f) / 0.78f)
            // Swell: horizontal ripples, squashed with distance, lighter on the faces toward the sky.
            val rip = Noise.fbm(u * (6f + 10f * (1f - d)), v * (60f - 35f * d), 5, 4)
            col = mixRgb(col, if (rip > 0.5f) 0xFF5AA7B3.toInt() else 0xFF0B2A44.toInt(), abs(rip - 0.5f) * (0.5f + 0.3f * d))
            // The sky's colour mirrored near the horizon.
            col = mixRgb(col, 0xFFB57A86.toInt(), (1f - smooth(0f, 0.25f, v)) * 0.35f * (1f - abs(u - 0.5f)))
            col
        }, 0f, 0f, null)
    }

    private fun paintSand(c: Canvas, bw: Int, bh: Int) {
        c.drawBitmap(paintBitmap(bw, bh) { i, j ->
            val u = i / bw.toFloat()
            val v = j / bh.toFloat()
            var col = if (v < 0.12f) mixRgb(0xFFAE8A62.toInt(), 0xFFD3B489.toInt(), v / 0.12f)
            else mixRgb(0xFFD3B489.toInt(), 0xFFE9D5B0.toInt(), (v - 0.12f) / 0.88f)
            // Wind ripples in the dry sand, finer in the distance.
            val warp = Noise.fbm(u * 3f, v * 3f, 8, 3)
            val r = sin((v * (30f + 40f * v) + warp * 4f + u * 1.5f) * 6.28f)
            col = mixRgb(col, if (r > 0f) 0xFFF3E4C6.toInt() else 0xFF9C7D58.toInt(), abs(r) * 0.12f * smooth(0.15f, 0.5f, v))
            // Grain: light and dark specks, and soft blotches of darker sand.
            val g = cellRand(i, j, 13)
            if (g > 0.9f) col = mixRgb(col, 0xFFFFF4DE.toInt(), (g - 0.9f) * 4f)
            else if (g < 0.1f) col = mixRgb(col, 0xFF7D6043.toInt(), (0.1f - g) * 3f)
            col = mixRgb(col, 0xFF8E7152.toInt(), smooth(0.55f, 0.8f, Noise.fbm(u * 4f, v * 6f, 29, 4)) * 0.25f)
            // A few pebbles and shell fragments.
            val pi = (u * 26).toInt()
            val pj = (v * 9).toInt()
            if (cellRand(pi, pj, 61) > 0.93f) {
                val cx = (pi + 0.5f) / 26f
                val cy = (pj + 0.5f) / 9f
                val rr = 0.0025f + 0.004f * v
                val dx = (u - cx + (cellRand(pj, pi, 4) - 0.5f) * 0.02f) / (rr * 1.9f)
                val dy = (v - cy) * bh / bw / rr
                val q = dx * dx + dy * dy
                if (q < 1f) {
                    val shell = cellRand(pj, pi, 2) > 0.5f
                    val base = if (shell) 0xFFEFE2CF.toInt() else 0xFF8A7B6A.toInt()
                    val rim = smooth(0.4f, 1f, q)
                    val lit = mixRgb(base, 0xFFFFFFFF.toInt(), (1f - q) * (if (dy < 0) 0.25f else 0f))
                    col = mixRgb(lit, col, rim * 0.6f)
                } else if (q < 1.6f && (v - cy) > 0) col = mixRgb(col, 0xFF7A5E40.toInt(), 0.25f * (1.6f - q))
            }
            col
        }, 0f, 0f, null)
    }

    private fun seaY(p: Float) = HZ + (SH - HZ) * p.pow(1.7f)
    private fun persp(p: Float) = 0.18f + 0.82f * p.pow(1.4f)
    private fun reach(w: Wave) = 0.16f + 0.38f * w.amp

    /** Vertical offset of a crest at x (normalized), negative = higher on screen. */
    private fun crest(w: Wave, x: Float, f: AudioFrame): Float {
        val wob = 0.010f * sin(x * 7.5f + w.phase + time * 0.5f) +
            0.005f * sin(x * 19f - w.phase * 1.7f - time * 0.8f)
        val spec = f.band(abs(x - 0.5f) * 2f) * 0.024f * (0.4f + w.amp)
        return (wob - spec) * persp(w.p)
    }

    private fun edgeWobble(x: Float, phase: Float) =
        0.010f * sin(x * 9f + phase) + 0.006f * sin(x * 23f - phase * 1.3f) + 0.003f * sin(x * 51f + phase * 2f)

    private fun runFraction(s: Float): Float = if (s < RUN_UP) {
        val u = 1f - s / RUN_UP
        1f - u * u * u
    } else {
        val u = (s - RUN_UP) / (1f - RUN_UP)
        1f - u * u
    }

    private fun spawnSpray(x: Float, y: Float, scale: Float, burst: Float) {
        val i = cursor
        cursor = (cursor + 1) % maxSpray
        sx[i] = x
        sy[i] = y
        svx[i] = (rnd.next() - 0.5f) * 0.05f
        svy[i] = -(0.03f + 0.09f * rnd.next()) * scale * (1f + burst)
        life[i] = 0.5f + 0.7f * rnd.next()
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        time = t
        for (g in gulls) {
            g[0] += g[2] * dt
            if (g[0] > 1.1f) { g[0] = -0.1f; g[1] = 0.04f + 0.08f * rnd.next() }
        }
        sinceSpawn += dt
        spawnIn -= dt
        val surge = max(f.bass, f.bassHit)
        if (spawnIn <= 0f || (f.bassHit > 0.3f && sinceSpawn > 1.1f)) {
            val amp = (0.3f + 0.7f * surge).coerceAtMost(1f)
            waves += Wave(amp, rnd.next() * 6.28f, 0.15f + 0.05f * amp)
            sinceSpawn = 0f
            spawnIn = 2.4f + rnd.next() * 1.2f
        }

        var i = waves.size - 1
        while (i >= 0) {
            val w = waves[i]
            if (w.swash < 0f) {
                w.p += w.speed * dt * (0.8f + 0.4f * f.energy)
                // Spray off the lip as the wave steepens near the shore.
                if (w.p > 0.5f) {
                    var expect = dt * (6f + 70f * f.treble + 140f * f.trebleHit) * w.amp * w.p
                    while (expect > 0f) {
                        if (rnd.next() < expect) {
                            val x = rnd.next()
                            spawnSpray(x, seaY(w.p) + crest(w, x, f), persp(w.p), 0f)
                        }
                        expect -= 1f
                    }
                }
                if (w.p >= 1f) {
                    w.p = 1f
                    w.swash = 0f
                    repeat((20 + 40 * w.amp).toInt()) { spawnSpray(rnd.next(), SH, 1f, w.amp) }
                }
            } else {
                w.swash += dt / 3.2f
                if (!w.wetDone && w.swash >= RUN_UP) {
                    wet += floatArrayOf(reach(w), 0f, w.phase)
                    w.wetDone = true
                }
                if (w.swash >= 1f) waves.removeAt(i)
            }
            i--
        }

        val it = wet.iterator()
        while (it.hasNext()) {
            val m = it.next()
            m[1] += dt
            if (m[1] > WET_LIFE) it.remove()
        }

        for (k in 0 until maxSpray) {
            if (life[k] <= 0f) continue
            svy[k] += 0.22f * dt
            sx[k] += svx[k] * dt
            sy[k] += svy[k] * dt
            life[k] -= dt
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        val w = size.width
        val h = size.height
        val hz = HZ * h
        val sh = SH * h

        // Sky and a sun half set on the horizon.
        val sky = skyArt.get(w, hz)
        if (sky != null) drawBitmapRect(sky, 0f, 0f, w, hz + 1f) else drawRect(Color(0xFF2E2A57), size = Size(w, hz))
        val sunR = w * 0.07f * (1f + 0.06f * f.bass)
        val sun = Offset(w * 0.5f, hz + sunR * 0.3f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0x66FFC89A), Color(0x22FF9A70), Color.Transparent), center = sun, radius = sunR * 6f),
            radius = sunR * 6f, center = sun, blendMode = BlendMode.Plus,
        )
        // The sun's disc, flattened and reddened a little by the thick air at the horizon.
        drawOval(
            Brush.verticalGradient(listOf(Color(0xFFFFE8C4), Color(0xFFFFB77E)), startY = sun.y - sunR, endY = sun.y + sunR),
            topLeft = Offset(sun.x - sunR, sun.y - sunR * 0.92f), size = Size(sunR * 2f, sunR * 1.84f),
        )

        // Gulls: two curved wings, flapping now and then, gliding the rest of the time.
        for (g in gulls) {
            val gx = g[0] * w
            val gy = g[1] * h
            val s = w * 0.012f * g[4]
            val flap = sin(t * 5f + g[3]) * (0.5f + 0.5f * sin(t * 0.4f + g[3]))
            val tipY = gy - s * 0.5f * flap
            val bird = Path().apply {
                moveTo(gx - s * 2f, tipY)
                quadraticBezierTo(gx - s, gy - s * (0.9f + flap * 0.4f), gx, gy)
                quadraticBezierTo(gx + s, gy - s * (0.9f + flap * 0.4f), gx + s * 2f, tipY)
            }
            drawPath(bird, Color(0xCC1A1428), style = Stroke(width = s * 0.32f, cap = StrokeCap.Round))
        }

        // Sea (also hides the lower half of the sun).
        val sea = seaArt.get(w, sh - hz)
        if (sea != null) drawBitmapRect(sea, 0f, hz, w, sh + 1f)
        else drawRect(Color(0xFF1D4B6C), topLeft = Offset(0f, hz), size = Size(w, sh - hz))
        // The sun's path on the water: a warm column that widens toward the viewer.
        // Drawn as thin strips with soft sides, so it fades into the water instead of having edges.
        val strips = 28
        for (k in 0 until strips) {
            val a = k / strips.toFloat()
            val b = (k + 1) / strips.toFloat()
            val y0 = hz + (sh - hz) * a
            val y1 = hz + (sh - hz) * b
            val half = w * (0.03f + 0.16f * a) * (1f + 0.15f * sin(t * 0.7f + k))
            val alpha = 0.30f * (1f - 0.75f * a)
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color(0x00FFC08A), Color(0xFFFFC08A).copy(alpha = alpha), Color(0x00FFC08A)),
                    startX = w * 0.5f - half, endX = w * 0.5f + half,
                ),
                topLeft = Offset(w * 0.5f - half, y0), size = Size(half * 2f, y1 - y0 + 1f), blendMode = BlendMode.Plus,
            )
        }
        // Haze sitting on the horizon.
        drawRect(
            Brush.verticalGradient(listOf(Color(0x00E39A7B), Color(0x55E7A98A), Color(0x00E39A7B)), startY = hz - h * 0.012f, endY = hz + h * 0.014f),
            topLeft = Offset(0f, hz - h * 0.012f), size = Size(w, h * 0.026f),
        )

        // Sun glitter: short flickering dashes in a column that widens toward the viewer.
        for (k in 0 until 44) {
            val d = k / 43f
            val y = seaY(d * 0.85f) * h
            val flick = 0.5f + 0.5f * sin(t * (3f + k % 5) + k * 1.7f)
            val jitter = sin(k * 12.9898f + floor(t * 3f + k * 0.37f) * 78.233f)
            val x = w * 0.5f + jitter * (0.015f + 0.09f * d) * w
            val len = w * (0.006f + 0.02f * d) * (0.5f + flick)
            val a = (0.12f + 0.5f * flick) * (1f - d * 0.8f) * (0.55f + 0.45f * f.treble + 0.3f * f.trebleHit)
            drawLine(
                Color(0xFFFFDDB5).copy(alpha = a.coerceIn(0f, 1f)),
                Offset(x - len, y), Offset(x + len, y),
                strokeWidth = 1f + 2.2f * d, cap = StrokeCap.Round,
            )
        }

        // Waves at sea, farthest first.
        val atSea = waves.filter { it.swash < 0f }.sortedBy { it.p }
        val steps = 56
        for (wave in atSea) {
            val k = persp(wave.p)
            val baseY = seaY(wave.p) * h
            val xs = FloatArray(steps) { it / (steps - 1f) }
            val ys = FloatArray(steps) { (seaY(wave.p) + crest(wave, xs[it], f)) * h }
            val faceH = (0.012f + 0.038f * wave.amp) * k * h
            val backH = (0.008f + 0.02f * wave.amp) * k * h

            val back = Path().apply {
                moveTo(0f, ys[0])
                for (j in 1 until steps) lineTo(xs[j] * w, ys[j])
                for (j in steps - 1 downTo 0) lineTo(xs[j] * w, ys[j] - backH)
                close()
            }
            drawPath(back, Color(0xFF0D3149).copy(alpha = 0.30f * k + 0.05f))

            val face = Path().apply {
                moveTo(0f, ys[0])
                for (j in 1 until steps) lineTo(xs[j] * w, ys[j])
                for (j in steps - 1 downTo 0) lineTo(xs[j] * w, ys[j] + faceH)
                close()
            }
            drawPath(
                face,
                Brush.verticalGradient(
                    listOf(Color(0xFF86E8DA).copy(alpha = 0.10f + 0.5f * k), Color(0x001C8A8C)),
                    startY = baseY - 0.02f * h, endY = baseY + faceH,
                ),
            )

            val lip = Path().apply {
                moveTo(0f, ys[0])
                for (j in 1 until steps) lineTo(xs[j] * w, ys[j])
            }
            val foamW = h * 0.004f * k * (0.4f + wave.amp) + 1f
            drawPath(lip, Color.White.copy(alpha = 0.25f + 0.55f * k), style = Stroke(width = foamW, cap = StrokeCap.Round))
            if (wave.p > 0.78f) {
                // Breaking: the lip spills into a band of white water.
                val b = (wave.p - 0.78f) / 0.22f
                val spill = Path().apply { addPath(lip, Offset(0f, faceH * 0.45f)) }
                drawPath(spill, Color.White.copy(alpha = 0.40f * b), style = Stroke(width = foamW * (1f + 4f * b)))
            }
        }

        // Sand.
        val sand = sandArt.get(w, h - sh)
        if (sand != null) drawBitmapRect(sand, 0f, sh, w, h)
        else drawRect(Color(0xFFD3B489), topLeft = Offset(0f, sh), size = Size(w, h - sh))

        // Wet sand left by earlier waves, drying out.
        val edgeSteps = 48
        for (m in wet) {
            val a = 0.30f * (1f - m[1] / WET_LIFE)
            val path = Path().apply {
                moveTo(0f, sh)
                for (j in 0 until edgeSteps) {
                    val x = j / (edgeSteps - 1f)
                    lineTo(x * w, (SH + m[0] * (1f - SH) + edgeWobble(x, m[2])) * h)
                }
                lineTo(w, sh)
                close()
            }
            drawPath(path, Color(0xFF6E5236).copy(alpha = a))
            drawPath(
                path,
                Brush.horizontalGradient(listOf(Color(0x00FFC08A), Color(0xFFFFC08A).copy(alpha = a * 0.5f), Color(0x00FFC08A)), startX = w * 0.3f, endX = w * 0.7f),
                blendMode = BlendMode.Plus,
            )
        }

        // Where the sea meets the sand.
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF1C8A8C), Color(0xFF6FD0C8).copy(alpha = 0.6f), Color.Transparent),
                startY = sh - h * 0.006f, endY = sh + h * 0.012f,
            ),
            topLeft = Offset(0f, sh - h * 0.006f), size = Size(w, h * 0.018f),
        )

        // Swash: a thin sheet of water running up the beach and sliding back.
        for (wave in waves) {
            if (wave.swash < 0f) continue
            val s = wave.swash
            val r = runFraction(s) * reach(wave)
            val fade = if (s < RUN_UP) 1f else 1f - (s - RUN_UP) / (1f - RUN_UP)
            val edgeY = FloatArray(edgeSteps) { j ->
                val x = j / (edgeSteps - 1f)
                (SH + r * (1f - SH) + edgeWobble(x, wave.phase) * (0.4f + r * 3f)) * h
            }
            val sheet = Path().apply {
                moveTo(0f, sh - 2f)
                for (j in 0 until edgeSteps) lineTo(j / (edgeSteps - 1f) * w, edgeY[j])
                lineTo(w, sh - 2f)
                close()
            }
            val bottom = sh + r * (1f - SH) * h + 1f
            drawPath(
                sheet,
                Brush.verticalGradient(
                    listOf(Color(0xFF4CC1BA).copy(alpha = 0.6f * fade), Color(0xFFC8F5EE).copy(alpha = 0.3f * fade)),
                    startY = sh, endY = max(bottom, sh + 2f),
                ),
            )
            val edge = Path().apply {
                moveTo(0f, edgeY[0])
                for (j in 1 until edgeSteps) lineTo(j / (edgeSteps - 1f) * w, edgeY[j])
            }
            drawPath(edge, Color.White.copy(alpha = 0.85f * fade), style = Stroke(width = 2f + 3f * wave.amp))
            val lace = Path().apply { addPath(edge, Offset(0f, -h * 0.012f)) }
            drawPath(
                lace,
                Color.White.copy(alpha = 0.45f * fade),
                style = Stroke(
                    width = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f, 3f, 9f), phase = s * 40f),
                ),
            )
        }

        // Foam: clusters of bubbles left along each swash edge.
        for (wave in waves) {
            if (wave.swash < 0f) continue
            val s = wave.swash
            val r = runFraction(s) * reach(wave)
            val fade = if (s < RUN_UP) 1f else 1f - (s - RUN_UP) / (1f - RUN_UP)
            for (b in 0 until 220) {
                val x = cellRand(b, 7, (wave.phase * 100).toInt())
                val back = cellRand(b, 3, 11).let { it * it } * 0.045f
                val y = (SH + (r - back).coerceAtLeast(0f) * (1f - SH) + edgeWobble(x, wave.phase) * (0.4f + r * 3f)) * h
                val rad = h * (0.0007f + 0.0016f * cellRand(b, 5, 9))
                drawCircle(Color.White.copy(alpha = 0.6f * fade * (1f - back * 16f).coerceAtLeast(0.15f)), radius = rad, center = Offset(x * w, y))
            }
        }

        // Spray.
        val dot = h * 0.0035f + 0.6f
        for (k in 0 until maxSpray) {
            if (life[k] <= 0f) continue
            drawCircle(
                Color.White.copy(alpha = (life[k] * 0.9f).coerceAtMost(0.85f)),
                radius = dot, center = Offset(sx[k] * w, sy[k] * h),
            )
        }
    }

    private companion object {
        const val HZ = 0.17f       // horizon, fraction of height
        const val SH = 0.72f       // shoreline
        const val RUN_UP = 0.38f   // share of the swash spent running up the beach
        const val WET_LIFE = 5f
    }
}
