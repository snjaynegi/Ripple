package com.ripple.player.ui

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.ripple.player.data.AudioItem
import com.ripple.player.data.VideoItem
import com.ripple.player.util.Prefs
import com.ripple.player.util.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class DockPage { Song, Video }

private val DockShape = RoundedCornerShape(35.dp)

/**
 * The floating bar at the bottom of the home screen. It holds the song that is playing (or was
 * played last) and the video watched last; swipe it sideways, or tap the dots, to switch.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ResumeDock(
    vm: MusicViewModel,
    videos: List<VideoItem>,
    anchors: DockAnchors,
    onOpenNowPlaying: () -> Unit,
    onOpenVideo: (Uri, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val np = vm.nowPlaying
    val lastSong = vm.lastSong
    // Only offer a video that is still on the device.
    val lastVideo = vm.lastVideo?.takeIf { lv -> videos.any { it.uri.toString() == lv.uri } }
    val pages = buildList {
        if (np.hasItem || lastSong != null) add(DockPage.Song)
        if (lastVideo != null) add(DockPage.Video)
    }
    if (pages.isEmpty()) return

    key(pages) {
        val songFirst = np.isPlaying || lastVideo == null || vm.lastSongAt >= lastVideo.at
        val pager = rememberPagerState(
            initialPage = if (songFirst) 0 else pages.indexOf(DockPage.Video),
        ) { pages.size }
        val scope = rememberCoroutineScope()

        // Music starting while the video card shows brings the song back into view.
        LaunchedEffect(np.isPlaying) {
            if (np.isPlaying && pager.currentPage != 0) pager.animateScrollToPage(0)
        }

        Column(
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(70.dp)
                    .shadow(18.dp, DockShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(DockShape)
                    .background(Color(0xFA1C1A28))
                    .border(1.dp, Color(0xFF2E2A42), DockShape)
                    .onGloballyPositioned { anchors.dock = it.boundsInRoot() },
            ) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { i ->
                    when (pages[i]) {
                        DockPage.Song -> SongDockPage(vm, lastSong, anchors, onOpenNowPlaying)
                        DockPage.Video -> lastVideo?.let { VideoDockPage(it, onOpenVideo) }
                    }
                }
            }
            if (pages.size > 1) {
                Row(Modifier.padding(top = 2.dp)) {
                    pages.forEachIndexed { i, page ->
                        DockDot(
                            active = pager.currentPage == i,
                            color = if (page == DockPage.Song) Tide.Cyan else Tide.Violet,
                            label = if (page == DockPage.Song) "Show last song" else "Show last video",
                        ) { scope.launch { pager.animateScrollToPage(i) } }
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun DockDot(active: Boolean, color: Color, label: String, onClick: () -> Unit) {
    val width by animateDpAsState(if (active) 18.dp else 6.dp, label = "dot")
    Box(
        Modifier
            .size(32.dp, 24.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width, 6.dp)
                .clip(CircleShape)
                .background(if (active) color else Color(0xFF4A4660))
        )
    }
}

@Composable
private fun SongDockPage(
    vm: MusicViewModel,
    lastSong: AudioItem?,
    anchors: DockAnchors,
    onOpenNowPlaying: () -> Unit,
) {
    val np = vm.nowPlaying
    val live = np.hasItem
    if (!live && lastSong == null) return

    val songId = if (live) np.mediaId?.toLongOrNull() else lastSong!!.id
    val title = if (live) np.title else lastSong!!.title
    val artist = if (live) np.artist else lastSong!!.artist
    val artwork = if (live) np.artworkUri else lastSong!!.artworkUri
    val duration = if (live) np.durationMs else lastSong!!.durationMs

    var position by remember { mutableLongStateOf(if (live) 0L else vm.lastSongPositionMs) }
    if (live) {
        LaunchedEffect(vm.controller, np.mediaId, np.isPlaying) {
            while (true) {
                position = vm.controller?.currentPosition ?: 0L
                if (!np.isPlaying) break
                delay(500)
            }
        }
    }
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val playing = live && np.isPlaying

    // While a tapped song's cover is flying in, its spot here stays empty and the words wait;
    // they settle in once it lands.
    val arriving = anchors.flight != null
    val textAlpha by animateFloatAsState(
        if (arriving) 0f else 1f,
        tween(if (arriving) 120 else 450),
        label = "dockText",
    )

    Row(
        Modifier
            .fillMaxSize()
            .clickable(onClickLabel = if (live) "Open now playing" else "Resume song") {
                if (live) onOpenNowPlaying() else vm.resumeLastSong()
            }
            .pointerInput(live) {
                // Swiping up on the dock opens Now Playing too.
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = { if (live && dy < -40f) onOpenNowPlaying() },
                ) { change, amount ->
                    dy += amount
                    change.consume()
                }
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgressRing(progress, playing, anchors.landings) {
            SongBloom(
                songId?.let { vm.blooms[it] },
                artwork,
                playing = playing,
                modifier = Modifier
                    .size(32.dp)
                    .onGloballyPositioned { anchors.icon = it.boundsInRoot() }
                    .alpha(if (arriving) 0f else 1f)
                    .clip(CircleShape),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier
                .weight(1f)
                .graphicsLayer {
                    alpha = textAlpha
                    translationY = (1 - textAlpha) * 6.dp.toPx()
                }
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tide.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (live) "$artist · ${formatTime(position)} / ${formatTime(duration)}"
                else if (position >= 1_000) "Resume at ${formatTime(position)} · $artist"
                else "Last played · $artist",
                fontSize = 12.sp,
                color = Tide.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        IconButton(
            onClick = { if (live) vm.togglePlay() else vm.resumeLastSong() },
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Tide.Ink),
        ) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                tint = Tide.Ground,
            )
        }
    }
}

/**
 * A ring that fills as the song plays, with a soft pulse while it is playing. Each time
 * [landings] goes up a cyan wave spreads out from it: a tapped song has just arrived.
 */
@Composable
private fun ProgressRing(progress: Float, playing: Boolean, landings: Int, content: @Composable () -> Unit) {
    val flash = remember { Animatable(1f) }
    val seen = remember { intArrayOf(landings) }
    LaunchedEffect(landings) {
        if (landings != seen[0]) {
            seen[0] = landings
            flash.snapTo(0f)
            flash.animateTo(1f, tween(700, easing = LinearOutSlowInEasing))
        }
    }
    val pulse = if (playing) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing)),
            label = "pulse",
        )
    } else null
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.5.dp.toPx()
            val r = size.minDimension / 2 - stroke / 2
            drawCircle(Color(0xFF2E2A42), r, style = Stroke(stroke))
            drawArc(
                Tide.Cyan,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = center.copy(x = center.x - r, y = center.y - r),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            pulse?.value?.let { t ->
                drawCircle(
                    Tide.Cyan.copy(alpha = 0.8f * (1 - t)),
                    radius = 16.dp.toPx() * (0.9f + 0.45f * t),
                    style = Stroke(1.dp.toPx()),
                )
            }
            val f = flash.value
            if (f < 1f) {
                drawCircle(
                    Tide.Cyan.copy(alpha = 0.75f * (1 - f)),
                    radius = 16.dp.toPx() + 16.dp.toPx() * f,
                    style = Stroke(3.dp.toPx() * (1 - f) + 1f),
                )
            }
        }
        content()
    }
}

@Composable
private fun VideoDockPage(lv: Prefs.LastVideo, onOpenVideo: (Uri, String) -> Unit) {
    val context = LocalContext.current
    val uri = remember(lv.uri) { Uri.parse(lv.uri) }
    val progress = if (lv.durationMs > 0) (lv.positionMs.toFloat() / lv.durationMs).coerceIn(0f, 1f) else 0f
    val frame = remember(lv.uri, lv.positionMs) {
        ImageRequest.Builder(context)
            .data(uri)
            .videoFrameMillis(lv.positionMs.coerceAtLeast(1_000L))
            .size(240)
            .build()
    }
    Row(
        Modifier
            .fillMaxSize()
            .clickable(onClickLabel = "Resume video") { onOpenVideo(uri, lv.title) }
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(72.dp, 44.dp).clip(RoundedCornerShape(12.dp))) {
            Artwork(frame, Modifier.fillMaxSize(), placeholder = Icons.Rounded.Movie)
            if (lv.positionMs > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Tide.Violet))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(lv.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tide.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (lv.positionMs > 0) "Resume at ${formatTime(lv.positionMs)} · ${(progress * 100).roundToInt()}% watched"
                else "Watched · play again",
                fontSize = 12.sp,
                color = Tide.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        IconButton(
            onClick = { onOpenVideo(uri, lv.title) },
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Tide.Violet),
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume video", tint = Color(0xFF140F33))
        }
    }
}
