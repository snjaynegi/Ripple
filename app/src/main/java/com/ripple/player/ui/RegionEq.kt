package com.ripple.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.ripple.player.audio.EQ_FREQUENCIES
import com.ripple.player.audio.EQ_MAX_DB
import com.ripple.player.audio.EQ_Q
import com.ripple.player.audio.EQ_REGIONS
import com.ripple.player.audio.SoundEngine
import com.ripple.player.audio.SoundSource
import com.ripple.player.audio.SoundState
import com.ripple.player.audio.SpectrumAnalyzer
import com.ripple.player.audio.biquadResponseDb
import com.ripple.player.audio.peakingCoefficients
import com.ripple.player.audio.regionOfBand
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

private fun regionColor(i: Int) = Color(EQ_REGIONS[i].color)

/**
 * Where frequency [f] sits across the graph, 0..1. Band columns are evenly spaced (31 Hz in the
 * middle of the first tenth, 16 kHz in the middle of the last) and the axis is logarithmic.
 */
private fun xFrac(f: Float) = ((log2(f / EQ_FREQUENCIES[0]) + 0.5f) / EQ_FREQUENCIES.size).coerceIn(0f, 1f)

private fun regionStart(i: Int) = if (i == 0) 0f else xFrac(EQ_REGIONS[i].loHz)
private fun regionEnd(i: Int) = if (i == EQ_REGIONS.lastIndex) 1f else xFrac(EQ_REGIONS[i].hiHz)

/** The region colours laid along the axis, for the curve and the spectrum. */
private val regionStops: Array<Pair<Float, Color>> =
    EQ_REGIONS.indices.map { i -> (regionStart(i) + regionEnd(i)) / 2f to regionColor(i) }.toTypedArray()

internal fun hzLabel(f: Float): String = when {
    f >= 1000f -> (f / 1000f).let { if (it % 1f == 0f) "${it.toInt()}k" else "%.1fk".format(it) }
    else -> f.roundToInt().toString()
}

/**
 * The EQ as a producer's tool: the spectrum split into named regions (Sub, Bass, Low mids...),
 * the live spectrum of what is playing behind the curve, and a draggable point per band.
 */
@Composable
internal fun EqGraph(
    s: SoundState,
    dim: Float,
    player: Player?,
    selected: Int,
    onSelect: (Int) -> Unit,
    onBand: (Int, Float) -> Unit,
) {
    // Read from [s], not from SoundEngine directly: a parameter the body never reads is left out
    // of Compose's change check, and the graph would stop redrawing.
    val gains = SoundEngine.effectiveGains(SoundSource.MUSIC, s)
    val currentGains by rememberUpdatedState(gains)
    val setBand by rememberUpdatedState(onBand)
    val select by rememberUpdatedState(onSelect)
    var active by remember { mutableStateOf(-1) }
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()

    // Live spectrum of what is playing (after the EQ, so it shows what you hear).
    val analyzer = remember { SpectrumAnalyzer(bandCount = 56) }
    val levels = remember { FloatArray(56) }
    var frameTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (true) {
            withFrameNanos {
                analyzer.update(p.currentPosition, p.isPlaying).copyInto(levels)
                frameTick++
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 14.dp),
    ) {
        RegionTabs(selected, onSelect)

        Box(Modifier.fillMaxWidth().height(210.dp)) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        fun bandAt(x: Float) = ((x / size.width) * EQ_FREQUENCIES.size).toInt().coerceIn(0, EQ_FREQUENCIES.lastIndex)
                        fun dbAt(y: Float) = (EQ_MAX_DB - y / size.height * 2 * EQ_MAX_DB).coerceIn(-EQ_MAX_DB, EQ_MAX_DB)
                        detectDragGestures(
                            onDragStart = { o ->
                                active = bandAt(o.x)
                                select(regionOfBand(active))
                            },
                            onDragEnd = { active = -1 },
                            onDragCancel = { active = -1 },
                        ) { change, _ ->
                            change.consume()
                            if (active >= 0) setBand(active, (dbAt(change.position.y) * 2).roundToInt() / 2f)
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { o ->
                                val f = o.x / size.width
                                val r = EQ_REGIONS.indices.firstOrNull { f < regionEnd(it) } ?: EQ_REGIONS.lastIndex
                                select(r)
                            },
                            onDoubleTap = { o ->
                                val b = ((o.x / size.width) * EQ_FREQUENCIES.size).toInt().coerceIn(0, EQ_FREQUENCIES.lastIndex)
                                if (currentGains[b] != 0f) setBand(b, 0f)
                            },
                        )
                    },
            ) {
                @Suppress("UNUSED_EXPRESSION") frameTick // redraw with each spectrum frame
                val w = size.width
                val h = size.height
                fun yOf(db: Float) = h / 2f - db / EQ_MAX_DB * (h / 2f) * 0.9f
                fun xOfBand(i: Float) = (i + 0.5f) / EQ_FREQUENCIES.size * w

                // Regions: a faint tint each, the chosen one brighter, with thin dividers.
                for (i in EQ_REGIONS.indices) {
                    val x0 = regionStart(i) * w
                    val x1 = regionEnd(i) * w
                    drawRect(
                        regionColor(i).copy(alpha = (if (i == selected) 0.13f else 0.035f) * dim),
                        topLeft = Offset(x0, 0f),
                        size = androidx.compose.ui.geometry.Size(x1 - x0, h),
                    )
                    if (i > 0) drawLine(Color(0xFF2A2738), Offset(x0, 0f), Offset(x0, h), strokeWidth = 1.dp.toPx())
                }
                for (db in intArrayOf(-6, 6)) {
                    drawLine(
                        grid, Offset(0f, yOf(db.toFloat())), Offset(w, yOf(db.toFloat())),
                        strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)),
                    )
                }

                val alongAxis = Brush.horizontalGradient(colorStops = regionStops, startX = 0f, endX = w)

                // Live spectrum, rising from the bottom.
                if (levels.any { it > 0.01f }) {
                    val spec = Path()
                    val n = levels.size
                    spec.moveTo(0f, h)
                    for (b in 0 until n) {
                        val f = 40f * (16_000f / 40f).pow((b + 0.5f) / n)
                        spec.lineTo(xFrac(f) * w, h - levels[b] * h * 0.85f)
                    }
                    spec.lineTo(w, h)
                    spec.close()
                    drawPath(spec, alongAxis, alpha = 0.22f * dim)
                }

                drawLine(grid.copy(alpha = 0.3f), Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)

                // Response of the actual filters at 48 kHz.
                val fs = 48_000.0
                val filters = EQ_FREQUENCIES.indices.mapNotNull { i ->
                    gains[i].takeIf { abs(it) > 0.01f }?.let { peakingCoefficients(fs, EQ_FREQUENCIES[i].toDouble(), EQ_Q, it.toDouble()) }
                }
                val steps = 140
                val curve = Path()
                val fill = Path()
                val lnLo = ln(EQ_FREQUENCIES.first() / 1.6)
                val lnHi = ln(EQ_FREQUENCIES.last() * 1.25)
                for (k in 0..steps) {
                    val f = kotlin.math.exp(lnLo + (lnHi - lnLo) * k / steps)
                    val db = filters.sumOf { biquadResponseDb(it, f, fs) }.toFloat()
                    val x = xOfBand((ln(f / EQ_FREQUENCIES[0]) / ln(2.0)).toFloat())
                    val y = yOf(db.coerceIn(-EQ_MAX_DB - 3, EQ_MAX_DB + 3))
                    if (k == 0) { curve.moveTo(x, y); fill.moveTo(x, h / 2f); fill.lineTo(x, y) } else { curve.lineTo(x, y); fill.lineTo(x, y) }
                    if (k == steps) { fill.lineTo(x, h / 2f); fill.close() }
                }
                drawPath(fill, alongAxis, alpha = 0.16f * dim)
                drawPath(curve, alongAxis, alpha = dim, style = Stroke(width = 3.dp.toPx()))

                for (i in EQ_FREQUENCIES.indices) {
                    val c = Offset(xOfBand(i.toFloat()), yOf(gains[i]))
                    val isActive = i == active
                    val inSelected = regionOfBand(i) == selected
                    drawCircle(Color.Black.copy(alpha = 0.45f), radius = (if (isActive) 12f else 9f).dp.toPx(), center = c)
                    drawCircle(
                        when {
                            isActive -> regionColor(regionOfBand(i))
                            inSelected -> Color.White.copy(alpha = dim)
                            else -> Color.White.copy(alpha = 0.55f * dim)
                        },
                        radius = (if (isActive) 9f else 6f).dp.toPx(), center = c,
                    )
                }
            }
            if (active >= 0) {
                val r = regionOfBand(active)
                Text(
                    "${hzLabel(EQ_FREQUENCIES[active])} Hz · ${EQ_REGIONS[r].name} · ${"%+.1f".format(gains[active])} dB",
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    color = regionColor(r),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // Frequency marks at the region borders, as in a DAW.
        val tickStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = label)
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val marks = listOf(20f) + EQ_REGIONS.map { it.hiHz }
            marks.forEachIndexed { i, f ->
                val text = measurer.measure(hzLabel(f), tickStyle)
                val x = when (i) {
                    0 -> 0f
                    marks.lastIndex -> size.width - text.size.width
                    else -> xFrac(f) * size.width - text.size.width / 2f
                }
                drawText(text, topLeft = Offset(x, 4.dp.toPx()))
            }
        }
    }
}

/** Region names over the graph, each as wide as its part of the axis. Tap one to select it. */
@Composable
private fun RegionTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(34.dp)) {
        EQ_REGIONS.forEachIndexed { i, r ->
            val on = i == selected
            val color = regionColor(i)
            val words = r.name.uppercase().let { n -> if (n == "PRESENCE") listOf("PRES") else n.split(' ') }
            Column(
                Modifier
                    .weight(regionEnd(i) - regionStart(i))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                    .background(if (on) color.copy(alpha = 0.2f) else Color.Transparent)
                    .drawBehind {
                        drawRect(color, topLeft = Offset(0f, size.height - 2.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx()))
                    }
                    .clickable(role = Role.Tab) { onSelect(i) }
                    .semantics {
                        this.selected = on
                        contentDescription = "${r.name}, ${hzLabel(r.loHz)} to ${hzLabel(r.hiHz)} hertz"
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (word in words) {
                    Text(
                        word,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        letterSpacing = 0.5.sp,
                        color = if (on) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * The selected region explained: what lives there, one slider that moves all its bands together,
 * and a button to hear that region on its own.
 */
@Composable
internal fun RegionCard(s: SoundState, region: Int) {
    val r = EQ_REGIONS[region]
    val color = regionColor(region)
    val gains = SoundEngine.effectiveGains(SoundSource.MUSIC, s)
    val level = r.bands.map { gains[it] }.average().toFloat()
    val soloing = s.soloRegion == region

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(10.dp))
            Text(r.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(10.dp))
            Text(
                "${hzLabel(r.loHz)}–${hzLabel(r.hiHz)} Hz",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            r.about,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Whole region", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("%+.1f dB".format(level), fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = color)
        }
        Slider(
            value = level,
            onValueChange = { v ->
                val snapped = if (abs(v) < 0.4f) 0f else (v * 2).roundToInt() / 2f
                SoundEngine.setRegionLevel(region, snapped)
            },
            valueRange = -EQ_MAX_DB..EQ_MAX_DB,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (soloing) color.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(1.dp, if (soloing) color else Color.Transparent, RoundedCornerShape(14.dp))
                .clickable(role = Role.Switch) { SoundEngine.setSolo(if (soloing) null else region) }
                .semantics { this.selected = soloing },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Headphones, null, Modifier.size(18.dp),
                tint = if (soloing) color else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (soloing) "Hearing only ${r.name} · tap to stop" else "Hear only this region",
                style = MaterialTheme.typography.labelLarge,
                color = if (soloing) color else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
