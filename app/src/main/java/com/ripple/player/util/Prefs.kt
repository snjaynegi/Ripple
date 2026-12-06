package com.ripple.player.util

import android.content.Context

/** Small key-value store for resume positions and subtitle style. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("ripple", Context.MODE_PRIVATE)

    fun resumePosition(key: String): Long = sp.getLong("pos_${key.hashCode()}", 0L)

    fun saveResumePosition(key: String, positionMs: Long) {
        sp.edit().putLong("pos_${key.hashCode()}", positionMs).apply()
    }

    fun clearResumePosition(key: String) {
        sp.edit().remove("pos_${key.hashCode()}").apply()
    }

    var subtitleSizeSp: Float
        get() = sp.getFloat("sub_size", 22f)
        set(v) = sp.edit().putFloat("sub_size", v).apply()

    var subtitleColor: Int
        get() = sp.getInt("sub_color", 0xFFFFFFFF.toInt())
        set(v) = sp.edit().putInt("sub_color", v).apply()

    var subtitleBackground: Boolean
        get() = sp.getBoolean("sub_bg", false)
        set(v) = sp.edit().putBoolean("sub_bg", v).apply()

    /** Turn embedded subtitles on automatically. Becomes false once the user picks "Off". */
    var autoSubtitles: Boolean
        get() = sp.getBoolean("sub_auto", true)
        set(v) = sp.edit().putBoolean("sub_auto", v).apply()

    /** Show clips shorter than 30 s (voice notes, ringtones) in the Songs list. */
    var showShortClips: Boolean
        get() = sp.getBoolean("short_clips", false)
        set(v) = sp.edit().putBoolean("short_clips", v).apply()

    /** Name of the chosen Now Playing visualizer. */
    var visualizer: String?
        get() = sp.getString("visualizer", null)
        set(v) = sp.edit().putString("visualizer", v).apply()

    /**
     * Durations that MediaStore could not read, found by probing the file. Keyed by id, size and
     * modified time, so a file that was still downloading is probed again once it changes.
     * -1 = never probed, 0 = probed and unreadable.
     */
    fun probedDuration(id: Long, size: Long, modified: Long): Long = sp.getLong("dur_${id}_${size}_$modified", -1L)

    fun saveProbedDuration(id: Long, size: Long, modified: Long, durationMs: Long) {
        sp.edit().putLong("dur_${id}_${size}_$modified", durationMs).apply()
    }

    /** Distance of subtitles from the bottom, as a fraction of the player height. */
    var subtitleBottomFraction: Float
        get() = sp.getFloat("sub_bottom", 0.06f)
        set(v) = sp.edit().putFloat("sub_bottom", v).apply()
}
