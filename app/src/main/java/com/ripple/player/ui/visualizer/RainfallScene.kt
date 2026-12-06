package com.ripple.player.ui.visualizer

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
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
        }
        if (f.midHit > 0f) drop(rnd.next(), rnd.next(), 2.6f, 0.8f + 2.5f * f.midHit)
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

        val moonX = gw * 0.68f
        val moonY = gh * 0.2f
        val sigX = gw * 0.045f
        val sigY = gw * 0.16f
        val tintG = 0.85f + 0.15f * f.brightness
        for (y in 0 until gh) {
            val vy = y / (gh - 1f)
            val br = 5f + 6f * vy
            val bg = 15f + 26f * vy
            val bb = 28f + 30f * vy
            val row = y * gw
            val up = if (y > 0) -gw else 0
            val down = if (y < gh - 1) gw else 0
            for (x in 0 until gw) {
                val i = row + x
                val l = if (x > 0) i - 1 else i
                val r = if (x < gw - 1) i + 1 else i
                val sx = cur[r] - cur[l]
                val sy = cur[i + down] - cur[i + up]
                val light = (-sx * 0.55f - sy * 0.75f) * 85f
                val spec = light.coerceIn(-40f, 170f)
                val mx = (x + sx * 16f - moonX) / sigX
                val my = (y + sy * 16f - moonY) / sigY
                val moon = exp(-(mx * mx + my * my)) * 230f
                val red = (br + spec * 0.55f + moon).toInt().coerceIn(0, 255)
                val green = (bg + spec * 0.85f * tintG + moon * 0.95f).toInt().coerceIn(0, 255)
                val blue = (bb + spec + moon * 0.8f).toInt().coerceIn(0, 255)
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
        val leafBase = min(w, h) * 0.07f
        for (i in 0 until 3) {
            val c = Offset(leafX[i] * w, leafY[i] * h)
            val s = leafBase * leafSize[i]
            rotate(leafAngle[i], pivot = c) {
                drawOval(Color(0x55000000), topLeft = Offset(c.x - s + 3f, c.y - s * 0.8f + 4f), size = Size(s * 2f, s * 1.6f))
                drawOval(Color(0xFF1F4A33), topLeft = Offset(c.x - s, c.y - s * 0.8f), size = Size(s * 2f, s * 1.6f))
                drawOval(Color(0xFF2E6B48), topLeft = Offset(c.x - s * 0.8f, c.y - s * 0.62f), size = Size(s * 1.6f, s * 1.24f))
                // The notch that makes it read as a lily pad.
                drawLine(Color(0xFF0B1A24), c, Offset(c.x + s, c.y), strokeWidth = s * 0.12f)
            }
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

    private companion object {
        const val DAMPING = 0.986f
    }
}
