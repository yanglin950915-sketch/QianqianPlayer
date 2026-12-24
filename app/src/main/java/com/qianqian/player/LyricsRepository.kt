package com.qianqian.player

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class OnlineLyric(val title: String, val artist: String, val syncedLyrics: String?, val plainLyrics: String?)

object LyricsRepository {
    suspend fun search(title: String, artist: String): List<OnlineLyric> = withContext(Dispatchers.IO) {
        val query = "track_name=" + URLEncoder.encode(title, "UTF-8") + "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
        val connection = URL("https://lrclib.net/api/search?$query").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
        connection.setRequestProperty("User-Agent", "QianqianPlayer/1.0 (Android)")
        try {
            if (connection.responseCode !in 200..299) return@withContext emptyList()
            val json = JSONArray(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            buildList {
                for (i in 0 until json.length()) {
                    val item = json.optJSONObject(i) ?: continue
                    val synced = item.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                    val plain = item.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
                    if (synced != null || plain != null) add(OnlineLyric(item.optString("trackName", title), item.optString("artistName", artist), synced, plain))
                }
            }
        } finally { connection.disconnect() }
    }
}
