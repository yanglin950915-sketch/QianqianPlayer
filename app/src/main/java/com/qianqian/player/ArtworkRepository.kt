package com.qianqian.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Automatically finds and caches album artwork without requiring a manual search. */
object ArtworkRepository {
    suspend fun load(
        context: Context,
        trackId: Long,
        title: String,
        artist: String,
        preferredUrl: String? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val folder = File(context.cacheDir, "album_art").apply { mkdirs() }
        val cacheFile = File(folder, "${trackId}.jpg")
        if (cacheFile.isFile && cacheFile.length() > 1024L) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return@withContext it }
        }
        val imageUrl = preferredUrl?.takeIf { it.startsWith("https://", true) }
            ?: findArtworkUrl(title, artist)
            ?: return@withContext null
        val connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        try {
            if (connection.responseCode !in 200..299) return@withContext null
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return@withContext null
            cacheFile.writeBytes(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } finally {
            connection.disconnect()
        }
    }

    private fun findArtworkUrl(title: String, artist: String): String? {
        val query = URLEncoder.encode("$title $artist", "UTF-8")
        val connection = (URL("https://itunes.apple.com/search?term=$query&media=music&entity=song&limit=12")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 9000
            readTimeout = 12000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val results = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                .optJSONArray("results") ?: return null
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(artist)
            val candidates = (0 until results.length()).mapNotNull { index ->
                val item = results.optJSONObject(index) ?: return@mapNotNull null
                val candidateTitle = normalize(item.optString("trackName"))
                val candidateArtist = normalize(item.optString("artistName"))
                val titleMatch = candidateTitle == wantedTitle ||
                    (wantedTitle.length >= 5 && (candidateTitle.contains(wantedTitle) || wantedTitle.contains(candidateTitle)))
                if (!titleMatch) return@mapNotNull null
                val artistMatch = wantedArtist.isBlank() || candidateArtist == wantedArtist ||
                    candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist)
                val url = item.optString("artworkUrl100").takeIf { it.startsWith("https://", true) } ?: return@mapNotNull null
                (if (artistMatch) 2 else 1) to url.replace("100x100", "600x600")
            }
            candidates.maxByOrNull { it.first }?.second
        } finally {
            connection.disconnect()
        }
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
}
