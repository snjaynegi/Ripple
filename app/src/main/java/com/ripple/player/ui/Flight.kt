package com.ripple.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ripple.player.data.AudioItem
import com.ripple.player.data.Bloom
import kotlin.math.roundToInt

/** A song's cover on its way from the list into the dock. [from] is in root coordinates. */
class Flight(val song: AudioItem, val bloom: Bloom?, val from: Rect)

/**
 * Where the dock is on screen, shared by the moves that start or end there: a tapped song's cover
 * flying into the dock, and the dock growing into Now Playing. All rects are in root coordinates.
 */
@Stable
class DockAnchors {
    /** The dock's pill. */
    var dock by mutableStateOf<Rect?>(null)

    /** The song icon inside the dock. */
    var icon by mutableStateOf<Rect?>(null)

    /** The cover in the air, if any. */
    var flight by mutableStateOf<Flight?>(null)

    /** Counts landings, so the dock can flash each time a cover arrives. */
    var landings by mutableIntStateOf(0)
}

// Horizontal and vertical eases differ, so the cover travels on a gentle curve rather than a line.
private val FlyX = CubicBezierEasing(0.3f, 0.7f, 0.4f, 1f)
private val FlyY = CubicBezierEasing(0.6f, 0f, 0.9f, 0.6f)
private const val FlightMillis = 620

/** Draws the cover in flight on top of everything in the home screen. */
@Composable
internal fun FlightLayer(anchors: DockAnchors) {
    val flight = anchors.flight ?: return
    val t = remember(flight) { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(flight) {
        t.animateTo(1f, tween(FlightMillis, easing = LinearEasing))
        anchors.landings++
        if (anchors.flight === flight) anchors.flight = null
    }

    val density = LocalDensity.current
    val from = flight.from
    // Read the target every frame: the dock may still be appearing or sliding to the song page.
    val to = anchors.icon ?: from
    val p = t.value
    val x = from.left + (to.left - from.left) * FlyX.transform(p)
    val y = from.top + (to.top - from.top) * FlyY.transform(p)
    val side = from.width + (to.width - from.width) * p
    val sideDp = with(density) { side.toDp() }

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(
            Modifier
                .offset { IntOffset((x - origin.x).roundToInt(), (y - origin.y).roundToInt()) }
                .size(sideDp)
                .shadow(10.dp * (1 - p * 0.5f), RoundedCornerShape(sideDp * (0.27f + 0.23f * p)))
                .clip(RoundedCornerShape(sideDp * (0.27f + 0.23f * p)))
        ) {
            SongBloom(flight.bloom, flight.song.artworkUri, playing = false, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * The outline of Now Playing while it opens: the dock's rounded pill at [progress] 0, growing to
 * the full screen at 1. Without a known dock it grows from a strip along the bottom.
 */
internal class GrowFromDockShape(
    private val dock: Rect?,
    private val origin: Offset,
    private val progress: Float,
    private val dockRadius: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val full = Rect(0f, 0f, size.width, size.height)
        val start = dock?.translate(-origin.x, -origin.y)
            ?: Rect(0f, size.height * 0.88f, size.width, size.height)
        val r = lerp(start, full, progress)
        return Outline.Rounded(RoundRect(r, CornerRadius(dockRadius * (1 - progress))))
    }
}
