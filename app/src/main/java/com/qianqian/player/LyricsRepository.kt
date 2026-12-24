package com.qianqian.player

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
        requestArray("https://lrclib.net/api/search?$params", title, artist)
            .sortedBy { item ->
                val duration = item.durationSeconds
                if (durationMs != null && duration != null) kotlin.math.abs(duration * 1000.0 - durationMs) else Double.MAX_VALUE
            }
    }

    /** Auto-match prefers timed lyrics and tracks whose duration is closest to the current audio. */
    suspend fun autoMatch(title: String, artist: String, durationMs: Long? = null): OnlineLyric? =
        search(title, artist, durationMs).sortedWith(
            compareByDescending<OnlineLyric> { it.syncedLyrics != null }
                .thenBy { item -> if (durationMs != null && item.durationSeconds != null) kotlin.math.abs(item.durationSeconds * 1000.0 - durationMs) else Double.MAX_VALUE }
        ).firstOrNull()

    private fun requestArray(url: String, title: String, artist: String): List<OnlineLyric> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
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
