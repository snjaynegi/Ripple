package com.ripple.player.ui.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas
import java.util.concurrent.Executors
import kotlin.math.floor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/** Shared helpers for painting scene textures and backdrops. */

internal fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

internal fun withAlpha(c: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24) or (c and 0xFFFFFF)

/** Mixes two colours, [k] 0 = a, 1 = b. */
internal fun mixRgb(a: Int, b: Int, k: Float): Int {
    val q = k.coerceIn(0f, 1f)
    fun ch(s: Int) = (((a shr s) and 255) + (((b shr s) and 255) - ((a shr s) and 255)) * q).toInt()
    return rgb(ch(16), ch(8), ch(0))
}

/** Smooth value noise. */
internal object Noise {
    private fun hash(i: Int, j: Int, seed: Int): Float {
        var n = i * 374761393 + j * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }

    fun value(x: Float, y: Float, seed: Int): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val xf = x - xi
        val yf = y - yi
        val u = xf * xf * (3 - 2 * xf)
        val v = yf * yf * (3 - 2 * yf)
        val a = hash(xi, yi, seed)
        val b = hash(xi + 1, yi, seed)
        val c = hash(xi, yi + 1, seed)
        val d = hash(xi + 1, yi + 1, seed)
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
    }

    fun fbm(x: Float, y: Float, seed: Int, octaves: Int): Float {
        var s = 0f
        var amp = 0.5f
        var f = 1f
        var norm = 0f
        for (o in 0 until octaves) {
            s += amp * value(x * f, y * f, seed + o * 17)
            norm += amp
            amp *= 0.5f
            f *= 2.03f
        }
        return s / norm
    }
}

/** Paints a bitmap pixel by pixel. */
internal fun paintBitmap(w: Int, h: Int, fn: (Int, Int) -> Int): Bitmap {
    val px = IntArray(w * h)
    for (j in 0 until h) for (i in 0 until w) px[j * w + i] = fn(i, j)
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

private val bitmapPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
private val bitmapDst = android.graphics.RectF()

/** Draws a painted bitmap stretched over a rectangle, with smoothing. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBitmapRect(
    b: Bitmap, left: Float, top: Float, right: Float, bottom: Float, alpha: Float = 1f,
) {
    drawIntoCanvas { c ->
        bitmapPaint.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        bitmapDst.set(left, top, right, bottom)
        c.nativeCanvas.drawBitmap(b, null, bitmapDst, bitmapPaint)
    }
}

internal fun smooth(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** Repeatable 0..1 random number for a grid cell, for scattering stars, pebbles and the like. */
internal fun cellRand(i: Int, j: Int, seed: Int): Float = Noise.value(i.toFloat(), j.toFloat(), seed)

/** One background thread for painting textures, so frames never wait on them. */
internal object ArtWorker {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "scene-art").apply { isDaemon = true } }
    fun run(job: () -> Unit) = executor.execute(job)
}

/**
 * A static picture (sky, hills, sand...) drawn once per size on [ArtWorker] and reused every frame.
 * While a new size is being painted the last picture is returned, so there is no blank frame.
 */
internal class Backdrop(private val scale: Float = 0.5f, private val paint: (Canvas, Int, Int) -> Unit) {
    @Volatile private var ready: Bitmap? = null
    @Volatile private var readyKey = 0L
    @Volatile private var pendingKey = 0L

    fun get(w: Float, h: Float): Bitmap? {
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        val key = (bw.toLong() shl 32) or bh.toLong()
        if (readyKey != key && pendingKey != key) {
            pendingKey = key
            ArtWorker.run {
                val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                paint(Canvas(b), bw, bh)
                ready = b
                readyKey = key
            }
        }
        return ready
    }
}
