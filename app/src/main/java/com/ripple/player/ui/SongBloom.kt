package com.ripple.player.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ripple.player.R
import com.ripple.player.data.Bloom

internal class BloomColors(val rim: Color, val centre: Color, val core: Color)

/** Ordered from bass-heavy (warm) to bright (cool): a song's colour says how it sounds. */
private val BloomPalettes = listOf(
    BloomColors(Color(0xFFFFB36B), Color(0xFF4A2418), Color(0xFFFFE7C2)),
    BloomColors(Color(0xFFFF8FB1), Color(0xFF4A1830), Color(0xFFFFD9E4)),
    BloomColors(Color(0xFF9D8CFF), Color(0xFF2A2160), Color(0xFFFFD1E0)),
    BloomColors(Color(0xFFB6F27A), Color(0xFF1E3A1A), Color(0xFFF1FFDD)),
    BloomColors(Color(0xFF7AB8FF), Color(0xFF16264D), Color(0xFFDDEBFF)),
    BloomColors(Color(0xFF3CE6D6), Color(0xFF14324A), Color(0xFFC9F7F2)),
)

internal fun Bloom.colors(): BloomColors {
    val coolness = ((0.9f - warmth) / 0.6f).coerceIn(0f, 0.999f)
    return BloomPalettes[(coolness * BloomPalettes.size).toInt()]
}

private val TileGround = Color(0xFF15131F)

/**
 * A song's icon. Real album art when the song has it; otherwise Ripple's cover illustration
 * on a soft glow tinted by how the song sounds (warm for bass-heavy, cool for bright, from
 * [bloom]), so the tiles still differ from song to song. While [playing] it gently breathes.
 */
@Composable
internal fun SongBloom(
    bloom: Bloom?,
    artwork: Any?,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val breath: State<Float>? = if (playing) {
        rememberInfiniteTransition(label = "breath").animateFloat(
            initialValue = 1f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "scale",
        )
    } else null
    val glow = bloom?.colors()?.rim?.copy(alpha = 0.32f) ?: Color(0x523A3266)

    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TileGround)
            .background(Brush.radialGradient(listOf(glow, Color.Transparent))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            NoArtCover.get(LocalContext.current),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize(0.92f)
                .graphicsLayer {
                    val s = breath?.value ?: 1f
                    scaleX = s
                    scaleY = s
                },
        )
        // Most local songs have no album art; once a lookup fails, don't retry it on every scroll.
        if (artwork != null && artwork.toString() !in NoArtCover.missing) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { NoArtCover.missing += artwork.toString() },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Ripple's cover for songs without album art, decoded once at icon size and shared by every
 * row. (painterResource would decode the full-size picture again for each row as it scrolls in.)
 */
internal object NoArtCover {
    private var bitmap: ImageBitmap? = null

    /** Artwork addresses that turned out to have no picture. */
    val missing: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    fun get(context: Context): ImageBitmap = bitmap ?: run {
        val res = context.resources
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(res, R.drawable.no_art_cover, bounds)
        // Big enough for the largest place it is shown (the 44 dp list icon) at any density.
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 192) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeResource(res, R.drawable.no_art_cover, opts).asImageBitmap().also { bitmap = it }
    }
}
