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
        val query = term.trim()
        if (query.isEmpty()) return@withContext emptyList()

        val keyword = java.net.URLEncoder.encode(query, "UTF-8")
        val url = URL("https://itunes.apple.com/search?term=$keyword&media=music&entity=song&limit=40")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
            setRequestProperty("Accept", "application/json")
        }

        try {
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val results = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
            val seenIds = HashSet<Long>()

            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val id = item.optLong("trackId", -1L)
                    if (id <= 0L || !seenIds.add(id)) continue

                    val preview = item.optString("previewUrl")
                        .takeIf { it.startsWith("https://", ignoreCase = true) } ?: continue
                    val title = item.optString("trackName").trim()
                        .takeIf { it.isNotEmpty() } ?: continue
                    val artist = item.optString("artistName").trim()
                        .takeIf { it.isNotEmpty() } ?: "未知歌手"

                    add(
                        Track(
                            id = -id,
                            title = title,
                            artist = artist,
                            album = item.optString("collectionName").takeIf { it.isNotBlank() } ?: "Apple Music",
                            folder = "在线试听 · 30 秒预览",
                            duration = item.optLong("trackTimeMillis", 30000L).coerceIn(1L, 30000L),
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
