package com.ripple.player.ui.visualizer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.ripple.player.audio.AudioFeatures
import com.ripple.player.audio.AudioFrame
import com.ripple.player.audio.SyntheticAudio
import com.ripple.player.ui.Artwork
import kotlinx.coroutines.delay

/** One visualizer. [update] advances its simulation; [render] only draws. */
interface Scene {
    fun update(f: AudioFrame, dt: Float, t: Float) {}
    fun DrawScope.render(f: AudioFrame, t: Float)
}

enum class VisualizerKind(val title: String, val blurb: String) {
    HALO("Halo", "Spectrum ring around the album art; the beat sends out shockwaves."),
    SHORELINE("Shoreline", "Bass swells roll in as waves, break into foam and wash up the sand."),
    AURORA("Aurora", "Northern-light curtains shaped by the spectrum, flaring on every hit."),
    RAINFALL("Rainfall", "Each beat is a drop on a moonlit pond; real ripples cross and interfere."),
    RIDGELINE("Ridgeline", "The song as mountain ranges at morning, evening or night. Swipe the preview."),
    FIREFLIES("Fireflies", "A meadow of fireflies that slowly fall into step with the beat and flash together."),
    MURMURATION("Murmuration", "A flock of starlings that swirls with the music and scatters from a hawk on big kicks."),
    JELLYFISH("Jellyfish", "Glowing jellyfish in the deep sea, each pulsing to its own part of the sound."),
    SOLARIS("Solaris", "A blazing sun in a nebula. Swipe the preview for 5 styles.");

    /** [preview] scenes are lighter: they run several at once in the picker. */
    fun create(preview: Boolean): Scene = when (this) {
        HALO -> HaloScene(drawDisc = preview)
        SHORELINE -> ShorelineScene()
        AURORA -> AuroraScene(columns = if (preview) 60 else 110)
        RAINFALL -> RainfallScene(gridWidth = if (preview) 72 else 160)
        RIDGELINE -> RidgelineScene(rows = if (preview) 22 else 34)
        FIREFLIES -> FirefliesScene(count = if (preview) 45 else 110)
        MURMURATION -> MurmurationScene(count = if (preview) 260 else 900)
        JELLYFISH -> JellyfishScene(count = if (preview) 4 else 7, snowCount = if (preview) 40 else 120)
        SOLARIS -> SolarisScene(preview)
    }

    companion object {
        fun fromName(name: String?): VisualizerKind = entries.firstOrNull { it.name == name } ?: HALO
    }
}

/**
 * Runs a scene every frame. With [preview] it is fed a made-up groove instead of the player,
 * so picker cards animate even while nothing is playing.
 */
@Composable
fun VisualizerCanvas(
    kind: VisualizerKind,
    player: Player?,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    solarisStyle: SolarisStyle = SolarisStyle.SOLAR_GOLD,
    ridgelineTime: RidgelineTime = RidgelineTime.AUTO,
) {
    val scene = remember(kind, preview) { kind.create(preview) }
    (scene as? SolarisScene)?.style = solarisStyle
    (scene as? RidgelineScene)?.time = ridgelineTime
    val frame = remember { AudioFrame() }
    val features = remember { AudioFeatures() }
    val synthetic = remember { SyntheticAudio() }
    val clock = remember { FloatArray(1) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(scene, player) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceIn(0.001f, 0.05f)
                last = now
                clock[0] += dt
                if (preview) synthetic.fill(frame, clock[0])
                else features.update(player?.currentPosition ?: 0L, player?.isPlaying == true, dt, frame)
                scene.update(frame, dt, clock[0])
                tick++
            }
        }
    }

    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION") tick // redraw every frame
        with(scene) { render(frame, clock[0]) }
    }
}

/**
 * The Now Playing visual: the chosen scene, with the artwork inside Halo.
 * Swiping left or right switches scene and briefly shows its name.
 */
@Composable
fun VisualizerStage(
    kind: VisualizerKind,
    player: Player?,
    artwork: Any?,
    onCycle: (step: Int) -> Unit,
    modifier: Modifier = Modifier,
    solarisStyle: SolarisStyle = SolarisStyle.SOLAR_GOLD,
    ridgelineTime: RidgelineTime = RidgelineTime.AUTO,
) {
    val cycle by rememberUpdatedState(onCycle)
    var label by remember { mutableStateOf<String?>(null) }
    var firstShow by remember { mutableStateOf(true) }
    LaunchedEffect(kind) {
        if (firstShow) {
            firstShow = false
        } else {
            label = kind.title
            delay(1400)
            label = null
        }
    }

    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    if (total > 90f) cycle(-1) else if (total < -90f) cycle(1)
                },
            ) { change, dx ->
                total += dx
                change.consume()
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (kind == VisualizerKind.HALO) {
            // The ring must stay square: size it from the shorter side.
            val side = minOf(maxWidth, maxHeight)
            Box(Modifier.size(side), contentAlignment = Alignment.Center) {
                VisualizerCanvas(kind, player, Modifier.fillMaxSize())
                Artwork(model = artwork, modifier = Modifier.fillMaxSize(0.52f).clip(CircleShape))
            }
        } else {
            VisualizerCanvas(kind, player, Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)), solarisStyle = solarisStyle, ridgelineTime = ridgelineTime)
        }

        AnimatedVisibility(
            visible = label != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
        ) {
            Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.5f)) {
                Text(
                    label ?: kind.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** Small, fast xorshift generator for per-particle randomness (no allocation, no locking). */
internal class FastRandom(seed: Int) {
    private var s = if (seed == 0) 0x2545F491 else seed

    /** Uniform in [0, 1). */
    fun next(): Float {
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        return (s ushr 8) * (1f / 16777216f)
    }
}
