package com.ripple.player.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntSize
import com.ripple.player.audio.AudioFrame
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A moonlit pond seen from above, simulated as a real 2-D wave equation, so ripples spread,
 * reflect off the banks and interfere. Kicks are heavy drops near the middle, snares medium
 * drops, hi-hats a scatter of small ones, and the treble level sets a steady drizzle. The
 * surface is lit from one side and the moon's reflection is bent by the slope of the water.
 * A few leaves ride the swell.
 */
class RainfallScene(private val gridWidth: Int) : Scene {
    private var gw = gridWidth
    private var gh = gridWidth
    private var cur = FloatArray(gw * gh)
    private var prev = FloatArray(gw * gh)
    private var pixels = IntArray(gw * gh)
    private var bitmap: Bitmap = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
    private var image: ImageBitmap = bitmap.asImageBitmap()

    /** Height / width of the canvas; the grid follows it so ripples stay round. */
    private var aspect = 1f
    private val rnd = FastRandom(5)

    private val maxSplash = 90
    private val spX = FloatArray(maxSplash)
    private val spY = FloatArray(maxSplash)
    private val spVx = FloatArray(maxSplash)
    private val spVy = FloatArray(maxSplash)
    private val spLife = FloatArray(maxSplash)
    private var spCursor = 0

    private val leafX = floatArrayOf(0.22f, 0.74f, 0.58f)
    private val leafY = floatArrayOf(0.70f, 0.58f, 0.86f)
    private val leafVx = FloatArray(3)
    private val leafVy = FloatArray(3)
    private val leafAngle = floatArrayOf(20f, 140f, 260f)
    private val leafSize = floatArrayOf(1f, 0.8f, 0.65f)

    /** What the water mirrors: night sky, clouds, the moon and overhanging branches. */
    private var env = IntArray(0)
    private var envW = 0
    private var envH = 0
    private val hits = ArrayList<FloatArray>() // [x, y, age, size] bright crowns where drops land

    private fun ensureGrid() {
        val want = (gridWidth * aspect).roundToInt().coerceIn(24, gridWidth * 3)
        if (want == gh) return
        gh = want
        cur = FloatArray(gw * gh)
        prev = FloatArray(gw * gh)
        pixels = IntArray(gw * gh)
        bitmap = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
        image = bitmap.asImageBitmap()
    }

    /** A drop at (cx, cy), both 0..1, with a cosine-shaped dent [radius] cells wide. */
    private fun buildEnv() {
        if (envW == gw && envH == gh) return
        envW = gw
        envH = gh
        env = IntArray(gw * gh) { i ->
            val u = (i % gw) / gw.toFloat()
            val v = (i / gw) / gw.toFloat()          // square units, so the moon stays round
            val vv = (i / gw) / gh.toFloat()
            var col = mixRgb(rgb(6, 15, 30), rgb(12, 30, 50), vv)
            val mx = u - 0.68f
            val my = v - 0.2f * gh / gw
            val d = sqrt(mx * mx + my * my)
            // Thin clouds, brightest near the moon.
            val cl = smooth(0.45f, 0.8f, Noise.fbm(u * 3f, v * 4f, 9, 5))
            col = mixRgb(col, rgb(70, 86, 104), cl * (0.25f + 0.5f * exp(-d * 6f)))
            // Moonglow and the moon itself, with faint grey seas on its face.
            col = mixRgb(col, rgb(150, 165, 175), exp(-d * 9f) * 0.55f)
            val disc = smooth(0.06f, 0.045f, d)
            if (disc > 0f) {
                val seas = smooth(0.5f, 0.65f, Noise.fbm(mx * 40f, my * 40f, 4, 3))
                col = mixRgb(col, mixRgb(rgb(240, 238, 222), rgb(190, 192, 185), seas * 0.6f), disc)
            }
            // The dark bank and reeds mirrored along the far edge.
            col = mixRgb(col, rgb(3, 8, 10), smooth(0.1f, 0.0f, v - 0.05f * Noise.fbm(u * 6f, 0.3f, 21, 3)) * 0.85f)
            col
        }
    }

    private fun drop(cx: Float, cy: Float, radius: Float, strength: Float) {
        val gx = cx * (gw - 1)
        val gy = cy * (gh - 1)
        val r = ceil(radius).toInt()
        for (y in max(1, (gy - r).toInt())..min(gh - 2, (gy + r).toInt())) {
            for (x in max(1, (gx - r).toInt())..min(gw - 2, (gx + r).toInt())) {
                val dx = x - gx
                val dy = y - gy
                val d = sqrt(dx * dx + dy * dy)
                if (d < radius) cur[y * gw + x] -= strength * (0.5f + 0.5f * cos(PI.toFloat() * d / radius))
            }
        }
    }

    private fun splash(cx: Float, cy: Float, n: Int, power: Float) {
        repeat(n) {
            val i = spCursor
            spCursor = (spCursor + 1) % maxSplash
            val a = rnd.next() * 6.283f
            val sp = (0.04f + 0.08f * rnd.next()) * power
            spX[i] = cx
            spY[i] = cy
            spVx[i] = cos(a) * sp
            spVy[i] = kotlin.math.sin(a) * sp * 0.6f - 0.12f * power
            spLife[i] = 0.35f + 0.35f * rnd.next()
        }
    }

    private fun step() {
        val c = cur
        val p = prev
        for (y in 1 until gh - 1) {
            val row = y * gw
            for (x in 1 until gw - 1) {
                val i = row + x
                p[i] = ((c[i - 1] + c[i + 1] + c[i - gw] + c[i + gw]) * 0.5f - p[i]) * DAMPING
            }
        }
        cur = p
        prev = c
    }

    override fun update(f: AudioFrame, dt: Float, t: Float) {
        ensureGrid()
        if (f.bassHit > 0f) {
            val x = 0.3f + 0.4f * rnd.next()
            val y = 0.3f + 0.4f * rnd.next()
            drop(x, y, 4.5f, 1.5f + 5f * f.bassHit)
            splash(x, y, (8 + 14 * f.bassHit).toInt(), 0.6f + f.bassHit)
            hits += floatArrayOf(x, y, 0f, 1f)
        }
        if (f.midHit > 0f) {
            val x = rnd.next()
            val y = rnd.next()
            drop(x, y, 2.6f, 0.8f + 2.5f * f.midHit)
            hits += floatArrayOf(x, y, 0f, 0.6f)
        }
        val hi = hits.iterator()
        while (hi.hasNext()) {
            val h = hi.next()
            h[2] += dt
            if (h[2] > 0.3f) hi.remove()
        }
        if (f.trebleHit > 0f) repeat(3) { drop(rnd.next(), rnd.next(), 1.4f, 1.1f) }
        var drizzle = dt * (0.8f + 10f * f.treble)
        while (drizzle > 0f) {
            if (rnd.next() < drizzle) drop(rnd.next(), rnd.next(), 1.2f, 0.5f + 0.3f * rnd.next())
            drizzle -= 1f
        }

        // One step per 60 Hz frame keeps the ripple speed steady on faster or slower screens.
        repeat(if (dt > 1f / 45f) 2 else 1) { step() }

        for (k in 0 until maxSplash) {
            if (spLife[k] <= 0f) continue
            spVy[k] += 0.6f * dt
            spX[k] += spVx[k] * dt
            spY[k] += spVy[k] * dt
            spLife[k] -= dt
        }

        // Leaves drift down the slope of the water and are gently held near where they float.
        for (i in 0 until 3) {
            val gx = (leafX[i] * (gw - 1)).toInt().coerceIn(1, gw - 2)
            val gy = (leafY[i] * (gh - 1)).toInt().coerceIn(1, gh - 2)
            val j = gy * gw + gx
            val sx = cur[j + 1] - cur[j - 1]
            val sy = cur[j + gw] - cur[j - gw]
            leafVx[i] = (leafVx[i] - sx * 0.02f * dt * 60f) * 0.96f
            leafVy[i] = (leafVy[i] - sy * 0.02f * dt * 60f) * 0.96f
            leafX[i] = (leafX[i] + leafVx[i] * dt).coerceIn(0.08f, 0.92f)
            leafY[i] = (leafY[i] + leafVy[i] * dt).coerceIn(0.08f, 0.92f)
            leafAngle[i] += (sx - sy) * 30f * dt + 2f * dt
        }
    }

    override fun DrawScope.render(f: AudioFrame, t: Float) {
        if (size.width > 0f) aspect = size.height / size.width

        buildEnv()
        val tintG = 0.85f + 0.15f * f.brightness
        for (y in 0 until gh) {
            val row = y * gw
            val up = if (y > 0) -gw else 0
            val down = if (y < gh - 1) gw else 0
            for (x in 0 until gw) {
                val i = row + x
                val l = if (x > 0) i - 1 else i
                val r = if (x < gw - 1) i + 1 else i
                val sx = cur[r] - cur[l]
                val sy = cur[i + down] - cur[i + up]
                val light = (-sx * 0.55f - sy * 0.75f) * 60f
                val spec = light.coerceIn(-30f, 120f)
                // The reflection is shifted by the slope, as a real rippled mirror bends it.
                val ex = (x + (sx * 22f).toInt()).coerceIn(0, gw - 1)
                val ey = (y + (sy * 22f).toInt()).coerceIn(0, gh - 1)
                val e = env[ey * gw + ex]
                val red = (((e shr 16) and 255) * 0.85f + spec * 0.45f).toInt().coerceIn(0, 255)
                val green = (((e shr 8) and 255) * 0.85f + spec * 0.7f * tintG).toInt().coerceIn(0, 255)
                val blue = ((e and 255) * 0.9f + spec * 0.85f).toInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        bitmap.setPixels(pixels, 0, gw, 0, 0, gw, gh)
        drawImage(
            image,
            srcSize = IntSize(gw, gh),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.Low,
        )

        val w = size.width
        val h = size.height
        val leafBase = min(w, h) * 0.075f
        for (i in 0 until 3) {
            val c = Offset(leafX[i] * w, leafY[i] * h)
            val s = leafBase * leafSize[i]
            rotate(leafAngle[i], pivot = c) { drawLilyPad(c, s, i) }
        }
        val fl = Offset(leafX[0] * w - leafBase * 0.15f, leafY[0] * h - leafBase * 0.1f)
        drawWaterLily(fl, leafBase * 0.55f, t)

        for (hh in hits) {
            val k = hh[2] / 0.3f
            drawCircle(
                Color(0xFFE6F6FF).copy(alpha = 0.55f * (1f - k)), radius = min(w, h) * (0.008f + 0.03f * k) * hh[3],
                center = Offset(hh[0] * w, hh[1] * h), style = Stroke(width = 1.5f + 2f * (1f - k)),
            )
        }

        val dot = min(w, h) * 0.006f
        for (k in 0 until maxSplash) {
            if (spLife[k] <= 0f) continue
            drawCircle(
                Color(0xFFDDF4FF).copy(alpha = (spLife[k] * 1.6f).coerceAtMost(0.8f)),
                radius = dot, center = Offset(spX[k] * w, spY[k] * h),
            )
        }
    }

    /** A lily pad from above: round with a V cut to the centre, radial veins, a reddish rim and a wet sheen. */
    private fun DrawScope.drawLilyPad(c: Offset, s: Float, seed: Int) {
        val rect = Rect(c.x - s, c.y - s, c.x + s, c.y + s)
        val pad = Path().apply {
            moveTo(c.x, c.y)
            arcTo(rect, 10f, 340f, false)
            close()
        }
        val shadow = Path().apply { addPath(pad, Offset(s * 0.07f, s * 0.1f)) }
        drawPath(shadow, Color(0x66000000))
        drawPath(
            pad,
            Brush.radialGradient(
                listOf(Color(0xFF6B9A3E), Color(0xFF3F7230), Color(0xFF2A5424)),
                center = c, radius = s,
            ),
        )
        // Mottling: the pad is never one even green.
        for (k in 0 until 7) {
            val a = (k * 47 + seed * 31) % 360 * (PI / 180).toFloat()
            val r = s * (0.25f + 0.5f * ((k * 13 + seed * 7) % 10) / 10f)
            if (a > 0.17f && a < 6.1f) drawCircle(
                Color(0xFF7FA94A).copy(alpha = 0.18f), radius = s * 0.2f,
                center = Offset(c.x + cos(a) * r, c.y + sin(a) * r),
            )
        }
        for (k in 0 until 16) {
            val a = (12f + k * 21f) * (PI / 180).toFloat()
            if (a > 6.1f) continue
            drawLine(
                Color(0xFFA6C97A).copy(alpha = 0.28f), c,
                Offset(c.x + cos(a) * s * 0.93f, c.y + sin(a) * s * 0.93f), strokeWidth = s * 0.025f,
            )
        }
        drawPath(pad, Color(0xFF7A3A2C).copy(alpha = 0.65f), style = Stroke(width = s * 0.05f))
        drawCircle(
            Brush.radialGradient(listOf(Color(0x40FFFFFF), Color.Transparent), center = Offset(c.x - s * 0.3f, c.y - s * 0.35f), radius = s * 0.5f),
            radius = s * 0.5f, center = Offset(c.x - s * 0.3f, c.y - s * 0.35f),
        )
    }

    /** A water lily seen from above: two rings of pointed petals around a yellow heart. */
    private fun DrawScope.drawWaterLily(c: Offset, s: Float, t: Float) {
        val sway = sin(t * 0.6f) * 4f
        for (ring in 0..1) {
            val n = 8
            val len = s * (if (ring == 0) 1f else 0.72f)
            val wid = len * 0.34f
            for (k in 0 until n) {
                val ang = k * 360f / n + ring * 22.5f + sway
                rotate(ang, pivot = c) {
                    val petal = Path().apply {
                        moveTo(c.x, c.y)
                        quadraticBezierTo(c.x + len * 0.5f, c.y - wid, c.x + len, c.y)
                        quadraticBezierTo(c.x + len * 0.5f, c.y + wid, c.x, c.y)
                        close()
                    }
                    drawPath(petal, Color(0x33000000), alpha = if (ring == 0) 1f else 0f)
                    drawPath(
                        petal,
                        Brush.horizontalGradient(
                            listOf(Color(0xFFF3EEF2), Color(0xFFFBF7FA), Color(0xFFF2B5CF)),
                            startX = c.x, endX = c.x + len,
                        ),
                    )
                    drawLine(Color(0x22906070), c, Offset(c.x + len * 0.85f, c.y), strokeWidth = s * 0.02f)
                }
            }
        }
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE27A), Color(0xFFE0A520)), center = c, radius = s * 0.2f), radius = s * 0.2f, center = c)
        for (k in 0 until 12) {
            val a = k * 30f * (PI / 180).toFloat()
            drawCircle(Color(0xFFFFD447), radius = s * 0.035f, center = Offset(c.x + cos(a) * s * 0.23f, c.y + sin(a) * s * 0.23f))
        }
    }

    private companion object {
        const val DAMPING = 0.986f
    }
}
