package com.ripple.player.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.ripple.player.data.AudioItem
import com.ripple.player.data.Bloom
import com.ripple.player.data.BloomAnalyzer
import com.ripple.player.data.BloomStore
import com.ripple.player.data.MediaRepository
import com.ripple.player.data.VideoItem
import com.ripple.player.playback.PlaybackService
import com.ripple.player.ui.visualizer.MeteorStyle
import com.ripple.player.ui.visualizer.RidgelineTime
import com.ripple.player.ui.visualizer.SolarisStyle
import com.ripple.player.ui.visualizer.VisualizerKind
import com.ripple.player.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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

/** Titles no person chose: hashes, UUIDs, WhatsApp and recorder file names. */
private val MACHINE_NAME = Regex(
    """^(?:[0-9a-f]{16,}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-.*|(?:AUD|PTT)-\d{8}-WA\d+.*|REC\d{6,}.*|Voice\s?\d{3,}.*)$""",
    RegexOption.IGNORE_CASE,
)

private val FRAGMENT_FOLDERS = setOf(
    "whatsapp audio", "whatsapp voice notes", "voice recorder", "recordings", "call", "call recordings", "callrecord",
)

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
            if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                rememberLastSong(player)
            }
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

    /**
     * Voice notes, short clips and files with machine-made names. They are kept out of the song
     * list and shown together on the Fragments screen instead.
     */
    private val _fragments = MutableStateFlow<List<AudioItem>>(emptyList())
    val fragments: StateFlow<List<AudioItem>> = _fragments

    private fun isFragment(s: AudioItem): Boolean =
        // Duration 0 means MediaStore could not read it: those may be real songs, so length alone does not decide.
        s.durationMs in 1 until SHORT_CLIP_MS ||
            MACHINE_NAME.matches(s.title.trim()) ||
            s.folder?.lowercase() in FRAGMENT_FOLDERS

    fun refresh() {
        viewModelScope.launch { reload() }
    }

    suspend fun reload() {
        loading = true
        try {
            val all = repository.loadAudio()
            val (frag, real) = all.partition(::isFragment)
            _songs.value = real
            _fragments.value = frag
            lastSong = all.firstOrNull { it.id == prefs.lastSongId }
            startBlooms(real + frag)
            _videos.value = withKnownDurations(repository.loadVideos())
        } finally {
            loading = false
        }
        probeMissingDurations()
    }

    // ---------- Song blooms ----------

    private val bloomStore = BloomStore(app)

    /** Measured blooms by song id; songs not measured yet are missing and draw a plain mark. */
    val blooms = mutableStateMapOf<Long, Bloom>()

    private var bloomJob: Job? = null

    /** Loads saved blooms, then measures the rest one song at a time in the background (songs first). */
    private fun startBlooms(all: List<AudioItem>) {
        for (s in all) if (s.id !in blooms) bloomStore.get(s)?.let { blooms[s.id] = it }
        val todo = all.filter { !bloomStore.isKnown(it) }
        bloomJob?.cancel()
        if (todo.isEmpty()) return
        val context = getApplication<Application>()
        bloomJob = viewModelScope.launch(Dispatchers.Default) {
            for (s in todo) {
                ensureActive()
                val bloom = BloomAnalyzer.analyze(context, s.uri, s.durationMs)
                bloomStore.put(s, bloom)
                if (bloom != null) withContext(Dispatchers.Main) { blooms[s.id] = bloom }
            }
        }
    }

    // ---------- Resume dock ----------

    /** The song played last, if it is still on the device. */
    var lastSong by mutableStateOf<AudioItem?>(null)
        private set

    var lastSongPositionMs by mutableLongStateOf(prefs.lastSongPosition)
        private set

    var lastSongAt by mutableLongStateOf(prefs.lastSongAt)
        private set

    var lastVideo by mutableStateOf(prefs.lastVideo())
        private set

    /** Bumped when the home screen comes back, so saved video progress is read again. */
    var progressTick by mutableIntStateOf(0)
        private set

    fun onHomeResumed() {
        lastVideo = prefs.lastVideo()
        progressTick++
    }

    /** Fraction of a video already watched, or null if it has no saved position. */
    fun videoProgress(v: VideoItem): Float? {
        val pos = prefs.resumePosition(v.uri.toString())
        return if (pos > 0 && v.durationMs > 0) (pos.toFloat() / v.durationMs).coerceIn(0f, 1f) else null
    }

    fun resumeLastSong() {
        val s = lastSong ?: return
        val list = if (s in _songs.value) _songs.value else _fragments.value
        val index = list.indexOf(s).takeIf { it >= 0 } ?: return
        playSongs(list, index, lastSongPositionMs)
    }

    private fun rememberLastSong(p: Player) {
        val id = p.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        val pos = p.currentPosition
        prefs.saveLastSong(id, pos)
        lastSongPositionMs = pos
        lastSongAt = prefs.lastSongAt
        if (lastSong?.id != id) {
            lastSong = (_songs.value + _fragments.value).firstOrNull { it.id == id } ?: lastSong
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

    fun playSongs(list: List<AudioItem>, startIndex: Int, startPositionMs: Long = 0L) {
        val c = controller ?: return
        c.setMediaItems(list.map { it.toMediaItem() }, startIndex, startPositionMs)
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

    var solarisStyle by mutableStateOf(SolarisStyle.fromName(prefs.solarisStyle))
        private set

    /** Picking a Solaris look also switches to Solaris. */
    fun selectSolarisStyle(style: SolarisStyle) {
        solarisStyle = style
        prefs.solarisStyle = style.name
        selectVisualizer(VisualizerKind.SOLARIS)
    }

    var meteorStyle by mutableStateOf(MeteorStyle.fromName(prefs.meteorStyle))
        private set

    /** Picking a Falling Meteor style also switches to it. */
    fun selectMeteorStyle(style: MeteorStyle) {
        meteorStyle = style
        prefs.meteorStyle = style.name
        selectVisualizer(VisualizerKind.METEOR)
    }

    var ridgelineTime by mutableStateOf(RidgelineTime.fromName(prefs.ridgelineTime))
        private set

    /** Picking a Ridgeline time of day also switches to Ridgeline. */
    fun selectRidgelineTime(time: RidgelineTime) {
        ridgelineTime = time
        prefs.ridgelineTime = time.name
        selectVisualizer(VisualizerKind.RIDGELINE)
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
            if (currentMediaItem != null) rememberLastSong(this)
            removeListener(listener)
            release()
        }
        super.onCleared()
    }
}
