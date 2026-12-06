package com.ripple.player.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Receives the decoded PCM of whatever the music player is playing (via a TeeAudioProcessor in
 * the audio sink), downmixes it to mono and keeps the most recent ~1.4 s in a ring buffer.
 *
 * Because it sits inside the player, no RECORD_AUDIO permission is needed and the data is exact.
 * Audio is processed before it reaches the AudioTrack buffer, so the newest samples are *ahead* of
 * what the user hears; [readAt] compensates by estimating that latency from the playback position.
 */
@OptIn(UnstableApi::class)
object AudioTap : TeeAudioProcessor.AudioBufferSink {

    private const val CAPACITY = 1 shl 16 // mono frames

    private val lock = Any()
    private val ring = FloatArray(CAPACITY)
    private var written = 0L // frames written since the last flush
    private var channels = 2
    private var encoding = C.ENCODING_INVALID

    @Volatile
    var sampleRate = 44_100
        private set

    // Content position (ms) of frame 0 after the next/last flush. Set from the player thread.
    @Volatile private var pendingAnchorMs = -1L
    @Volatile private var anchorMs = 0L
    @Volatile private var anchorValid = false

    // Smoothed estimate of "frames processed but not yet audible". UI thread only.
    private var latencyFrames = -1.0

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        synchronized(lock) {
            sampleRate = sampleRateHz
            channels = channelCount.coerceAtLeast(1)
            this.encoding = encoding
            written = 0
            ring.fill(0f)
            val pending = pendingAnchorMs
            if (pending >= 0) {
                anchorMs = pending
                anchorValid = true
                pendingAnchorMs = -1
            } else {
                anchorValid = false
            }
        }
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        val buf = buffer.duplicate().order(ByteOrder.nativeOrder())
        synchronized(lock) {
            val ch = channels
            when (encoding) {
                C.ENCODING_PCM_16BIT -> {
                    val frameBytes = 2 * ch
                    while (buf.remaining() >= frameBytes) {
                        var sum = 0f
                        for (c in 0 until ch) sum += buf.short / 32768f
                        ring[(written and (CAPACITY - 1).toLong()).toInt()] = sum / ch
                        written++
                    }
                }
                C.ENCODING_PCM_FLOAT -> {
                    val frameBytes = 4 * ch
                    while (buf.remaining() >= frameBytes) {
                        var sum = 0f
                        for (c in 0 until ch) sum += buf.float
                        ring[(written and (CAPACITY - 1).toLong()).toInt()] = sum / ch
                        written++
                    }
                }
                else -> Unit
            }
        }
    }

    /** Called when the player seeks / starts a new item: the next flush starts at [positionMs]. */
    fun expectFlushAt(positionMs: Long) {
        pendingAnchorMs = positionMs.coerceAtLeast(0)
    }

    /** Called on gapless transitions, where frames keep counting but content time restarts. */
    fun invalidateAnchor() {
        anchorValid = false
    }

    /**
     * Copies the [dest].size mono samples that are audible at [positionMs] into [dest].
     * Returns false when there is not enough audio yet.
     */
    fun readAt(positionMs: Long, dest: FloatArray): Boolean {
        synchronized(lock) {
            val w = written
            val n = dest.size
            if (w < n) return false
            if (anchorValid) {
                val expected = (positionMs - anchorMs) * sampleRate / 1000.0
                val measured = w - expected
                if (measured >= 0 && measured < CAPACITY - n) {
                    latencyFrames = if (latencyFrames < 0) measured else latencyFrames * 0.95 + measured * 0.05
                }
            }
            val latency = if (latencyFrames >= 0) latencyFrames.toLong() else sampleRate / 4L
            val end = (w - latency).coerceIn(n.toLong(), w)
            val start = end - n
            if (start < w - CAPACITY) return false
            val mask = (CAPACITY - 1).toLong()
            for (i in 0 until n) dest[i] = ring[((start + i) and mask).toInt()]
            return true
        }
    }
}
