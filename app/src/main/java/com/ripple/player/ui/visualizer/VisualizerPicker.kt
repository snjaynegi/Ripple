package com.ripple.player.ui.visualizer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Sheet of live previews, two per row. Each card animates with a made-up groove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualizerPicker(
    selected: VisualizerKind,
    onSelect: (VisualizerKind) -> Unit,
    onDismiss: () -> Unit,
    solarisStyle: SolarisStyle = SolarisStyle.SOLAR_GOLD,
    onSelectSolarisStyle: (SolarisStyle) -> Unit = {},
    ridgelineTime: RidgelineTime = RidgelineTime.AUTO,
    onSelectRidgelineTime: (RidgelineTime) -> Unit = {},
    meteorStyle: MeteorStyle = MeteorStyle.NIGHT,
    onSelectMeteorStyle: (MeteorStyle) -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text("Visualizer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Tip: swipe left or right on the visual to switch without opening this.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            VisualizerKind.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { kind ->
                        val modifier = Modifier.weight(1f)
                        if (kind == VisualizerKind.SOLARIS) {
                            StyledCard(kind, kind == selected, SolarisStyle.entries, solarisStyle, { it.title }, onSelectSolarisStyle, modifier) { s ->
                                VisualizerCanvas(kind, player = null, modifier = Modifier.fillMaxSize(), preview = true, solarisStyle = s)
                            }
                        } else if (kind == VisualizerKind.METEOR) {
                            StyledCard(kind, kind == selected, MeteorStyle.entries, meteorStyle, { it.title }, onSelectMeteorStyle, modifier) { s ->
                                VisualizerCanvas(kind, player = null, modifier = Modifier.fillMaxSize(), preview = true, meteorStyle = s)
                            }
                        } else if (kind == VisualizerKind.RIDGELINE) {
                            StyledCard(kind, kind == selected, RidgelineTime.entries, ridgelineTime, { it.title }, onSelectRidgelineTime, modifier) { s ->
                                VisualizerCanvas(kind, player = null, modifier = Modifier.fillMaxSize(), preview = true, ridgelineTime = s)
                            }
                        } else {
                            PickerCard(kind.title, kind.blurb, kind == selected, onClick = { onSelect(kind) }, modifier = modifier) {
                                VisualizerCanvas(kind, player = null, modifier = Modifier.fillMaxSize(), preview = true)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** A visualizer with several looks: swipe the preview to see them, tap to use the one shown. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> StyledCard(
    kind: VisualizerKind,
    selected: Boolean,
    styles: List<T>,
    current: T,
    name: (T) -> String,
    onPick: (T) -> Unit,
    modifier: Modifier,
    preview: @Composable (T) -> Unit,
) {
    val pager = rememberPagerState(initialPage = styles.indexOf(current).coerceAtLeast(0)) { styles.size }
    val shown = styles[pager.currentPage]
    PickerCard(
        title = "${kind.title} · ${name(shown)}",
        blurb = kind.blurb,
        selected = selected && shown == current,
        onClick = { onPick(shown) },
        modifier = modifier,
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page -> preview(styles[page]) }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            styles.indices.forEach { i ->
                val on = i == pager.currentPage
                Box(
                    Modifier
                        .size(width = if (on) 14.dp else 6.dp, height = 6.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = if (on) 0.95f else 0.45f)),
                )
            }
        }
    }
}

@Composable
private fun PickerCard(
    title: String,
    blurb: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    preview: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.06f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
        ) {
            preview()
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, "Selected", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
        )
        Text(
            blurb,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}
