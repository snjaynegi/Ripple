package com.ripple.player.audio

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Everything a visualizer reads each frame. Levels are 0..1. */
class AudioFrame(val bandCount: Int = 64) {
    /** Smoothed log-spaced bands, bass first. */
    val bands = FloatArray(bandCount)
    var energy = 0f
    var bass = 0f
    var mid = 0f
    var treble = 0f

    /** Onset strength on the frame a hit is detected in that range, otherwise 0. */
    var bassHit = 0f
    var midHit = 0f
    var trebleHit = 0f

    /** Smoothed spectral centroid: 0 = all bass, 1 = all treble. A rough sense of "pitch". */
    var brightness = 0f
    var playing = false

    /** Band level at [x] in 0..1 (0 = lowest band), interpolated between bands. */
    fun band(x: Float): Float {
        val p = x.coerceIn(0f, 1f) * (bandCount - 1)
        val i = p.toInt().coerceAtMost(bandCount - 2)
        val f = p - i
        return bands[i] * (1 - f) + bands[i + 1] * f
    }

    internal fun summarize() {
        val b1 = (bandCount * 0.16f).toInt()
        val b2 = (bandCount * 0.55f).toInt()
        bass = average(bands, 0, b1)
        mid = average(bands, b1, b2)
        treble = average(bands, b2, bandCount)
        var sum = 0f
        var weighted = 0f
        for (i in 0 until bandCount) {
            val p = bands[i] * bands[i]
            sum += p
            weighted += p * i
        }
        energy = average(bands, 0, bandCount)
        val centroid = if (sum > 1e-4f) weighted / sum / (bandCount - 1) else brightness
        brightness += (centroid - brightness) * 0.04f
    }
}

internal fun average(a: FloatArray, from: Int, to: Int): Float {
    if (to <= from) return 0f
    var s = 0f
    for (i in from until to) s += a[i]
    return s / (to - from)
}

/** Spectral-flux onset detector with an adaptive threshold and a refractory period. */
private class OnsetDetector(private val cooldownS: Float) {
    private var prev = 0f
    private var mean = 0.01f
    private var cooldown = 0f

    fun step(value: Float, dt: Float): Float {
        val flux = max(0f, value - prev)
        prev = value
        cooldown -= dt
        val hit = cooldown <= 0f && flux > mean * 2.5f + 0.035f
        mean += (flux - mean) * 0.04f
        if (!hit) return 0f
        cooldown = cooldownS
        return min(1f, flux * 4f)
    }
}

/** Real audio: the spectrum of what is playing, plus beat detection in three ranges. */
class AudioFeatures(bandCount: Int = 64) {
    private val analyzer = SpectrumAnalyzer(fftSize = 2048, bandCount = bandCount)
    private val bassOnset = OnsetDetector(0.22f)
    private val midOnset = OnsetDetector(0.15f)
    private val trebleOnset = OnsetDetector(0.09f)

    fun update(positionMs: Long, playing: Boolean, dt: Float, out: AudioFrame) {
        analyzer.update(positionMs, playing).copyInto(out.bands)
        out.playing = playing
        out.summarize()
        val raw = analyzer.raw
        val n = raw.size
        val b1 = (n * 0.16f).toInt()
        val b2 = (n * 0.55f).toInt()
        out.bassHit = bassOnset.step(average(raw, 0, b1), dt)
        out.midHit = midOnset.step(average(raw, b1, b2), dt)
        out.trebleHit = trebleOnset.step(average(raw, b2, n), dt)
    }
}

/** A made-up groove (118 bpm) so picker previews move without touching real playback. */
class SyntheticAudio {
    private var lastBeat = -1
    private var lastEighth = -1

    fun fill(out: AudioFrame, t: Float) {
        val beatPos = t * 118f / 60f
        val beat = beatPos.toInt()
        val kick = exp(-(beatPos - beat) * 6f)
        val eighthPos = beatPos * 2f
        val eighth = eighthPos.toInt()
        val hat = exp(-(eighthPos - eighth) * 14f)
        val swell = 0.5f + 0.5f * sin(t * 0.35f)
        val n = out.bandCount
        for (i in 0 until n) {
            val x = i / (n - 1f)
            val low = kick * exp(-x * x / 0.012f)
            val body = (0.30f + 0.25f * swell) * exp(-(x - 0.38f) * (x - 0.38f) / 0.03f) *
                (0.75f + 0.25f * sin(t * 2.1f + x * 14f))
            val air = hat * 0.35f * exp(-(x - 0.82f) * (x - 0.82f) / 0.02f)
            out.bands[i] = (low * 0.95f + body + air).coerceIn(0f, 1f)
        }
        out.playing = true
        out.summarize()
        out.bassHit = if (beat != lastBeat) 0.8f else 0f
        out.midHit = if (beat != lastBeat && beat % 2 == 1) 0.6f else 0f
        out.trebleHit = if (eighth != lastEighth) 0.4f else 0f
        lastBeat = beat
        lastEighth = eighth
    }
}
