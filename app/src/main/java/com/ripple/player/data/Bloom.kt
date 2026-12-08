package com.ripple.player.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Base64
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * A song's "bloom": its loudness across the whole track ([outer]) and its bass across the
 * track ([inner]), each [Bloom.BINS] values from 0 to 1, plus [warmth], the share of the
 * sound that is bass. The home screen draws these as the song's artwork.
 */
class Bloom(val outer: FloatArray, val inner: FloatArray, val warmth: Float) {
    companion object {
        const val BINS = 48
    }
}

/**
 * Reads a song's file and measures it. Instead of decoding the whole track it seeks to
 * [Bloom.BINS] evenly spaced points and decodes a short window at each, so a song takes well
 * under a second. Returns null when the file cannot be read.
 */
object BloomAnalyzer {
    private const val WINDOW_US = 400_000L
    private const val BASS_CUTOFF_HZ = 150.0
    private const val TIMEOUT_US = 5_000L

    fun analyze(context: Context, uri: Uri, durationMs: Long): Bloom? {
        if (durationMs <= 0) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var floatPcm = false
            val total = FloatArray(Bloom.BINS)
            val bass = FloatArray(Bloom.BINS)
            val info = MediaCodec.BufferInfo()
            val durationUs = durationMs * 1000

            for (bin in 0 until Bloom.BINS) {
                val target = (((bin + 0.5) / Bloom.BINS) * durationUs).toLong() - WINDOW_US / 2
                val start = target.coerceAtLeast(0L)
                extractor.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                c.flush()

                var sumSq = 0.0
                var bassSq = 0.0
                var n = 0L
                var lowPass = 0f
                var inputDone = false
                var collecting = true
                var guard = 0
                while (collecting && guard++ < 4_000) {
                    if (!inputDone) {
                        val inIdx = c.dequeueInputBuffer(TIMEOUT_US)
                        if (inIdx >= 0) {
                            val buf = c.getInputBuffer(inIdx)!!
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) {
                                c.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                c.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = c.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = c.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (outIdx >= 0) {
                        if (info.size > 0 && info.presentationTimeUs >= start) {
                            val alpha = (1 - exp(-2 * PI * BASS_CUTOFF_HZ / sampleRate)).toFloat()
                            val out = c.getOutputBuffer(outIdx)!!
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val pcm = out.slice().order(ByteOrder.nativeOrder())
                            if (floatPcm) {
                                val fb = pcm.asFloatBuffer()
                                while (fb.remaining() >= channels) {
                                    var x = 0f
                                    repeat(channels) { x += fb.get() }
                                    x /= channels
                                    lowPass += alpha * (x - lowPass)
                                    sumSq += x * x; bassSq += lowPass * lowPass; n++
                                }
                            } else {
                                val sb = pcm.asShortBuffer()
                                while (sb.remaining() >= channels) {
                                    var x = 0f
                                    repeat(channels) { x += sb.get() / 32768f }
                                    x /= channels
                                    lowPass += alpha * (x - lowPass)
                                    sumSq += x * x; bassSq += lowPass * lowPass; n++
                                }
                            }
                        }
                        c.releaseOutputBuffer(outIdx, false)
                        if (info.presentationTimeUs >= start + WINDOW_US ||
                            info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        ) collecting = false
                    }
                }
                if (n > 0) {
                    total[bin] = sqrt(sumSq / n).toFloat()
                    bass[bin] = sqrt(bassSq / n).toFloat()
                }
            }

            val maxTotal = total.max()
            if (maxTotal <= 1e-4f) return null
            val maxBass = bass.max().coerceAtLeast(1e-6f)
            val warmth = (bass.sum() / total.sum().coerceAtLeast(1e-6f)).coerceIn(0f, 1f)
            return Bloom(
                outer = FloatArray(Bloom.BINS) { total[it] / maxTotal },
                inner = FloatArray(Bloom.BINS) { bass[it] / maxBass },
                warmth = warmth,
            )
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}

/**
 * Keeps measured blooms between launches, keyed by song id and duration so a replaced file is
 * measured again. A file that could not be read is remembered too, so it is not retried.
 */
class BloomStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("blooms", Context.MODE_PRIVATE)

    private fun key(s: AudioItem) = "${s.id}_${s.durationMs}"

    fun isKnown(s: AudioItem): Boolean = sp.contains(key(s))

    fun get(s: AudioItem): Bloom? {
        val raw = sp.getString(key(s), null)?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = runCatching { Base64.decode(raw, Base64.NO_WRAP) }.getOrNull() ?: return null
        if (bytes.size != 1 + 2 * Bloom.BINS) return null
        fun v(i: Int) = (bytes[i].toInt() and 0xFF) / 255f
        return Bloom(
            outer = FloatArray(Bloom.BINS) { v(1 + it) },
            inner = FloatArray(Bloom.BINS) { v(1 + Bloom.BINS + it) },
            warmth = v(0),
        )
    }

    fun put(s: AudioItem, bloom: Bloom?) {
        val value = if (bloom == null) "" else {
            val bytes = ByteArray(1 + 2 * Bloom.BINS)
            fun b(x: Float) = (x.coerceIn(0f, 1f) * 255).toInt().toByte()
            bytes[0] = b(bloom.warmth)
            for (i in 0 until Bloom.BINS) {
                bytes[1 + i] = b(bloom.outer[i])
                bytes[1 + Bloom.BINS + i] = b(bloom.inner[i])
            }
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        }
        sp.edit().putString(key(s), value).apply()
    }
}
