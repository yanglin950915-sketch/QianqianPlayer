package com.qianqian.player

/** Portable extended-M3U representation. Paths are preserved verbatim for SAF/MediaStore resolution. */
data class M3uEntry(val path: String, val title: String = "", val durationSeconds: Long = -1L, val clipStartMs: Long? = null, val clipEndMs: Long? = null)

data class M3uPlaylist(val entries: List<M3uEntry>)

object M3uPlaylistCodec {
    fun parse(raw: String): M3uPlaylist {
        require(raw.isNotBlank()) { "M3U 文件为空" }
        val entries = mutableListOf<M3uEntry>()
        var pendingTitle = ""
        var pendingDuration = -1L
        var pendingClipStart: Long? = null
        var pendingClipEnd: Long? = null
        raw.lineSequence().map { it.trim().removePrefix("\uFEFF") }.forEach { line ->
            if (line.isBlank()) return@forEach
            when {
                line.startsWith("#EXTINF:", true) -> {
                    val value = line.substringAfter(':')
                    val comma = value.indexOf(',')
                    pendingDuration = (if (comma >= 0) value.substring(0, comma) else value).trim().toLongOrNull() ?: -1L
                    pendingTitle = if (comma >= 0) value.substring(comma + 1).trim() else ""
                }
                line.startsWith("#QIANQIAN-CUE:", true) -> {
                    val parts = line.substringAfter(':').split(',', limit = 2)
                    pendingClipStart = parts.getOrNull(0)?.trim()?.toLongOrNull()
                    pendingClipEnd = parts.getOrNull(1)?.trim()?.toLongOrNull()?.takeIf { it >= 0L }
                    require(pendingClipStart != null && pendingClipStart!! >= 0L) { "千千静听 CUE 扩展起始时间无效" }
                    require(pendingClipEnd == null || pendingClipEnd!! > pendingClipStart!!) { "千千静听 CUE 扩展结束时间无效" }
                }
                line.startsWith("#") -> Unit
                else -> {
                    entries += M3uEntry(line, pendingTitle, pendingDuration, pendingClipStart, pendingClipEnd)
                    pendingTitle = ""
                    pendingDuration = -1L
                    pendingClipStart = null
                    pendingClipEnd = null
                }
            }
        }
        require(entries.isNotEmpty()) { "M3U 文件中没有歌曲条目" }
        return M3uPlaylist(entries)
    }

    fun encode(entries: List<M3uEntry>): String {
        require(entries.isNotEmpty()) { "当前歌单没有可导出的歌曲" }
        return buildString {
            append("#EXTM3U\n")
            entries.forEach { entry ->
                require(entry.path.isNotBlank()) { "歌单包含空文件路径" }
                append("#EXTINF:")
                append(entry.durationSeconds.takeIf { it >= 0L } ?: -1L)
                append(',')
                append(entry.title.ifBlank { entry.path.substringAfterLast('/').substringAfterLast('\\') })
                append('\n')
                entry.clipStartMs?.let { start -> append("#QIANQIAN-CUE:").append(start).append(',').append(entry.clipEndMs ?: -1L).append('\n') }
                append(entry.path)
                append('\n')
            }
        }
    }
}
