package com.ripple.player.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import com.ripple.player.ui.visualizer.VisualizerPicker
import com.ripple.player.ui.visualizer.VisualizerStage
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.ripple.player.audio.SpectrumAnalyzer
import com.ripple.player.ui.theme.RippleCyan
import com.ripple.player.ui.theme.RippleViolet
import com.ripple.player.util.formatTime
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NowPlayingScreen(vm: MusicViewModel, onClose: () -> Unit, onOpenSound: () -> Unit) {
    BackHandler(onBack = onClose)
    val np = vm.nowPlaying
    val controller = vm.controller

    var position by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    LaunchedEffect(controller) {
        while (true) {
            position = controller?.currentPosition ?: 0L
            delay(250)
        }
    }

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
            Spacer(Modifier.size(48.dp))
            Spacer(Modifier.weight(1f))
            Text("Now Playing", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSound) { Icon(Icons.Rounded.Tune, "Sound settings") }
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Rounded.AutoAwesome, "Choose visualizer", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }

    val visual: @Composable (Modifier) -> Unit = { modifier ->
        VisualizerStage(
            kind = vm.visualizer,
            player = controller,
            artwork = np.artworkUri,
            onCycle = vm::cycleVisualizer,
            modifier = modifier,
        )
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (landscape) {
            Row(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visual(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    header()
                    Spacer(Modifier.height(8.dp))
                    PlayerDetails(vm, np, position, scrub, onScrub = { scrub = it }, onScrubEnd = {
                        scrub?.let { vm.seekTo(it.toLong()) }
                        scrub = null
                    })
                    Spacer(Modifier.height(8.dp))
                    UpNextBar(vm.upNext, vm.queue.size, onOpenQueue = { showQueue = true })
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                header()
                visual(Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(16.dp))
                PlayerDetails(vm, np, position, scrub, onScrub = { scrub = it }, onScrubEnd = {
                    scrub?.let { vm.seekTo(it.toLong()) }
                    scrub = null
                })
                Spacer(Modifier.height(16.dp))
                UpNextBar(vm.upNext, vm.queue.size, onOpenQueue = { showQueue = true })
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showQueue) {
        QueueSheet(
            queue = vm.queue,
            shuffle = np.shuffle,
            onPlay = vm::playQueueItem,
            onRemove = vm::removeQueueItem,
            onMove = vm::moveQueueItem,
            onDismiss = { showQueue = false },
        )
    }

    if (showPicker) {
        VisualizerPicker(
            selected = vm.visualizer,
            onSelect = {
                vm.selectVisualizer(it)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

/** Title, artist, seek bar and transport controls. */
@Composable
private fun PlayerDetails(
    vm: MusicViewModel,
    np: NowPlayingState,
    position: Long,
    scrub: Float?,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            np.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            np.artist, style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))

        val duration = np.durationMs.coerceAtLeast(1L).toFloat()
        Slider(
            value = (scrub ?: position.toFloat()).coerceIn(0f, duration),
            onValueChange = onScrub,
            onValueChangeFinished = onScrubEnd,
            valueRange = 0f..duration,
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(scrub?.toLong() ?: position), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            Text(formatTime(np.durationMs), style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::toggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle, "Shuffle",
                    tint = if (np.shuffle) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(36.dp)) }
            FilledIconButton(
                onClick = vm::togglePlay,
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(if (np.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", Modifier.size(40.dp))
            }
            IconButton(onClick = { vm.next() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(36.dp)) }
            IconButton(onClick = vm::cycleRepeat) {
                Icon(
                    if (np.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Repeat",
                    tint = if (np.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

