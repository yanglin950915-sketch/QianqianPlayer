package com.qianqian.player

/**
 * Provider boundary for online catalogues. Providers must use documented/authorized APIs.
 * Playback URLs are short-lived and must not be persisted as permanent track identifiers.
 */
data class RemoteTrack(
    val providerId: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val playable: Boolean = false
)

data class RemotePlaylist(
    val providerId: String,
    val playlistId: String,
    val title: String,
    val creator: String = "",
    val trackCount: Int = 0
)

interface MusicSource {
    val id: String
    val displayName: String
    suspend fun search(keyword: String): List<RemoteTrack>
    suspend fun playlist(playlistId: String): List<RemoteTrack>
    /** Returns a short-lived authorized playback URL, or null when the provider cannot play it. */
    suspend fun resolvePlayback(track: RemoteTrack): String? = null
    suspend fun accountStatus(): ProviderAccount? = null
}

/**
 * Account status is deliberately separate from credentials. OAuth tokens should be held by
 * the provider's secure token store and never written to ordinary preferences or logs.
 */
data class ProviderAccount(
    val providerId: String,
    val displayName: String,
    val authorized: Boolean,
    val accountName: String? = null,
    val detail: String = ""
)

object MusicProviderRegistry {
    val supportedProviders = listOf(
        ProviderAccount("netease", "网易云音乐", false, detail = "等待官方授权配置"),
        ProviderAccount("bilibili", "哔哩哔哩", false, detail = "等待官方授权配置")
    )
    private val sources = linkedMapOf<String, MusicSource>()

    @Synchronized fun register(source: MusicSource) { sources[source.id] = source }
    @Synchronized fun unregister(providerId: String) { sources.remove(providerId) }
    @Synchronized fun source(providerId: String): MusicSource? = sources[providerId]
    @Synchronized fun availableSources(): List<MusicSource> = sources.values.toList()

    suspend fun refreshAccounts(): List<ProviderAccount> = supportedProviders.map { fallback ->
        runCatching { source(fallback.providerId)?.accountStatus() }.getOrNull() ?: fallback
    }

    fun provider(id: String): ProviderAccount? = supportedProviders.firstOrNull { it.providerId == id }
}

/** One queue item can originate from local storage or any authorized provider. */
data class UnifiedQueueEntry(
    val providerId: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null
) {
    companion object {
        fun fromRemote(track: RemoteTrack) = UnifiedQueueEntry(
            providerId = track.providerId,
            trackId = track.trackId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl
        )
    }
}

/**
 * Source-agnostic queue model. The playback layer resolves the selected entry through its
 * provider adapter; queue identity always includes providerId to avoid cross-platform ID clashes.
 */
class UnifiedPlaybackQueue(initial: List<UnifiedQueueEntry> = emptyList()) {
    private val entries = initial.toMutableList()
    var currentIndex: Int = if (entries.isEmpty()) -1 else 0
        private set

    val items: List<UnifiedQueueEntry> get() = entries.toList()
    val current: UnifiedQueueEntry? get() = entries.getOrNull(currentIndex)

    fun add(entry: UnifiedQueueEntry) { entries += entry; if (currentIndex < 0) currentIndex = 0 }
    fun addAll(newEntries: Iterable<UnifiedQueueEntry>) { newEntries.forEach(::add) }

    fun removeAt(index: Int): UnifiedQueueEntry? {
        if (index !in entries.indices) return null
        val removed = entries.removeAt(index)
        currentIndex = when {
            entries.isEmpty() -> -1
            index < currentIndex -> currentIndex - 1
            index == currentIndex -> currentIndex.coerceAtMost(entries.lastIndex)
            else -> currentIndex
        }
        return removed
    }

    fun move(from: Int, to: Int): Boolean {
        if (from !in entries.indices || to !in entries.indices || from == to) return false
        val currentEntry = current
        val moved = entries.removeAt(from)
        entries.add(to, moved)
        currentIndex = entries.indexOf(currentEntry).takeIf { it >= 0 } ?: -1
        return true
    }

    fun select(index: Int): UnifiedQueueEntry? {
        if (index !in entries.indices) return null
        currentIndex = index
        return current
    }

    fun next(repeatAll: Boolean = false): UnifiedQueueEntry? {
        if (entries.isEmpty()) return null
        if (currentIndex < entries.lastIndex) currentIndex++
        else if (repeatAll) currentIndex = 0
        else return null
        return current
    }

    fun previous(): UnifiedQueueEntry? {
        if (entries.isEmpty()) return null
        if (currentIndex > 0) currentIndex--
        else return null
        return current
    }
}
