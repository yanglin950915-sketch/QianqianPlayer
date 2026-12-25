package com.qianqian.player

/** Portable extended-M3U representation. Paths are preserved verbatim for SAF/MediaStore resolution. */
data class M3uEntry(
    val path: String,
    val title: String = "",
    val durationSeconds: Long = -1L,
    val clipStartMs: Long? = null,
    val clipEndMs: Long? = null,
    val cueTitle: String = "",
    val cueArtist: String = "",
    val cueAlbum: String = ""
)

data class M3uPlaylist(val entries: List<M3uEntry>)

object M3uPlaylistCodec {
    fun parse(raw: String): M3uPlaylist {
        require(raw.isNotBlank()) { "M3U 文件为空" }
        val entries = mutableListOf<M3uEntry>()
        var pendingTitle = ""
        var pendingDuration = -1L
        var pendingClipStart: Long? = null
        var pendingClipEnd: Long? = null
        var pendingCueTitle = ""
        var pendingCueArtist = ""
        var pendingCueAlbum = ""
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
                    val parts = line.substringAfter(':').split(',', limit = 5)
                    pendingClipStart = parts.getOrNull(0)?.trim()?.toLongOrNull()
                    pendingClipEnd = parts.getOrNull(1)?.trim()?.toLongOrNull()?.takeIf { it >= 0L }
                    require(pendingClipStart != null && pendingClipStart!! >= 0L) { "千千静听 CUE 扩展起始时间无效" }
                    require(pendingClipEnd == null || pendingClipEnd!! > pendingClipStart!!) { "千千静听 CUE 扩展结束时间无效" }
                    fun decode(index: Int): String = parts.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                        runCatching { String(java.util.Base64.getUrlDecoder().decode(it), Charsets.UTF_8) }.getOrDefault("")
                    }.orEmpty()
                    pendingCueTitle = decode(2)
                    pendingCueArtist = decode(3)
                    pendingCueAlbum = decode(4)
                }
                line.startsWith("#") -> Unit
                else -> {
                    entries += M3uEntry(line, pendingTitle, pendingDuration, pendingClipStart, pendingClipEnd, pendingCueTitle, pendingCueArtist, pendingCueAlbum)
                    pendingTitle = ""
                    pendingDuration = -1L
                    pendingClipStart = null
                    pendingClipEnd = null
                    pendingCueTitle = ""
                    pendingCueArtist = ""
                    pendingCueAlbum = ""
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
                entry.clipStartMs?.let { start ->
                    fun encode(value: String) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
                    append("#QIANQIAN-CUE:").append(start).append(',').append(entry.clipEndMs ?: -1L)
                        .append(',').append(encode(entry.cueTitle)).append(',').append(encode(entry.cueArtist))
                        .append(',').append(encode(entry.cueAlbum)).append('\n')
                }
                append(entry.path)
                append('\n')
            }
        }
    }
}

/**
 * Resolves M3U paths against the Android media catalog. V7-era playlists commonly
 * contain Windows paths, while Android exports may contain absolute paths, SAF URIs,
 * or paths relative to the playlist's music folder.
 */
object M3uTrackMatcher {
    fun <T> match(
        entryPath: String,
        pathCandidates: List<Pair<String, T>>,
        uriCandidates: Map<String, T> = emptyMap()
    ): T? {
        if (entryPath.isBlank()) return null
        uriCandidates[entryPath]?.let { return it }
        val entry = normalize(entryPath)
        pathCandidates.firstOrNull { normalize(it.first) == entry }?.let { return it.second }

        val portableEntry = entry.replace(Regex("^[a-zA-Z]:/"), "").trimStart('/')
        val segments = portableEntry.split('/').filter { it.isNotBlank() }
        if (segments.size >= 2) {
            val suffix = "/" + segments.joinToString("/")
            val suffixMatches = pathCandidates.filter {
                normalize(it.first).endsWith(suffix, ignoreCase = true)
            }.distinctBy { it.second }
            if (suffixMatches.size == 1) return suffixMatches.single().second
            if (suffixMatches.size > 1) return null
        }

        val fileName = entry.substringAfterLast('/').substringAfterLast('\\')
        val nameMatches = pathCandidates.filter {
            normalize(it.first).substringAfterLast('/').substringAfterLast('\\')
                .equals(fileName, ignoreCase = true)
        }.distinctBy { it.second }
        return nameMatches.singleOrNull()?.second
    }

    private fun normalize(value: String): String {
        var path = value.trim().replace('\\', '/')
        if (path.startsWith("file://", ignoreCase = true)) path = path.removePrefix("file://")
        while ("//" in path && !path.startsWith("content://", true)) path = path.replace("//", "/")
        return path.trimEnd('/')
    }
}
