package com.ripple.player.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.ripple.player.data.AudioItem
import com.ripple.player.data.MediaRepository
import com.ripple.player.data.VideoItem
import com.ripple.player.playback.PlaybackService
import com.ripple.player.ui.visualizer.VisualizerKind
import com.ripple.player.util.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

data class NowPlayingState(
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val artworkUri: Uri? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
) {
    val hasItem: Boolean get() = mediaId != null
}

private const val SHORT_CLIP_MS = 30_000L

data class QueueEntry(
    /** Position in the player's media item list (not the shuffled play order). */
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val isCurrent: Boolean,
)

class MusicViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = MediaRepository(app)
    private val prefs = Prefs(app)

    private val _songs = MutableStateFlow<List<AudioItem>>(emptyList())
    val songs: StateFlow<List<AudioItem>> = _songs

    private val _videos = MutableStateFlow<List<VideoItem>>(emptyList())
    val videos: StateFlow<List<VideoItem>> = _videos

    var loading by mutableStateOf(false)
        private set

    var controller by mutableStateOf<MediaController?>(null)
        private set

    var nowPlaying by mutableStateOf(NowPlayingState())
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            nowPlaying = readState(player)
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) readQueue(player)
        }
    }

    init {
        viewModelScope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val c = MediaController.Builder(app, token).buildAsync().await()
            c.addListener(listener)
            controller = c
            nowPlaying = readState(c)
            readQueue(c)
        }
    }

    private var allSongs: List<AudioItem> = emptyList()

    /** Clips under 30 s (voice notes, ringtones, WhatsApp audio) are hidden unless asked for. */
    var showShortClips by mutableStateOf(prefs.showShortClips)
        private set

    var hiddenShortClips by mutableStateOf(0)
        private set

    fun toggleShortClips() {
        val show = !showShortClips
        showShortClips = show
        prefs.showShortClips = show
        applySongFilter()
    }

    private fun applySongFilter() {
        // Duration 0 means MediaStore could not read it: keep those, they may be real songs.
        val short = allSongs.filter { it.durationMs in 1 until SHORT_CLIP_MS }
        hiddenShortClips = short.size
        _songs.value = if (showShortClips) allSongs else allSongs - short.toSet()
    }

    fun refresh() {
        viewModelScope.launch {
            loading = true
            try {
                allSongs = repository.loadAudio()
                applySongFilter()
                _videos.value = withKnownDurations(repository.loadVideos())
            } finally {
                loading = false
            }
            probeMissingDurations()
        }
    }

    private fun withKnownDurations(videos: List<VideoItem>): List<VideoItem> = videos.map { v ->
        if (v.durationMs > 0) v
        else prefs.probedDuration(v.id, v.sizeBytes, v.dateModified).takeIf { it > 0 }?.let { v.copy(durationMs = it) } ?: v
    }

    /** Fills in durations MediaStore could not read, one file at a time, and caches them. */
    private suspend fun probeMissingDurations() {
        val missing = _videos.value.filter {
            it.durationMs <= 0 && prefs.probedDuration(it.id, it.sizeBytes, it.dateModified) < 0
        }
        for (v in missing) {
            val d = repository.probeDuration(v.uri)
            // 0 = unreadable right now; it is retried only after the file changes.
            prefs.saveProbedDuration(v.id, v.sizeBytes, v.dateModified, d)
            if (d > 0) _videos.value = _videos.value.map { if (it.id == v.id) it.copy(durationMs = d) else it }
        }
    }

    fun playSongs(list: List<AudioItem>, startIndex: Int) {
        val c = controller ?: return
        c.setMediaItems(list.map { it.toMediaItem() }, startIndex, 0L)
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() = controller?.seekToNext()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) = controller?.seekTo(ms)

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // ---------- Visualizer ----------

    var visualizer by mutableStateOf(VisualizerKind.fromName(prefs.visualizer))
        private set

    fun selectVisualizer(kind: VisualizerKind) {
        visualizer = kind
        prefs.visualizer = kind.name
    }

    fun cycleVisualizer(step: Int) {
        val all = VisualizerKind.entries
        selectVisualizer(all[(visualizer.ordinal + step).mod(all.size)])
    }

    // ---------- Queue ----------

    /** The queue in the order it will actually play (respects shuffle), current item included. */
    var queue by mutableStateOf<List<QueueEntry>>(emptyList())
        private set

    /** What plays after the current item (respects shuffle and repeat), or null at the end. */
    var upNext by mutableStateOf<QueueEntry?>(null)
        private set

    fun playQueueItem(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0L)
        c.play()
    }

    fun removeQueueItem(index: Int) {
        controller?.removeMediaItem(index)
    }

    /** Moves an item in the underlying list. Only offered while shuffle is off, where that is the play order. */
    fun moveQueueItem(from: Int, to: Int) {
        if (from != to) controller?.moveMediaItem(from, to)
    }

    private fun readQueue(p: Player) {
        val timeline = p.currentTimeline
        if (timeline.isEmpty) {
            queue = emptyList(); upNext = null; return
        }
        val shuffle = p.shuffleModeEnabled
        val order = ArrayList<Int>(timeline.windowCount)
        var i = timeline.getFirstWindowIndex(shuffle)
        while (i != C.INDEX_UNSET && order.size < timeline.windowCount) {
            order += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle)
        }
        val current = p.currentMediaItemIndex
        queue = order.map { idx -> entryFor(p, idx, current) }
        upNext = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET && it != current }?.let { entryFor(p, it, current) }
    }

    private fun entryFor(p: Player, index: Int, current: Int): QueueEntry {
        val item = p.getMediaItemAt(index)
        val md = item.mediaMetadata
        return QueueEntry(
            index = index,
            mediaId = item.mediaId,
            title = md.title?.toString() ?: "Unknown",
            artist = md.artist?.toString() ?: "",
            durationMs = md.durationMs ?: 0L,
            isCurrent = index == current,
        )
    }

    private fun readState(p: Player): NowPlayingState {
        val item = p.currentMediaItem ?: return NowPlayingState(shuffle = p.shuffleModeEnabled, repeatMode = p.repeatMode)
        val md = p.mediaMetadata
        return NowPlayingState(
            mediaId = item.mediaId,
            title = md.title?.toString() ?: "",
            artist = md.artist?.toString() ?: "",
            artworkUri = md.artworkUri,
            isPlaying = p.isPlaying,
            durationMs = p.duration.coerceAtLeast(0L),
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
        )
    }

    override fun onCleared() {
        controller?.run {
            removeListener(listener)
            release()
        }
        super.onCleared()
    }
}
