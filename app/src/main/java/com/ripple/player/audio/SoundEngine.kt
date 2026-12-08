package com.ripple.player.audio

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Centre frequencies of the 10-band graphic EQ, one octave apart (ISO 266). */
val EQ_FREQUENCIES = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
const val EQ_MAX_DB = 12f

/** Bandwidth of each band: one octave, so neighbours meet near their -3 dB points. */
const val EQ_Q = 1.41

/**
 * The named parts of the spectrum, as music producers use them (DAW EQs mark the same zones).
 * [bands] are the EQ bands whose centre falls inside the region.
 */
data class EqRegion(
    val name: String,
    val loHz: Float,
    val hiHz: Float,
    val color: Long,
    val bands: IntRange,
    val about: String,
)

val EQ_REGIONS = listOf(
    EqRegion("Sub", 20f, 60f, 0xFFFF7A6B, 0..0,
        "The rumble you feel more than hear: 808 tails, sub drops, film explosions. Small speakers barely play it."),
    EqRegion("Bass", 60f, 250f, 0xFFFFB36B, 1..2,
        "Kick drum, bass guitar and the body of a beat. More gives thump and warmth; too much sounds boomy."),
    EqRegion("Low mids", 250f, 500f, 0xFFF2D97A, 3..3,
        "Where mud builds up when instruments pile on. A small cut here often makes a song clearer."),
    EqRegion("Mids", 500f, 2000f, 0xFFB6F27A, 4..5,
        "Vocals, guitars and keys live here. Boost to bring the singer forward; cut for a softer sound."),
    EqRegion("High mids", 2000f, 4000f, 0xFF3CE6D6, 6..6,
        "Attack and bite: snare crack, guitar edge. A little adds punch; too much gets tiring."),
    EqRegion("Presence", 4000f, 8000f, 0xFF7AB8FF, 7..7,
        "Clarity and detail: the edges of words, the definition of cymbals and strings."),
    EqRegion("Air", 8000f, 20000f, 0xFF9D8CFF, 8..9,
        "Sparkle and space on top: cymbal shimmer, breath in a voice, the room around the music."),
)

/** Index into [EQ_REGIONS] of the region holding EQ band [band]. */
fun regionOfBand(band: Int): Int = EQ_REGIONS.indexOfFirst { band in it.bands }

data class EqProfile(val id: String, val name: String, val gains: List<Float>, val builtIn: Boolean = true)

/** Which player a processor belongs to. Each has its own "now playing" genre for Auto mode. */
enum class SoundSource { MUSIC, VIDEO }

data class SoundState(
    val enabled: Boolean = true,
    /** [AUTO_ID], a profile id, or [CUSTOM_ID] for unsaved edits. */
    val profileId: String = "flat",
    /** The manual curve: the chosen profile's gains, or the user's edits. */
    val gains: List<Float> = List(10) { 0f },
    val preampDb: Float = 0f,
    /** 0 = mono, 1 = as recorded, 2 = extra wide. */
    val width: Float = 1f,
    /** -1 = left only, 0 = centre, 1 = right only. */
    val balance: Float = 0f,
    val clipGuard: Boolean = true,
    val customProfiles: List<EqProfile> = emptyList(),
    val musicGenre: String? = null,
    /** Index into [EQ_REGIONS] being listened to on its own, or null. Not saved. */
    val soloRegion: Int? = null,
)

const val AUTO_ID = "auto"
const val CUSTOM_ID = "custom"

val BUILT_IN_PROFILES = listOf(
    EqProfile("flat", "Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    EqProfile("bass", "Bass boost", listOf(6f, 5.5f, 4.5f, 2.5f, 0.5f, 0f, 0f, 0f, 0f, 0f)),
    EqProfile("pop", "Pop", listOf(-1f, 0f, 1.5f, 3f, 3.5f, 2.5f, 1f, 0f, 1f, 1.5f)),
    EqProfile("rock", "Rock", listOf(4.5f, 3.5f, 2f, 0.5f, -1f, -0.5f, 1f, 2.5f, 3.5f, 4f)),
    EqProfile("hiphop", "Hip-hop", listOf(5.5f, 5f, 2.5f, 1f, -1f, -0.5f, 0.5f, 1f, 2f, 2.5f)),
    EqProfile("edm", "Electronic", listOf(5f, 4.5f, 1.5f, 0f, -1.5f, 1f, 0.5f, 1.5f, 4f, 5f)),
    EqProfile("bollywood", "Bollywood", listOf(4f, 3.5f, 2f, 0f, 0.5f, 2f, 3f, 2.5f, 2f, 1.5f)),
    EqProfile("jazz", "Jazz", listOf(3f, 2f, 1f, 1.5f, -1f, -1f, 0f, 1f, 2f, 3f)),
    EqProfile("classical", "Classical", listOf(3.5f, 3f, 2f, 1f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f)),
    EqProfile("acoustic", "Acoustic", listOf(3f, 2.5f, 2f, 1f, 1.5f, 1.5f, 2.5f, 3f, 2.5f, 1.5f)),
    EqProfile("vocal", "Vocal & podcast", listOf(-3f, -2.5f, -1f, 1f, 3f, 4f, 3.5f, 2f, 0.5f, -1f)),
    EqProfile("lofi", "Late night", listOf(2f, 2f, 1f, 0f, 0f, -0.5f, -1.5f, -2.5f, -3.5f, -4f)),
    EqProfile("movie", "Movie", listOf(4f, 3.5f, 2f, 0f, -0.5f, 1.5f, 3f, 2f, 1f, 0.5f)),
    EqProfile("treble", "Treble boost", listOf(0f, 0f, 0f, 0f, 0f, 1f, 2.5f, 4f, 5.5f, 6f)),
)

/**
 * Picks a built-in profile from a genre tag ("Hip-Hop/Rap", "Bollywood", "Alt Rock"...).
 * Returns null when the tag is missing or not recognised.
 */
fun profileForGenre(genre: String?): EqProfile? {
    val g = genre?.lowercase()?.trim().orEmpty()
    if (g.isEmpty()) return null
    val id = when {
        listOf("hip", "rap", "trap", "drill", "r&b", "rnb").any { it in g } -> "hiphop"
        listOf("bollywood", "filmi", "hindi", "punjabi", "bhangra", "desi", "indian", "tamil", "telugu").any { it in g } -> "bollywood"
        listOf("rock", "metal", "punk", "grunge", "alternative").any { it in g } -> "rock"
        listOf("edm", "electro", "house", "techno", "dance", "trance", "dubstep", "drum", "bass music").any { it in g } -> "edm"
        listOf("jazz", "blues", "soul", "funk").any { it in g } -> "jazz"
        listOf("classical", "orchestra", "symphon", "opera", "baroque", "carnatic", "hindustani").any { it in g } -> "classical"
        listOf("acoustic", "folk", "country", "singer", "indie").any { it in g } -> "acoustic"
        listOf("podcast", "speech", "spoken", "audiobook", "talk", "news").any { it in g } -> "vocal"
        listOf("lo-fi", "lofi", "chill", "ambient", "sleep").any { it in g } -> "lofi"
        listOf("soundtrack", "score", "movie", "film").any { it in g } -> "movie"
        "pop" in g -> "pop"
        else -> return null
    }
    return BUILT_IN_PROFILES.first { it.id == id }
}

/**
 * Single source of truth for sound settings. The UI edits it; each player's [SoundProcessor]
 * reads it on the audio thread whenever [version] changes. Saved to SharedPreferences.
 */
object SoundEngine {
    private val _state = MutableStateFlow(SoundState())
    val state: StateFlow<SoundState> = _state

    @Volatile
    var version = 0
        private set

    private var store: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (store != null) return
        val sp = context.applicationContext.getSharedPreferences("ripple_sound", Context.MODE_PRIVATE)
        store = sp
        sp.getString("state", null)?.let { json -> runCatching { _state.value = decode(json) } }
        version++
    }

    /** Called by the music player when its track (and so its genre tag) changes. */
    fun onMusicGenre(genre: String?) {
        if (_state.value.musicGenre == genre) return
        _state.value = _state.value.copy(musicGenre = genre)
        version++
    }

    /** Curve the given player should apply right now, in dB per band. */
    fun effectiveGains(source: SoundSource, s: SoundState = _state.value): List<Float> {
        if (s.profileId != AUTO_ID) return s.gains
        val genre = if (source == SoundSource.VIDEO) "movie" else s.musicGenre
        return (profileForGenre(genre) ?: BUILT_IN_PROFILES.first()).gains
    }

    fun allProfiles(s: SoundState = _state.value): List<EqProfile> = BUILT_IN_PROFILES + s.customProfiles

    fun setEnabled(on: Boolean) = edit { it.copy(enabled = on) }

    fun selectProfile(id: String) = edit { s ->
        if (id == AUTO_ID) s.copy(profileId = AUTO_ID)
        else {
            val p = allProfiles(s).firstOrNull { it.id == id } ?: return@edit s
            s.copy(profileId = id, gains = p.gains)
        }
    }

    /** Moving one band turns the curve into an unsaved "Custom" one (starting from what was heard). */
    fun setBand(band: Int, db: Float) = edit { s ->
        val base = if (s.profileId == AUTO_ID) effectiveGains(SoundSource.MUSIC) else s.gains
        val g = base.toMutableList().also { it[band] = db.coerceIn(-EQ_MAX_DB, EQ_MAX_DB) }
        val matching = allProfiles(s).firstOrNull { it.gains == g }
        s.copy(gains = g, profileId = matching?.id ?: CUSTOM_ID)
    }

    /**
     * Sets the average of [region]'s bands to [db] by moving them all by the same amount, so
     * the shape inside the region is kept.
     */
    fun setRegionLevel(region: Int, db: Float) = edit { s ->
        val bands = EQ_REGIONS[region].bands
        val base = if (s.profileId == AUTO_ID) effectiveGains(SoundSource.MUSIC) else s.gains
        val delta = db - bands.map { base[it] }.average().toFloat()
        val g = base.toMutableList().also { list ->
            for (b in bands) list[b] = (list[b] + delta).coerceIn(-EQ_MAX_DB, EQ_MAX_DB)
        }
        val matching = allProfiles(s).firstOrNull { it.gains == g }
        s.copy(gains = g, profileId = matching?.id ?: CUSTOM_ID)
    }

    /** Plays only [region] (null: everything). Temporary, so it is never saved. */
    fun setSolo(region: Int?) {
        if (_state.value.soloRegion == region) return
        _state.value = _state.value.copy(soloRegion = region)
        version++
    }

    fun setPreamp(db: Float) = edit { it.copy(preampDb = db) }
    fun setWidth(w: Float) = edit { it.copy(width = w) }
    fun setBalance(b: Float) = edit { it.copy(balance = b) }
    fun setClipGuard(on: Boolean) = edit { it.copy(clipGuard = on) }

    fun saveCustom(name: String) = edit { s ->
        val p = EqProfile("user_${System.currentTimeMillis()}", name.trim().ifEmpty { "My sound" }, s.gains, builtIn = false)
        s.copy(customProfiles = s.customProfiles + p, profileId = p.id)
    }

    fun deleteCustom(id: String) = edit { s ->
        s.copy(
            customProfiles = s.customProfiles.filterNot { it.id == id },
            profileId = if (s.profileId == id) CUSTOM_ID else s.profileId,
        )
    }

    fun resetAll() = edit { s ->
        SoundState(customProfiles = s.customProfiles, musicGenre = s.musicGenre, soloRegion = s.soloRegion)
    }

    private inline fun edit(change: (SoundState) -> SoundState) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        version++
        store?.edit()?.putString("state", encode(next))?.apply()
    }

    private fun encode(s: SoundState): String = JSONObject().apply {
        put("enabled", s.enabled)
        put("profile", s.profileId)
        put("gains", JSONArray(s.gains.map { it.toDouble() }))
        put("preamp", s.preampDb.toDouble())
        put("width", s.width.toDouble())
        put("balance", s.balance.toDouble())
        put("clipGuard", s.clipGuard)
        put("custom", JSONArray().apply {
            s.customProfiles.forEach { p ->
                put(JSONObject().put("id", p.id).put("name", p.name).put("gains", JSONArray(p.gains.map { it.toDouble() })))
            }
        })
    }.toString()

    private fun decode(json: String): SoundState {
        val o = JSONObject(json)
        fun gains(a: JSONArray) = List(10) { i -> if (i < a.length()) a.getDouble(i).toFloat() else 0f }
        val custom = o.optJSONArray("custom")?.let { a ->
            List(a.length()) { i ->
                val p = a.getJSONObject(i)
                EqProfile(p.getString("id"), p.getString("name"), gains(p.getJSONArray("gains")), builtIn = false)
            }
        }.orEmpty()
        return SoundState(
            enabled = o.optBoolean("enabled", true),
            profileId = o.optString("profile", "flat"),
            gains = o.optJSONArray("gains")?.let(::gains) ?: List(10) { 0f },
            preampDb = o.optDouble("preamp", 0.0).toFloat(),
            width = o.optDouble("width", 1.0).toFloat(),
            balance = o.optDouble("balance", 0.0).toFloat(),
            clipGuard = o.optBoolean("clipGuard", true),
            customProfiles = custom,
        )
    }
}

/** RBJ "Audio EQ Cookbook" peaking filter, normalised: [b0, b1, b2, a1, a2]. */
fun peakingCoefficients(sampleRate: Double, freq: Double, q: Double, gainDb: Double): DoubleArray {
    val a = 10.0.pow(gainDb / 40.0)
    val w0 = 2 * PI * freq / sampleRate
    val alpha = sin(w0) / (2 * q)
    val cw = cos(w0)
    val a0 = 1 + alpha / a
    return doubleArrayOf(
        (1 + alpha * a) / a0,
        (-2 * cw) / a0,
        (1 - alpha * a) / a0,
        (-2 * cw) / a0,
        (1 - alpha / a) / a0,
    )
}

/** RBJ high-pass (passes above [freq]), normalised: [b0, b1, b2, a1, a2]. */
fun highpassCoefficients(sampleRate: Double, freq: Double, q: Double): DoubleArray {
    val w0 = 2 * PI * freq / sampleRate
    val alpha = sin(w0) / (2 * q)
    val cw = cos(w0)
    val a0 = 1 + alpha
    return doubleArrayOf((1 + cw) / 2 / a0, -(1 + cw) / a0, (1 + cw) / 2 / a0, -2 * cw / a0, (1 - alpha) / a0)
}

/** RBJ low-pass (passes below [freq]), normalised: [b0, b1, b2, a1, a2]. */
fun lowpassCoefficients(sampleRate: Double, freq: Double, q: Double): DoubleArray {
    val w0 = 2 * PI * freq / sampleRate
    val alpha = sin(w0) / (2 * q)
    val cw = cos(w0)
    val a0 = 1 + alpha
    return doubleArrayOf((1 - cw) / 2 / a0, (1 - cw) / a0, (1 - cw) / 2 / a0, -2 * cw / a0, (1 - alpha) / a0)
}

/** Q values of two cascaded biquads that make a 4th-order (24 dB/octave) Butterworth slope. */
val BUTTERWORTH4_Q = doubleArrayOf(0.5412, 1.3066)

/** Magnitude in dB of a biquad at [freq], for drawing the response curve. */
fun biquadResponseDb(c: DoubleArray, freq: Double, sampleRate: Double): Double {
    val w = 2 * PI * freq / sampleRate
    val cos1 = cos(w); val sin1 = sin(w)
    val cos2 = cos(2 * w); val sin2 = sin(2 * w)
    val nr = c[0] + c[1] * cos1 + c[2] * cos2
    val ni = -(c[1] * sin1 + c[2] * sin2)
    val dr = 1 + c[3] * cos1 + c[4] * cos2
    val di = -(c[3] * sin1 + c[4] * sin2)
    val mag = sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
    return 20 * log10(mag.coerceAtLeast(1e-9))
}
