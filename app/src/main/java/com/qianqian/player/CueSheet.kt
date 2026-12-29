package com.qianqian.player

data class CueSheet(val title: String, val performer: String, val files: List<CueFile>)
data class CueFile(val name: String, val type: String, val tracks: List<CueTrack>)
data class CueTrack(
    val number: Int,
    val type: String,
    val title: String,
    val performer: String,
    /** Exact CD frame offsets (75 frames/second), keyed by CUE INDEX number. */
    val indexes: Map<Int, Long>,
    val pregapMs: Long? = null
) {
    val startMs: Long? get() = indexes[1]?.let(::framesToMs) ?: indexes[0]?.let(::framesToMs)
    /** INDEX 01 is the audible start; INDEX 00 is only a fallback for unusual sheets. */
    val audibleStartMs: Long? get() = indexes[1]?.let(::framesToMs) ?: indexes[0]?.let(::framesToMs)
    private fun framesToMs(frames: Long) = frames * 1000L / 75L
}

object CueSheetParser {
    private val command = Regex("""^([A-Za-z]+)\s+(.*)$""")
    private val quoted = Regex("""^"((?:[^"]|"")*)"(?:\s+(.*))?$""")

    fun parse(source: String): CueSheet {
        require(source.isNotBlank()) { "CUE 文件为空" }
        var title = ""
        var performer = ""
        val files = mutableListOf<MutableCueFile>()
        var currentFile: MutableCueFile? = null
        var currentTrack: MutableCueTrack? = null
        source.lineSequence().forEachIndexed { lineIndex, raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("REM ", true)) return@forEachIndexed
            val match = command.matchEntire(line) ?: return@forEachIndexed
            val key = match.groupValues[1].uppercase()
            val value = match.groupValues[2].trim()
            when (key) {
                "TITLE" -> {
                    val text = parseQuoted(value)
                    if (currentTrack != null) currentTrack!!.title = text else title = text
                }
                "PERFORMER" -> {
                    val text = parseQuoted(value)
                    if (currentTrack != null) currentTrack!!.performer = text else performer = text
                }
                "FILE" -> {
                    val parsed = parseQuotedAndRest(value)
                    require(parsed.first.isNotBlank()) { "CUE 第 " + (lineIndex + 1) + " 行 FILE 缺少文件名" }
                    currentFile = MutableCueFile(parsed.first, parsed.second.ifBlank { "BINARY" })
                    files += currentFile!!
                    currentTrack = null
                }
                "TRACK" -> {
                    val parts = value.split(Regex("\\s+"), limit = 2)
                    val number = parts.firstOrNull()?.toIntOrNull()
                        ?: throw IllegalArgumentException("CUE 第 " + (lineIndex + 1) + " 行 TRACK 编号无效")
                    val type = parts.getOrNull(1).orEmpty().uppercase()
                    require(number in 1..999 && type.isNotBlank()) { "CUE 第 " + (lineIndex + 1) + " 行 TRACK 信息无效" }
                    val file = currentFile ?: throw IllegalArgumentException("CUE 第 " + (lineIndex + 1) + " 行 TRACK 前缺少 FILE")
                    currentTrack = MutableCueTrack(number, type)
                    file.tracks += currentTrack!!
                }
                "INDEX" -> {
                    val track = currentTrack ?: throw IllegalArgumentException("CUE 第 " + (lineIndex + 1) + " 行 INDEX 前缺少 TRACK")
                    val parts = value.split(Regex("\\s+"), limit = 2)
                    val index = parts.firstOrNull()?.toIntOrNull()
                        ?: throw IllegalArgumentException("CUE 第 " + (lineIndex + 1) + " 行 INDEX 编号无效")
                    require(index in 0..99) { "CUE INDEX 编号超出范围" }
                    track.indexes[index] = parseFrames(parts.getOrNull(1).orEmpty())
                }
                "PREGAP" -> {
                    val track = currentTrack ?: throw IllegalArgumentException("CUE 第 " + (lineIndex + 1) + " 行 PREGAP 前缺少 TRACK")
                    track.pregapMs = parseFrames(value) * 1000L / 75L
                }
            }
        }
        require(files.isNotEmpty()) { "CUE 中没有 FILE 音频文件" }
        files.forEach { file ->
            require(file.tracks.isNotEmpty()) { "CUE 文件 " + file.name + " 没有音轨" }
            file.tracks.forEach { track ->
                require(track.type == "AUDIO") { "暂不支持非 AUDIO 音轨：" + track.number + " (" + track.type + ")" }
                require(track.startFrames != null) { "音轨 " + track.number + " 缺少 INDEX 01/00" }
            }
            val sorted = file.tracks.sortedBy { it.startFrames }
            require(sorted.map { it.number }.distinct().size == sorted.size) { "CUE 音轨编号重复" }
            require(sorted.zipWithNext().all { (a, b) -> a.startFrames!! < b.startFrames!! }) {
                "CUE 音轨起始时间必须递增"
            }
        }
        return CueSheet(title, performer, files.map { file ->
            CueFile(file.name, file.type, file.tracks.map { track ->
                CueTrack(track.number, track.type, track.title, track.performer, track.indexes.toMap(), track.pregapMs)
            })
        })
    }

    private fun parseFrames(value: String): Long {
        val m = Regex("""^(\d{1,3}):(\d{2}):(\d{2})$""").matchEntire(value.trim())
            ?: throw IllegalArgumentException("CUE 时间格式无效：" + value)
        val minutes = m.groupValues[1].toLong()
        val seconds = m.groupValues[2].toLong()
        val frames = m.groupValues[3].toLong()
        require(seconds < 60 && frames < 75) { "CUE 时间超出范围：" + value }
        return (minutes * 60 + seconds) * 75 + frames
    }

    private fun parseQuoted(value: String): String = parseQuotedAndRest(value).first
    private fun parseQuotedAndRest(value: String): Pair<String, String> {
        val m = quoted.matchEntire(value)
        return if (m != null) m.groupValues[1].replace("\"\"", "\"") to m.groupValues[2]
        else value.trim('"') to ""
    }

    private data class MutableCueFile(val name: String, val type: String, val tracks: MutableList<MutableCueTrack> = mutableListOf())
    private data class MutableCueTrack(
        val number: Int, val type: String, var title: String = "", var performer: String = "",
        val indexes: MutableMap<Int, Long> = linkedMapOf(), var pregapMs: Long? = null
    ) {
        val startFrames: Long? get() = indexes[1] ?: indexes[0]
    }
}


/** Playback boundaries for one CUE track. A null end means play to source-file end. */
data class CueClipRange(val startMs: Long, val endMs: Long?) {
    init { require(startMs >= 0L); require(endMs == null || endMs > startMs) }
}

/** Returns ranges in the original file timeline; tracks never bleed into the next track. */
fun CueFile.clipRanges(): List<Pair<CueTrack, CueClipRange>> {
    val ordered = tracks.sortedBy { it.audibleStartMs ?: Long.MAX_VALUE }
    return ordered.mapIndexed { index, track ->
        val start = requireNotNull(track.audibleStartMs) { "音轨 ${track.number} 缺少可用起始索引" }
        val end = ordered.getOrNull(index + 1)?.audibleStartMs
        track to CueClipRange(start, end)
    }
}
