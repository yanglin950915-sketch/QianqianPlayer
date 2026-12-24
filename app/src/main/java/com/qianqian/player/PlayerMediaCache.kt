package com.qianqian.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Shared on-disk cache for streamed audio. The cache is deliberately bounded;
 * downloaded/offline files selected by the user are stored separately.
 */
object PlayerMediaCache {
    private const val DEFAULT_LIMIT_BYTES = 512L * 1024L * 1024L
    @Volatile private var instance: SimpleCache? = null

    @Synchronized
    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        val prefs = context.getSharedPreferences("qianqian_player", Context.MODE_PRIVATE)
        val limitMb = prefs.getInt("stream_cache_limit_mb", 512).coerceIn(128, 2048)
        val limitBytes = limitMb.toLong() * 1024L * 1024L
        val cache = SimpleCache(
            File(context.cacheDir, "stream_audio_cache"),
            LeastRecentlyUsedCacheEvictor(limitBytes),
            StandaloneDatabaseProvider(context)
        )
        instance = cache
        return cache
    }

    @Synchronized
    fun clear() {
        instance?.let { cache ->
            cache.keys.toList().forEach { key -> runCatching { cache.removeResource(key) } }
        }
    }
}
