package com.qianqian.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Public online catalogue adapter. Apple Music is intentionally excluded. */
object OnlineMusicRepository {
    suspend fun search(term: String): List<Track> = withContext(Dispatchers.IO) {
        val query = term.trim()
        if (query.isEmpty()) return@withContext emptyList()
        runCatching { searchDeezer(query) }.getOrDefault(emptyList()).take(80)
    }

    private fun searchDeezer(query: String): List<Track> {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val connection = (URL("https://api.deezer.com/search/track?q=$encoded&limit=80")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val data = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                .optJSONArray("data") ?: return emptyList()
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
                        folder = "在线试听 · Deezer 预览",
                        duration = item.optLong("duration", 30L).coerceAtLeast(1L) * 1000L,
                        uri = android.net.Uri.parse(preview), artworkUrl = artwork, source = "Deezer"
                    ))
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}