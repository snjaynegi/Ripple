package com.ripple.player.video

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.ripple.player.audio.SoundSource
import com.ripple.player.playback.SoundProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.ripple.player.subtitle.ExternalSubtitles
import com.ripple.player.subtitle.SubtitleStyle
import com.ripple.player.ui.theme.RippleTheme
import com.ripple.player.util.Prefs
import java.util.Locale

@OptIn(UnstableApi::class)
class VideoPlayerActivity : ComponentActivity() {

    companion object {
        private const val MAX_SUBTITLE_BYTES = 10 * 1024 * 1024
        private const val ACTION_PIP_CONTROL = "com.ripple.player.PIP_CONTROL"
        private const val EXTRA_PIP_CONTROL = "control"
        private const val PIP_TOGGLE = 1
        private const val PIP_REWIND = 2
        private const val PIP_FORWARD = 3
        private const val VIDEO_CHANNEL = "video_playback"
        private const val VIDEO_NOTIFICATION_ID = 2001
    }

    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var prefs: Prefs
    private lateinit var subtitleStyle: SubtitleStyle
    private val subtitles = ExternalSubtitles()

    private val inPip = mutableStateOf(false)
    private val title = mutableStateOf("")
    private val resumedFrom = mutableLongStateOf(0L)
    private var videoUri: Uri? = null
    private var userChoseOrientation = false

    private var autoSubtitleChecked = false
    private var resumeAfterPicker = false

    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadSubtitle(uri)
        // onStop paused the video while the file picker was open; carry on where we were.
        if (resumeAfterPicker) player.play()
        resumeAfterPicker = false
    }

    private fun launchSubtitlePicker() {
        resumeAfterPicker = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        pickSubtitle.launch(arrayOf("*/*"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        subtitleStyle = SubtitleStyle(prefs)
        goFullscreen()

        player = ExoPlayer.Builder(
            this,
            object : DefaultRenderersFactory(this) {
                // Same sound settings as music (Auto mode uses the Movie profile here).
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(SoundProcessor(SoundSource.VIDEO)))
                    .build()
            }.setEnableDecoderFallback(true)
        )
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()

        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (userChoseOrientation || videoSize.width == 0 || videoSize.height == 0) return
                val landscape = videoSize.width * videoSize.pixelWidthHeightRatio >= videoSize.height
                requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) videoUri?.let { prefs.clearResumePosition(it.toString()) }
                refreshPipActions()
                updateNotification()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                refreshPipActions()
                updateNotification()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                updateNotification()
            }

            override fun onTracksChanged(tracks: Tracks) {
                autoSelectEmbeddedSubtitles(tracks)
            }
        })

        // The video gets its own media session, so headset buttons, the lock screen and the
        // system media controls drive the video (not the music queue) while it is open.
        val reopen = PendingIntent.getActivity(
            this, 0,
            Intent(this, VideoPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mediaSession = MediaSession.Builder(this, player).setId("ripple_video").setSessionActivity(reopen).build()
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this, pipReceiver, IntentFilter(ACTION_PIP_CONTROL), ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        openVideo(intent)

        setContent {
            RippleTheme {
                VideoPlayerScreen(
                    player = player,
                    title = title.value,
                    inPip = inPip.value,
                    subtitles = subtitles,
                    style = subtitleStyle,
                    resumedFromMs = resumedFrom.longValue,
                    onPickSubtitle = ::launchSubtitlePicker,
                    onToggleOrientation = ::toggleOrientation,
                    onEnterPip = ::enterPip,
                    onBack = ::finish,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Opened from the notification / media controls: just come back to the current video.
        if (intent.data == null || intent.data == videoUri) return
        setIntent(intent)
        saveProgress()
        openVideo(intent)
    }

    private fun openVideo(intent: Intent) {
        // This activity is exported for "Open with". Only content:// is played, and the title
        // always comes from the file itself, never from whoever sent the intent.
        val uri = intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT } ?: run { finish(); return }
        videoUri = uri
        title.value = queryDisplayName(uri)?.substringBeforeLast('.') ?: "Video"
        subtitles.clear()
        userChoseOrientation = false
        autoSubtitleChecked = false

        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title.value)
                        .setArtist("Ripple • Video")
                        .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                        .build()
                )
                .build()
        )

        val saved = prefs.resumePosition(uri.toString())
        resumedFrom.longValue = if (saved > 5_000) saved else 0L
        if (saved > 5_000) player.seekTo(saved)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * ExoPlayer only turns on subtitles that are forced or match a preferred language, so a
     * Hindi-only track on an English phone stayed off. Once per video, if the user has not
     * switched subtitles off, pick the track in the phone's language, else the first one.
     */
    private fun autoSelectEmbeddedSubtitles(tracks: Tracks) {
        if (autoSubtitleChecked || tracks.isEmpty) return
        val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
        if (textGroups.isEmpty()) return
        autoSubtitleChecked = true
        if (!subtitleStyle.autoEmbedded || subtitles.isLoaded) return
        if (textGroups.any { it.isSelected }) return
        val lang = Locale.getDefault().language
        val group = textGroups.firstOrNull { g ->
            (0 until g.length).any { g.getTrackFormat(it).language?.startsWith(lang) == true }
        } ?: textGroups.first()
        val index = (0 until group.length).firstOrNull { group.isTrackSupported(it) } ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
    }

    private fun loadSubtitle(uri: Uri) {
        try {
            val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
            if (size > MAX_SUBTITLE_BYTES) {
                subtitles.showError("That file is too large to be a subtitle file.")
                return
            }
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            subtitles.load(queryDisplayName(uri) ?: "subtitles.srt", bytes)
            if (subtitles.isLoaded) {
                // External subtitles replace any embedded track.
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
        } catch (e: Exception) {
            subtitles.showError("Could not open file: ${e.message}")
        }
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        uri.lastPathSegment
    }

    private fun toggleOrientation() {
        userChoseOrientation = true
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun goFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /**
     * Explicit PiP buttons that drive *this* video player. Without them the system falls back to
     * the app's active media session, which is the music service, so "play" in PiP resumed the song.
     */
    private fun pipParams(): PictureInPictureParams {
        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            val r = size.width.toFloat() / size.height
            when {
                r > 2.39f -> Rational(239, 100)
                r < 1 / 2.39f -> Rational(100, 239)
                else -> Rational(size.width, size.height)
            }
        } else Rational(16, 9)
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        val actions = listOf(
            pipAction(PIP_REWIND, android.R.drawable.ic_media_rew, "Back 10 seconds"),
            if (playing) pipAction(PIP_TOGGLE, android.R.drawable.ic_media_pause, "Pause")
            else pipAction(PIP_TOGGLE, android.R.drawable.ic_media_play, "Play"),
            pipAction(PIP_FORWARD, android.R.drawable.ic_media_ff, "Forward 10 seconds"),
        )
        return PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(actions).build()
    }

    private fun controlIntent(code: Int): PendingIntent = PendingIntent.getBroadcast(
        this, code,
        Intent(ACTION_PIP_CONTROL).setPackage(packageName).putExtra(EXTRA_PIP_CONTROL, code),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun pipAction(code: Int, icon: Int, label: String): RemoteAction =
        RemoteAction(Icon.createWithResource(this, icon), label, label, controlIntent(code))

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(VIDEO_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(VIDEO_CHANNEL, "Video playback", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    /**
     * Media notification for the video, so the notification shade and the system media controls
     * show the movie that is playing instead of the paused song.
     */
    @SuppressLint("MissingPermission") // posting is skipped below when the permission is missing
    private fun updateNotification() {
        if (isFinishing || isDestroyed || videoUri == null) return
        val nmc = NotificationManagerCompat.from(this)
        if (!nmc.areNotificationsEnabled()) return
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        val notification = NotificationCompat.Builder(this, VIDEO_CHANNEL)
            .setSmallIcon(androidx.media3.session.R.drawable.media3_notification_small_icon)
            .setContentTitle(title.value)
            .setContentText("Video")
            .setContentIntent(mediaSession.sessionActivity)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(android.R.drawable.ic_media_rew, "Back 10 seconds", controlIntent(PIP_REWIND))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                controlIntent(PIP_TOGGLE),
            )
            .addAction(android.R.drawable.ic_media_ff, "Forward 10 seconds", controlIntent(PIP_FORWARD))
            .setStyle(MediaStyleNotificationHelper.MediaStyle(mediaSession).setShowActionsInCompactView(0, 1, 2))
            .build()
        runCatching { nmc.notify(VIDEO_NOTIFICATION_ID, notification) }
    }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(EXTRA_PIP_CONTROL, 0)) {
                PIP_TOGGLE -> if (player.isPlaying) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.play()
                }
                PIP_REWIND -> player.seekBack()
                PIP_FORWARD -> player.seekForward()
            }
        }
    }

    private fun refreshPipActions() {
        if (isInPictureInPictureMode) runCatching { setPictureInPictureParams(pipParams()) }
    }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player.isPlaying) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) goFullscreen()
    }

    // Saved here too: the home screen resumes before this activity stops, and reads it at once.
    override fun onPause() {
        super.onPause()
        saveProgress()
    }

    override fun onStop() {
        super.onStop()
        player.pause()
        saveProgress()
    }

    private fun saveProgress() {
        val uri = videoUri ?: return
        val pos = player.currentPosition
        val dur = player.duration
        val finished = dur != C.TIME_UNSET && dur > 0 && pos > dur - 10_000
        if (finished) prefs.clearResumePosition(uri.toString())
        else if (pos > 5_000) prefs.saveResumePosition(uri.toString(), pos)
        prefs.saveLastVideo(
            Prefs.LastVideo(
                uri = uri.toString(),
                title = title.value,
                positionMs = if (finished || pos <= 5_000) 0L else pos,
                durationMs = if (dur == C.TIME_UNSET) 0L else dur.coerceAtLeast(0L),
                at = System.currentTimeMillis(),
            )
        )
    }

    override fun onDestroy() {
        NotificationManagerCompat.from(this).cancel(VIDEO_NOTIFICATION_ID)
        unregisterReceiver(pipReceiver)
        mediaSession.release()
        player.release()
        super.onDestroy()
    }
}
