package com.qianqian.player

data class LrcLine(val timeMs: Long, val text: String)

object LrcParser {
    private val timestamp = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(source: String): List<LrcLine> {
        val offsetMs = offset.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return source.lineSequence().flatMap { raw ->
            val line = raw.removePrefix("\uFEFF").trim()
            val matches = timestamp.findAll(line).toList()
            if (matches.isEmpty()) emptySequence()
            else {
                val lyric = line.substring(matches.last().range.last + 1).trim()
                if (lyric.isEmpty()) emptySequence()
                else matches.asSequence().map { match ->
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fraction = match.groupValues[3]
                    val millis = when (fraction.length) {
                        1 -> (fraction.toLongOrNull() ?: 0L) * 100L
                        2 -> (fraction.toLongOrNull() ?: 0L) * 10L
                        else -> fraction.toLongOrNull() ?: 0L
                    }
                    LrcLine((minutes * 60_000L + seconds * 1_000L + millis + offsetMs).coerceAtLeast(0L), lyric)
                }
            }
        }.sortedBy { it.timeMs }.toList()
    }
}
