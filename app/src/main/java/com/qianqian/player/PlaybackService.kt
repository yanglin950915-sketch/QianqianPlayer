package com.qianqian.player

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var exoPlayer: ExoPlayer? = null
    private val lyricSyncHandler = Handler(android.os.Looper.getMainLooper())
    private var stateWriterThread: HandlerThread? = null
    private var stateWriterHandler: Handler? = null
    private var lastPlayerStateWriteAt = 0L
    private val lyricSync = object : Runnable {
        override fun run() {
            // Read Media3 player state on its application thread, then persist the
            // immutable snapshot off the main thread to avoid periodic UI jank.
            val active = mediaSession?.player
            if (active != null) {
                val position = active.currentPosition.coerceAtLeast(0L)
                val title = active.mediaMetadata.title?.toString().orEmpty().ifBlank { "千千静听" }
                val currentItem = active.currentMediaItem
                val shouldPersistPlayer = currentItem != null &&
                    android.os.SystemClock.elapsedRealtime() - lastPlayerStateWriteAt >= 2_000L
                if (shouldPersistPlayer) lastPlayerStateWriteAt = android.os.SystemClock.elapsedRealtime()
                val trackId = currentItem?.mediaId?.toLongOrNull() ?: -1L
                val queueIndex = active.currentMediaItemIndex.coerceAtLeast(0)
                val wasPlaying = active.isPlaying || active.playWhenReady
                val shuffle = active.shuffleModeEnabled
                val repeat = active.repeatMode
                val volume = active.volume
                stateWriterHandler?.post {
                    getSharedPreferences("qianqian_lyrics", MODE_PRIVATE).edit()
                        .putLong("display_position", position)
                        .putString("display_title", title)
                        .apply()
                    if (shouldPersistPlayer) {
                        getSharedPreferences("qianqian_player", MODE_PRIVATE).edit()
                            .putLong("last_track_id", trackId)
                            .putLong("last_position_ms", position)
                            .putInt("last_queue_index", queueIndex)
                            .putBoolean("last_was_playing", wasPlaying)
                            .putBoolean("shuffle_enabled", shuffle)
                            .putInt("repeat_mode", repeat)
                            .putFloat("player_volume", volume)
                            .apply()
                    }
                }
            }
            lyricSyncHandler.postDelayed(this, 500L)
        }
    }
    private val bluetoothOutputCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            val bluetoothTypes = buildSet {
                add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
                if (android.os.Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
            if (addedDevices.none { it.type in bluetoothTypes }) return
            val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
            val headsetEnabled = prefs.getBoolean("bluetooth_headset_auto_play", prefs.getBoolean("bluetooth_auto_play", false))
            val carEnabled = prefs.getBoolean("bluetooth_car_auto_play", false)
            val shouldPlay = addedDevices.any { device ->
                val isBluetooth = device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (android.os.Build.VERSION.SDK_INT >= 31 && device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                if (!isBluetooth) false else {
                    val name = device.productName?.toString()?.lowercase().orEmpty()
                    val looksLikeCar = listOf("car", "auto", "车载", "车机", "汽车", "headunit", "carplay", "honda", "toyota", "bmw", "benz", "audi", "tesla", "byd").any { it in name }
                    if (looksLikeCar) carEnabled else headsetEnabled
                }
            }
            if (!shouldPlay) return
            mediaSession?.player?.let { active ->
                if (active.mediaItemCount > 0) active.play()
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 QianqianPlayer/1.0 Android")
            // Music CDNs may redirect between hosts or HTTP/HTTPS before returning the stream.
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)
        val neteaseCookie = PlatformAuthStore.cookies(this, "netease")
            .entries.joinToString("; ") { it.key + "=" + it.value }
        val bilibiliCookie = PlatformAuthStore.cookies(this, "bilibili")
            .entries.joinToString("; ") { it.key + "=" + it.value }
        val upstreamFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)
        // Online providers reject requests without their own Referer. Attach headers
        // according to the resolved CDN host instead of using Bilibili headers globally.
        val providerAwareFactory = ResolvingDataSource.Factory(upstreamFactory) { dataSpec ->
            val host = dataSpec.uri.host.orEmpty().lowercase()
            val headers = when {
                host.contains("bilivideo") || host.contains("hdslb") || host.endsWith("bilibili.com") ->
                    buildMap {
                        put("Referer", "https://www.bilibili.com/")
                        if (bilibiliCookie.isNotBlank()) put("Cookie", bilibiliCookie)
                    }
                host.contains("music.163.com") || host.contains("music.126.net") || host.endsWith("126.net") ->
                    buildMap {
                        put("Referer", "https://music.163.com/")
                        if (neteaseCookie.isNotBlank()) put("Cookie", neteaseCookie)
                    }
                host.contains("qq.com") || host.contains("y.qq.com") ->
                    mapOf("Referer" to "https://y.qq.com/")
                host.contains("kugou.com") ->
                    mapOf("Referer" to "https://www.kugou.com/")
                else -> emptyMap()
            }
            dataSpec.buildUpon()
                .setHttpRequestHeaders(dataSpec.httpRequestHeaders + headers)
                .build()
        }
        // A damaged/unavailable cache must never prevent the app from starting.
        // Fall back to the same provider-aware network source without disk caching.
        val mediaSourceFactory = runCatching {
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this).setDataSourceFactory(
                CacheDataSource.Factory()
                    .setCache(PlayerMediaCache.get(this))
                    .setUpstreamDataSourceFactory(providerAwareFactory)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            )
        }.getOrElse {
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this).setDataSourceFactory(providerAwareFactory)
        }
        val mixWithOtherApps = getSharedPreferences("qianqian_player", MODE_PRIVATE).getBoolean("mix_with_other_apps", false)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(audioAttributes, !mixWithOtherApps)
            .build()
        exoPlayer = player
        player.setPauseAtEndOfMediaItems(
            !getSharedPreferences("qianqian_player", MODE_PRIVATE).getBoolean("gapless_playback", true)
        )
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                getSharedPreferences("qianqian_player", MODE_PRIVATE).edit()
                    .putInt("audio_session_id", audioSessionId.coerceAtLeast(0))
                    .apply()
            }

            override fun onPlayerError(error: PlaybackException) {
                val host = player.currentMediaItem?.localConfiguration?.uri?.host.orEmpty()
                val detail = "播放失败 [${error.errorCodeName}] ${error.message.orEmpty()}".trim()
                getSharedPreferences("qianqian_player", MODE_PRIVATE).edit()
                    .putString("last_playback_error", detail)
                    .putString("last_playback_error_host", host)
                    .putLong("last_playback_error_time", System.currentTimeMillis())
                    .apply()
                android.os.Handler(mainLooper).post {
                    android.widget.Toast.makeText(this@PlaybackService, detail, android.widget.Toast.LENGTH_LONG).show()
                    val autoSkip = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                        .getBoolean("auto_skip_failed_track", true)
                    if (autoSkip && player.hasNextMediaItem()) player.seekToNextMediaItem()
                }
            }
        })
        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_player_home", true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this, 100, openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
        stateWriterThread = HandlerThread("qianqian-state-writer").also { it.start() }
        stateWriterHandler = Handler(stateWriterThread!!.looper)
        lyricSyncHandler.post(lyricSync)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        runCatching { audioManager?.registerAudioDeviceCallback(bluetoothOutputCallback, Handler(mainLooper)) }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE_AUDIO_FOCUS -> {
                val mix = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                    .getBoolean("mix_with_other_apps", false)
                val attributes = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                exoPlayer?.setAudioAttributes(attributes, !mix)
            }
            ACTION_UPDATE_GAPLESS -> {
                val enabled = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                    .getBoolean("gapless_playback", true)
                exoPlayer?.setPauseAtEndOfMediaItems(!enabled)
            }
            ACTION_UPDATE_CURRENT_METADATA -> {
                val player = exoPlayer
                val targetId = intent.getLongExtra(EXTRA_METADATA_TRACK_ID, -1L).toString()
                val index = player?.currentMediaItemIndex ?: -1
                val current = player?.currentMediaItem
                if (player != null && index >= 0 && current != null && current.mediaId == targetId) {
                    val metadata = current.mediaMetadata.buildUpon()
                        .setTitle(intent.getStringExtra(EXTRA_METADATA_TITLE).orEmpty())
                        .setArtist(intent.getStringExtra(EXTRA_METADATA_ARTIST).orEmpty())
                        .setAlbumTitle(intent.getStringExtra(EXTRA_METADATA_ALBUM).orEmpty())
                        .build()
                    player.replaceMediaItem(index, current.buildUpon().setMediaMetadata(metadata).build())
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = exoPlayer
        val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
        active?.let { player ->
            val editor = prefs.edit()
                .putLong("last_position_ms", player.currentPosition.coerceAtLeast(0L))
                .putBoolean("last_was_playing", false)
                .putInt("last_queue_index", player.currentMediaItemIndex.coerceAtLeast(0))
            player.currentMediaItem?.mediaId?.toLongOrNull()?.let { editor.putLong("last_track_id", it) }
            editor.apply()
            player.playWhenReady = false
            player.pause()
        }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        lyricSyncHandler.removeCallbacks(lyricSync)
        stateWriterHandler?.removeCallbacksAndMessages(null)
        stateWriterThread?.quitSafely()
        stateWriterHandler = null
        stateWriterThread = null
        runCatching { audioManager?.unregisterAudioDeviceCallback(bluetoothOutputCallback) }
        audioManager = null
        mediaSession?.run { player.release(); release() }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
    companion object {
        const val ACTION_UPDATE_AUDIO_FOCUS = "com.qianqian.player.UPDATE_AUDIO_FOCUS"
        const val ACTION_UPDATE_GAPLESS = "com.qianqian.player.UPDATE_GAPLESS"
        const val ACTION_UPDATE_CURRENT_METADATA = "com.qianqian.player.UPDATE_CURRENT_METADATA"
        const val EXTRA_METADATA_TRACK_ID = "metadata_track_id"
        const val EXTRA_METADATA_TITLE = "metadata_title"
        const val EXTRA_METADATA_ARTIST = "metadata_artist"
        const val EXTRA_METADATA_ALBUM = "metadata_album"
    }
}
