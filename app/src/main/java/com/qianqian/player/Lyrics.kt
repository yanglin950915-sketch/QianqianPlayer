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
                val lyric = line.substring(matches.last().range.last + 1)
                    .replace(Regex("<\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?>"), "")
                    .trim()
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

data class LyricWord(val startMs: Long, val text: String)
data class EnhancedLyricLine(val startMs: Long, val words: List<LyricWord>) {
    fun plainText(): String = words.joinToString("") { it.text }
}

object EnhancedLrcParser {
    private val lineTime = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val wordTime = Regex("""<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>""")

    fun parse(source: String): List<EnhancedLyricLine> = source.lineSequence().flatMap { raw ->
        val line = raw.trim()
        val lineMatch = lineTime.find(line) ?: return@flatMap emptySequence()
        val lineStart = toMs(lineMatch.groupValues[1], lineMatch.groupValues[2], lineMatch.groupValues[3])
        val body = line.substring(lineMatch.range.last + 1)
        val stamps = wordTime.findAll(body).toList()
        if (stamps.isEmpty()) {
            sequenceOf(EnhancedLyricLine(lineStart, listOf(LyricWord(lineStart, body))))
        } else {
            val words = stamps.mapIndexed { index, stamp ->
                val start = toMs(stamp.groupValues[1], stamp.groupValues[2], stamp.groupValues[3])
                val end = stamps.getOrNull(index + 1)?.range?.first ?: body.length
                LyricWord(start, body.substring(stamp.range.last + 1, end).trim())
            }.filter { it.text.isNotEmpty() }
            sequenceOf(EnhancedLyricLine(lineStart, words))
        }
    }.sortedBy { it.startMs }.toList()

    private fun toMs(minutes: String, seconds: String, fraction: String): Long {
        val millis = when (fraction.length) {
            1 -> (fraction.toLongOrNull() ?: 0L) * 100L
            2 -> (fraction.toLongOrNull() ?: 0L) * 10L
            else -> fraction.toLongOrNull() ?: 0L
        }
        return (minutes.toLongOrNull() ?: 0L) * 60_000L +
            (seconds.toLongOrNull() ?: 0L) * 1_000L + millis
    }
}
