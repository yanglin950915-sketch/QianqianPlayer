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
    fun provider(id: String): ProviderAccount? = supportedProviders.firstOrNull { it.providerId == id }
}
