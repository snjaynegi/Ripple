package com.ripple.player.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.ripple.player.R

/**
 * Loads artwork for the notification, lock screen and connected devices through [inner], and
 * gives Ripple's own cover instead whenever a song has no album art (or it fails to load).
 */
@UnstableApi
class FallbackBitmapLoader(context: Context, private val inner: BitmapLoader) : BitmapLoader {
    private val appContext = context.applicationContext

    private val cover: Bitmap by lazy { drawCover(appContext, 512) }

    override fun supportsMimeType(mimeType: String): Boolean = inner.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = orCover(inner.decodeBitmap(data))

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = orCover(inner.loadBitmap(uri))

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap> =
        inner.loadBitmapFromMetadata(metadata)?.let(::orCover) ?: Futures.immediateFuture(cover)

    private fun orCover(future: ListenableFuture<Bitmap>): ListenableFuture<Bitmap> =
        Futures.catching(future, Throwable::class.java, { cover }, MoreExecutors.directExecutor())

    companion object {
        /** The cover art on a square of Ripple's dark violet glow, the same look as in the app. */
        fun drawCover(context: Context, size: Int): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val glow = Paint().apply {
                shader = RadialGradient(
                    size / 2f, size * 0.46f, size * 0.72f,
                    intArrayOf(0xFF2E2456.toInt(), 0xFF0B0A12.toInt()),
                    null, Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), glow)
            ContextCompat.getDrawable(context, R.drawable.no_art_cover)?.let { d ->
                val box = size * 0.84f
                val scale = minOf(box / d.intrinsicWidth, box / d.intrinsicHeight)
                val w = (d.intrinsicWidth * scale).toInt()
                val h = (d.intrinsicHeight * scale).toInt()
                val left = (size - w) / 2
                val top = (size - h) / 2
                d.setBounds(left, top, left + w, top + h)
                d.draw(canvas)
            }
            return bmp
        }
    }
}
