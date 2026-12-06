package com.ripple.player.audio

import com.ripple.player.playback.AudioTap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place iterative radix-2 complex FFT. [n] must be a power of two. */
class Fft(private val n: Int) {
    private val cosTable = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinTable = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val bitReverse = IntArray(n).also { rev ->
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    init {
        require(n > 1 && n and (n - 1) == 0) { "FFT size must be a power of two" }
    }

    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosTable[k]
                    val wi = -sinTable[k]
                    val l = j + half
                    val tr = re[l] * wr - im[l] * wi
                    val ti = re[l] * wi + im[l] * wr
                    re[l] = re[j] - tr
                    im[l] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}

/**
 * Turns the audio currently audible (from [AudioTap]) into [bandCount] smoothed, log-spaced
 * frequency bands in 0..1, plus an overall [energy] value. Call [update] once per frame.
 */
class SpectrumAnalyzer(private val fftSize: Int = 2048, val bandCount: Int = 64) {
    private val fft = Fft(fftSize)
    private val samples = FloatArray(fftSize)
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private val window = FloatArray(fftSize) { (0.5 - 0.5 * cos(2 * PI * it / (fftSize - 1))).toFloat() }
    private val target = FloatArray(bandCount)
    private val smoothed = FloatArray(bandCount)
    private val bandDb = FloatArray(bandCount)

    /**
     * Adaptive top of the display range in dB. It jumps up to the loudest band at once and
     * sinks slowly (~4 dB/s), so loud masters do not pin every bar at full height and quiet
     * tracks still move. Same idea as automatic gain control in audio meters.
     */
    private var ceilingDb = -12f

    var energy = 0f
        private set

    /** This frame's unsmoothed band levels, for onset (beat) detection. */
    val raw: FloatArray get() = target

    fun update(positionMs: Long, playing: Boolean): FloatArray {
        val ok = playing && AudioTap.readAt(positionMs, samples)
        if (ok) {
            for (i in 0 until fftSize) {
                re[i] = samples[i] * window[i]
                im[i] = 0f
            }
            fft.transform(re, im)
            computeBands(AudioTap.sampleRate)
        } else {
            target.fill(0f)
        }

        var sum = 0f
        for (i in 0 until bandCount) {
            val t = target[i]
            val s = smoothed[i]
            // Fast attack, slower release: feels punchy without flicker.
            smoothed[i] = if (t > s) s + (t - s) * 0.55f else s + (t - s) * 0.12f
            sum += smoothed[i]
        }
        energy = sum / bandCount
        return smoothed
    }

    private fun computeBands(sampleRate: Int) {
        val nyquist = sampleRate / 2f
        val minHz = 40f
        val maxHz = min(16_000f, nyquist)
        val binHz = sampleRate.toFloat() / fftSize
        val norm = fftSize / 4f // full-scale sine with Hann window ≈ N/4
        for (b in 0 until bandCount) {
            val lo = minHz * (maxHz / minHz).pow(b.toFloat() / bandCount)
            val hi = minHz * (maxHz / minHz).pow((b + 1).toFloat() / bandCount)
            val loBin = max(1, (lo / binHz).toInt())
            val hiBin = max(loBin, min(fftSize / 2 - 1, (hi / binHz).toInt()))
            var peak = 0f
            for (k in loBin..hiBin) {
                val m = sqrt(re[k] * re[k] + im[k] * im[k])
                if (m > peak) peak = m
            }
            // Gentle tilt so highs are not invisible next to the bass.
            bandDb[b] = 20f * log10(peak / norm + 1e-6f) + 6f * b / bandCount
        }

        var loudest = -120f
        for (db in bandDb) if (db > loudest) loudest = db
        ceilingDb = if (loudest > ceilingDb) loudest else ceilingDb - CEILING_RELEASE_DB
        // Never let the ceiling fall so low that background noise fills the ring.
        ceilingDb = ceilingDb.coerceAtLeast(MIN_CEILING_DB)

        val floorDb = ceilingDb - RANGE_DB
        for (b in 0 until bandCount) {
            val v = ((bandDb[b] - floorDb) / RANGE_DB).coerceIn(0f, 1f)
            // Expand the top end: only the strongest bands reach full height.
            target[b] = v * v * (1.6f - 0.6f * v)
        }
    }

    private companion object {
        const val RANGE_DB = 48f
        const val MIN_CEILING_DB = -42f
        const val CEILING_RELEASE_DB = 0.07f // per frame, ≈ 4 dB/s at 60 fps
    }
}
