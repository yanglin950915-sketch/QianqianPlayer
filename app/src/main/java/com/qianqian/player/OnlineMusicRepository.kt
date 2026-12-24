package com.qianqian.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Public Apple Search API catalogue. It exposes short preview clips only; it is not a
 * substitute for a licensed full-track provider integration.
 */
object OnlineMusicRepository {
    suspend fun search(term: String): List<Track> = withContext(Dispatchers.IO) {
        val keyword = java.net.URLEncoder.encode(term.trim(), "UTF-8")
        val url = URL("https://itunes.apple.com/search?term=$keyword&media=music&entity=song&limit=40")
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
        connection.setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        try {
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val results = root.optJSONArray("results") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val preview = item.optString("previewUrl").takeIf { it.startsWith("https://") } ?: continue
                    val id = item.optLong("trackId", -1L)
                    if (id <= 0L) continue
                    add(
                        Track(
                            id = -id,
                            title = item.optString("trackName", "未知歌曲"),
                            artist = item.optString("artistName", "未知歌手"),
                            album = item.optString("collectionName", "Apple Music"),
                            folder = "在线试听 · 30 秒预览",
                            duration = item.optLong("trackTimeMillis", 0L).coerceAtMost(30000L),
                            uri = android.net.Uri.parse(preview)
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
