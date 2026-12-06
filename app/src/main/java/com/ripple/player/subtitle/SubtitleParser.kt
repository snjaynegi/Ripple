package com.ripple.player.subtitle

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class SubtitleCue(val startMs: Long, val endMs: Long, val text: AnnotatedString)

data class DecodedText(val text: String, val charsetName: String)

/** Charsets offered when auto-detection picks wrong (garbled text). */
val SUBTITLE_CHARSETS: List<Pair<String?, String>> = listOf(
    null to "Auto",
    "UTF-8" to "UTF-8",
    "UTF-16LE" to "UTF-16 LE",
    "UTF-16BE" to "UTF-16 BE",
    "windows-1252" to "Western (1252)",
    "windows-1256" to "Arabic/Urdu (1256)",
    "windows-1251" to "Cyrillic (1251)",
    "ISO-8859-1" to "Latin-1",
    "x-ISCII91" to "Hindi ISCII",
).filter { (name, _) -> name == null || runCatching { Charset.isSupported(name) }.getOrDefault(false) }

/** Parser for SubRip (.srt) and WebVTT (.vtt) files. */
object SubtitleParser {

    private val timeRegex = Regex("""(?:(\d+):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})""")
    private val tagRegex = Regex("""<\s*(/?)\s*([a-zA-Z]*)[^>]*>|\{\\[^}]*\}""")

    fun decode(bytes: ByteArray, charsetOverride: String?): DecodedText {
        if (charsetOverride != null) {
            return DecodedText(String(bytes, Charset.forName(charsetOverride)).removePrefix("﻿"), charsetOverride)
        }
        // Byte-order marks.
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return DecodedText(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return DecodedText(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }
        // UTF-16 without a BOM: lots of zero bytes on one side.
        val sample = minOf(bytes.size, 4000)
        var zeroEven = 0
        var zeroOdd = 0
        for (i in 0 until sample) if (bytes[i].toInt() == 0) { if (i % 2 == 0) zeroEven++ else zeroOdd++ }
        if (sample > 0 && zeroOdd > sample / 4) return DecodedText(String(bytes, Charsets.UTF_16LE), "UTF-16LE")
        if (sample > 0 && zeroEven > sample / 4) return DecodedText(String(bytes, Charsets.UTF_16BE), "UTF-16BE")
        // Strict UTF-8 succeeds only on valid UTF-8 (covers Hindi Unicode subtitles).
        try {
            val text = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
            return DecodedText(text, "UTF-8")
        } catch (_: CharacterCodingException) {
        }
        return DecodedText(String(bytes, Charset.forName("windows-1252")), "windows-1252")
    }

    fun parse(text: String): List<SubtitleCue> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val cues = ArrayList<SubtitleCue>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val arrow = line.indexOf("-->")
            if (arrow < 0) { i++; continue }
            val start = parseTime(line.substring(0, arrow))
            val end = parseTime(line.substring(arrow + 3))
            i++
            val body = ArrayList<String>()
            while (i < lines.size && lines[i].isNotBlank() && !lines[i].contains("-->")) {
                body += lines[i].trim()
                i++
            }
            // A bare cue number directly before the next timing line belongs to the next cue.
            if (i < lines.size && lines[i].contains("-->") && body.lastOrNull()?.all { it.isDigit() } == true) {
                body.removeAt(body.lastIndex)
            }
            if (start != null && end != null && end > start && body.isNotEmpty()) {
                cues += SubtitleCue(start, end, styled(body.joinToString("\n")))
            }
        }
        cues.sortBy { it.startMs }
        return cues
    }

    private fun parseTime(s: String): Long? {
        val m = timeRegex.find(s) ?: return null
        val h = m.groupValues[1].ifEmpty { "0" }.toLong()
        val min = m.groupValues[2].toLong()
        val sec = m.groupValues[3].toLong()
        val ms = m.groupValues[4].padEnd(3, '0').take(3).toLong()
        return ((h * 60 + min) * 60 + sec) * 1000 + ms
    }

    /** Keeps <i>, <b>, <u> as styles; strips every other HTML tag and {\ass} override. */
    private fun styled(raw: String): AnnotatedString {
        val builder = AnnotatedString.Builder()
        val open = HashMap<String, Int>()
        var last = 0
        for (m in tagRegex.findAll(raw)) {
            builder.append(unescape(raw.substring(last, m.range.first)))
            last = m.range.last + 1
            val tag = m.groupValues[2].lowercase()
            if (tag != "i" && tag != "b" && tag != "u") continue
            if (m.groupValues[1] != "/") {
                if (tag !in open) open[tag] = builder.length
            } else {
                val from = open.remove(tag) ?: continue
                builder.addStyle(styleFor(tag), from, builder.length)
            }
        }
        builder.append(unescape(raw.substring(last)))
        open.forEach { (tag, from) -> builder.addStyle(styleFor(tag), from, builder.length) }
        return builder.toAnnotatedString()
    }

    private fun unescape(s: String) =
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

    private fun styleFor(tag: String) = when (tag) {
        "i" -> SpanStyle(fontStyle = FontStyle.Italic)
        "b" -> SpanStyle(fontWeight = FontWeight.Bold)
        else -> SpanStyle(textDecoration = TextDecoration.Underline)
    }
}
