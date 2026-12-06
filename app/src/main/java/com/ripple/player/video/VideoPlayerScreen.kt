package com.ripple.player.video

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ripple.player.subtitle.ExternalSubtitles
import com.ripple.player.subtitle.SUBTITLE_CHARSETS
import com.ripple.player.subtitle.SubtitleCue
import com.ripple.player.subtitle.SubtitleStyle
import com.ripple.player.util.formatTime
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Gesture { NONE, SEEK, BRIGHTNESS, VOLUME }
private enum class Sheet { SUBTITLES, AUDIO, SPEED }

@OptIn(UnstableApi::class)
private val RESIZE_MODES = listOf(
    AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
    AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Crop",
    AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch",
)

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
private val SUB_COLORS = listOf(0xFFFFFFFF, 0xFFFFE14D, 0xFF5CF2E6, 0xFF8CFF8C, 0xFFFF9EC7).map { it.toInt() }

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    player: ExoPlayer,
    title: String,
    inPip: Boolean,
    subtitles: ExternalSubtitles,
    style: SubtitleStyle,
    resumedFromMs: Long,
    onPickSubtitle: () -> Unit,
    onToggleOrientation: () -> Unit,
    onEnterPip: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var duration by remember { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var tracks by remember { mutableStateOf(player.currentTracks) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }

    var showControls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) } // bump to restart auto-hide timer
    var locked by remember { mutableStateOf(false) }
    var resizeIndex by remember { mutableIntStateOf(0) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var gestureLabel by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var playError by remember { mutableStateOf(player.playerError?.let(::describePlaybackError)) }
    var toast by remember(resumedFromMs) {
        mutableStateOf(if (resumedFromMs > 0) "Resumed from ${formatTime(resumedFromMs)}" else null)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                playError = p.playerError?.let(::describePlaybackError)
                isPlaying = p.isPlaying
                duration = p.duration.coerceAtLeast(0L)
                tracks = p.currentTracks
                speed = p.playbackParameters.speed
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(if (subtitles.isLoaded) 40 else 250)
        }
    }
    LaunchedEffect(showControls, isPlaying, interaction, sheet, dragging) {
        if (showControls && isPlaying && sheet == null && !dragging) {
            delay(3500)
            showControls = false
        }
    }
    LaunchedEffect(gestureLabel, dragging) {
        if (gestureLabel != null && !dragging) {
            delay(700)
            gestureLabel = null
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2500)
            toast = null
        }
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player.seekTo(target)
        gestureLabel = (if (deltaMs > 0) "+" else "−") + "${abs(deltaMs) / 1000}s"
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
        interaction++
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                    this.player = player
                }
            },
            update = { view ->
                view.resizeMode = RESIZE_MODES[resizeIndex].first
                view.subtitleView?.apply {
                    setStyle(style.captionStyle())
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, style.sizeSp * if (inPip) 0.5f else 1f)
                    setBottomPaddingFraction(style.bottomFraction)
                    // Like the external overlay, move embedded subtitles up while the controls show.
                    // Shift the whole layer: some formats (MP4 tx3g, positioned SSA) place their own
                    // line and ignore the bottom padding.
                    val liftPx = if (showControls && !locked && !inPip) 110f * resources.displayMetrics.density else 0f
                    animate().translationY(-liftPx).setDuration(200).start()
                    visibility = if (subtitles.isLoaded) View.GONE else View.VISIBLE
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (subtitles.isLoaded) {
            SubtitleOverlay(
                subtitles.activeAt(position), style,
                scale = if (inPip) 0.5f else 1f,
                liftForControls = showControls && !locked && !inPip,
            )
        }

        if (!inPip) {
            // Gesture layer: tap / double-tap / swipe.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(locked) {
                        if (locked) {
                            detectTapGestures(onTap = { showControls = !showControls; interaction++ })
                        } else {
                            detectTapGestures(
                                onTap = { showControls = !showControls; interaction++ },
                                onDoubleTap = { offset ->
                                    val third = size.width / 3f
                                    when {
                                        offset.x < third -> seekBy(-10_000)
                                        offset.x > 2 * third -> seekBy(10_000)
                                        else -> togglePlay()
                                    }
                                },
                            )
                        }
                    }
                    .pointerInput(locked) {
                        if (locked) return@pointerInput
                        var mode = Gesture.NONE
                        var accX = 0f
                        var accY = 0f
                        var startX = 0f
                        var startBrightness = 0.5f
                        var startVolume = 0
                        var startPos = 0L
                        var seekTarget = 0L
                        detectDragGestures(
                            onDragStart = { offset ->
                                mode = Gesture.NONE
                                accX = 0f; accY = 0f
                                startX = offset.x
                                startBrightness = currentBrightness(activity)
                                startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                startPos = player.currentPosition
                                dragging = true
                            },
                            onDragEnd = {
                                if (mode == Gesture.SEEK) player.seekTo(seekTarget)
                                mode = Gesture.NONE
                                dragging = false
                            },
                            onDragCancel = {
                                mode = Gesture.NONE
                                dragging = false
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                accX += amount.x
                                accY += amount.y
                                if (mode == Gesture.NONE && (abs(accX) > 24f || abs(accY) > 24f)) {
                                    mode = when {
                                        abs(accX) > abs(accY) -> Gesture.SEEK
                                        startX < size.width / 2f -> Gesture.BRIGHTNESS
                                        else -> Gesture.VOLUME
                                    }
                                }
                                when (mode) {
                                    Gesture.SEEK -> {
                                        val delta = (accX / size.width * 90_000).toLong()
                                        seekTarget = (startPos + delta).coerceIn(0L, duration.coerceAtLeast(0L))
                                        val sign = if (delta >= 0) "+" else "−"
                                        gestureLabel = "$sign${formatTime(abs(delta))}\n${formatTime(seekTarget)} / ${formatTime(duration)}"
                                    }
                                    Gesture.BRIGHTNESS -> {
                                        val b = (startBrightness - accY / (size.height * 0.8f)).coerceIn(0.01f, 1f)
                                        activity.window.attributes = activity.window.attributes.apply { screenBrightness = b }
                                        gestureLabel = "Brightness ${(b * 100).roundToInt()}%"
                                    }
                                    Gesture.VOLUME -> {
                                        val v = (startVolume - accY / (size.height * 0.8f) * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                                        gestureLabel = "Volume ${(v * 100f / maxVolume).roundToInt()}%"
                                    }
                                    Gesture.NONE -> Unit
                                }
                            },
                        )
                    }
            )

            AnimatedVisibility(visible = showControls, enter = fadeIn(), exit = fadeOut()) {
                if (locked) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
                        IconButton(
                            onClick = { locked = false; interaction++ },
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(16.dp)
                                .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                        ) { Icon(Icons.Rounded.Lock, "Unlock", tint = Color.White) }
                    }
                } else {
                    ControlsOverlay(
                        title = title,
                        isPlaying = isPlaying,
                        position = scrub?.toLong() ?: position,
                        duration = duration,
                        speed = speed,
                        resizeLabel = RESIZE_MODES[resizeIndex].second,
                        hasSubtitles = subtitles.isLoaded || trackOptions(tracks, C.TRACK_TYPE_TEXT).any { it.selected },
                        onBack = onBack,
                        onPlayPause = ::togglePlay,
                        onSeekBy = { seekBy(it); interaction++ },
                        onScrub = { scrub = it; interaction++ },
                        onScrubEnd = { scrub?.let { player.seekTo(it.toLong()) }; scrub = null },
                        onSubtitles = { sheet = Sheet.SUBTITLES },
                        onAudio = { sheet = Sheet.AUDIO },
                        onSpeed = { sheet = Sheet.SPEED },
                        onLock = { locked = true; interaction++ },
                        onResize = { resizeIndex = (resizeIndex + 1) % RESIZE_MODES.size; gestureLabel = RESIZE_MODES[resizeIndex].second; interaction++ },
                        onRotate = { onToggleOrientation(); interaction++ },
                        onPip = onEnterPip,
                    )
                }
            }
        }

        gestureLabel?.let { label ->
            if (!inPip) {
                Text(
                    label,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }

        playError?.let { msg ->
            if (!inPip) {
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(32.dp)
                        .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(msg, color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onBack) { Text("Go back") }
                }
            }
        }

        toast?.let { msg ->
            if (!inPip) {
                Text(
                    msg,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 72.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }

    if (sheet != null && !inPip) {
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                when (sheet) {
                    Sheet.SUBTITLES -> SubtitleSheet(player, tracks, subtitles, style, onPickSubtitle)
                    Sheet.AUDIO -> AudioSheet(player, tracks) { sheet = null }
                    Sheet.SPEED -> SpeedSheet(speed) { player.setPlaybackSpeed(it); sheet = null }
                    null -> Unit
                }
            }
        }
    }
}

private fun currentBrightness(activity: Activity): Float {
    val b = activity.window.attributes.screenBrightness
    if (b >= 0) return b
    return try {
        Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    } catch (_: Exception) {
        0.5f
    }
}

@Composable
private fun ControlsOverlay(
    title: String,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    speed: Float,
    resizeLabel: String,
    hasSubtitles: Boolean,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
    onSpeed: () -> Unit,
    onLock: () -> Unit,
    onResize: () -> Unit,
    onRotate: () -> Unit,
    onPip: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.7f),
                    0.25f to Color.Transparent,
                    0.7f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.8f),
                )
            )
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(
                title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSubtitles) {
                Icon(Icons.Rounded.ClosedCaption, "Subtitles", tint = if (hasSubtitles) MaterialTheme.colorScheme.secondary else Color.White)
            }
            IconButton(onClick = onAudio) { Icon(Icons.Rounded.Audiotrack, "Audio track", tint = Color.White) }
            IconButton(onClick = onSpeed) { Icon(Icons.Rounded.Speed, "Speed", tint = Color.White) }
        }

        // Center controls
        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onSeekBy(-10_000) }, Modifier.size(56.dp)) {
                Icon(Icons.Rounded.Replay10, "Back 10s", tint = Color.White, modifier = Modifier.size(40.dp))
            }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(76.dp).background(Color.White.copy(alpha = 0.15f), CircleShape),
            ) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause",
                    tint = Color.White, modifier = Modifier.size(52.dp),
                )
            }
            IconButton(onClick = { onSeekBy(10_000) }, Modifier.size(56.dp)) {
                Icon(Icons.Rounded.Forward10, "Forward 10s", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }

        // Bottom bar
        Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(position), color = Color.White, fontSize = 13.sp)
                Slider(
                    value = position.toFloat().coerceIn(0f, duration.coerceAtLeast(1L).toFloat()),
                    onValueChange = onScrub,
                    onValueChangeFinished = onScrubEnd,
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.secondary,
                        activeTrackColor = MaterialTheme.colorScheme.secondary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Text(formatTime(duration), color = Color.White, fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onLock) { Icon(Icons.Rounded.LockOpen, "Lock", tint = Color.White) }
                TextButton(onClick = onResize) {
                    Icon(Icons.Rounded.AspectRatio, null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(resizeLabel, color = Color.White)
                }
                IconButton(onClick = onRotate) { Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White) }
                IconButton(onClick = onPip) { Icon(Icons.Rounded.PictureInPictureAlt, "Picture in picture", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (speed != 1f) Text("${formatSpeed(speed)}×", color = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

@Composable
private fun SubtitleOverlay(cues: List<SubtitleCue>, style: SubtitleStyle, scale: Float, liftForControls: Boolean) {
    if (cues.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val extraLift = if (liftForControls) 110.dp else 0.dp
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = maxHeight * style.bottomFraction + extraLift, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // One explicit base style for every layer, so the outline and the fill line up exactly.
            val base = TextStyle(
                fontSize = (style.sizeSp * scale).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                letterSpacing = 0.sp,
            )
            cues.forEach { cue ->
                if (style.background) {
                    Text(
                        cue.text,
                        style = base.copy(color = Color(style.color)),
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                } else {
                    // Black outline drawn behind the coloured fill for readability on any scene.
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            cue.text,
                            style = base.copy(
                                color = Color.Black,
                                drawStyle = Stroke(width = 7f * scale, join = StrokeJoin.Round),
                            ),
                        )
                        Text(cue.text, style = base.copy(color = Color(style.color)))
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun describePlaybackError(e: PlaybackException): String {
    var cause: Throwable? = e
    while (cause != null) {
        if (cause is UnrecognizedInputFormatException) {
            return "This file can't be read.\nIt may still be downloading, or it may be damaged."
        }
        cause = cause.cause
    }
    return when (e.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "This phone can't decode this video's format."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file was moved or deleted."
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Ripple isn't allowed to read this file."
        else -> "Can't play this video (${e.errorCodeName})."
    }
}

// ---------- Sheets ----------

private data class TrackOption(val group: Tracks.Group, val index: Int, val label: String, val selected: Boolean)

@OptIn(UnstableApi::class)
private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> = buildList {
    tracks.groups.filter { it.type == type }.forEach { group ->
        for (i in 0 until group.length) {
            if (group.isTrackSupported(i)) {
                add(TrackOption(group, i, trackLabel(group.getTrackFormat(i), size + 1), group.isTrackSelected(i)))
            }
        }
    }
}

private fun trackLabel(f: Format, number: Int): String {
    val parts = mutableListOf<String>()
    f.label?.let { parts += it }
    f.language?.takeIf { it != "und" && it.isNotBlank() }?.let {
        val name = Locale.forLanguageTag(it).displayLanguage
        if (name.isNotBlank()) parts += name
    }
    if (f.channelCount > 0) parts += when (f.channelCount) {
        1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "${f.channelCount} ch"
    }
    return parts.distinct().joinToString(" • ").ifEmpty { "Track $number" }
}

private fun selectTrack(player: Player, option: TrackOption) {
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(option.group.type, false)
        .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
        .build()
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun SubtitleSheet(
    player: Player,
    tracks: Tracks,
    subtitles: ExternalSubtitles,
    style: SubtitleStyle,
    onPickSubtitle: () -> Unit,
) {
    SheetTitle("Subtitles")

    OutlinedButton(onClick = onPickSubtitle, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.FileOpen, null)
        Spacer(Modifier.width(8.dp))
        Text("Load subtitle file (.srt / .vtt)")
    }
    subtitles.fileName?.let { name ->
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$name\n${subtitles.cues.size} ${if (subtitles.cues.size == 1) "line" else "lines"} • ${subtitles.charset}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                subtitles.clear()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
            }) { Text("Remove") }
        }
    }
    subtitles.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }

    val embedded = trackOptions(tracks, C.TRACK_TYPE_TEXT)
    if (embedded.isNotEmpty()) {
        SectionLabel("Embedded tracks")
        val textDisabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        OptionRow("Off", selected = !subtitles.isLoaded && (textDisabled || embedded.none { it.selected })) {
            subtitles.clear()
            style.autoEmbedded = false
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
        embedded.forEach { opt ->
            OptionRow(opt.label, selected = !subtitles.isLoaded && !textDisabled && opt.selected) {
                subtitles.clear()
                style.autoEmbedded = true
                selectTrack(player, opt)
            }
        }
    }

    if (subtitles.isLoaded) {
        SectionLabel("Sync  (${formatDelay(subtitles.delayMs)})")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(-500L, -100L, 100L, 500L).forEach { step ->
                FilledTonalButton(onClick = { subtitles.delayMs += step }) {
                    Text((if (step > 0) "+" else "−") + String.format(Locale.US, "%.1fs", abs(step) / 1000f))
                }
            }
            TextButton(onClick = { subtitles.delayMs = 0 }) { Text("Reset") }
        }
        Text(
            "+ shows subtitles later, − shows them earlier.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionLabel("Text looks broken? Pick the encoding")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SUBTITLE_CHARSETS.forEach { (name, label) ->
                FilterChip(
                    selected = subtitles.charsetOverride == name,
                    onClick = { subtitles.useCharset(name) },
                    label = { Text(label) },
                )
            }
        }
    }

    HorizontalDivider(Modifier.padding(top = 16.dp))
    SectionLabel("Size  ${style.sizeSp.roundToInt()}sp")
    Slider(value = style.sizeSp, onValueChange = { style.sizeSp = it }, valueRange = 12f..44f)

    SectionLabel("Height from bottom")
    Slider(value = style.bottomFraction, onValueChange = { style.bottomFraction = it }, valueRange = 0f..0.4f)

    SectionLabel("Colour")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SUB_COLORS.forEach { c ->
            Box(
                Modifier
                    .size(36.dp)
                    .background(Color(c), CircleShape)
                    .border(
                        width = if (style.color == c) 3.dp else 1.dp,
                        color = if (style.color == c) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.3f),
                        shape = CircleShape,
                    )
                    .clickable { style.color = c }
            )
        }
    }

    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Background box", modifier = Modifier.weight(1f))
        Switch(checked = style.background, onCheckedChange = { style.background = it })
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun AudioSheet(player: Player, tracks: Tracks, onDone: () -> Unit) {
    SheetTitle("Audio track")
    val options = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
    if (options.isEmpty()) {
        Text("This video has no selectable audio tracks.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    options.forEach { opt ->
        OptionRow(opt.label, opt.selected) {
            selectTrack(player, opt)
            onDone()
        }
    }
}

@Composable
private fun SpeedSheet(current: Float, onSelect: (Float) -> Unit) {
    SheetTitle("Playback speed")
    SPEEDS.forEach { s ->
        OptionRow("${formatSpeed(s)}×" + if (s == 1f) "  (Normal)" else "", selected = s == current) { onSelect(s) }
    }
}

private fun formatSpeed(s: Float): String =
    if (s % 1f == 0f) s.toInt().toString() else String.format(Locale.US, "%.2f", s).trimEnd('0')

private fun formatDelay(ms: Long): String =
    if (ms == 0L) "in sync" else (if (ms > 0) "+" else "−") + String.format(Locale.US, "%.1fs", abs(ms) / 1000f)
