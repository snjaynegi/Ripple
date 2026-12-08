package com.ripple.player.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.media.MediaMetadataRetriever
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private val ALBUM_ART_BASE: Uri = Uri.parse("content://media/external/audio/albumart")

data class AudioItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    /** From MediaStore (Android 11+); the player also reads the file's own tag. */
    val genre: String? = null,
    /** Folder the file sits in ("Download", "WhatsApp Audio"), when MediaStore knows it. */
    val folder: String? = null,
    /** False when [artist] is only a stand-in (the folder name, or "Unknown artist"). */
    val hasArtistTag: Boolean = true,
) {
    val artworkUri: Uri get() = ContentUris.withAppendedId(ALBUM_ART_BASE, albumId)

    fun toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(uri)
            // MediaController strips the playback URI; the session restores it from here.
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(artworkUri)
                    .setGenre(genre)
                    .setDurationMs(durationMs.takeIf { it > 0 })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build()
            )
            .build()
}

data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val folder: String,
    /** Seconds since epoch; changes while a file is still being downloaded or rewritten. */
    val dateModified: Long = 0L,
)

class MediaRepository(private val context: Context) {

    suspend fun loadAudio(): List<AudioItem> = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val hasFolder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val hasGenre = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection = listOfNotNull(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            if (hasFolder) MediaStore.Audio.Media.BUCKET_DISPLAY_NAME else null,
            if (hasGenre) MediaStore.Audio.Media.GENRE else null,
        ).toTypedArray()
        val items = ArrayList<AudioItem>()
        context.contentResolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val folderCol = if (hasFolder) c.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME) else -1
            val genreCol = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val artist = c.getString(artistCol)
                val folder = if (folderCol >= 0) c.getString(folderCol)?.takeIf { it.isNotBlank() } else null
                val tagged = !artist.isNullOrBlank() && artist != "<unknown>"
                items += AudioItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = c.getString(titleCol) ?: "Unknown",
                    // No artist tag: the folder ("WhatsApp Audio", "Download") says more than "Unknown artist".
                    artist = when {
                        tagged -> artist!!
                        folder != null -> folder
                        else -> "Unknown artist"
                    },
                    album = c.getString(albumCol) ?: "",
                    albumId = c.getLong(albumIdCol),
                    durationMs = c.getLong(durCol),
                    genre = if (genreCol >= 0) c.getString(genreCol)?.takeIf { it.isNotBlank() } else null,
                    folder = folder,
                    hasArtistTag = tagged,
                )
            }
        }
        items
    }

    /**
     * Duration for a video MediaStore could not parse (it reports NULL for some MKVs).
     * Tries Android's retriever first, then ExoPlayer, which can read containers the system
     * scanner gives up on. Only the container is parsed; nothing is decoded. Returns 0 if unknown.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun probeDuration(uri: Uri): Long {
        val fromRetriever = withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().run {
                    try {
                        setDataSource(context, uri)
                        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } finally {
                        release()
                    }
                }
            }.getOrDefault(0L)
        }
        if (fromRetriever > 0) return fromRetriever

        return withContext(Dispatchers.Main) {
            val player = ExoPlayer.Builder(context).build()
            try {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                player.setMediaItem(MediaItem.fromUri(uri))
                withTimeoutOrNull(8_000) {
                    suspendCancellableCoroutine { cont ->
                        val listener = object : Player.Listener {
                            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                                val d = player.duration
                                if (d != C.TIME_UNSET && d > 0 && cont.isActive) {
                                    player.removeListener(this)
                                    cont.resume(d)
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                player.removeListener(this)
                                if (cont.isActive) cont.resume(0L)
                            }
                        }
                        player.addListener(listener)
                        cont.invokeOnCancellation { player.removeListener(listener) }
                        player.prepare()
                    }
                } ?: 0L
            } finally {
                player.release()
            }
        }
    }

    suspend fun loadVideos(): List<VideoItem> = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DATE_MODIFIED,
        )
        val items = ArrayList<VideoItem>()
        context.contentResolver.query(
            collection, projection, null, null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val wCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val hCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
            val folderCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            val modCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                items += VideoItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = c.getString(nameCol)?.substringBeforeLast('.') ?: "Video",
                    durationMs = c.getLong(durCol),
                    sizeBytes = c.getLong(sizeCol),
                    width = c.getInt(wCol),
                    height = c.getInt(hCol),
                    folder = c.getString(folderCol) ?: "",
                    dateModified = c.getLong(modCol),
                )
            }
        }
        items
    }
}
