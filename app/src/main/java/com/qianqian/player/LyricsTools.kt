package com.qianqian.player

import android.content.Context
import java.security.MessageDigest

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

    /** Stable identity avoids repeating lyric searches when MediaStore IDs change after rescans. */
    fun get(track: Track, source: String = "auto"): String? =
        prefs.getString(stableKey(track, source), null)

    fun put(track: Track, content: String, source: String = "auto") {
        if (content.isNotBlank()) {
            prefs.edit().putString(stableKey(track, source), content).apply()
            clearNoMatch(track, source)
        }
    }

    fun hasNoMatch(track: Track, source: String = "auto", now: Long = System.currentTimeMillis()): Boolean {
        val key = negativeKey(track, source)
        val savedAt = prefs.getLong(key, 0L)
        if (savedAt <= 0L) return false
        if (now - savedAt > NO_MATCH_TTL_MS) {
            prefs.edit().remove(key).apply()
            return false
        }
        return true
    }

    fun markNoMatch(track: Track, source: String = "auto") {
        prefs.edit().putLong(negativeKey(track, source), System.currentTimeMillis()).apply()
    }

    private fun clearNoMatch(track: Track, source: String) {
        prefs.edit().remove(negativeKey(track, source)).apply()
    }

    private fun stableKey(track: Track, source: String): String {
        val identity = listOf(
            track.source, track.sourceId.orEmpty(), track.folder.trim().lowercase(),
            track.title.trim().lowercase(), track.artist.trim().lowercase(),
            track.album.trim().lowercase(), track.duration.toString()
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "stable_${source}_$digest"
    }

    private fun negativeKey(track: Track, source: String) = "${stableKey(track, source)}_no_match"
    private fun key(trackId: Long, source: String) = "${trackId}_${source}"

    companion object {
        private const val NO_MATCH_TTL_MS = 12L * 60L * 60L * 1000L
    }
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
