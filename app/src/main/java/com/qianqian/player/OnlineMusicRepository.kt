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
    const val PROVIDER_DEEZER = "Deezer"
    const val PROVIDER_NETEASE = "网易云音乐"
    const val PROVIDER_QQ = "QQ音乐"

    suspend fun search(term: String, provider: String, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            val query = term.trim()
            if (query.isEmpty()) return@withContext emptyList()
            when (provider) {
                PROVIDER_NETEASE -> NeteaseApi.search(query, cookies).take(50)
                PROVIDER_QQ -> searchQQ(query).take(50)
                else -> searchDeezer(query).take(50)
            }
        }

    suspend fun featuredPlaylists(provider: String, cookies: Map<String, String> = emptyMap()): List<OnlinePlaylist> =
        withContext(Dispatchers.IO) {
            when (provider) {
                PROVIDER_NETEASE -> runCatching { NeteaseApi.recommendedPlaylists(cookies) }.getOrDefault(emptyList())
                PROVIDER_DEEZER -> runCatching { loadDeezerPlaylists() }.getOrDefault(emptyList())
                else -> emptyList()
            }
        }

    suspend fun playlistTracks(playlist: OnlinePlaylist, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            when (playlist.source) {
                PROVIDER_NETEASE -> NeteaseApi.playlistTracks(playlist.id, cookies)
                PROVIDER_DEEZER -> loadDeezerPlaylistTracks(playlist.id)
                else -> emptyList()
            }
        }

    private fun loadDeezerPlaylists(): List<OnlinePlaylist> {
        val connection = (URL("https://api.deezer.com/chart/0/playlists?limit=30").openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val data = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optLong("id", 0L)
                    val title = item.optString("title")
                    if (id <= 0L || title.isBlank()) continue
                    add(OnlinePlaylist(id.toString(), title, item.optJSONObject("user")?.optString("name").orEmpty(),
                        item.optString("picture_xl").ifBlank { item.optString("picture_big") },
                        item.optInt("nb_tracks", 0), PROVIDER_DEEZER))
                }
            }
        } finally { connection.disconnect() }
    }

    private fun loadDeezerPlaylistTracks(id: String): List<Track> {
        val connection = (URL("https://api.deezer.com/playlist/" + enc(id) + "/tracks?limit=50").openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val data = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optLong("id", 0L)
                    val preview = item.optString("preview").takeIf { it.startsWith("https://") } ?: continue
                    val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val album = item.optJSONObject("album")
                    add(Track(
                        id = -1_000_000_000L - id, title = title,
                        artist = item.optJSONObject("artist")?.optString("name").orEmpty().ifBlank { "未知歌手" },
                        album = album?.optString("title").orEmpty().ifBlank { "Deezer" },
                        folder = "在线歌单 · Deezer", duration = item.optLong("duration", 30L) * 1000L,
                        uri = Uri.parse(preview), artworkUrl = album?.optString("cover_xl"),
                        source = PROVIDER_DEEZER, sourceId = id.toString()
                    ))
                }
            }
        } finally { connection.disconnect() }
    }

    /** Resolve stream URLs in batches so an online search queue can play and skip without per-row requests. */
    suspend fun resolveQueue(queue: List<Track>, cookies: Map<String, String> = emptyMap()): List<Track> =
        withContext(Dispatchers.IO) {
            val resolved = queue.toMutableList()
            val netease = queue.filter { it.source == PROVIDER_NETEASE && !it.sourceId.isNullOrBlank() }
            if (netease.isNotEmpty()) {
                val urls = runCatching { NeteaseApi.resolvePlaybackUrls(netease.mapNotNull { it.sourceId }, cookies) }.getOrDefault(emptyMap())
                netease.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) resolved[index] = track.copy(uri = Uri.parse(url))
                    }
                }
            }
            val qq = queue.filter { it.source == PROVIDER_QQ && !it.sourceId.isNullOrBlank() }
            if (qq.isNotEmpty()) {
                val urls = runCatching { resolveQQUrls(qq.mapNotNull { it.sourceId }) }.getOrDefault(emptyMap())
                qq.forEach { track ->
                    urls[track.sourceId]?.let { url ->
                        val index = resolved.indexOfFirst { it.id == track.id }
                        if (index >= 0) resolved[index] = track.copy(uri = Uri.parse(url))
                    }
                }
            }
            resolved
        }

    private fun searchDeezer(query: String): List<Track> {
        val encoded = enc(query)
        val connection = (URL("https://api.deezer.com/search/track?q=$encoded&limit=50").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val data = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optLong("id", -1L)
                    val preview = item.optString("preview").takeIf { it.startsWith("https://", true) } ?: continue
                    val title = item.optString("title").trim().takeIf { it.isNotEmpty() } ?: continue
                    val artist = item.optJSONObject("artist")?.optString("name").orEmpty().ifBlank { "未知歌手" }
                    val album = item.optJSONObject("album")
                    val artwork = album?.optString("cover_xl")?.takeIf { it.startsWith("https://", true) }
                    add(Track(
                        id = -1_000_000_000L - id.coerceAtLeast(1L), title = title, artist = artist,
                        album = album?.optString("title").orEmpty().ifBlank { "Deezer" },
                        folder = "在线曲库 · Deezer 试听",
                        duration = item.optLong("duration", 30L).coerceAtLeast(1L) * 1000L,
                        uri = Uri.parse(preview), artworkUrl = artwork, source = PROVIDER_DEEZER, sourceId = id.toString()
                    ))
                }
            }
        } finally { connection.disconnect() }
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
        val param = JSONObject().put("guid", "10000").put("songmid", ids).put("songtype", types)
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
