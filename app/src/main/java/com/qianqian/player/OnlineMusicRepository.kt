package com.qianqian.player

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class OnlinePlaylist(
    val id: String,
    val title: String,
    val creator: String,
    val coverUrl: String,
    val trackCount: Int,
    val source: String
)

/** Multi-source online catalogue. Search results keep provider IDs separate from local MediaStore IDs. */
object OnlineMusicRepository {
    const val PROVIDER_BILIBILI = "哔哩哔哩"
    const val PROVIDER_NETEASE = "网易云音乐"
    const val PROVIDER_QQ = "QQ音乐"

    suspend fun search(term: String, provider: String, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            val query = term.trim()
            if (query.isEmpty()) return@withContext emptyList()
            when (provider) {
                PROVIDER_NETEASE -> NeteaseApi.search(query, cookies).take(50)
                PROVIDER_QQ -> searchQQ(query).take(50)
                PROVIDER_BILIBILI -> searchBilibili(query).take(50)
                else -> emptyList()
            }
        }

    suspend fun featuredPlaylists(provider: String, cookies: Map<String, String> = emptyMap()): List<OnlinePlaylist> =
        withContext(Dispatchers.IO) {
            when (provider) {
                PROVIDER_NETEASE -> runCatching { NeteaseApi.recommendedPlaylists(cookies) }.getOrDefault(emptyList())
                else -> emptyList()
            }
        }

    suspend fun playlistTracks(playlist: OnlinePlaylist, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            when (playlist.source) {
                PROVIDER_NETEASE -> NeteaseApi.playlistTracks(playlist.id, cookies)
                else -> emptyList()
            }
        }

    /** Resolve stream URLs in batches so an online search queue can play and skip without per-row requests. */
    suspend fun resolveQueue(
        queue: List<Track>,
        neteaseCookies: Map<String, String> = emptyMap(),
        bilibiliCookies: Map<String, String> = emptyMap()
    ): List<Track> =
        withContext(Dispatchers.IO) {
            val resolved = queue.toMutableList()
            val resolvedOnlineIds = mutableSetOf<Long>()
            val netease = queue.filter { it.source == PROVIDER_NETEASE && !it.sourceId.isNullOrBlank() }
            if (netease.isNotEmpty()) {
                val urls = runCatching { NeteaseApi.resolvePlaybackUrls(netease.mapNotNull { it.sourceId }, neteaseCookies) }.getOrDefault(emptyMap())
                netease.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val qq = queue.filter { it.source == PROVIDER_QQ && !it.sourceId.isNullOrBlank() }
            if (qq.isNotEmpty()) {
                val urls = runCatching { resolveQQUrls(qq.mapNotNull { it.sourceId }) }.getOrDefault(emptyMap())
                qq.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val bilibili = queue.filter { it.source == PROVIDER_BILIBILI && !it.sourceId.isNullOrBlank() }
            if (bilibili.isNotEmpty()) {
                val urls = bilibili.mapNotNull { track ->
                    track.sourceId?.let { bvid -> runCatching { resolveBilibiliAudio(bvid, bilibiliCookies) }.getOrNull()?.let { bvid to it } }
                }.toMap()
                bilibili.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) {
                            resolved[index] = track.copy(uri = Uri.parse(url))
                            resolvedOnlineIds += track.id
                        }
                    }
                }
            }
            val onlineTracks = queue.filter { it.source in setOf(PROVIDER_NETEASE, PROVIDER_QQ, PROVIDER_BILIBILI) }
            val unresolved = onlineTracks.filterNot { it.id in resolvedOnlineIds }
            if (unresolved.isNotEmpty()) {
                val providers = unresolved.map { it.source }.distinct().joinToString("、")
                throw IllegalStateException("在线音源解析失败：${providers} 有 ${unresolved.size} 首歌曲未取得可播放音频地址。请检查账号权限、歌曲版权或平台接口状态。")
            }
            resolved
        }


    /** Search public Bilibili videos and play their DASH audio stream. */
    private fun searchBilibili(query: String): List<Track> {
        val connection = (URL("https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword=" + enc(query) + "&page=1&pagesize=30")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
            setRequestProperty("Referer", "https://www.bilibili.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val results = root.optJSONObject("data")?.optJSONArray("result") ?: return emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val bvid = item.optString("bvid").takeIf { it.startsWith("BV") } ?: continue
                    val title = android.text.Html.fromHtml(item.optString("title"), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    if (title.isBlank()) continue
                    val author = item.optString("author").ifBlank { "哔哩哔哩创作者" }
                    val durationParts = item.optString("duration").split(":").mapNotNull { it.toLongOrNull() }
                    val seconds = durationParts.fold(0L) { total, part -> total * 60L + part }
                    val stableId = -4_000_000_000L - bvid.hashCode().toLong().and(0x7fffffffL)
                    val rawCover = item.optString("pic")
                    val cover = when {
                        rawCover.startsWith("//") -> "https:$rawCover"
                        rawCover.startsWith("https://") -> rawCover
                        else -> ""
                    }.takeIf { it.isNotBlank() }
                    add(Track(
                        id = stableId, title = title, artist = author, album = "哔哩哔哩视频",
                        folder = "在线曲库 · 哔哩哔哩", duration = seconds * 1000L,
                        uri = Uri.parse("https://www.bilibili.com/video/$bvid"),
                        artworkUrl = cover, source = PROVIDER_BILIBILI, sourceId = bvid
                    ))
                }
            }
        } finally { connection.disconnect() }
    }

    private fun resolveBilibiliAudio(bvid: String, cookies: Map<String, String>): String? {
        fun requestJson(url: String): JSONObject? {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 12000
                setRequestProperty("User-Agent", "Mozilla/5.0 QianqianPlayer/1.0")
                setRequestProperty("Referer", "https://www.bilibili.com/")
                if (cookies.isNotEmpty()) setRequestProperty("Cookie", cookies.entries.joinToString("; ") { it.key + "=" + it.value })
            }
            return try {
                if (connection.responseCode !in 200..299) null
                else JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            } finally { connection.disconnect() }
        }
        val view = requestJson("https://api.bilibili.com/x/web-interface/view?bvid=" + enc(bvid)) ?: return null
        if (view.optInt("code", -1) != 0) return null
        val cid = view.optJSONObject("data")?.optLong("cid", 0L) ?: 0L
        if (cid <= 0L) return null
        val play = requestJson("https://api.bilibili.com/x/player/playurl?bvid=" + enc(bvid) + "&cid=$cid&qn=80&fnval=16&fourk=1") ?: return null
        if (play.optInt("code", -1) != 0) return null
        val audio = play.optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("audio") ?: return null
        val best = (0 until audio.length()).mapNotNull { audio.optJSONObject(it) }.maxByOrNull { it.optLong("bandwidth", 0L) } ?: return null
        return best.optString("baseUrl").ifBlank { best.optString("base_url") }.takeIf { it.startsWith("https://") }
    }

    private fun searchQQ(query: String): List<Track> {
        val param = JSONObject().put("query", query).put("search_type", 0).put("num_per_page", 50).put("page_num", 1)
        val payload = JSONObject()
            .put("comm", JSONObject().put("ct", 11).put("cv", "1003006"))
            .put("req", JSONObject().put("module", "music.search.SearchCgiService").put("method", "DoSearchForQQMusicMobile").put("param", param))
        val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(payload.toString())).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://y.qq.com/")
            setRequestProperty("Origin", "https://y.qq.com")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val req = root.optJSONObject("req") ?: return emptyList()
            if (req.optInt("code", -1) != 0) return emptyList()
            val body = req.optJSONObject("data")?.optJSONObject("body") ?: return emptyList()
            val songs = body.optJSONArray("item_song") ?: body.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val item = songs.optJSONObject(i) ?: continue
                    val mid = item.optString("mid").ifBlank { item.optString("songmid") }
                    val title = item.optString("name").ifBlank { item.optString("songname") }
                    if (mid.isBlank() || title.isBlank()) continue
                    val singers = item.optJSONArray("singer")
                    val artist = (0 until (singers?.length() ?: 0)).mapNotNull { singers?.optJSONObject(it)?.optString("name") }
                        .filter { it.isNotBlank() }.joinToString("/")
                    val album = item.optJSONObject("album")
                    val albumMid = album?.optString("mid").orEmpty().ifBlank { item.optString("albummid") }
                    val albumName = album?.optString("name").orEmpty().ifBlank { item.optString("albumname") }
                    val duration = item.optLong("interval", 0L) * 1000L
                    val stableId = -3_000_000_000L - (mid.hashCode().toLong().and(0x7fffffffL))
                    val cover = albumMid.takeIf { it.isNotBlank() }?.let { "https://y.qq.com/music/photo_new/T002R800x800M000" + it + ".jpg" }
                    add(Track(
                        id = stableId, title = title, artist = artist.ifBlank { "未知歌手" },
                        album = albumName.ifBlank { "QQ音乐" }, folder = "在线曲库 · QQ音乐",
                        duration = duration, uri = Uri.parse("https://y.qq.com/n/ryqq/song/" + mid),
                        artworkUrl = cover, source = PROVIDER_QQ, sourceId = mid
                    ))
                }
            }
        } finally { connection.disconnect() }
    }

    private fun resolveQQUrls(songMids: List<String>): Map<String, String> {
        val ids = JSONArray(songMids.distinct())
        val types = JSONArray().apply { repeat(songMids.distinct().size) { put(0) } }
        // QQ Music's vkey endpoint expects a filename for every songmid.
        // Without it, midurlinfo is commonly returned with an empty purl.
        val filenames = JSONArray().apply {
            songMids.distinct().forEach { put("M500" + it + ".mp3") }
        }
        val param = JSONObject()
            .put("guid", System.currentTimeMillis().toString().takeLast(10))
            .put("songmid", ids)
            .put("songtype", types)
            .put("filename", filenames)
            .put("uin", "0").put("loginflag", 1).put("platform", "20")
        val payload = JSONObject().put("comm", JSONObject().put("ct", 24).put("cv", 0))
            .put("req", JSONObject().put("module", "vkey.GetVkeyServer").put("method", "CgiGetVkey").put("param", param))
        val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(payload.toString())).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://y.qq.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyMap()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val req = root.optJSONObject("req") ?: root.optJSONObject("req_0") ?: return emptyMap()
            val data = req.optJSONObject("data") ?: return emptyMap()
            val info = data.optJSONArray("midurlinfo") ?: return emptyMap()
            val sip = data.optJSONArray("sip")
            buildMap {
                for (i in 0 until info.length()) {
                    val item = info.optJSONObject(i) ?: continue
                    val mid = item.optString("songmid")
                    val purl = item.optString("purl")
                    if (mid.isBlank() || purl.isBlank()) continue
                    val prefix = sip?.optString(0).orEmpty()
                    put(mid, if (purl.startsWith("http")) purl else prefix + purl)
                }
            }
        } finally { connection.disconnect() }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
