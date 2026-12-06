package com.ripple.player.subtitle

import android.graphics.Color
import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import com.ripple.player.util.Prefs

/** An external subtitle file loaded by the user, with sync offset and charset override. */
class ExternalSubtitles {
    var fileName by mutableStateOf<String?>(null)
        private set
    var cues by mutableStateOf<List<SubtitleCue>>(emptyList())
        private set
    var charset by mutableStateOf("")
        private set
    var charsetOverride by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Positive = subtitles appear later, negative = earlier. */
    var delayMs by mutableLongStateOf(0L)

    private var raw: ByteArray? = null

    val isLoaded: Boolean get() = fileName != null && cues.isNotEmpty()

    fun load(name: String, bytes: ByteArray) {
        raw = bytes
        fileName = name
        charsetOverride = null
        delayMs = 0L
        decodeAndParse()
    }

    fun useCharset(name: String?) {
        charsetOverride = name
        decodeAndParse()
    }

    fun clear() {
        raw = null
        fileName = null
        cues = emptyList()
        charset = ""
        charsetOverride = null
        error = null
        delayMs = 0L
    }

    fun showError(message: String) {
        error = message
    }

    fun activeAt(positionMs: Long): List<SubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        val t = positionMs - delayMs
        return cues.filter { t >= it.startMs && t < it.endMs }
    }

    private fun decodeAndParse() {
        val bytes = raw ?: return
        try {
            val decoded = SubtitleParser.decode(bytes, charsetOverride)
            charset = decoded.charsetName
            cues = SubtitleParser.parse(decoded.text)
            error = if (cues.isEmpty()) "No subtitle lines found in this file." else null
        } catch (e: Exception) {
            cues = emptyList()
            error = "Could not read subtitles: ${e.message}"
        }
    }
}

/** Subtitle appearance, persisted. Applies to both external and embedded subtitles. */
class SubtitleStyle(private val prefs: Prefs) {
    private val _size = mutableFloatStateOf(prefs.subtitleSizeSp)
    private val _color = mutableIntStateOf(prefs.subtitleColor)
    private val _background = mutableStateOf(prefs.subtitleBackground)
    private val _bottom = mutableFloatStateOf(prefs.subtitleBottomFraction)

    var sizeSp: Float
        get() = _size.floatValue
        set(v) { _size.floatValue = v; prefs.subtitleSizeSp = v }

    var color: Int
        get() = _color.intValue
        set(v) { _color.intValue = v; prefs.subtitleColor = v }

    var background: Boolean
        get() = _background.value
        set(v) { _background.value = v; prefs.subtitleBackground = v }

    var bottomFraction: Float
        get() = _bottom.floatValue
        set(v) { _bottom.floatValue = v; prefs.subtitleBottomFraction = v }

    /** Whether embedded subtitles switch on by themselves; remembers the user's last on/off choice. */
    var autoEmbedded: Boolean
        get() = prefs.autoSubtitles
        set(v) { prefs.autoSubtitles = v }

    @OptIn(UnstableApi::class)
    fun captionStyle(): CaptionStyleCompat = CaptionStyleCompat(
        color,
        if (background) 0x99000000.toInt() else Color.TRANSPARENT,
        Color.TRANSPARENT,
        if (background) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
        Color.BLACK,
        Typeface.DEFAULT_BOLD,
    )
}
