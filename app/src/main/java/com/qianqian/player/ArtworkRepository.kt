package com.qianqian.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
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
        preferredUrl: String? = null,
        localUri: android.net.Uri? = null,
        allowExternalLookup: Boolean = true
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext null
        val folder = File(context.cacheDir, "album_art").apply { mkdirs() }
        val cacheKey = "${trackId}_${if (allowExternalLookup) "local" else "provider"}_${(title + "|" + artist + "|" + preferredUrl.orEmpty()).hashCode().toUInt().toString(16)}"
        val cacheFile = File(folder, "$cacheKey.jpg")
        if (cacheFile.isFile && cacheFile.length() > 1024L) {
            BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { return@withContext it }
        }
        if (cacheFile.exists()) cacheFile.delete()
        if (preferredUrl?.startsWith("content://", true) == true) {
            val custom = runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(preferredUrl))?.use { input ->
                    BitmapFactory.decodeStream(input)?.also { bitmap ->
                        cacheFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    }
                }
            }.getOrNull()
            if (custom != null) return@withContext custom
        }
        if (localUri != null) {
            val embedded = runCatching {
                MediaMetadataRetriever().let { retriever ->
                    try {
                        retriever.setDataSource(context, localUri)
                        retriever.embeddedPicture?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { bitmap ->
                                cacheFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                            }
                        }
                    } finally { retriever.release() }
                }
            }.getOrNull()
            if (embedded != null) return@withContext embedded
        }
        val candidateUrls = listOfNotNull(
            preferredUrl?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) },
            if (allowExternalLookup) runCatching { findArtworkUrl(title, artist) }.getOrNull() else null
        ).distinct()
        for (imageUrl in candidateUrls) {
            val bitmap = runCatching {
                val connection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 9000
                    setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
                }
                try {
                    if (connection.responseCode !in 200..299) return@runCatching null
                    val bytes = connection.inputStream.use { it.readBytes() }
                    if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return@runCatching null
                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                    cacheFile.writeBytes(bytes)
                    decoded
                } finally { connection.disconnect() }
            }.getOrNull()
            if (bitmap != null) return@withContext bitmap
        }
        null
    }

    private fun findArtworkUrl(title: String, artist: String): String? {
        return runCatching { findDeezerArtwork(title, artist) }.getOrNull()
            ?: runCatching { findQQArtwork(title, artist) }.getOrNull()
            ?: runCatching { NeteaseApi.search("$title $artist").firstOrNull()?.artworkUrl }.getOrNull()
            ?: runCatching { findItunesArtwork(title, artist) }.getOrNull()
    }

    private fun findItunesArtwork(title: String, artist: String): String? {
        val query = URLEncoder.encode("$title $artist", "UTF-8")
        val connection = (URL("https://itunes.apple.com/search?term=$query&entity=song&limit=20").openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000; readTimeout = 8000; setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val results = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }).optJSONArray("results") ?: return null
            val wantedTitle = normalize(title); val wantedArtist = normalize(artist)
            (0 until results.length()).mapNotNull { index ->
                val item = results.optJSONObject(index) ?: return@mapNotNull null
                if (normalize(item.optString("trackName")) != wantedTitle) return@mapNotNull null
                val image = item.optString("artworkUrl100").takeIf { it.startsWith("https://", true) } ?: return@mapNotNull null
                val candidateArtist = normalize(item.optString("artistName"))
                (if (wantedArtist.isBlank() || candidateArtist == wantedArtist || candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist)) 3 else 1) to image.replace("100x100bb", "600x600bb")
            }.maxByOrNull { it.first }?.second
        } finally { connection.disconnect() }
    }

    private fun findDeezerArtwork(title: String, artist: String): String? {
        val query = URLEncoder.encode("$title $artist", "UTF-8")
        val connection = (URL("https://api.deezer.com/search/track?q=$query&limit=20")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 9000
            setRequestProperty("User-Agent", "QianqianPlayer/1.0 Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val results = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                .optJSONArray("data") ?: return null
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(artist)
            val candidates = (0 until results.length()).mapNotNull { index ->
                val item = results.optJSONObject(index) ?: return@mapNotNull null
                val candidateTitle = normalize(item.optString("title"))
                val candidateArtist = normalize(item.optJSONObject("artist")?.optString("name").orEmpty())
                val titleMatch = candidateTitle == wantedTitle ||
                    (wantedTitle.length >= 5 && (candidateTitle.contains(wantedTitle) || wantedTitle.contains(candidateTitle)))
                if (!titleMatch) return@mapNotNull null
                val artistMatch = wantedArtist.isBlank() || candidateArtist == wantedArtist ||
                    candidateArtist.contains(wantedArtist) || wantedArtist.contains(candidateArtist)
                val url = item.optJSONObject("album")?.optString("cover_xl")?.takeIf { it.startsWith("https://", true) } ?: return@mapNotNull null
                (if (artistMatch) 2 else 1) to url
            }
            candidates.maxByOrNull { it.first }?.second
        } finally { connection.disconnect() }
    }

    private fun findQQArtwork(title: String, artist: String): String? {
        val query = URLEncoder.encode("$title $artist", "UTF-8")
        val data = URLEncoder.encode(
            JSONObject().put("comm", JSONObject().put("ct", 11).put("cv", "1003006"))
                .put("req", JSONObject().put("module", "music.search.SearchCgiService")
                    .put("method", "DoSearchForQQMusicMobile")
                    .put("param", JSONObject().put("query", "$title $artist").put("search_type", 0).put("num_per_page", 20).put("page_num", 1)))
                .toString(), "UTF-8"
        )
        val connection = (URL("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=$data").openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 9000
            setRequestProperty("User-Agent", "Mozilla/5.0 Chrome/124.0.0.0 Safari/537.36")
            setRequestProperty("Referer", "https://y.qq.com/")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val root = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
            val songs = root.optJSONObject("req")?.optJSONObject("data")?.optJSONObject("body")?.optJSONArray("item_song") ?: return null
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(artist)
            val best = (0 until songs.length()).mapNotNull { index ->
                val item = songs.optJSONObject(index) ?: return@mapNotNull null
                val name = normalize(item.optString("name"))
                if (name != wantedTitle && !(wantedTitle.length >= 5 && (name.contains(wantedTitle) || wantedTitle.contains(name)))) return@mapNotNull null
                val singers = item.optJSONArray("singer")
                val singer = normalize((0 until (singers?.length() ?: 0)).mapNotNull { singers?.optJSONObject(it)?.optString("name") }.joinToString(""))
                val albumMid = item.optJSONObject("album")?.optString("mid").orEmpty()
                if (albumMid.isBlank()) return@mapNotNull null
                val score = if (wantedArtist.isBlank() || singer.contains(wantedArtist) || wantedArtist.contains(singer)) 2 else 1
                score to "https://y.qq.com/music/photo_new/T002R800x800M000$albumMid.jpg"
            }.maxByOrNull { it.first }
            best?.second
        } finally { connection.disconnect() }
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
}
