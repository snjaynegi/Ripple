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

    /** The video watched most recently, for the home screen's resume dock. */
    data class LastVideo(
        val uri: String,
        val title: String,
        /** 0 once the video was watched to the end. */
        val positionMs: Long,
        val durationMs: Long,
        /** Wall-clock time it was last watched. */
        val at: Long,
    )

    fun lastVideo(): LastVideo? {
        val uri = sp.getString("lv_uri", null) ?: return null
        return LastVideo(
            uri = uri,
            title = sp.getString("lv_title", null) ?: "Video",
            positionMs = sp.getLong("lv_pos", 0L),
            durationMs = sp.getLong("lv_dur", 0L),
            at = sp.getLong("lv_at", 0L),
        )
    }

    fun saveLastVideo(v: LastVideo) {
        sp.edit()
            .putString("lv_uri", v.uri)
            .putString("lv_title", v.title)
            .putLong("lv_pos", v.positionMs)
            .putLong("lv_dur", v.durationMs)
            .putLong("lv_at", v.at)
            .apply()
    }

    /** The song played most recently (MediaStore id, -1 = none), where it stopped, and when. */
    val lastSongId: Long get() = sp.getLong("ls_id", -1L)
    val lastSongPosition: Long get() = sp.getLong("ls_pos", 0L)
    val lastSongAt: Long get() = sp.getLong("ls_at", 0L)

    fun saveLastSong(id: Long, positionMs: Long) {
        sp.edit()
            .putLong("ls_id", id)
            .putLong("ls_pos", positionMs)
            .putLong("ls_at", System.currentTimeMillis())
            .apply()
    }

    /** Name of the chosen Now Playing visualizer. */
    var visualizer: String?
        get() = sp.getString("visualizer", null)
        set(v) = sp.edit().putString("visualizer", v).apply()

    /** Name of the chosen Solaris look (Solar Gold, Eclipse...). */
    var solarisStyle: String?
        get() = sp.getString("solaris_style", null)
        set(v) = sp.edit().putString("solaris_style", v).apply()

    /** Name of the chosen Falling Meteor style (Night Side, Dawn Limb, Over the Storm). */
    var meteorStyle: String?
        get() = sp.getString("meteor_style", null)
        set(v) = sp.edit().putString("meteor_style", v).apply()

    /** Name of the chosen Ridgeline time of day (Auto, Morning, Evening, Night). */
    var ridgelineTime: String?
        get() = sp.getString("ridgeline_time", null)
        set(v) = sp.edit().putString("ridgeline_time", v).apply()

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
