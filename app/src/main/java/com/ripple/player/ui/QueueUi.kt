package com.ripple.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ripple.player.util.formatTime
import kotlin.math.roundToInt

private val ROW_HEIGHT = 64.dp

/**
 * One-line "what's next" bar for the bottom of Now Playing. Tap it, or swipe it up,
 * to open the full queue.
 */
@Composable
fun UpNextBar(next: QueueEntry?, queueSize: Int, onOpenQueue: () -> Unit, modifier: Modifier = Modifier) {
    val open by rememberUpdatedState(onOpenQueue)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenQueue)
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onVerticalDrag = { change, amount -> dragged += amount; change.consume() },
                    onDragEnd = { if (dragged < -24f) open() },
                )
            },
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // Drag handle: hints that the bar pulls up into the queue.
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 32.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "UP NEXT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (next != null) {
                        Text(next.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (next.artist.isNotEmpty()) {
                            Text(
                                next.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            "End of queue",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (next != null && next.durationMs > 0) {
                    Text(
                        formatTime(next.durationMs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Icon(Icons.Rounded.QueueMusic, "Queue ($queueSize songs)", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Full queue in play order. Tap a song to play it, swipe left to remove it,
 * drag the handle to reorder (only with shuffle off, where list order is play order).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: List<QueueEntry>,
    shuffle: Boolean,
    onPlay: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
                Text("Queue", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (queue.size == 1) "1 song" else "${queue.size} songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (shuffle) "Shuffle is on, so this is the shuffled order. Turn shuffle off to reorder."
                else "Drag ≡ to reorder · swipe left to remove",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )

            val currentPos = queue.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentPos - 1).coerceAtLeast(0))
            val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }

            // Drag-to-reorder state, in play-order positions.
            var dragFrom by remember { mutableStateOf<Int?>(null) }
            var dragOffset by remember { mutableFloatStateOf(0f) }
            val dragTarget = dragFrom?.let { (it + (dragOffset / rowPx).roundToInt()).coerceIn(0, queue.lastIndex) }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            ) {
                itemsIndexed(queue, key = { _, e -> "${e.mediaId}#${e.index}" }) { pos, entry ->
                    // Rows between the dragged row and its target slide over to make room.
                    val shift = when {
                        dragFrom == null || dragTarget == null || pos == dragFrom -> 0f
                        dragFrom!! < pos && pos <= dragTarget -> -rowPx
                        dragTarget <= pos && pos < dragFrom!! -> rowPx
                        else -> 0f
                    }
                    val animatedShift by animateFloatAsState(shift, label = "queueShift")
                    val isDragged = pos == dragFrom

                    Box(
                        Modifier
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer { translationY = if (isDragged) dragOffset else animatedShift }
                            .then(if (isDragged) Modifier.shadow(8.dp) else Modifier)
                    ) {
                        QueueRow(
                            entry = entry,
                            canReorder = !shuffle && queue.size > 1,
                            onPlay = { onPlay(entry.index) },
                            onRemove = { onRemove(entry.index) },
                            onDragStart = { dragFrom = pos; dragOffset = 0f },
                            onDrag = { dragOffset += it },
                            onDragEnd = {
                                val from = dragFrom
                                val to = dragTarget
                                dragFrom = null
                                dragOffset = 0f
                                // Shuffle is off here, so play-order positions equal list indices.
                                if (from != null && to != null && from != to) onMove(queue[from].index, queue[to].index)
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueRow(
    entry: QueueEntry,
    canReorder: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onRemove(); true
            } else false
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        // The song that is playing cannot be swiped away.
        enableDismissFromEndToStart = !entry.isCurrent,
        backgroundContent = {
            // Only while a swipe is under way; at rest nothing may show behind the row.
            if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) Row(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Remove", color = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(ROW_HEIGHT)
                .background(
                    // Opaque: a translucent tint would let the red "Remove" layer show through.
                    if (entry.isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        .compositeOver(MaterialTheme.colorScheme.surfaceContainer)
                    else MaterialTheme.colorScheme.surfaceContainer
                )
                .clickable(onClick = onPlay)
                .padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (entry.isCurrent) {
                Icon(Icons.Rounded.GraphicEq, "Now playing", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (entry.isCurrent) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (entry.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (entry.artist.isNotEmpty()) {
                    Text(
                        entry.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (entry.durationMs > 0) {
                Text(
                    formatTime(entry.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canReorder) {
                // pointerInput outlives recompositions: read the newest callbacks, not the first ones.
                val start by rememberUpdatedState(onDragStart)
                val drag by rememberUpdatedState(onDrag)
                val end by rememberUpdatedState(onDragEnd)
                Box(
                    Modifier
                        .size(48.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { start() },
                                onDrag = { change, amount -> change.consume(); drag(amount.y) },
                                onDragEnd = { end() },
                                onDragCancel = { end() },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Spacer(Modifier.width(16.dp))
            }
        }
    }
}
