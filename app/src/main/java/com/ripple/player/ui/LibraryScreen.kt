package com.ripple.player.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.ripple.player.data.AudioItem
import com.ripple.player.data.VideoItem
import com.ripple.player.util.formatSize
import com.ripple.player.util.formatTime
import com.ripple.player.video.VideoPlayerActivity

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.POST_NOTIFICATIONS,
    ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

private fun hasMediaPermission(context: Context): Boolean {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        granted(Manifest.permission.READ_MEDIA_AUDIO) || granted(Manifest.permission.READ_MEDIA_VIDEO)
    else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
fun RippleApp(vm: MusicViewModel = viewModel()) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMediaPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasMediaPermission(context)
        if (granted) vm.refresh()
    }
    LaunchedEffect(Unit) {
        if (granted) vm.refresh() else launcher.launch(requiredPermissions())
    }

    var showNowPlaying by rememberSaveable { mutableStateOf(false) }

    if (!granted) {
        PermissionScreen { launcher.launch(requiredPermissions()) }
        return
    }

    var showSound by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LibraryScreen(vm, onOpenNowPlaying = { showNowPlaying = true }, onOpenSound = { showSound = true })
        AnimatedVisibility(
            visible = showNowPlaying && vm.nowPlaying.hasItem,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            NowPlayingScreen(vm, onClose = { showNowPlaying = false }, onOpenSound = { showSound = true })
        }
        AnimatedVisibility(
            visible = showSound,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            SoundScreen(onClose = { showSound = false })
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(
            "Ripple needs access to your music and videos to show your library.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("Allow access") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(vm: MusicViewModel, onOpenNowPlaying: () -> Unit, onOpenSound: () -> Unit) {
    val songs by vm.songs.collectAsStateWithLifecycle()
    val videos by vm.videos.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Ripple", fontWeight = FontWeight.Bold, fontSize = 26.sp) },
                actions = {
                    IconButton(onClick = onOpenSound) { Icon(Icons.Rounded.Tune, "Sound settings") }
                    IconButton(onClick = vm::refresh) { Icon(Icons.Rounded.Refresh, "Refresh") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (vm.nowPlaying.hasItem) MiniPlayer(vm, onOpenNowPlaying)
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Songs (${songs.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Videos (${videos.size})") })
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    vm.loading && songs.isEmpty() && videos.isEmpty() ->
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    tab == 0 -> SongList(
                        songs, vm.nowPlaying.mediaId,
                        hiddenShortClips = vm.hiddenShortClips,
                        showingShortClips = vm.showShortClips,
                        onToggleShortClips = vm::toggleShortClips,
                    ) { index -> vm.playSongs(songs, index) }
                    else -> VideoList(videos) { video ->
                        context.startActivity(
                            Intent(context, VideoPlayerActivity::class.java)
                                .setData(video.uri)
                                .putExtra(VideoPlayerActivity.EXTRA_TITLE, video.title)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SongList(
    songs: List<AudioItem>,
    currentId: String?,
    hiddenShortClips: Int,
    showingShortClips: Boolean,
    onToggleShortClips: () -> Unit,
    onPlay: (Int) -> Unit,
) {
    if (songs.isEmpty() && hiddenShortClips == 0) return EmptyState("No songs found on this device.")
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        if (hiddenShortClips > 0) {
            item(key = "short_clips_header") {
                val clips = if (hiddenShortClips == 1) "1 clip" else "$hiddenShortClips clips"
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (showingShortClips) "Showing $clips under 30 s" else "$clips under 30 s hidden",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onToggleShortClips) { Text(if (showingShortClips) "Hide" else "Show") }
                }
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
            val current = song.id.toString() == currentId
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPlay(index) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(
                    model = song.artworkUri,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (current) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text(
                        song.artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    formatTime(song.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun VideoList(videos: List<VideoItem>, onOpen: (VideoItem) -> Unit) {
    if (videos.isEmpty()) return EmptyState("No videos found on this device.")
    val context = LocalContext.current
    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        items(videos, key = { it.id }) { video ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(video) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(128.dp)
                        .height(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    Artwork(
                        model = remember(video.uri) {
                            // A frame 10% in avoids the black fade-in at the very start of most videos.
                            val frameMs = if (video.durationMs > 0) (video.durationMs / 10).coerceIn(1_000L, 300_000L) else 2_000L
                            ImageRequest.Builder(context).data(video.uri).videoFrameMillis(frameMs).build()
                        },
                        placeholder = Icons.Rounded.Movie,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Text(
                        formatTime(video.durationMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        video.height.takeIf { it > 0 }?.let { "${it}p" },
                        formatSize(video.sizeBytes).ifEmpty { null },
                        video.folder.ifEmpty { null },
                    ).joinToString(" • ")
                    Text(
                        meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(vm: MusicViewModel, onOpen: () -> Unit) {
    val np = vm.nowPlaying
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .clickable(onClick = onOpen)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                model = np.artworkUri,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(np.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    np.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = vm::togglePlay) {
                Icon(if (np.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause")
            }
            IconButton(onClick = { vm.next() }) { Icon(Icons.Rounded.SkipNext, "Next") }
        }
    }
}
