package com.ripple.player.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.ripple.player.audio.BUTTERWORTH4_Q
import com.ripple.player.audio.EQ_FREQUENCIES
import com.ripple.player.audio.EQ_Q
import com.ripple.player.audio.EQ_REGIONS
import com.ripple.player.audio.EqRegion
import com.ripple.player.audio.highpassCoefficients
import com.ripple.player.audio.lowpassCoefficients
import com.ripple.player.audio.SoundEngine
import com.ripple.player.audio.SoundSource
import com.ripple.player.audio.peakingCoefficients
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Ripple's own DSP, inside ExoPlayer's audio sink, so it sounds the same on every phone (the
 * system Equalizer effect differs per device, often only 5 bands). Per sample, in order:
 * preamp, 10-band graphic EQ (RBJ peaking biquads, transposed direct form II in double
 * precision so the 31 Hz band stays clean), stereo width (mid/side), balance and a soft-knee
 * clip guard. Works on 16-bit and float PCM and outputs the same format it receives.
 */
@OptIn(UnstableApi::class)
class SoundProcessor(private val source: SoundSource) : BaseAudioProcessor() {

    private var appliedVersion = -1
    private var channels = 0
    private var sampleRate = 0

    // Active bands only (0 dB bands are skipped): coefficients [b0,b1,b2,a1,a2] per band.
    private var coefs: Array<DoubleArray> = emptyArray()
    // Filter memory: [channel][band * 2 + k].
    private var z: Array<DoubleArray> = emptyArray()

    // "Hear only this region": a 24 dB/octave band-pass after the EQ. Same layout as above.
    private var soloCoefs: Array<DoubleArray> = emptyArray()
    private var soloZ: Array<DoubleArray> = emptyArray()
    private var soloKey: Int? = null

    private var enabled = true
    private var preamp = 1f
    private var width = 1f
    private var leftGain = 1f
    private var rightGain = 1f
    private var clipGuard = true
    private val frame = FloatArray(8)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        appliedVersion = -1
    }

    override fun onReset() {
        appliedVersion = -1
        coefs = emptyArray()
        z = emptyArray()
        soloCoefs = emptyArray()
        soloZ = emptyArray()
        soloKey = null
    }

    private fun syncParams() {
        val v = SoundEngine.version
        if (v == appliedVersion && z.size == channels) return
        appliedVersion = v
        val s = SoundEngine.state.value
        enabled = s.enabled
        preamp = 10f.pow(s.preampDb / 20f)
        width = s.width
        leftGain = if (s.balance > 0f) 1f - s.balance else 1f
        rightGain = if (s.balance < 0f) 1f + s.balance else 1f
        val gains = SoundEngine.effectiveGains(source)
        // Only when something can push the signal past full scale; otherwise stay bit-transparent.
        clipGuard = s.clipGuard && (s.preampDb > 0f || s.width > 1f || gains.any { it > 0f })

        val nyquistSafe = sampleRate * 0.45
        val list = ArrayList<DoubleArray>()
        for (i in EQ_FREQUENCIES.indices) {
            val g = gains.getOrElse(i) { 0f }
            if (abs(g) < 0.05f || EQ_FREQUENCIES[i] >= nyquistSafe) continue
            list += peakingCoefficients(sampleRate.toDouble(), EQ_FREQUENCIES[i].toDouble(), EQ_Q, g.toDouble())
        }
        val old = z
        val oldCount = coefs.size
        coefs = list.toTypedArray()
        // Keep filter memory when the band layout is unchanged so slider moves do not click.
        z = if (old.size == channels && oldCount == coefs.size) old
        else Array(channels) { DoubleArray(coefs.size * 2) }

        // Soloing is for exploring the music EQ; videos always play whole.
        val solo = if (source == SoundSource.MUSIC) s.soloRegion else null
        if (solo != soloKey || soloZ.size != channels) {
            soloKey = solo
            soloCoefs = if (solo == null) emptyArray() else soloFilters(EQ_REGIONS[solo])
            soloZ = Array(channels) { DoubleArray(soloCoefs.size * 2) }
        }
    }

    private fun soloFilters(region: EqRegion): Array<DoubleArray> {
        val fs = sampleRate.toDouble()
        val list = ArrayList<DoubleArray>()
        if (region.loHz > 25f) for (q in BUTTERWORTH4_Q) list += highpassCoefficients(fs, region.loHz.toDouble(), q)
        if (region.hiHz < fs * 0.45) for (q in BUTTERWORTH4_Q) list += lowpassCoefficients(fs, region.hiHz.toDouble(), q)
        return list.toTypedArray()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        syncParams()
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val out = replaceOutputBuffer(remaining)
        val ch = channels
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frameBytes = ch * (if (float) 4 else 2)

        if ((!enabled && soloCoefs.isEmpty()) || ch == 0 || ch > frame.size) {
            out.put(input)
            out.flip()
            return
        }

        while (input.remaining() >= frameBytes) {
            for (c in 0 until ch) frame[c] = if (float) input.float else input.short / 32768f
            process(ch)
            for (c in 0 until ch) {
                val y = frame[c]
                if (float) out.putFloat(y)
                else out.putShort((y * 32768f).coerceIn(-32768f, 32767f).toInt().toShort())
            }
        }
        // Any trailing partial frame (should not happen) is passed through untouched.
        while (input.hasRemaining()) out.put(input.get())
        out.flip()
    }

    private fun process(ch: Int) {
        val on = enabled
        for (c in 0 until ch) {
            var x = frame[c].toDouble()
            if (on) x = runBiquads(coefs, z[c], x * preamp)
            if (soloCoefs.isNotEmpty()) x = runBiquads(soloCoefs, soloZ[c], x)
            frame[c] = x.toFloat()
        }
        if (!on) return
        if (ch == 2) {
            if (width != 1f) {
                val mid = (frame[0] + frame[1]) * 0.5f
                val side = (frame[0] - frame[1]) * 0.5f * width
                frame[0] = mid + side
                frame[1] = mid - side
            }
            frame[0] *= leftGain
            frame[1] *= rightGain
        }
        if (clipGuard) for (c in 0 until ch) frame[c] = softClip(frame[c])
    }

    /** Runs [x] through a chain of biquads (transposed direct form II) with memory [mem]. */
    private fun runBiquads(chain: Array<DoubleArray>, mem: DoubleArray, input: Double): Double {
        var x = input
        for (b in chain.indices) {
            val k = chain[b]
            val i = b * 2
            val y = k[0] * x + mem[i]
            mem[i] = k[1] * x - k[3] * y + mem[i + 1]
            mem[i + 1] = k[2] * x - k[4] * y
            x = y
        }
        return x
    }

    /** Transparent below -1.4 dBFS, then bends smoothly toward full scale instead of clipping. */
    private fun softClip(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        val y = KNEE + (1f - KNEE) * tanh((a - KNEE) / (1f - KNEE))
        return if (x < 0) -y else y
    }

    private companion object {
        const val KNEE = 0.85f
    }
}
