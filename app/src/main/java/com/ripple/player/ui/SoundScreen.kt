package com.ripple.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.Player
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ripple.player.audio.AUTO_ID
import com.ripple.player.audio.BUILT_IN_PROFILES
import com.ripple.player.audio.CUSTOM_ID
import com.ripple.player.audio.EQ_FREQUENCIES
import com.ripple.player.audio.EQ_MAX_DB
import com.ripple.player.audio.EQ_Q
import com.ripple.player.audio.SoundEngine
import com.ripple.player.audio.SoundSource
import com.ripple.player.audio.SoundState
import com.ripple.player.audio.biquadResponseDb
import com.ripple.player.audio.peakingCoefficients
import com.ripple.player.audio.profileForGenre
import com.ripple.player.ui.theme.RippleCyan
import com.ripple.player.ui.theme.RippleViolet
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Sound settings: on/off, profiles (genre presets, Auto, saved), 10-band EQ and output options. */
@Composable
fun SoundScreen(player: Player?, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val s by SoundEngine.state.collectAsStateWithLifecycle()
    var saving by remember { mutableStateOf(false) }
    // The region shown in the card below the graph; Bass to start, the one most people reach for.
    var region by remember { mutableIntStateOf(1) }
    // Soloing only makes sense while this screen is open.
    DisposableEffect(Unit) { onDispose { SoundEngine.setSolo(null) } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
                Text("Sound", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    if (s.enabled) "On" else "Off",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Switch(checked = s.enabled, onCheckedChange = SoundEngine::setEnabled)
            }
            Text(
                "Applies to music and videos. Ripple processes the sound itself, so it works the same on every phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )

            val dim = if (s.enabled) 1f else 0.4f

            SectionTitle("Profile")
            ProfileChips(s)
            ProfileStatus(s)

            SectionTitle("Equalizer")
            EqGraph(
                s, dim, player,
                selected = region,
                onSelect = { r ->
                    region = r
                    if (s.soloRegion != null) SoundEngine.setSolo(r)
                },
                onBand = SoundEngine::setBand,
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Drag a point to shape the sound · tap a region to see what it does",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (s.profileId == CUSTOM_ID) TextButton(onClick = { saving = true }) { Text("Save as profile") }
            }
            RegionCard(s, region)

            SectionTitle("Output")
            LabeledSlider(
                "Preamp", "%+.1f dB".format(s.preampDb), s.preampDb, -12f..6f,
                hint = "Lower it if strong boosts sound harsh.",
                onChange = { SoundEngine.setPreamp(snap(it, 0f, 0.4f)) },
            )
            LabeledSlider(
                "Stereo width", widthLabel(s.width), s.width, 0f..2f,
                hint = "0 is mono (one earbud); above 100% spreads the stereo image.",
                onChange = { SoundEngine.setWidth(snap(it, 1f, 0.06f)) },
            )
            LabeledSlider(
                "Balance", balanceLabel(s.balance), s.balance, -1f..1f,
                onChange = { SoundEngine.setBalance(snap(it, 0f, 0.06f)) },
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Clip guard", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Softly limits peaks when boosts would distort. Off = untouched signal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = s.clipGuard, onCheckedChange = SoundEngine::setClipGuard)
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = SoundEngine::resetAll, modifier = Modifier.align(Alignment.End)) {
                Text("Reset to flat")
            }
        }
    }

    if (saving) SaveProfileDialog(onDismiss = { saving = false }) { name ->
        SoundEngine.saveCustom(name)
        saving = false
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp, start = 4.dp),
    )
}

@Composable
private fun ProfileChips(s: SoundState) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip("Auto", s.profileId == AUTO_ID, leading = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp)) }) {
            SoundEngine.selectProfile(AUTO_ID)
        }
        if (s.profileId == CUSTOM_ID) Chip("Custom", true) {}
        for (p in BUILT_IN_PROFILES) Chip(p.name, s.profileId == p.id) { SoundEngine.selectProfile(p.id) }
        for (p in s.customProfiles) {
            Chip(
                p.name, s.profileId == p.id,
                trailing = {
                    Icon(
                        Icons.Rounded.Close, "Delete ${p.name}",
                        Modifier.size(16.dp).clickable { SoundEngine.deleteCustom(p.id) },
                    )
                },
            ) { SoundEngine.selectProfile(p.id) }
        }
    }
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.invoke()
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        trailing?.invoke()
    }
}

@Composable
private fun ProfileStatus(s: SoundState) {
    val text = when (s.profileId) {
        AUTO_ID -> {
            val match = profileForGenre(s.musicGenre)
            when {
                s.musicGenre == null -> "Auto picks a profile from each song's genre tag. This song has no genre tag, so it plays Flat. Videos use Movie."
                match == null -> "This song is tagged \"${s.musicGenre}\", which Auto doesn't recognise, so it plays Flat. Videos use Movie."
                else -> "This song is tagged \"${s.musicGenre}\", so Auto is using ${match.name}. Videos use Movie."
            }
        }
        CUSTOM_ID -> "Your own curve. Save it to keep it as a profile."
        else -> null
    }
    if (text != null) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, start = 4.dp),
        )
    }
}


@Composable
private fun LabeledSlider(
    title: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = current, onValueChange = onChange, valueRange = range)
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun SaveProfileDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // Open with the keyboard up, so the user can type the name straight away.
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save profile") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                singleLine = true,
                placeholder = { Text("e.g. Car, Gym, My earbuds") },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Snap to [target] when within [radius], so 0 dB / 100% / centre are easy to hit. */
private fun snap(v: Float, target: Float, radius: Float) = if (abs(v - target) < radius) target else v

private fun freqLabel(f: Float) = if (f >= 1000f) "${(f / 1000f).let { if (it % 1f == 0f) it.toInt().toString() else "%.1f".format(it) }}k" else f.toInt().toString()

private fun widthLabel(w: Float) = if (w == 0f) "Mono" else "${(w * 100).roundToInt()}%"

private fun balanceLabel(b: Float) = when {
    b == 0f -> "Centre"
    b < 0f -> "L ${(abs(b) * 100).roundToInt()}%"
    else -> "R ${(b * 100).roundToInt()}%"
}
