package com.qianqian.player

import android.content.Context

/** Persistent lyric cache, separated by media-store track id and provider/source. */
class LyricsCache(context: Context) {
    private val prefs = context.getSharedPreferences("qianqian_lyrics_cache", Context.MODE_PRIVATE)

    fun get(trackId: Long, source: String = "auto"): String? =
        prefs.getString(key(trackId, source), null)

    fun put(trackId: Long, content: String, source: String = "auto") {
        prefs.edit().putString(key(trackId, source), content).apply()
    }

    fun remove(trackId: Long, source: String = "auto") {
        prefs.edit().remove(key(trackId, source)).apply()
    }

    private fun key(trackId: Long, source: String) = "${trackId}_${source}"
}

object LrcEditor {
    /** Serializes timestamped lines into standard centisecond LRC text. */
    fun serialize(lines: List<LrcLine>): String = lines.sortedBy { it.timeMs }.joinToString("\n") { line ->
        val time = line.timeMs.coerceAtLeast(0L)
        val minutes = time / 60_000L
        val seconds = (time / 1_000L) % 60L
        val centiseconds = (time % 1_000L) / 10L
        "[%02d:%02d.%02d]%s".format(minutes, seconds, centiseconds, line.text)
    }

    fun validate(source: String): Boolean = source.isNotBlank() &&
        (LrcParser.parse(source).isNotEmpty() || source.lineSequence().any { it.isNotBlank() })
}

object LyricsTiming {
    /** Applies a manual offset to every timestamp; positive values move lyrics later. */
    fun shift(lines: List<LrcLine>, offsetMs: Long): List<LrcLine> =
        lines.map { it.copy(timeMs = (it.timeMs + offsetMs).coerceAtLeast(0L)) }

    /** Finds the closest timestamped lyric line for word/segment highlighting. */
    fun activeLine(lines: List<LrcLine>, positionMs: Long): Int =
        lines.indexOfLast { it.timeMs <= positionMs }

    /** Aligns a translated LRC by timestamp, retaining original lines when no translation exists. */
    fun mergeTranslation(original: List<LrcLine>, translated: List<LrcLine>): List<Pair<String, String>> {
        if (original.isEmpty()) return translated.map { "" to it.text }
        return original.map { line ->
            val match = translated.minByOrNull { kotlin.math.abs(it.timeMs - line.timeMs) }
            line.text to (match?.takeIf { kotlin.math.abs(it.timeMs - line.timeMs) <= 1500L }?.text.orEmpty())
        }
    }
}
