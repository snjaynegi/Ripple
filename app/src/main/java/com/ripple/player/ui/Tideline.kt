package com.ripple.player.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.ripple.player.data.AudioItem
import com.ripple.player.data.Bloom
import com.ripple.player.data.VideoItem
import com.ripple.player.util.formatSize
import com.ripple.player.util.formatTime
import com.ripple.player.video.VideoPlayerActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** The home screen's own palette and type, on top of the app theme. */
internal object Tide {
    val Ground = Color(0xFF0B0A12)
    val Ink = Color(0xFFECEAF4)
    val Soft = Color(0xFFB4B0C6)
    val Muted = Color(0xFF8E8AA3)
    val Dim = Color(0xFF6F6A88)
    val Line = Color(0xFF1E1C2A)
    val Cyan = Color(0xFF3CE6D6)
    val Violet = Color(0xFF9D8CFF)
    val Display = FontFamily.SansSerif
    val Mono = FontFamily.Monospace
}

enum class HomeMode { Listen, Watch }

/** Room left under the lists so the last rows can scroll clear of the resume dock. */
private val DockClearance = 128.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TidelineHome(
    vm: MusicViewModel,
    anchors: DockAnchors,
    onOpenNowPlaying: () -> Unit,
    onOpenSound: () -> Unit,
    onOpenFragments: () -> Unit,
) {
    val songs by vm.songs.collectAsStateWithLifecycle()
    val fragments by vm.fragments.collectAsStateWithLifecycle()
    val videos by vm.videos.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(HomeMode.Listen) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    LifecycleResumeEffect(Unit) {
        vm.onHomeResumed()
        onPauseOrDispose { }
    }

    if (searching) BackHandler { searching = false; query = "" }

    val q = query.trim()
    val listedSongs = remember(songs, fragments, q) {
        if (q.isEmpty()) songs
        else (songs + fragments).filter { it.title.contains(q, true) || it.artist.contains(q, true) }
    }
    val listedVideos = remember(videos, q) {
        if (q.isEmpty()) videos
        else videos.filter { it.title.contains(q, true) || it.folder.contains(q, true) }
    }

    val countLine = when {
        q.isNotEmpty() -> {
            val n = if (mode == HomeMode.Listen) listedSongs.size else listedVideos.size
            "${plural(n, "result")} in ${if (mode == HomeMode.Listen) "Listen" else "Watch"}"
        }
        searching -> "Search ${if (mode == HomeMode.Listen) "songs, voice notes and clips" else "videos and folders"}"
        mode == HomeMode.Listen -> "${plural(songs.size, "song")}  ·  ${clipCount(fragments.size)}"
        else -> "${plural(videos.size, "video")}  ·  ${plural(videos.map { it.folder }.distinct().size, "folder")}"
    }

    // The player reads the title from the file itself.
    val openVideo: (Uri, String) -> Unit = { uri, _ ->
        context.startActivity(Intent(context, VideoPlayerActivity::class.java).setData(uri))
    }

    val pull = rememberPullToRefreshState()
    if (pull.isRefreshing) {
        LaunchedEffect(Unit) {
            vm.reload()
            pull.endRefresh()
        }
    }

    val bottomPad = DockClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(Tide.Ground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TidelineHeader(
                mode = mode,
                onMode = { mode = it },
                countLine = countLine,
                searching = searching,
                query = query,
                onQuery = { query = it },
                onToggleSearch = {
                    searching = !searching
                    if (!searching) query = ""
                },
                onOpenSound = onOpenSound,
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .nestedScroll(pull.nestedScrollConnection)
            ) {
                if (vm.loading && songs.isEmpty() && fragments.isEmpty() && videos.isEmpty()) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = Tide.Cyan)
                } else {
                    val rise = with(LocalDensity.current) { 40.dp.roundToPx() }
                    AnimatedContent(
                        targetState = mode,
                        transitionSpec = {
                            // The old list clears quickly, then the new one drifts up into place.
                            (fadeIn(tween(650, delayMillis = 100, easing = SettleEasing)) +
                                slideInVertically(tween(650, delayMillis = 100, easing = SettleEasing)) { rise })
                                .togetherWith(fadeOut(tween(110)))
                        },
                        label = "mode",
                    ) { shown ->
                        if (shown == HomeMode.Listen) ListenPane(
                            songs = listedSongs,
                            clipCount = if (q.isEmpty() && !searching) fragments.size else 0,
                            blooms = vm.blooms,
                            currentId = vm.nowPlaying.mediaId,
                            isPlaying = vm.nowPlaying.isPlaying,
                            showIndex = !searching,
                            onOpenClips = onOpenFragments,
                            flyingId = anchors.flight?.song?.id,
                            onPlay = { index, from ->
                                val song = listedSongs[index]
                                if (from != Rect.Zero) anchors.flight = Flight(song, vm.blooms[song.id], from)
                                vm.playSongs(listedSongs, index)
                            },
                            bottomPadding = bottomPad,
                        ) else WatchPane(
                            videos = listedVideos,
                            progressTick = vm.progressTick,
                            progressOf = vm::videoProgress,
                            onOpen = { openVideo(it.uri, it.title) },
                            bottomPadding = bottomPad,
                        )
                    }
                }
                PullToRefreshContainer(
                    state = pull,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = Color(0xFF1C1A28),
                    contentColor = Tide.Cyan,
                )
            }
        }

        // Fades the list out under the dock.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomPad)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Tide.Ground.copy(alpha = 0.92f))))
        )
        ResumeDock(
            vm = vm,
            videos = videos,
            anchors = anchors,
            onOpenNowPlaying = onOpenNowPlaying,
            onOpenVideo = openVideo,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        FlightLayer(anchors)
    }
}

private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

private fun clipCount(n: Int) = if (n == 1) "1 voice note or clip" else "$n voice notes & clips"

/** Slow, decelerating ease: the new list drifts up and settles, no bounce. */
private val SettleEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

// ---------------------------------------------------------------- Header

@Composable
private fun TidelineHeader(
    mode: HomeMode,
    onMode: (HomeMode) -> Unit,
    countLine: String,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onOpenSound: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { RippleLockup() }
            IconButton(onClick = onToggleSearch) {
                Icon(
                    if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (searching) "Close search" else "Search",
                    tint = Tide.Soft,
                )
            }
            IconButton(onClick = onOpenSound) {
                Icon(Icons.Rounded.Tune, contentDescription = "Sound settings", tint = Tide.Soft)
            }
        }

        if (searching) {
            SearchField(query, onQuery, placeholder = if (mode == HomeMode.Listen) "Find a song" else "Find a video")
        } else {
            Row(
                Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ModeWord("Listen", mode == HomeMode.Listen, Tide.Cyan) { onMode(HomeMode.Listen) }
                ModeWord("Watch", mode == HomeMode.Watch, Tide.Violet) { onMode(HomeMode.Watch) }
            }
        }

        Text(
            countLine,
            fontFamily = Tide.Mono,
            fontSize = 12.sp,
            color = Tide.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 14.dp),
        )
        HorizontalDivider(thickness = 1.dp, color = Tide.Line)
    }
}

/** One of the two big mode words; the active one is large, bright and rides a moving wave. */
@Composable
private fun ModeWord(text: String, active: Boolean, waveColor: Color, onClick: () -> Unit) {
    val size by animateFloatAsState(if (active) 52f else 30f, label = "size")
    val color by animateColorAsState(if (active) Tide.Ink else Tide.Dim, label = "color")
    val waveAlpha by animateFloatAsState(if (active) 1f else 0f, label = "wave")
    // The word sits in a box tall enough for its biggest size, so while it grows or shrinks the
    // header keeps one height and the list below does not move.
    val slot = with(LocalDensity.current) { 64.sp.toDp() }
    Column(
        Modifier
            .width(IntrinsicSize.Max)
            .semantics { selected = active }
            // No ripple: the word itself growing is the feedback, and a ripple box looked like a smudge.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
    ) {
        Box(Modifier.height(slot), contentAlignment = Alignment.BottomStart) {
            Text(
                text,
                maxLines = 1,
                style = TextStyle(
                    fontFamily = Tide.Display,
                    fontWeight = FontWeight.Bold,
                    fontSize = size.sp,
                    lineHeight = size.sp,
                    letterSpacing = (-0.03).em,
                    color = color,
                ),
            )
        }
        // Spans the word exactly, first letter to last, and follows it as it grows or shrinks.
        Wave(waveColor, Modifier.padding(top = 6.dp).fillMaxWidth().height(10.dp).alpha(waveAlpha))
    }
}

@Composable
private fun Wave(color: Color, modifier: Modifier) {
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing)),
        label = "phase",
    )
    Canvas(modifier) {
        val mid = size.height / 2
        val amp = mid - 1.dp.toPx()
        val wavelength = 30.dp.toPx()
        val stroke = 2.dp.toPx()
        // Inset by half the stroke so the round ends line up with the word's edges.
        val start = stroke / 2
        val end = size.width - stroke / 2
        fun y(x: Float) = mid + amp * sin(x / wavelength * 2 * PI.toFloat() - phase)
        val path = Path()
        path.moveTo(start, y(start))
        var x = start
        while (x < end) {
            x = (x + 2f).coerceAtMost(end)
            path.lineTo(x, y(x))
        }
        drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val style = TextStyle(fontFamily = Tide.Display, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = Tide.Ink)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(Tide.Cyan),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 14.dp)
            .focusRequester(focus),
        decorationBox = { inner ->
            Box {
                if (query.isEmpty()) Text(placeholder, style = style.copy(color = Tide.Dim))
                inner()
            }
        },
    )
}

@Composable
private fun EmptyMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Tide.Muted, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- Listen

private fun indexLetter(title: String): Char {
    val c = title.trimStart().firstOrNull()?.uppercaseChar()
    return if (c != null && c in 'A'..'Z') c else '#'
}

@Composable
private fun ListenPane(
    songs: List<AudioItem>,
    clipCount: Int,
    blooms: Map<Long, Bloom>,
    currentId: String?,
    isPlaying: Boolean,
    showIndex: Boolean,
    onOpenClips: () -> Unit,
    flyingId: Long?,
    onPlay: (index: Int, iconBounds: Rect) -> Unit,
    bottomPadding: Dp,
) {
    if (songs.isEmpty() && clipCount == 0) return EmptyMessage(
        if (showIndex) "No songs found on this device." else "Nothing matches."
    )
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val letters = remember(songs) { songs.map { indexLetter(it.title) } }
    val firstIndex = remember(letters) {
        LinkedHashMap<Char, Int>().also { m -> letters.forEachIndexed { i, c -> m.putIfAbsent(c, i) } }
    }
    val headerItems = if (clipCount > 0) 1 else 0

    // The letter shown big in the middle while a finger is on the rail.
    var bubble by remember { mutableStateOf<Char?>(null) }
    var touching by remember { mutableStateOf(false) }
    LaunchedEffect(touching) {
        if (!touching) {
            delay(400)
            bubble = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(top = 14.dp, bottom = bottomPadding)) {
            if (clipCount > 0) item(key = "clips") { ClipsRow(clipCount, onOpenClips) }
            itemsIndexed(songs, key = { _, s -> s.id }) { i, song ->
                SongRow(
                    song = song,
                    bloom = blooms[song.id],
                    current = song.id.toString() == currentId,
                    playing = isPlaying,
                    flying = song.id == flyingId,
                    onClick = { from -> onPlay(i, from) },
                )
            }
        }
        if (showIndex && firstIndex.size > 1) {
            val visible by remember(letters) {
                derivedStateOf {
                    letters.getOrNull((listState.firstVisibleItemIndex - headerItems).coerceAtLeast(0))
                }
            }
            AlphabetRail(
                letters = firstIndex.keys.toList(),
                active = bubble ?: visible,
                onTouch = { touching = it },
                onPick = { c ->
                    bubble = c
                    scope.launch { listState.scrollToItem(firstIndex.getValue(c) + headerItems) }
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        AnimatedVisibility(
            visible = bubble != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .shadow(18.dp, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xF51C1A28))
                    .border(1.dp, Color(0xFF2E2A42), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (bubble ?: ' ').toString(),
                    fontFamily = Tide.Display,
                    fontWeight = FontWeight.Bold,
                    fontSize = 56.sp,
                    color = Tide.Cyan,
                )
            }
        }
    }
}

/** The thin A–Z strip on the right edge; press and slide along it to jump. */
@Composable
private fun AlphabetRail(
    letters: List<Char>,
    active: Char?,
    onTouch: (Boolean) -> Unit,
    onPick: (Char) -> Unit,
    modifier: Modifier,
) {
    var height by remember { mutableIntStateOf(1) }
    var last by remember { mutableStateOf<Char?>(null) }
    fun pick(y: Float) {
        val c = letters[(y / height * letters.size).toInt().coerceIn(0, letters.lastIndex)]
        if (c != last) {
            last = c
            onPick(c)
        }
    }
    Column(
        modifier
            .padding(end = 2.dp)
            .width(30.dp)
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(letters) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    last = null
                    onTouch(true)
                    pick(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        change.consume()
                        pick(change.position.y)
                    }
                    onTouch(false)
                }
            }
            .semantics { contentDescription = "Jump to letter" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        letters.forEach { c ->
            Text(
                c.toString(),
                fontFamily = Tide.Mono,
                fontSize = 10.sp,
                color = if (c == active) Tide.Cyan else Tide.Dim,
            )
        }
    }
}

@Composable
internal fun SongRow(
    song: AudioItem,
    bloom: Bloom?,
    current: Boolean,
    playing: Boolean,
    flying: Boolean = false,
    onClick: (iconBounds: Rect) -> Unit,
) {
    // Where the icon sits on screen, so a tap can send a copy of it flying into the dock.
    val icon = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick(icon[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero) }
            .padding(start = 20.dp, end = 34.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SongBloom(
            bloom,
            song.artworkUri,
            playing = current && playing,
            modifier = Modifier
                .size(44.dp)
                .onGloballyPositioned { icon[0] = it }
                .alpha(if (flying) 0.3f else 1f),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                fontSize = 15.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium,
                color = if (current) Tide.Cyan else Tide.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            if (song.hasArtistTag) {
                Text(song.artist, fontSize = 12.sp, color = Tide.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                FolderTag(song.folder ?: "unknown")
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(formatTime(song.durationMs), fontFamily = Tide.Mono, fontSize = 12.sp, color = Tide.Soft)
            Spacer(Modifier.height(6.dp))
            // Length ruler: a full bar is five minutes.
            Box(Modifier.size(44.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Tide.Line)) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth((song.durationMs / 300_000f).coerceIn(0.04f, 1f))
                        .background(bloom?.colors()?.rim ?: Tide.Dim)
                )
            }
        }
    }
}

@Composable
private fun FolderTag(folder: String) {
    Text(
        "/" + folder.lowercase().replace(' ', '-'),
        fontFamily = Tide.Mono,
        fontSize = 11.sp,
        color = Tide.Muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .border(1.dp, Color(0xFF2A2738), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun ClipsRow(count: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val dash = Color(0xFF34304A)
    Row(
        Modifier
            .padding(start = 20.dp, end = 34.dp, bottom = 16.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF12111B))
            .drawBehind {
                val w = 1.dp.toPx()
                drawRoundRect(
                    dash,
                    topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .clickable(onClickLabel = "Open voice notes and clips", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp)) {
            Box(Modifier.offset(6.dp, 0.dp).size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1E1C2A)))
            Box(Modifier.offset(3.dp, 4.dp).size(38.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF262338)))
            Box(
                Modifier.offset(0.dp, 8.dp).size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2F2B45)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Tide.Soft, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Voice notes & clips", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Tide.Ink)
            Text(
                "WhatsApp audio, recordings, clips under 30 s",
                fontSize = 12.sp,
                color = Tide.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Tide.Muted)
    }
}

/** Everything kept out of the song list, on its own screen, with the same dock as home. */
@Composable
fun FragmentsScreen(vm: MusicViewModel, anchors: DockAnchors, onOpenNowPlaying: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val fragments by vm.fragments.collectAsStateWithLifecycle()
    val videos by vm.videos.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val bottomPad = DockClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().background(Tide.Ground)) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 4.dp, end = 24.dp, top = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Tide.Ink)
            }
            Column {
                Text("Voice notes & clips", fontFamily = Tide.Display, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Tide.Ink)
                Text("WhatsApp audio, recordings, clips under 30 s and unnamed files", fontSize = 12.sp, color = Tide.Muted)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Tide.Line)
        if (fragments.isEmpty()) {
            EmptyMessage("No voice notes or clips.")
        } else {
            LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = bottomPad)) {
                itemsIndexed(fragments, key = { _, s -> s.id }) { i, song ->
                    SongRow(
                        song = song,
                        bloom = vm.blooms[song.id],
                        current = song.id.toString() == vm.nowPlaying.mediaId,
                        playing = vm.nowPlaying.isPlaying,
                        flying = anchors.flight?.song?.id == song.id,
                        onClick = { from ->
                            if (from != Rect.Zero) anchors.flight = Flight(song, vm.blooms[song.id], from)
                            vm.playSongs(fragments, i)
                        },
                    )
                }
            }
        }
    }
        // Fades the list out under the dock.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomPad)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Tide.Ground.copy(alpha = 0.92f))))
        )
        ResumeDock(
            vm = vm,
            videos = videos,
            anchors = anchors,
            onOpenNowPlaying = onOpenNowPlaying,
            onOpenVideo = { uri, _ -> context.startActivity(Intent(context, VideoPlayerActivity::class.java).setData(uri)) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        FlightLayer(anchors)
    }
}

// ---------------------------------------------------------------- Watch

@Composable
private fun WatchPane(
    videos: List<VideoItem>,
    progressTick: Int,
    progressOf: (VideoItem) -> Float?,
    onOpen: (VideoItem) -> Unit,
    bottomPadding: Dp,
) {
    if (videos.isEmpty()) return EmptyMessage("No videos found on this device.")
    // Folders keep the order of their newest video, since the list arrives newest first.
    val shelves = remember(videos) { videos.groupBy { it.folder.ifBlank { "Other" } }.toList() }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding)) {
        items(shelves, key = { it.first }) { (folder, list) ->
            Column(Modifier.padding(top = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        folder,
                        fontFamily = Tide.Display,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = Tide.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(plural(list.size, "video"), fontFamily = Tide.Mono, fontSize = 12.sp, color = Tide.Muted)
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.id }) { v ->
                        val progress = remember(v.id, v.durationMs, progressTick) { progressOf(v) }
                        VideoCard(v, progress) { onOpen(v) }
                    }
                }
            }
        }
    }
}

private fun frameAt(durationMs: Long, fraction: Float): Long =
    if (durationMs > 0) (durationMs * fraction).toLong().coerceAtLeast(1_000L) else (1_000 + fraction * 4_000).toLong()

/** A video as three frames side by side (start, middle, end), so you can tell clips apart at a glance. */
@Composable
private fun VideoCard(video: VideoItem, progress: Float?, onClick: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .width(200.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(14.dp)).background(Tide.Ground)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (f in listOf(0.1f, 0.5f, 0.9f)) {
                    val request = remember(video.uri, video.durationMs, f) {
                        ImageRequest.Builder(context)
                            .data(video.uri)
                            .videoFrameMillis(frameAt(video.durationMs, f))
                            .size(240)
                            .build()
                    }
                    Artwork(request, Modifier.weight(1f).fillMaxHeight(), placeholder = Icons.Rounded.Movie)
                }
            }
            Text(
                formatTime(video.durationMs),
                color = Color.White,
                fontFamily = Tide.Mono,
                fontSize = 11.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (progress != null) {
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
        Text(
            video.title,
            fontSize = 13.sp,
            color = Tide.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val meta = listOfNotNull(
            video.height.takeIf { it > 0 }?.let { "${it}p" },
            formatSize(video.sizeBytes).ifEmpty { null },
        ).joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(meta, fontSize = 11.sp, color = Tide.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
