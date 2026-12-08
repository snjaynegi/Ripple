package com.ripple.player.playback

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.common.MediaMetadata
import com.ripple.player.MainActivity
import com.ripple.player.audio.SoundEngine
import com.ripple.player.audio.SoundSource

/** Background music playback with a media notification and lock-screen controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        SoundEngine.init(this)

        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                // EQ first, so the visualizer shows the sound as it is actually heard.
                .setAudioProcessors(arrayOf(SoundProcessor(SoundSource.MUSIC), TeeAudioProcessor(AudioTap)))
                .build()
        }

        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                when (reason) {
                    Player.DISCONTINUITY_REASON_SEEK,
                    Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT -> AudioTap.expectFlushAt(newPosition.positionMs)
                    Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> AudioTap.invalidateAnchor()
                    else -> Unit
                }
            }

            // Genre comes from the file's own tags (ID3 TCON etc.) or MediaStore, whichever is known.
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                SoundEngine.onMusicGenre(mediaMetadata.genre?.toString())
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                ) {
                    AudioTap.expectFlushAt(player.currentPosition)
                }
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            // Songs without album art get Ripple's cover on the notification and lock screen.
            .setBitmapLoader(FallbackBitmapLoader(this, CacheBitmapLoader(DataSourceBitmapLoader(this))))
            .setCallback(object : MediaSession.Callback {
                // The service is exported so the system can reach it. Only Ripple itself and
                // controllers the system trusts (notification, lock screen, Bluetooth, Auto)
                // may connect; any other app could otherwise drive playback and read the queue.
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult {
                    val allowed = controller.packageName == packageName ||
                        controller.isTrusted ||
                        session.isMediaNotificationController(controller) ||
                        session.isAutoCompanionController(controller) ||
                        session.isAutomotiveController(controller)
                    return if (allowed) MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()
                    else MediaSession.ConnectionResult.reject()
                }

                // Songs come from the media library as content:// URIs; nothing else is played.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> =
                    Futures.immediateFuture(
                        mediaItems.mapNotNull { item ->
                            val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
                            if (uri?.scheme == ContentResolver.SCHEME_CONTENT) item.buildUpon().setUri(uri).build()
                            else null
                        }.toMutableList()
                    )
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
