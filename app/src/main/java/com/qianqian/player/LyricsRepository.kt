package com.qianqian.player

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class OnlineLyric(
    val title: String,
    val artist: String,
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val durationSeconds: Double? = null,
    val source: String = "LRCLIB"
)

object LyricsRepository {
    suspend fun search(title: String, artist: String, durationMs: Long? = null): List<OnlineLyric> = withContext(Dispatchers.IO) {
        val params = buildList {
            add("track_name=" + enc(title))
            add("artist_name=" + enc(artist))
            if (durationMs != null && durationMs > 0) add("duration=" + (durationMs / 1000.0).toString())
        }.joinToString("&")
        // Query lyric providers independently and in parallel. A slow/unavailable provider
        // must never hold up the other sources or the player's playback flow.
        val results = coroutineScope {
            // Independent providers run concurrently with short per-source deadlines.
            // NetEase is a first-class source; AMLL remains a supplementary aggregate.
            val lrclib = async { withTimeoutOrNull(7_000L) { runCatching { requestArray("https://lrclib.net/api/search?$params", title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            val netease = async { withTimeoutOrNull(7_000L) { runCatching { searchNetease(title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            val amll = async { withTimeoutOrNull(7_000L) { runCatching { searchAmll(title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            val kugou = async { withTimeoutOrNull(7_000L) { runCatching { searchKugou(title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            val qq = async { withTimeoutOrNull(7_000L) { runCatching { searchQQ(title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            val lyricsOvh = async { withTimeoutOrNull(6_000L) { runCatching { searchLyricsOvh(title, artist) }.getOrDefault(emptyList()) } ?: emptyList() }
            lrclib.await() + netease.await() + amll.await() + kugou.await() + qq.await() + lyricsOvh.await()
        }
        results.distinctBy { listOf(it.source, it.title, it.artist, it.syncedLyrics ?: it.plainLyrics) }
            .sortedWith(compareBy<OnlineLyric> { item ->
                if (durationMs != null && item.durationSeconds != null) kotlin.math.abs(item.durationSeconds * 1000.0 - durationMs) else Double.MAX_VALUE
            }.thenByDescending { it.syncedLyrics != null })
    }

    /** Direct NetEase Music lyric search, separate from the AMLL aggregate source. */
    private fun searchNetease(title: String, artist: String): List<OnlineLyric> {
        val keyword = enc(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "))
        val searchUrl = "https://music.163.com/api/search/get/web?s=$keyword&type=1&limit=5"
        val root = JSONObject(requestText(searchUrl))
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: JSONArray()
        val candidates = (0 until minOf(songs.length(), 5)).mapNotNull { songs.optJSONObject(it) }
            .sortedBy { item ->
                val name = item.optString("name")
                val artists = item.optJSONArray("artists") ?: item.optJSONArray("ar") ?: JSONArray()
                val singer = (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }
                    .joinToString("/")
                val titlePenalty = if (name.equals(title, true)) 0 else if (name.contains(title, true) || title.contains(name, true)) 1 else 3
                val artistPenalty = if (artist.isBlank() || singer.contains(artist, true) || artist.contains(singer, true)) 0 else 2
                titlePenalty + artistPenalty
            }
        return buildList {
            for (item in candidates.take(2)) {
                val id = item.optLong("id")
                if (id <= 0L) continue
                val lyricRoot = runCatching {
                    JSONObject(requestText("https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1"))
                }.getOrNull() ?: continue
                val lrc = lyricRoot.optJSONObject("lrc")?.optString("lyric").orEmpty()
                val plain = lyricRoot.optJSONObject("romalrc")?.optString("lyric")
                    ?.takeIf { it.isNotBlank() && it != "null" }
                if (lrc.isBlank() && plain.isNullOrBlank()) continue
                val artists = item.optJSONArray("artists") ?: item.optJSONArray("ar") ?: JSONArray()
                val singer = (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }
                    .filter { it.isNotBlank() }.joinToString("/")
                add(OnlineLyric(
                    item.optString("name", title), singer.ifBlank { artist },
                    lrc.takeIf { it.isNotBlank() && it != "null" }, plain,
                    item.optLong("duration", item.optLong("dt", 0L)).takeIf { it > 0L }?.div(1000.0),
                    "网易云音乐"
                ))
            }
        }
    }

    /** AMLL TTML DB aggregates reviewed lyrics indexed by NetEase, QQ Music and other IDs. */
    private fun searchAmll(title: String, artist: String): List<OnlineLyric> {
        val query = "https://api.amll.dev/v1/lyrics/search?musicName=" + enc(title) +
            "&artistName=" + enc(artist) + "&page=1&pageSize=3"
        val root = JSONObject(requestText(query))
        val items = root.optJSONObject("data")?.optJSONArray("items") ?: JSONArray()
        return buildList {
            for (i in 0 until minOf(items.length(), 2)) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optLong("id")
                if (id <= 0L) continue
                val detail = runCatching {
                    JSONObject(requestText("https://api.amll.dev/v1/lyrics/get?id=" + id))
                        .optJSONObject("data")?.optString("lyrics").orEmpty()
                }.getOrDefault("")
                val lrc = ttmlToLrc(detail)
                if (lrc.isNotBlank()) add(
                    OnlineLyric(
                        item.optJSONArray("musicNames")?.optString(0) ?: title,
                        item.optJSONArray("artistNames")?.optString(0) ?: artist,
                        lrc, null, null, "AMLL TTML（网易云/QQ 聚合）"
                    )
                )
            }
        }
    }

    /** Kugou public lyric search/download endpoint; failures are skipped without blocking other sources. */
    private fun searchKugou(title: String, artist: String): List<OnlineLyric> {
        val keyword = enc(title + " " + artist)
        val root = JSONObject(requestText("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=" + keyword))
        val candidates = root.optJSONArray("candidates") ?: JSONArray()
        return buildList {
            for (i in 0 until minOf(candidates.length(), 2)) {
                val item = candidates.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val key = item.optString("accesskey")
                if (id.isBlank() || key.isBlank()) continue
                val url = "https://lyrics.kugou.com/download?ver=1&client=pc&id=" + enc(id) +
                    "&accesskey=" + enc(key) + "&fmt=lrc&charset=utf8"
                val payload = runCatching { JSONObject(requestText(url)) }.getOrNull() ?: continue
                val raw = payload.optString("content")
                if (raw.isBlank() || raw == "null") continue
                val decoded = runCatching {
                    String(android.util.Base64.decode(raw, android.util.Base64.DEFAULT), Charsets.UTF_8)
                }.getOrDefault("")
                if (decoded.isNotBlank()) add(
                    OnlineLyric(item.optString("song", title), item.optString("singer", artist), decoded, null, null, "酷狗音乐")
                )
            }
        }
    }

    private fun searchQQ(title: String, artist: String): List<OnlineLyric> {
        val keyword = enc(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "))
        val searchUrl = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=1&n=10&w=$keyword&aggr=1&lossless=1&cr=1&new_json=1"
        val connection = URL(searchUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 4000; connection.readTimeout = 5000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
        connection.setRequestProperty("Referer", "https://y.qq.com/")
        val root = try {
            if (connection.responseCode !in 200..299) return emptyList()
            JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally { connection.disconnect() }
        val songs = root.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list") ?: JSONArray()
        val wantedTitle = normalizeLyricKey(title); val wantedArtist = normalizeLyricKey(artist)
        val candidates = (0 until minOf(songs.length(), 10)).mapNotNull { index ->
            val item = songs.optJSONObject(index) ?: return@mapNotNull null
            val songName = item.optString("songname", item.optString("name"))
            val songKey = normalizeLyricKey(songName)
            if (songKey.isBlank() || wantedTitle.isBlank() || (songKey != wantedTitle && !songKey.contains(wantedTitle) && !wantedTitle.contains(songKey))) return@mapNotNull null
            val singers = item.optJSONArray("singer") ?: JSONArray()
            val singer = (0 until singers.length()).mapNotNull { singers.optJSONObject(it)?.optString("name") }.filter { it.isNotBlank() }.joinToString("/")
            val artistKey = normalizeLyricKey(singer); val mid = item.optString("songmid").ifBlank { item.optString("mid") }
            if (mid.isBlank()) return@mapNotNull null
            val score = (if (songKey == wantedTitle) 0 else 2) + (if (wantedArtist.isBlank() || artistKey.contains(wantedArtist) || wantedArtist.contains(artistKey)) 0 else 3)
            Triple(score, mid, Triple(songName, singer, item.optInt("interval", 0)))
        }.sortedBy { it.first }.take(3)
        return buildList {
            for ((_, mid, details) in candidates) {
                val lyricUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$mid&format=json&nobase64=1"
                val payload = runCatching {
                    val c = URL(lyricUrl).openConnection() as HttpURLConnection
                    c.connectTimeout = 3500; c.readTimeout = 4500
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0"); c.setRequestProperty("Referer", "https://y.qq.com/")
                    try { if (c.responseCode !in 200..299) null else JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }) }
                    finally { c.disconnect() }
                }.getOrNull() ?: continue
                val raw = payload.optString("lyric").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                if (raw.isNotBlank()) add(OnlineLyric(details.first, details.second.ifBlank { artist }, raw, null, details.third.takeIf { it > 0 }?.toDouble(), "QQ音乐"))
            }
        }
    }

    private fun searchLyricsOvh(title: String, artist: String): List<OnlineLyric> {
        if (title.isBlank() || artist.isBlank()) return emptyList()
        val url = "https://api.lyrics.ovh/v1/" + encPath(artist) + "/" + encPath(title)
        val raw = JSONObject(requestText(url)).optString("lyrics").trim()
        return if (raw.isBlank() || raw == "null") emptyList() else listOf(OnlineLyric(title, artist, null, raw, null, "Lyrics.ovh"))
    }

    private fun normalizeLyricKey(value: String): String = value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
    private fun encPath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun requestText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 3500
        connection.readTimeout = 4500
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
        return try {
            if (connection.responseCode !in 200..299) "" else connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { connection.disconnect() }
    }

    /** Convert TTML line timestamps to LRC for the existing synchronized lyric renderer. */
    private fun ttmlToLrc(ttml: String): String {
        if (ttml.isBlank()) return ""
        val paragraph = Regex("<p\\b([^>]*)>(.*?)</p>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val beginPattern = Regex("""begin\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        return paragraph.findAll(ttml).mapNotNull { match ->
            val begin = beginPattern.find(match.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
            val ms = parseTtmlTime(begin) ?: return@mapNotNull null
            val inner = match.groupValues[2]
            val spanPattern = Regex("<span\\b([^>]*)>(.*?)</span>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val wordParts = spanPattern.findAll(inner).mapNotNull { span ->
                val wordBegin = beginPattern.find(span.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
                val wordMs = parseTtmlTime(wordBegin) ?: return@mapNotNull null
                val wordText = android.text.Html.fromHtml(span.groupValues[2], android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                    .replace(Regex("\\s+"), " ").trim()
                if (wordText.isBlank()) null else "<%02d:%05.2f>%s".format(java.util.Locale.US, wordMs / 60000, (wordMs % 60000) / 1000.0, wordText)
            }.toList()
            val line = if (wordParts.size > 1) wordParts.joinToString("") else {
                val html = inner.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                    .replace(Regex("\\s+"), " ").trim()
            }
            if (line.isBlank()) null else "[%02d:%05.2f]%s".format(java.util.Locale.US, ms / 60000, (ms % 60000) / 1000.0, line)
        }.joinToString("\n")
    }

    private fun parseTtmlTime(value: String): Long? {
        val v = value.trim()
        if (v.endsWith("ms")) return v.removeSuffix("ms").toDoubleOrNull()?.toLong()
        if (v.endsWith("s")) return (v.removeSuffix("s").toDoubleOrNull()?.times(1000.0))?.toLong()
        val parts = v.split(":")
        return when (parts.size) {
            3 -> ((parts[0].toDoubleOrNull() ?: return null) * 3600000 +
                (parts[1].toDoubleOrNull() ?: return null) * 60000 +
                (parts[2].toDoubleOrNull() ?: return null) * 1000).toLong()
            2 -> ((parts[0].toDoubleOrNull() ?: return null) * 60000 +
                (parts[1].toDoubleOrNull() ?: return null) * 1000).toLong()
            else -> null
        }
    }

    /**
     * Online tracks are resolved only against the platform that supplied the playable stream.
     * Local files continue to use autoMatch(), which may search the configured lyric providers.
     */
    suspend fun forOnlineTrack(track: Track): OnlineLyric? = withContext(Dispatchers.IO) {
        val platformLyric = when (track.source) {
            OnlineMusicRepository.PROVIDER_NETEASE -> {
                val id = track.sourceId?.toLongOrNull()
                if (id != null && id > 0L) {
                    val root = runCatching { JSONObject(requestText("https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1")) }.getOrNull()
                    val lrc = root?.optJSONObject("lrc")?.optString("lyric").orEmpty()
                    val translated = root?.optJSONObject("tlyric")?.optString("lyric")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    if (lrc.isNotBlank() || !translated.isNullOrBlank()) {
                        OnlineLyric(track.title, track.artist, lrc.takeIf { it.isNotBlank() }, translated,
                            track.duration.takeIf { it > 0L }?.div(1000.0), "网易云音乐")
                    } else searchNetease(track.title, track.artist).firstOrNull()
                } else searchNetease(track.title, track.artist).firstOrNull()
            }
            OnlineMusicRepository.PROVIDER_QQ -> searchQQ(track.title, track.artist).firstOrNull()
            OnlineMusicRepository.PROVIDER_KUGOU -> searchKugou(track.title, track.artist).firstOrNull()
            OnlineMusicRepository.PROVIDER_BILIBILI -> searchBilibiliSubtitle(track.sourceId.orEmpty(), track.title, track.artist)
            else -> null
        }
        val hasLyrics = platformLyric?.let { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() } == true
        if (hasLyrics) return@withContext platformLyric

        // The stream provider and lyric provider are independent: if the current
        // platform has no lyric, search all supported providers as a fallback.
        val fallback = autoMatch(track.title, track.artist, track.duration.takeIf { it > 0L })
        fallback?.takeIf { candidate ->
            val wantedTitle = normalizeLyricKey(track.title)
            val candidateTitle = normalizeLyricKey(candidate.title)
            val titleMatches = wantedTitle.isNotBlank() && candidateTitle.isNotBlank() &&
                (wantedTitle == candidateTitle || wantedTitle.contains(candidateTitle) || candidateTitle.contains(wantedTitle))
            val wantedArtist = normalizeLyricKey(track.artist)
            val candidateArtist = normalizeLyricKey(candidate.artist)
            val artistMatches = wantedArtist.isBlank() || candidateArtist.isBlank() ||
                wantedArtist.contains(candidateArtist) || candidateArtist.contains(wantedArtist)
            val durationMatches = track.duration <= 0L || candidate.durationSeconds == null ||
                kotlin.math.abs(candidate.durationSeconds * 1000.0 - track.duration) <= 8_000.0
            titleMatches && (artistMatches || durationMatches)
        }
    }

    private fun searchBilibiliSubtitle(bvid: String, title: String, artist: String): OnlineLyric? {
        if (bvid.isBlank()) return null
        val view = runCatching { JSONObject(requestText("https://api.bilibili.com/x/web-interface/view?bvid=" + enc(bvid))) }.getOrNull() ?: return null
        val cid = view.optJSONObject("data")?.optLong("cid") ?: return null
        if (cid <= 0L) return null
        val player = runCatching { JSONObject(requestText("https://api.bilibili.com/x/player/v2?bvid=" + enc(bvid) + "&cid=" + cid)) }.getOrNull() ?: return null
        val subtitles = player.optJSONObject("data")?.optJSONObject("subtitle")?.optJSONArray("subtitles") ?: return null
        val subtitleUrl = (0 until subtitles.length()).mapNotNull { subtitles.optJSONObject(it)?.optString("subtitle_url") }
            .firstOrNull { it.isNotBlank() } ?: return null
        val absoluteUrl = if (subtitleUrl.startsWith("//")) "https:$subtitleUrl" else subtitleUrl
        val body = runCatching { JSONObject(requestText(absoluteUrl)).optJSONArray("body") }.getOrNull() ?: return null
        val lrc = buildString {
            for (index in 0 until body.length()) {
                val line = body.optJSONObject(index) ?: continue
                val seconds = line.optDouble("from", -1.0)
                val content = line.optString("content").trim()
                if (seconds < 0.0 || content.isBlank()) continue
                val minutes = (seconds / 60.0).toInt()
                val remainder = seconds - minutes * 60.0
                append("[%02d:%05.2f]%s\n".format(java.util.Locale.US, minutes, remainder, content))
            }
        }.trim()
        return lrc.takeIf { it.isNotBlank() }?.let { OnlineLyric(title, artist, it, null, null, "哔哩哔哩字幕") }
    }

    /** Auto-match ranks identity first, then duration and timed-lyric quality. */
    suspend fun autoMatch(title: String, artist: String, durationMs: Long? = null): OnlineLyric? {
        val wantedTitle = normalizeLyricKey(title)
        val wantedArtist = normalizeLyricKey(artist)
        return search(title, artist, durationMs).sortedWith(
            compareBy<OnlineLyric> { item ->
                val candidate = normalizeLyricKey(item.title)
                when {
                    candidate == wantedTitle -> 0
                    candidate.isNotBlank() && wantedTitle.isNotBlank() &&
                        (candidate.contains(wantedTitle) || wantedTitle.contains(candidate)) -> 1
                    else -> 3
                }
            }.thenBy { item ->
                val candidate = normalizeLyricKey(item.artist)
                when {
                    wantedArtist.isBlank() || candidate == wantedArtist -> 0
                    candidate.isNotBlank() &&
                        (candidate.contains(wantedArtist) || wantedArtist.contains(candidate)) -> 1
                    else -> 2
                }
            }.thenBy { item ->
                if (durationMs != null && item.durationSeconds != null) {
                    kotlin.math.abs(item.durationSeconds * 1000.0 - durationMs)
                } else Double.MAX_VALUE
            }.thenByDescending { it.syncedLyrics != null }
        ).firstOrNull()
    }

    private fun requestArray(url: String, title: String, artist: String): List<OnlineLyric> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 4500
        connection.readTimeout = 5500
        connection.setRequestProperty("User-Agent", "QianqianPlayer/1.0 (Android)")
        try {
            if (connection.responseCode !in 200..299) return emptyList()
            val json = JSONArray(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            return buildList {
                for (i in 0 until json.length()) {
                    val item = json.optJSONObject(i) ?: continue
                    val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                    val plain = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                    if (synced != null || plain != null) add(
                        OnlineLyric(
                            item.optString("trackName", title),
                            item.optString("artistName", artist),
                            synced,
                            plain,
                            item.optDouble("duration").takeIf { it.isFinite() && it > 0 }
                        )
                    )
                }
            }
        } finally { connection.disconnect() }
    }

    /**
     * Optional translation through a user-configured LibreTranslate-compatible endpoint.
     * The app does not silently upload lyrics to an undisclosed translation service.
     */
    suspend fun translate(
        text: String,
        targetLanguage: String,
        endpoint: String,
        apiKey: String = ""
    ): String = withContext(Dispatchers.IO) {
        require(endpoint.startsWith("https://")) { "翻译服务必须使用 HTTPS" }
        val connection = URL(endpoint.trimEnd('/') + "/translate").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 10000
        connection.readTimeout = 20000
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        try {
            val body = JSONObject()
                .put("q", text)
                .put("source", "auto")
                .put("target", targetLanguage)
                .put("format", "text")
                .put("api_key", apiKey)
                .toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) throw IllegalStateException("翻译服务返回 HTTP ${connection.responseCode}")
            JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                .optString("translatedText")
                .takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("翻译结果为空")
        } finally { connection.disconnect() }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
