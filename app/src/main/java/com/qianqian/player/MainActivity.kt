package com.qianqian.player

import android.Manifest
import android.content.ContentUris
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.PlaybackParameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.media3.exoplayer.ExoPlayer
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

private val Paper = Color(0xFFFFFFFF)
private const val EXTRA_OPEN_HOME = "open_player_home"

data class Track(val id: Long, val title: String, val artist: String, val album: String, val folder: String, val duration: Long, val uri: android.net.Uri, val artworkUrl: String? = null, val source: String = "本地音乐", val sourceId: String? = null, val clipStartMs: Long? = null, val clipEndMs: Long? = null)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var openHomeRequest by mutableIntStateOf(0)
    private var pipMode by mutableStateOf(false)
    private var pipTitle by mutableStateOf("千千静听")
    private var pipArtist by mutableStateOf("")
    private var pipArtwork by mutableStateOf<Bitmap?>(null)
    private var pipPosition by mutableLongStateOf(0L)
    private var pipDuration by mutableLongStateOf(0L)
    private var pipIsPlaying by mutableStateOf(false)
    private var pipProgressJob: kotlinx.coroutines.Job? = null
    private val pipPlaybackListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { updatePictureInPictureParams() }
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) recreate() }
    private val visualizerPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) recreate() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startupSafeMode = getSharedPreferences("qianqian_player", MODE_PRIVATE)
            .getBoolean("startup_safe_mode", false)
        applyEdgeToEdgeSystemBars()
        if (intent.getBooleanExtra(EXTRA_OPEN_HOME, false)) openHomeRequest = 1
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        // Launch runtime permission only after the Activity has entered STARTED.
        // Starting an Activity Result flow during initial onCreate can race first-frame setup.
        if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
                    ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED
                ) permission.launch(p)
            }
        }
        controllerFuture = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        controllerFuture?.addListener({
            runCatching {
                controller = controllerFuture?.get()
                controller?.addListener(pipPlaybackListener)
                val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                controller?.shuffleModeEnabled = prefs.getBoolean("shuffle_enabled", false)
                controller?.repeatMode = prefs.getInt("repeat_mode", Player.REPEAT_MODE_OFF)
                controller?.volume = prefs.getFloat("player_volume", 1f).coerceIn(0f, 1f)
                updatePictureInPictureParams()
            }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            if (pipMode) {
                PipMiniPlayer(pipTitle, pipArtist, pipArtwork, pipPosition, pipDuration, pipIsPlaying, onControl = { action -> when (action) { "prev" -> controller?.seekToPreviousMediaItem(); "next" -> controller?.seekToNextMediaItem(); "play" -> if (controller?.isPlaying == true) controller?.pause() else controller?.play() } })
            } else PlayerHome(
            startupSafeMode = startupSafeMode,
            onPipSettingChanged = { enabled -> getSharedPreferences("qianqian_player", MODE_PRIVATE).edit().putBoolean("pip_enabled", enabled).apply(); updatePictureInPictureParams() },
            onPipSnapshot = { title, artist, artwork, position, duration, playing ->
                pipTitle = title; pipArtist = artist; pipArtwork = artwork; pipPosition = position; pipDuration = duration; pipIsPlaying = playing
                updatePictureInPictureParams()
            },
            openHomeRequest = openHomeRequest,
            onPlay = { track, queue ->
                val selectedIndex = queue.indexOf(track).coerceAtLeast(0)
                val savedQueue = org.json.JSONArray().apply { queue.forEach { put(it.id) } }
                val startPrefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                val restoreOnly = startPrefs.getBoolean("restore_without_autoplay", false)
                if (restoreOnly) startPrefs.edit().remove("restore_without_autoplay").apply()
                startPrefs.edit()
                    .putString("last_queue_ids", savedQueue.toString())
                    .putString("last_queue_tracks", writeCatalogTracks(queue))
                    .putLong("last_track_id", track.id)
                    .putLong("last_position_ms", if (restoreOnly) startPrefs.getLong("last_position_ms", 0L) else 0L)
                    .putBoolean("last_was_playing", !restoreOnly)
                    .putInt("last_queue_index", selectedIndex)
                    .apply()
                lifecycleScope.launch {
                    // Wait for the MediaController connection; otherwise an early tap silently does nothing.
                    val activeController = runCatching {
                        withContext(Dispatchers.IO) { controllerFuture?.get() }
                    }.getOrNull() ?: return@launch
                    controller = activeController
                    val neteaseCookies = PlatformAuthStore.cookies(this@MainActivity, "netease")
                    val bilibiliCookies = PlatformAuthStore.cookies(this@MainActivity, "bilibili")
                    // Resolve each provider with its own credentials.
                    val resolution = runCatching {
                        withContext(Dispatchers.IO) {
                            OnlineMusicRepository.resolveQueue(
                                queue, neteaseCookies, bilibiliCookies,
                                preferredAudioQuality = run {
                                    val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                                    val network = cm.activeNetwork
                                    val caps = network?.let { cm.getNetworkCapabilities(it) }
                                    val wifi = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
                                    getSharedPreferences("qianqian_player", MODE_PRIVATE).getString(
                                        if (wifi) "wifi_audio_quality" else "mobile_audio_quality",
                                        getSharedPreferences("qianqian_player", MODE_PRIVATE).getString("audio_quality", "exhigh")
                                    ) ?: "exhigh"
                                },
                                preferredBiliQuality = getSharedPreferences("qianqian_player", MODE_PRIVATE).getString("bili_audio_quality", "80") ?: "80"
                            )
                        }
                    }
                    val resolvedQueue = resolution.getOrElse { error ->
                        android.widget.Toast.makeText(
                            this@MainActivity,
                            "音源解析请求失败：" + (error.message ?: "未知网络错误"),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    // Never send provider search/detail web pages to Media3 as if they were audio.
                    // Keep local tracks and successfully resolved remote streams; skip unavailable rows.
                    val playableQueue = resolvedQueue.filter { item ->
                        item.source !in setOf(
                            OnlineMusicRepository.PROVIDER_NETEASE,
                            OnlineMusicRepository.PROVIDER_QQ,
                            OnlineMusicRepository.PROVIDER_KUGOU,
                            OnlineMusicRepository.PROVIDER_BILIBILI
                        ) || item.uri.scheme in setOf("http", "https")
                    }
                    val playableIndex = playableQueue.indexOfFirst { it.id == track.id }
                    if (playableIndex < 0) {
                        android.widget.Toast.makeText(
                            this@MainActivity,
                            "这首歌曲暂时无法获取可播放音频地址，可能受版权、账号权限或平台限制。",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                    val items = playableQueue.map { item ->
                        val metadata = MediaMetadata.Builder()
                            .setTitle(item.title).setArtist(item.artist).setAlbumTitle(item.album)
                        item.artworkUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                            ?.let { metadata.setArtworkUri(android.net.Uri.parse(it)) }
                        MediaItem.Builder().setMediaId(item.id.toString()).setUri(item.uri)
                            .setMediaMetadata(metadata.build())
                            .apply {
                                item.clipStartMs?.let { start ->
                                    val clipping = androidx.media3.common.MediaItem.ClippingConfiguration.Builder()
                                        .setStartPositionMs(start.coerceAtLeast(0L))
                                    item.clipEndMs?.takeIf { it > start }?.let(clipping::setEndPositionMs)
                                    setClippingConfiguration(clipping.build())
                                }
                            }.build()
                    }
                    val playbackPrefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                    // Persist online provider IDs and the resolved queue, not just local MediaStore IDs.
                    playbackPrefs.edit()
                        .putString("last_queue_tracks", writeCatalogTracks(playableQueue))
                        .putString("last_queue_ids", org.json.JSONArray().apply { playableQueue.forEach { put(it.id) } }.toString())
                        .putLong("last_track_id", playableQueue[playableIndex].id)
                        .putInt("last_queue_index", playableIndex)
                        .apply()
                    val fadeEnabled = playbackPrefs.getBoolean("playback_fade_enabled", true)
                    val fadeDuration = playbackPrefs.getInt("playback_fade_duration", 700).toLong().coerceIn(200L, 3000L)
                    activeController.volume = if (!restoreOnly && fadeEnabled) 0f else 1f
                    activeController.setMediaItems(items, playableIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0L)
                    activeController.prepare()
                    if (restoreOnly) {
                        activeController.playWhenReady = false
                        activeController.pause()
                    } else {
                        activeController.play()
                    }
                    // Load the selected track's artwork after playback starts, then publish
                    // the bitmap in MediaSession metadata for Android's notification/lock screen.
                    lifecycleScope.launch {
                        val selectedTrack = playableQueue.getOrNull(playableIndex) ?: return@launch
                        val bitmap = runCatching {
                            withContext(Dispatchers.IO) {
                                ArtworkRepository.load(
                                    this@MainActivity, selectedTrack.id, selectedTrack.title,
                                    selectedTrack.artist, selectedTrack.artworkUrl,
                                    selectedTrack.uri.takeIf { selectedTrack.source == "本地音乐" && it.scheme == "content" },
                                    allowExternalLookup = selectedTrack.source == "本地音乐"
                                )
                            }
                        }.getOrNull() ?: return@launch
                        if (activeController.currentMediaItem?.mediaId != selectedTrack.id.toString()) return@launch
                        val bytes = java.io.ByteArrayOutputStream().use { output ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
                            output.toByteArray()
                        }
                        val currentItem = activeController.currentMediaItem ?: return@launch
                        val updatedMetadata = currentItem.mediaMetadata.buildUpon()
                            .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                            .build()
                        activeController.replaceMediaItem(
                            activeController.currentMediaItemIndex,
                            currentItem.buildUpon().setMediaMetadata(updatedMetadata).build()
                        )
                    }
                    if (fadeEnabled && !restoreOnly) fadeVolume(1f, fadeDuration)
                }
            },
            onControl = { action ->
                val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                val fadeEnabled = prefs.getBoolean("playback_fade_enabled", true)
                val fadeMs = prefs.getInt("playback_fade_duration", 700).toLong().coerceIn(200L, 3000L)
                when {
                    action == "play" -> {
                        val active = controller
                        if (active?.isPlaying == true) {
                            lifecycleScope.launch {
                                if (fadeEnabled) fadeVolume(0f, fadeMs)
                                active.pause()
                                active.volume = 1f
                            }
                        } else if (active != null) {
                            active.volume = if (fadeEnabled) 0f else 1f
                            active.play()
                            if (fadeEnabled) lifecycleScope.launch { fadeVolume(1f, fadeMs) }
                        }
                    }
                    action == "stop" -> {
                        val active = controller
                        if (active != null) lifecycleScope.launch {
                            if (fadeEnabled && active.isPlaying) fadeVolume(0f, fadeMs)
                            active.stop()
                            active.volume = 1f
                        }
                    }
                    action.startsWith("volume:") -> action.substringAfter(":").toFloatOrNull()?.coerceIn(0f, 1f)?.let { value ->
                        controller?.volume = value
                        prefs.edit().putFloat("player_volume", value).apply()
                    }
                    action == "next" || action == "prev" -> {
                        val active = controller
                        if (active != null && fadeEnabled && active.isPlaying) lifecycleScope.launch {
                            fadeVolume(0f, fadeMs / 2)
                            if (action == "next") active.seekToNextMediaItem() else active.seekToPreviousMediaItem()
                            fadeVolume(1f, fadeMs / 2)
                        } else if (action == "next") active?.seekToNextMediaItem() else active?.seekToPreviousMediaItem()
                    }
                }
            },
            isPlaying = { controller?.isPlaying == true },
            player = { controller },
            onRequestVisualizerPermission = { visualizerPermission.launch(Manifest.permission.RECORD_AUDIO) }
        ) }
    }
    private suspend fun fadeVolume(target: Float, durationMs: Long) {
        val active = controller ?: return
        val start = active.volume
        val steps = (durationMs / 24L).coerceIn(1L, 120L).toInt()
        val interval = (durationMs / steps).coerceAtLeast(1L)
        repeat(steps) { index ->
            delay(interval)
            val fraction = (index + 1f) / steps
            active.volume = (start + (target - start) * fraction).coerceIn(0f, 1f)
        }
        active.volume = target.coerceIn(0f, 1f)
    }
    private fun applyEdgeToEdgeSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        }
    }
    override fun onResume() {
        super.onResume()
        applyEdgeToEdgeSystemBars()
    }
    private fun updatePictureInPictureParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val enabled = getSharedPreferences("qianqian_player", MODE_PRIVATE).getBoolean("pip_enabled", false)
        val builder = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(9, 16))
            .setTitle(pipTitle.ifBlank { "千千静听" })
            .setSubtitle(pipArtist)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(enabled && controller?.isPlaying == true)
        runCatching { setPictureInPictureParams(builder.build()) }
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && getSharedPreferences("qianqian_player", MODE_PRIVATE).getBoolean("pip_enabled", false) && controller?.isPlaying == true) {
            updatePictureInPictureParams()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) runCatching {
                enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 16)).setTitle(pipTitle).setSubtitle(pipArtist).build())
            }
        }
    }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode = isInPictureInPictureMode
        pipProgressJob?.cancel()
        pipProgressJob = if (isInPictureInPictureMode) lifecycleScope.launch {
            while (pipMode) {
                controller?.let { active ->
                    pipPosition = active.currentPosition.coerceAtLeast(0L)
                    pipDuration = active.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET } ?: 0L
                    pipIsPlaying = active.isPlaying
                    val metadata = active.mediaMetadata
                    pipTitle = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: pipTitle
                    pipArtist = metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: pipArtist
                    metadata.artworkData?.let { bytes ->
                        pipArtwork = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: pipArtwork
                    }
                }
                delay(500L)
            }
        } else null
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_HOME, false)) openHomeRequest++
    }
    override fun onDestroy() { pipProgressJob?.cancel(); controller?.removeListener(pipPlaybackListener); controllerFuture?.let { MediaController.releaseFuture(it) }; controller = null; super.onDestroy() }
}

private fun createV7SkinControlHandler(
    delegate: (String) -> Unit,
    effects: AudioEffects?,
    prefs: android.content.SharedPreferences,
    onEqualizerChanged: () -> Unit
): (String) -> Unit = { action ->
    val handled = when {
        action == "eqreset" -> applyV7EqualizerReset(effects, prefs)
        action.startsWith("eqslider:") -> applyV7EqualizerSlider(action, effects, prefs)
        action.startsWith("eqpreset:") -> applyV7EqualizerPreset(action, effects, prefs)
        action.startsWith("eqaux:") -> applyV7EqualizerAuxSlider(action, effects, prefs)
        else -> false
    }
    if (handled) onEqualizerChanged() else delegate(action)
}

private fun applyV7EqualizerPreset(action: String, effects: AudioEffects?, prefs: android.content.SharedPreferences): Boolean {
    val rawIndex = action.substringAfter(':').toIntOrNull() ?: return false
    val fx = effects ?: return false
    if (fx.presetCount <= 0) return false
    val index = when {
        rawIndex in 0 until fx.presetCount -> rawIndex
        rawIndex - 1 in 0 until fx.presetCount -> rawIndex - 1
        else -> return false
    }
    fx.usePreset(index)
    val values = org.json.JSONArray()
    for (band in 0 until fx.bandCount) values.put(fx.bandLevel(band))
    prefs.edit().putString("eq_band_levels", values.toString()).apply()
    return true
}

private fun applyV7EqualizerAuxSlider(action: String, effects: AudioEffects?, prefs: android.content.SharedPreferences): Boolean {
    val parts = action.split(':', limit = 3)
    val name = parts.getOrNull(1)?.lowercase().orEmpty()
    val fraction = parts.getOrNull(2)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: return false
    val fx = effects ?: return false
    when {
        name.contains("surround") -> {
            val value = (fraction * 1000f).toInt()
            fx.setVirtualizerStrength(value)
            prefs.edit().putInt("virtualizer_strength", value).apply()
        }
        name.contains("preamp") -> {
            val value = (fraction * 1200f).toInt()
            fx.setPreampGain(value)
            prefs.edit().putInt("eq_preamp_gain", value).apply()
        }
        else -> return false
    }
    return true
}

private fun applyV7EqualizerReset(effects: AudioEffects?, prefs: android.content.SharedPreferences): Boolean {
    val fx = effects ?: return false
    if (fx.bandCount <= 0) return false
    for (index in 0 until fx.bandCount) fx.setBandLevel(index, 0)
    fx.setBassStrength(0)
    fx.setVirtualizerStrength(0)
    fx.setPreampGain(0)
    val values = org.json.JSONArray()
    for (index in 0 until fx.bandCount) values.put(fx.bandLevel(index))
    prefs.edit()
        .putString("eq_band_levels", values.toString())
        .putInt("bass_strength", 0)
        .putInt("virtualizer_strength", 0)
        .putInt("eq_preamp_gain", 0)
        .apply()
    return true
}

private fun applyV7EqualizerSlider(action: String, effects: AudioEffects?, prefs: android.content.SharedPreferences): Boolean {
    val parts = action.split(':', limit = 3)
    val bandIndex = parts.getOrNull(1)?.toIntOrNull() ?: return false
    val fraction = parts.getOrNull(2)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: return false
    val fx = effects ?: return false
    if (bandIndex !in 0 until fx.bandCount) return false
    val range = fx.bandRange()
    fx.setBandLevel(bandIndex, (range.first + (range.last - range.first) * fraction).toInt())
    val values = org.json.JSONArray()
    for (index in 0 until fx.bandCount) values.put(fx.bandLevel(index))
    prefs.edit().putString("eq_band_levels", values.toString()).apply()
    return true
}

@Composable
private fun ReplayGainSettingsPanel(
    enabled: Boolean,
    albumMode: Boolean,
    colors: androidx.compose.material3.ColorScheme,
    currentTrackTitle: String,
    scanBusy: Boolean,
    scanMessage: String,
    onEnabledChange: (Boolean) -> Unit,
    onAlbumModeChange: (Boolean) -> Unit,
    onScanCurrent: () -> Unit
) {
    Column {
        Text("ReplayGain 音量标准化", fontWeight = FontWeight.Bold, color = colors.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自动读取歌曲增益标签", color = colors.onSurface)
                Text(
                    "支持 FLAC Vorbis Comment、MP3 ID3 TXXX 与 APEv2；未写入标签的歌曲保持原音量。",
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("专辑增益优先", color = colors.onSurface, modifier = Modifier.weight(1f))
            Switch(checked = albumMode, onCheckedChange = onAlbumModeChange)
        }
        Button(
            onClick = onScanCurrent,
            enabled = currentTrackTitle.isNotBlank() && !scanBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (scanBusy) "正在扫描当前歌曲…" else "扫描当前歌曲增益")
        }
        if (scanMessage.isNotBlank()) {
            Text(scanMessage, color = colors.onSurfaceVariant, fontSize = 11.sp)
        }
        Text(
            "扫描结果保存在本机并用于无内嵌增益标签的歌曲；这是 Android 解码器的 RMS/峰值估算，不会改写原音频文件。",
            color = colors.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun LyricsLinesList(
    lyrics: List<LrcLine>,
    enhancedLyrics: List<EnhancedLyricLine>,
    plainText: String,
    translatedLines: List<String>,
    positionMs: Long,
    offsetMs: Long,
    colors: androidx.compose.material3.ColorScheme
) {
    if (lyrics.isEmpty()) {
        Text(plainText.ifBlank { "这首歌曲还没有歌词。可以在线搜索，或导入本地 .lrc 文件。" }, color = colors.onSurfaceVariant)
        return
    }
    val activeIndex = lyrics.indexOfLast { it.timeMs + offsetMs <= positionMs }
    LazyColumn(modifier = Modifier.heightIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        items(lyrics.size) { index ->
            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val wordLine = enhancedLyrics.getOrNull(index)
                if (wordLine != null && wordLine.words.size > 1) {
                    Text(
                        text = androidx.compose.ui.text.buildAnnotatedString {
                            wordLine.words.forEach { word ->
                                pushStyle(androidx.compose.ui.text.SpanStyle(color = if (positionMs >= word.startMs + offsetMs) colors.primary else colors.onSurfaceVariant))
                                append(word.text)
                                pop()
                            }
                        },
                        fontSize = if (index == activeIndex) 18.sp else 14.sp,
                        fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Normal,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else {
                    Text(
                        lyrics[index].text,
                        color = if (index == activeIndex) colors.primary else colors.onSurfaceVariant,
                        fontSize = if (index == activeIndex) 18.sp else 14.sp,
                        fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Normal,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                translatedLines.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = colors.onSurfaceVariant, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun QueueReorderRow(
    track: Track,
    index: Int,
    onClick: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    artistColor: Color
) {
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.toPx() }
    var dragDistance by remember(track.id, index) { mutableFloatStateOf(0f) }
    Row(
        Modifier.fillMaxWidth()
            .pointerInput(track.id, index) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { dragDistance = 0f },
                    onDragEnd = { dragDistance = 0f },
                    onDragCancel = { dragDistance = 0f },
                    onDrag = { change, amount ->
                        dragDistance += amount.y
                        if (dragDistance >= threshold) {
                            onMove(index + 1)
                            dragDistance -= threshold
                        } else if (dragDistance <= -threshold) {
                            onMove(index - 1)
                            dragDistance += threshold
                        }
                        change.consume()
                    }
                )
            }
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtwork(track, Modifier.size(42.dp), MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = artistColor, fontSize = 12.sp)
        }
        Text(formatDuration(track.duration), color = artistColor, fontSize = 11.sp)
        IconButton(onClick = onRemove, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.Close, contentDescription = "从队列移除", tint = artistColor, modifier = Modifier.size(17.dp))
        }
        Icon(Icons.Default.DragHandle, contentDescription = "长按拖动排序", tint = artistColor)
    }
}

@Composable
private fun LyricsEditorDialog(
    text: String,
    onTextChange: (String) -> Unit,
    onExport: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑歌词") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                minLines = 8,
                maxLines = 14,
                label = { Text("LRC / 纯文本歌词") },
                placeholder = { Text("[00:12.34]歌词内容") }
            )
        },
        confirmButton = {
            Row {
                TextButton(onClick = onExport) { Text("导出 LRC") }
                TextButton(onClick = onSave) { Text("保存歌词") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun persistEditedLyrics(context: android.content.Context, trackId: Long, raw: String) {
    val prefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
    prefs.edit()
        .putString("edited_$trackId", raw)
        .putString("online_$trackId", raw)
        .putString("source_$trackId", "edited")
        .apply()
    LyricsCache(context).put(trackId, raw, "edited")
}

@OptIn(UnstableApi::class)

@Composable
private fun EqualizerSettingsPanel(
    context: android.content.Context,
    colors: androidx.compose.material3.ColorScheme,
    audioEffects: AudioEffects?,
    effectsRefresh: Int,
    effectsEnabled: Boolean,
    bassStrength: Float,
    virtualizerStrength: Float,
    onRequestVisualizerPermission: () -> Unit,
    onPersistBands: (AudioEffects) -> Unit,
    onRefresh: () -> Unit,
    onEffectsEnabledChange: (Boolean) -> Unit,
    onBassStrengthChange: (Float) -> Unit,
    onVirtualizerStrengthChange: (Float) -> Unit
) {
    Text("千千静听 · 10 段图形均衡器", fontWeight = FontWeight.Bold, color = colors.onSurface)
    Text(if (audioEffects == null) "等待播放器音频会话启动后启用均衡器" else "经典竖向推子 · 实时调节播放音效", color = colors.onSurfaceVariant, fontSize = 11.sp)
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        TextButton(onClick = onRequestVisualizerPermission) { Text("授权频谱可视化") }
    }
    val presets = listOf(
        "平直" to List(10) { 0 }, "流行" to listOf(-1, 1, 3, 4, 2, -1, -1, 1, 2, 2),
        "摇滚" to listOf(4, 3, 2, 0, -2, 1, 3, 4, 4, 4), "古典" to listOf(4, 3, 2, 1, -1, -1, 0, 2, 3, 3),
        "爵士" to listOf(3, 2, 1, 2, -2, -2, 0, 1, 3, 4), "低音" to listOf(5, 4, 3, 1, 0, -1, -1, 0, 1, 1),
        "人声" to listOf(-2, -1, 0, 2, 4, 4, 3, 1, 0, -1)
    )
    fun applyPreset(values: List<Int>) {
        audioEffects?.let { fx ->
            for (i in 0 until fx.bandCount) {
                val sourceIndex = if (fx.bandCount <= 1) 0 else (i * 9f / (fx.bandCount - 1)).toInt()
                fx.setBandLevel(i, values[sourceIndex] * 100)
            }
            onPersistBands(fx)
        }
        onRefresh()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        presets.take(4).forEach { (name, values) ->
            TextButton(onClick = { applyPreset(values) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(name, fontSize = 10.sp) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        presets.drop(4).forEach { (name, values) ->
            TextButton(onClick = { applyPreset(values) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(name, fontSize = 10.sp) }
        }
        TextButton(onClick = {
            audioEffects?.let { fx -> for (i in 0 until fx.bandCount) fx.setBandLevel(i, 0); onPersistBands(fx) }
            onRefresh()
        }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("重置", fontSize = 10.sp) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("均衡器开关", modifier = Modifier.weight(1f), color = colors.onSurface)
        Switch(checked = effectsEnabled, onCheckedChange = onEffectsEnabledChange)
    }
    if (audioEffects != null && audioEffects.bandCount > 0) {
        key(effectsRefresh) {
            val fallbackLabels = listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")
            val range = audioEffects.bandRange()
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (i in 0 until audioEffects.bandCount) {
                    val band = i
                    val label = audioEffects.bandLabel(band).ifBlank { fallbackLabels[(i * 9 / maxOf(1, audioEffects.bandCount - 1)).coerceIn(0, 9)] }
                    var level by remember(effectsRefresh, band) { mutableFloatStateOf(audioEffects.bandLevel(band).toFloat()) }
                    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, modifier = Modifier.width(54.dp), color = colors.onSurface, fontSize = 11.sp, maxLines = 1)
                        Slider(value = level, onValueChange = {
                            level = it
                            audioEffects.setBandLevel(band, it.toInt())
                            onPersistBands(audioEffects)
                        }, valueRange = range.first.toFloat()..range.last.toFloat(), modifier = Modifier.weight(1f).height(28.dp),
                            colors = SliderDefaults.colors(thumbColor = colors.primary, activeTrackColor = colors.primary, inactiveTrackColor = colors.outlineVariant))
                        Text("%+.1f".format(level / 100f), modifier = Modifier.width(42.dp), color = colors.onSurfaceVariant, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
    } else Text("当前设备暂未提供可用的均衡器频段。", color = colors.onSurfaceVariant, fontSize = 11.sp)
    HorizontalDivider()
    Text("低音增强", color = colors.onSurface, fontSize = 12.sp)
    Slider(value = bassStrength, onValueChange = onBassStrengthChange, valueRange = 0f..1000f)
    Text("环绕声", color = colors.onSurface, fontSize = 12.sp)
    Slider(value = virtualizerStrength, onValueChange = onVirtualizerStrengthChange, valueRange = 0f..1000f)
    HorizontalDivider()
}

@Composable
private fun PlayerEqualizerDialog(
    context: android.content.Context,
    colors: androidx.compose.material3.ColorScheme,
    audioEffects: AudioEffects?,
    effectsRefresh: Int,
    effectsEnabled: Boolean,
    bassStrength: Float,
    virtualizerStrength: Float,
    onDismiss: () -> Unit,
    onRequestVisualizerPermission: () -> Unit,
    onPersistBands: (AudioEffects) -> Unit,
    onRefresh: () -> Unit,
    onEffectsEnabledChange: (Boolean) -> Unit,
    onBassStrengthChange: (Float) -> Unit,
    onVirtualizerStrengthChange: (Float) -> Unit
) {
    GlassAlertDialog(
        modifier = Modifier.widthIn(max = 430.dp),
        containerColor = colors.surface.copy(alpha = 0.90f),
        onDismissRequest = onDismiss,
        title = { Text("千千静听 · 均衡器") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 570.dp).verticalScroll(rememberScrollState())) {
                EqualizerSettingsPanel(
                    context = context, colors = colors, audioEffects = audioEffects,
                    effectsRefresh = effectsRefresh, effectsEnabled = effectsEnabled,
                    bassStrength = bassStrength, virtualizerStrength = virtualizerStrength,
                    onRequestVisualizerPermission = onRequestVisualizerPermission,
                    onPersistBands = onPersistBands, onRefresh = onRefresh,
                    onEffectsEnabledChange = onEffectsEnabledChange,
                    onBassStrengthChange = onBassStrengthChange,
                    onVirtualizerStrengthChange = onVirtualizerStrengthChange
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}

@Composable
private fun SongMetadataEditorDialog(
    track: Track,
    colors: androidx.compose.material3.ColorScheme,
    title: String, artist: String, album: String, albumArtist: String, composer: String,
    year: String, trackNumber: String, discNumber: String,
    onTitleChange: (String) -> Unit, onArtistChange: (String) -> Unit, onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit, onComposerChange: (String) -> Unit,
    onYearChange: (String) -> Unit, onTrackNumberChange: (String) -> Unit, onDiscNumberChange: (String) -> Unit,
    autoFillLoading: Boolean, message: String, onAutoFill: () -> Unit,
    onDismiss: () -> Unit, onSave: () -> Unit
) {
    GlassAlertDialog(
        modifier = Modifier.widthIn(max = 390.dp),
        containerColor = colors.surface.copy(alpha = 0.92f),
        onDismissRequest = onDismiss,
        title = { Text("编辑歌曲标签") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(track.title, color = colors.onSurfaceVariant, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedButton(onClick = onAutoFill, enabled = !autoFillLoading, modifier = Modifier.fillMaxWidth()) {
                    if (autoFillLoading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在匹配网易云…")
                    } else {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("网易云匹配补全")
                    }
                }
                if (message.isNotBlank()) Text(message, color = colors.onSurfaceVariant, fontSize = 10.sp)
                OutlinedTextField(value = title, onValueChange = onTitleChange, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), label = { Text("歌曲名称") }, singleLine = true)
                OutlinedTextField(value = artist, onValueChange = onArtistChange, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), label = { Text("歌手") }, singleLine = true)
                OutlinedTextField(value = album, onValueChange = onAlbumChange, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), label = { Text("专辑") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(value = albumArtist, onValueChange = onAlbumArtistChange, modifier = Modifier.weight(1f), label = { Text("专辑艺术家") }, singleLine = true)
                    OutlinedTextField(value = composer, onValueChange = onComposerChange, modifier = Modifier.weight(1f), label = { Text("作曲") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(value = year, onValueChange = onYearChange, modifier = Modifier.weight(1f), label = { Text("年份") }, singleLine = true)
                    OutlinedTextField(value = trackNumber, onValueChange = onTrackNumberChange, modifier = Modifier.weight(1f), label = { Text("音轨") }, singleLine = true)
                    OutlinedTextField(value = discNumber, onValueChange = onDiscNumberChange, modifier = Modifier.weight(1f), label = { Text("碟号") }, singleLine = true)
                }
                Text("保存时会请求系统媒体写入授权；实际可写字段由 Android 和音频格式决定。", color = colors.onSurfaceVariant, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("保存标签") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Stable
private class PlayerHomeUiState(
    context: android.content.Context,
    playerPrefs: android.content.SharedPreferences,
    startupSafeMode: Boolean
) {
    var tracks by mutableStateOf(emptyList<Track>())
    var playlistSnapshot by mutableStateOf(PlaylistStore.load(context))
    var activePlaylist by mutableStateOf("本地音乐")
    var remotePlaylists by mutableStateOf(emptyList<OnlinePlaylist>())
    var remotePlaylistTracks by mutableStateOf(emptyList<Track>())
    var remotePlaylistLoading by mutableStateOf(false)
    var currentTitle by mutableStateOf("欢迎使用千千静听")
    var currentArtist by mutableStateOf("扫描本地音乐，开始播放")
    var currentArtwork by mutableStateOf<Bitmap?>(null)
    var selectedTab by mutableIntStateOf(0)
    var mainTab by mutableIntStateOf(0)
    var settingsSection by mutableIntStateOf(0)
    var exploreQuery by mutableStateOf("")
    var onlineQuery by mutableStateOf("")
    var onlineProvider by mutableStateOf(OnlineMusicRepository.PROVIDER_ALL)
    var onlineResults by mutableStateOf(emptyList<Track>())
    var onlineFeatured by mutableStateOf(readCatalogPlaylists(playerPrefs, "catalog_featured"))
    var onlineRadar by mutableStateOf(readCatalogTracks(playerPrefs, "catalog_radar"))
    var onlineHotRank by mutableStateOf(readCatalogTracks(playerPrefs, "catalog_hot"))
    var onlineNewRank by mutableStateOf(readCatalogTracks(playerPrefs, "catalog_new"))
    var onlineFeaturedLoading by mutableStateOf(false)
    var onlineLoading by mutableStateOf(false)
    var onlineMessage by mutableStateOf("搜索在线音乐曲库")
    var selectedGroup by mutableStateOf<String?>(null)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var shuffleEnabled by mutableStateOf(false)
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var playbackSpeed by mutableFloatStateOf(playerPrefs.getFloat("playback_speed", 1f).coerceIn(0.5f, 2f))
    var replayGainEnabled by mutableStateOf(playerPrefs.getBoolean("replaygain_enabled", true))
    var replayGainAlbumMode by mutableStateOf(playerPrefs.getBoolean("replaygain_album_mode", false))
    var replayGainScanBusy by mutableStateOf(false)
    var replayGainScanMessage by mutableStateOf("")
    var replayGainScanRevision by mutableIntStateOf(0)
    var playbackFadeEnabled by mutableStateOf(playerPrefs.getBoolean("playback_fade_enabled", true))
    var playbackFadeDuration by mutableIntStateOf(playerPrefs.getInt("playback_fade_duration", 700).coerceIn(200, 3000))
    var preferredAudioQuality by mutableStateOf(playerPrefs.getString("audio_quality", "exhigh") ?: "exhigh")
    var preferredBiliQuality by mutableStateOf(playerPrefs.getString("bili_audio_quality", "80") ?: "80")
    var bluetoothAutoPlay by mutableStateOf(playerPrefs.getBoolean("bluetooth_auto_play", false))
    var headsetAutoPlay by mutableStateOf(playerPrefs.getBoolean("bluetooth_headset_auto_play", false))
    var carAutoPlay by mutableStateOf(playerPrefs.getBoolean("bluetooth_car_auto_play", false))
    var gaplessPlayback by mutableStateOf(playerPrefs.getBoolean("gapless_playback", true))
    var mixWithOtherApps by mutableStateOf(playerPrefs.getBoolean("mix_with_other_apps", false))
    var pictureInPictureEnabled by mutableStateOf(playerPrefs.getBoolean("pip_enabled", false))
    var autoSkipFailedTrack by mutableStateOf(playerPrefs.getBoolean("auto_skip_failed_track", true))
    var streamCacheLimitMb by mutableIntStateOf(playerPrefs.getInt("stream_cache_limit_mb", 512).coerceIn(128, 2048))
    var wifiAudioQuality by mutableStateOf(playerPrefs.getString("wifi_audio_quality", "exhigh") ?: "exhigh")
    var mobileAudioQuality by mutableStateOf(playerPrefs.getString("mobile_audio_quality", "higher") ?: "higher")
    var downloadOnlyWifi by mutableStateOf(playerPrefs.getBoolean("download_only_wifi", false))
    var downloadAudioQuality by mutableStateOf(playerPrefs.getString("download_audio_quality", "higher") ?: "higher")
    var downloadBiliQuality by mutableStateOf(playerPrefs.getString("download_bili_quality", "80") ?: "80")
    var lyricFontSizeSp by mutableIntStateOf(playerPrefs.getInt("lyric_font_size", 17).coerceIn(13, 28))
    var lyricLineSpacingDp by mutableIntStateOf(playerPrefs.getInt("lyric_line_spacing", 8).coerceIn(0, 24))
    var showLyricTranslation by mutableStateOf(playerPrefs.getBoolean("show_lyric_translation", true))
    var notificationLyricsEnabled by mutableStateOf(playerPrefs.getBoolean("notification_lyrics_enabled", false))
    var floatingLyricsEnabled by mutableStateOf(playerPrefs.getBoolean("floating_lyrics_enabled", false))
    var queueOpen by mutableStateOf(false)
    var queueTracks by mutableStateOf(emptyList<Track>())
    var currentTrackId by mutableLongStateOf(-1L)
    var catalogLoaded by mutableStateOf(false)
    var playbackRestoreAttempted by mutableStateOf(false)
    var lyricsCacheRevision by mutableIntStateOf(0)
    var lyrics by mutableStateOf(emptyList<LrcLine>())
    var enhancedLyrics by mutableStateOf(emptyList<EnhancedLyricLine>())
    var plainLyricsText by mutableStateOf("")
    var lyricsOpen by mutableStateOf(false)
    var fullScreenLyricsOpen by mutableStateOf(false)
    var lyricEditorOpen by mutableStateOf(false)
    var lyricEditorText by mutableStateOf("")
    var onlineLyrics by mutableStateOf(emptyList<OnlineLyric>())
    var lyricsLoading by mutableStateOf(false)
    var lyricsMessage by mutableStateOf("")
    var lyricsSource by mutableStateOf("auto")
    var lyricsSourceMenu by mutableStateOf(false)
    var lyricsOffsetMs by mutableLongStateOf(0L)
    var translationEndpoint by mutableStateOf("")
    var translationTarget by mutableStateOf("zh")
    var translatedLines by mutableStateOf(emptyList<String>())
    var translationLoading by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var settingsInfoOpen by mutableStateOf(false)
    var settingsMessage by mutableStateOf("")
    var metadataEditTrack by mutableStateOf<Track?>(null)
    var metadataPendingTrack by mutableStateOf<Track?>(null)
    var metadataTitle by mutableStateOf("")
    var metadataArtist by mutableStateOf("")
    var metadataAlbum by mutableStateOf("")
    var metadataAlbumArtist by mutableStateOf("")
    var metadataComposer by mutableStateOf("")
    var metadataYear by mutableStateOf("")
    var metadataTrackNumber by mutableStateOf("")
    var metadataDiscNumber by mutableStateOf("")
    var metadataMessage by mutableStateOf("")
    var metadataAutoFillLoading by mutableStateOf(false)
    var artworkTargetTrack by mutableStateOf<Track?>(null)
    var settingsInfoAction by mutableStateOf("")
    var cacheBytes by mutableLongStateOf(0L)
    var openSourceLicensesOpen by mutableStateOf(false)
    var updateChecking by mutableStateOf(false)
    var updateStatus by mutableStateOf("尚未检查更新")
    var updateAvailable by mutableStateOf(false)
    var updatePageUrl by mutableStateOf("https://github.com/yanglin950915-sketch/QianqianPlayer/releases")
    var statsRefresh by mutableIntStateOf(0)
    var historyOpen by mutableStateOf(false)
    var themeDialogOpen by mutableStateOf(false)
    var themeMode by mutableStateOf(if (startupSafeMode) "system" else playerPrefs.getString("theme_mode", "system") ?: "system")
    var themeAccentId by mutableStateOf(if (startupSafeMode) "classic_gold" else playerPrefs.getString("theme_accent", "classic_gold") ?: "classic_gold")
    var backgroundUri by mutableStateOf(if (startupSafeMode) null else playerPrefs.getString("custom_background_uri", null)?.let(android.net.Uri::parse))
    var backgroundBitmap by mutableStateOf<Bitmap?>(null)
    var backgroundScale by mutableFloatStateOf(playerPrefs.getFloat("background_scale", 1f).coerceIn(1f, 1.8f))
    var sleepDeadlineMs by mutableLongStateOf(context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).getLong("sleep_deadline", 0L))
    var sleepRemainingMinutes by mutableIntStateOf(0)
    var effectsEnabled by mutableStateOf(playerPrefs.getBoolean("effects_enabled", true))
    var bassStrength by mutableFloatStateOf(playerPrefs.getInt("bass_strength", 350).toFloat())
    var virtualizerStrength by mutableFloatStateOf(playerPrefs.getInt("virtualizer_strength", 250).toFloat())
    var effectsRefresh by mutableIntStateOf(0)
    var equalizerDialogOpen by mutableStateOf(false)
    var spectrumBars by mutableStateOf(emptyList<Float>())
    var waveformBars by mutableStateOf(emptyList<Float>())
    var audioSessionId by mutableIntStateOf(0)
    var downloadMessage by mutableStateOf("")
    var downloadConcurrency by mutableIntStateOf(playerPrefs.getInt("download_concurrency", 2).coerceIn(1, 4))
    var downloadQueueRefresh by mutableIntStateOf(0)
    var accountRefresh by mutableIntStateOf(0)
    var authBusy by mutableStateOf(false)
    var authMessage by mutableStateOf("")
    var cookieDialogOpen by mutableStateOf(false)
    var cookieImportProvider by mutableStateOf("netease")
    var cookieImportText by mutableStateOf("")
    var neteasePasswordDialogOpen by mutableStateOf(false)
    var neteasePhone by mutableStateOf("")
    var neteaseCountryCode by mutableStateOf("86")
    var neteasePassword by mutableStateOf("")
}

@Composable
private fun PlayerHome(onPipSettingChanged: (Boolean) -> Unit, onPipSnapshot: (String, String, Bitmap?, Long, Long, Boolean) -> Unit, openHomeRequest: Int, onPlay: (Track, List<Track>) -> Unit, onControl: (String) -> Unit, isPlaying: () -> Boolean, player: () -> Player?, onRequestVisualizerPermission: () -> Unit, startupSafeMode: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerPrefs = remember(context) { context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    val ui = remember(context, playerPrefs, startupSafeMode) { PlayerHomeUiState(context, playerPrefs, startupSafeMode) }
    fun remotePlaylistLabel(playlist: OnlinePlaylist): String =
        (if (playlist.source == OnlineMusicRepository.PROVIDER_BILIBILI) "哔哩哔哩 · " else "网易云 · ") + playlist.title
    fun savePlaylistSnapshot(next: PlaylistSnapshot) {
        ui.playlistSnapshot = next
        PlaylistStore.save(context, next)
    }
    val selectedRemotePlaylist = ui.remotePlaylists.firstOrNull { remotePlaylistLabel(it) == ui.activePlaylist }
    val visiblePlaylistTracks = when {
        selectedRemotePlaylist != null -> ui.remotePlaylistTracks
        ui.activePlaylist == "我喜欢的音乐" -> ui.tracks.filter { it.id in ui.playlistSnapshot.favorites }
        ui.activePlaylist == "本地音乐" -> ui.tracks
        else -> ui.tracks.filter { it.id in ui.playlistSnapshot.playlists[ui.activePlaylist].orEmpty() }
    }
    BackHandler(enabled = ui.mainTab != 0 || ui.selectedGroup != null) {
        if (ui.selectedGroup != null) ui.selectedGroup = null else ui.mainTab = 0
    }
    BackHandler(enabled = ui.settingsOpen || ui.settingsInfoOpen) { if (ui.settingsInfoOpen) ui.settingsInfoOpen = false else ui.settingsOpen = false }
    LaunchedEffect(ui.settingsInfoOpen, ui.settingsInfoAction) {
        if (ui.settingsInfoOpen && ui.settingsInfoAction == "下载与存储") {
            ui.cacheBytes = withContext(Dispatchers.IO) {
                context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
                    (context.externalCacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)
            }
        }
    }
    
    val backgroundPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ui.backgroundUri = uri
            playerPrefs.edit().putString("custom_background_uri", uri.toString()).apply()
        }
    }
    LaunchedEffect(ui.backgroundUri) {
        val uri = ui.backgroundUri
        ui.backgroundBitmap = null
        if (uri != null) {
            // Decode user-selected wallpapers conservatively: a full-resolution photo can
            // otherwise exhaust the app heap while the first screen is being composed.
            val decoded = withContext(Dispatchers.IO) {
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        null
                    } else {
                        var sample = 1
                        while (bounds.outWidth / sample > 1080 || bounds.outHeight / sample > 1920) {
                            sample *= 2
                        }
                        val options = BitmapFactory.Options().apply {
                            inSampleSize = sample.coerceAtLeast(1)
                            inPreferredConfig = Bitmap.Config.RGB_565
                        }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, options)
                        }
                    }
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: Exception) {
                    null
                }
            }
            ui.backgroundBitmap = decoded
            if (decoded == null) {
                // A stale/revoked URI or unsupported image must never block app startup.
                playerPrefs.edit().remove("custom_background_uri").apply()
                ui.backgroundUri = null
            }
        }
    }
    val darkTheme = when (ui.themeMode) { "light" -> false; "dark" -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    LaunchedEffect(openHomeRequest) {
        if (openHomeRequest > 0) {
            ui.mainTab = 0
        }
    }
    LaunchedEffect(Unit) {
        DownloadQueueManager.restoreAfterAppLaunch(context)
    }
    val audioEffects = remember(ui.audioSessionId) { ui.audioSessionId.takeIf { it > 0 }?.let { AudioEffects(it) } }
    val v7SkinControlHandler = remember(audioEffects, onControl) {
        createV7SkinControlHandler(onControl, audioEffects, playerPrefs) { ui.effectsRefresh++ }
    }
    fun persistEqualizerBands(fx: AudioEffects) {
        val values = org.json.JSONArray()
        for (index in 0 until fx.bandCount) values.put(fx.bandLevel(index))
        playerPrefs.edit().putString("eq_band_levels", values.toString()).apply()
    }
    androidx.compose.runtime.DisposableEffect(audioEffects) {
        onDispose { audioEffects?.close() }
    }
    LaunchedEffect(audioEffects) {
        val fx = audioEffects ?: return@LaunchedEffect
        val saved = runCatching {
            org.json.JSONArray(playerPrefs.getString("eq_band_levels", "[]") ?: "[]")
        }.getOrNull() ?: return@LaunchedEffect
        for (index in 0 until minOf(fx.bandCount, saved.length())) {
            fx.setBandLevel(index, saved.optInt(index, fx.bandLevel(index)))
        }
    }
    LaunchedEffect(audioEffects, ui.effectsEnabled, ui.bassStrength, ui.virtualizerStrength) {
        audioEffects?.let { fx ->
            fx.setEnabled(ui.effectsEnabled)
            fx.setBassStrength(ui.bassStrength.toInt())
            fx.setVirtualizerStrength(playerPrefs.getInt("virtualizer_strength", ui.virtualizerStrength.toInt()).coerceIn(0, 1000))
            fx.setPreampGain(playerPrefs.getInt("eq_preamp_gain", 0).coerceIn(0, 1200))
        }
    }
    LaunchedEffect(audioEffects, ui.currentTrackId, ui.replayGainEnabled, ui.replayGainAlbumMode, ui.tracks, ui.replayGainScanRevision) {
        val fx = audioEffects ?: return@LaunchedEffect
        fx.setLoudnessEnabled(
            ui.replayGainEnabled || playerPrefs.getInt("eq_preamp_gain", 0).coerceIn(0, 1200) > 0
        )
        if (!ui.replayGainEnabled) {
            fx.setReplayGainGain(null)
        } else {
            val localTrack = ui.tracks.firstOrNull { it.id == ui.currentTrackId }
            val gain = if (localTrack != null) withContext(Dispatchers.IO) {
                ReplayGainReader.read(context, localTrack.uri)?.gainDb(
                    useAlbumGain = ui.replayGainAlbumMode
                ) ?: playerPrefs.getFloat("replaygain_scan_gain_${localTrack.id}", Float.NaN)
                    .takeIf { it.isFinite() }
            } else null
            fx.setReplayGainGain(gain)
        }
    }
    LaunchedEffect(ui.playbackSpeed, player) {
        player()?.setPlaybackParameters(PlaybackParameters(ui.playbackSpeed, 1f))
    }
    LaunchedEffect(ui.lyrics, ui.currentTitle, ui.lyricsOffsetMs) {
        val lyricPrefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
        val encoded = org.json.JSONArray().apply {
            ui.lyrics.forEach { put("${it.timeMs}|${it.text}") }
        }
        lyricPrefs.edit().putString("display_lines", encoded.toString())
            .putString("display_title", ui.currentTitle)
            .putLong("display_offset", ui.lyricsOffsetMs).apply()
        if (ui.notificationLyricsEnabled || ui.floatingLyricsEnabled) {
            runCatching { context.startService(Intent(context, LyricsDisplayService::class.java)) }
        }
    }
    LaunchedEffect(ui.notificationLyricsEnabled, ui.floatingLyricsEnabled) {
        context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("notification_lyrics_enabled", ui.notificationLyricsEnabled)
            .putBoolean("floating_lyrics_enabled", ui.floatingLyricsEnabled).apply()
        if (ui.notificationLyricsEnabled || ui.floatingLyricsEnabled) {
            runCatching { context.startService(Intent(context, LyricsDisplayService::class.java)) }
        } else {
            runCatching { context.stopService(Intent(context, LyricsDisplayService::class.java)) }
        }
    }
    val scope = rememberCoroutineScope()
    val downloadTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            playerPrefs.edit().putString("download_tree_uri", uri.toString()).apply()
            ui.downloadMessage = "下载目录已设置"
            android.widget.Toast.makeText(context, ui.downloadMessage, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(ui.settingsInfoOpen, ui.settingsInfoAction) {
        while (ui.settingsInfoOpen && ui.settingsInfoAction == "下载与存储") {
            ui.downloadQueueRefresh++
            delay(700)
        }
    }
    fun downloadCurrentTrack() {
        val sourceTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }
        if (sourceTrack == null || sourceTrack.sourceId.isNullOrBlank()) {
            android.widget.Toast.makeText(context, "当前歌曲没有可下载的在线来源", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (playerPrefs.getString("download_tree_uri", null).isNullOrBlank()) {
            android.widget.Toast.makeText(context, "请先在设置 > 下载与存储中选择下载目录", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        DownloadQueueManager.enqueue(context, listOf(sourceTrack))
        ui.downloadQueueRefresh++
        android.widget.Toast.makeText(context, "已加入下载队列", android.widget.Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(ui.mainTab, ui.onlineProvider) {
        val cachePrefs = playerPrefs
        val cacheAge = System.currentTimeMillis() - cachePrefs.getLong("catalog_last_refresh", 0L)
        if (ui.mainTab == 2 && cacheAge >= 6L * 60L * 60L * 1000L) {
            ui.onlineFeaturedLoading = true
            val cookies = PlatformAuthStore.cookies(context, "netease")
            val results = withContext(Dispatchers.IO) {
                Triple(
                    runCatching { OnlineMusicRepository.featuredPlaylists(if (ui.onlineProvider == OnlineMusicRepository.PROVIDER_ALL) OnlineMusicRepository.PROVIDER_NETEASE else ui.onlineProvider, cookies) },
                    runCatching { OnlineMusicRepository.radarTracks(cookies) },
                    Pair(
                        runCatching { OnlineMusicRepository.hotRankTracks(cookies) },
                        runCatching { OnlineMusicRepository.newRankTracks(cookies) }
                    )
                )
            }
            var refreshedAny = false
            results.first.onSuccess { value ->
                if (value.isNotEmpty()) {
                    ui.onlineFeatured = value
                    cachePrefs.edit().putString("catalog_featured", writeCatalogPlaylists(value)).apply()
                    refreshedAny = true
                }
            }
            results.second.onSuccess { value ->
                if (value.isNotEmpty()) {
                    ui.onlineRadar = value
                    cachePrefs.edit().putString("catalog_radar", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            results.third.first.onSuccess { value ->
                if (value.isNotEmpty()) {
                    ui.onlineHotRank = value
                    cachePrefs.edit().putString("catalog_hot", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            results.third.second.onSuccess { value ->
                if (value.isNotEmpty()) {
                    ui.onlineNewRank = value
                    cachePrefs.edit().putString("catalog_new", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            if (refreshedAny) cachePrefs.edit().putLong("catalog_last_refresh", System.currentTimeMillis()).apply()
            ui.onlineFeaturedLoading = false
        }
    }
    LaunchedEffect(ui.accountRefresh) {
        ui.remotePlaylists = emptyList()
        val providers = listOf(
            "netease" to OnlineMusicRepository.PROVIDER_NETEASE,
            "bilibili" to OnlineMusicRepository.PROVIDER_BILIBILI
        )
        val loaded = mutableListOf<OnlinePlaylist>()
        for ((providerId, displayName) in providers) {
            if (PlatformAuthStore.state(context, providerId).loggedIn) {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        OnlineMusicRepository.userPlaylists(displayName, PlatformAuthStore.cookies(context, providerId))
                    }
                }
                result.onSuccess { loaded += it }
            }
        }
        ui.remotePlaylists = loaded
        if (selectedRemotePlaylist != null && loaded.none { remotePlaylistLabel(it) == ui.activePlaylist }) {
            ui.activePlaylist = "本地音乐"
            ui.remotePlaylistTracks = emptyList()
        }
    }

    fun importPlatformCookies(provider: String, cookies: Map<String, String>) {
        ui.authBusy = true
        ui.authMessage = if (provider == "qq" || provider == "kugou") "正在检查登录凭据字段…" else "正在校验平台账号…"
        scope.launch {
            val result = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PlatformAuthStore.validate(provider, cookies)
                }
            }
            result.onSuccess { accountName ->
                runCatching { PlatformAuthStore.save(context, provider, cookies, accountName) }
                    .onSuccess {
                        ui.accountRefresh++
                        ui.authMessage = if (provider == "qq" || provider == "kugou") "登录凭据已保存：$accountName" else "登录成功：$accountName"
                    }
                    .onFailure { ui.authMessage = "安全保存凭据失败：${it.message}" }
            }.onFailure { ui.authMessage = it.message ?: "账号校验失败" }
            ui.authBusy = false
        }
    }

    val platformLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val provider = result.data?.getStringExtra(PlatformLoginActivity.EXTRA_PROVIDER) ?: "netease"
            val raw = result.data?.getStringExtra(PlatformLoginActivity.EXTRA_COOKIES).orEmpty()
            val cookies = runCatching {
                val json = org.json.JSONObject(raw)
                buildMap {
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, json.optString(key))
                    }
                }
            }.getOrDefault(emptyMap())
            importPlatformCookies(provider, cookies)
        } else {
            ui.authMessage = "登录已取消"
        }
    }

    fun launchPlatformLogin(provider: String, mode: String) {
        platformLoginLauncher.launch(
            android.content.Intent(context, PlatformLoginActivity::class.java)
                .putExtra(PlatformLoginActivity.EXTRA_PROVIDER, provider)
                .putExtra(PlatformLoginActivity.EXTRA_MODE, mode)
        )
    }

    fun loginNeteaseWithPassword() {
        if (ui.neteasePhone.isBlank() || ui.neteasePassword.isBlank() || ui.authBusy) return
        ui.authBusy = true
        ui.authMessage = "正在获取网易云设备校验并登录…"
        val phone = ui.neteasePhone.trim()
        val countryCode = ui.neteaseCountryCode.trim().removePrefix("+").ifBlank { "86" }
        val password = ui.neteasePassword
        ui.neteasePassword = ""
        ui.neteasePasswordDialogOpen = false
        scope.launch {
            val deviceSnapshot = runCatching {
                NeteaseYdTokenProvider.getLoginSnapshot(context)
            }.getOrDefault(NeteaseYdSnapshot("", emptyMap()))
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val login = NeteaseApi.loginWithPhonePassword(
                        phone, password, countryCode, deviceSnapshot.token, deviceSnapshot.deviceCookies
                    )
                    val accountName = PlatformAuthStore.validate("netease", login.cookies)
                    login.copy(accountName = accountName.ifBlank { login.accountName })
                }
            }
            result.onSuccess { login ->
                runCatching { PlatformAuthStore.save(context, "netease", login.cookies, login.accountName) }
                    .onSuccess { ui.accountRefresh++; ui.authMessage = "网易云登录成功：" + login.accountName; ui.neteasePhone = "" }
                    .onFailure { ui.authMessage = "登录凭据安全保存失败：" + it.message }
            }.onFailure { ui.authMessage = it.message ?: "网易云登录失败" }
            ui.authBusy = false
        }
    }

    val artworkPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = ui.artworkTargetTrack
        ui.artworkTargetTrack = null
        if (uri != null && target != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val value = uri.toString()
            playerPrefs.edit().putString("artwork_override_${target.id}", value).apply()
            val updated = target.copy(artworkUrl = value)
            ui.tracks = ui.tracks.map { if (it.id == target.id) updated else it }
            ui.queueTracks = ui.queueTracks.map { if (it.id == target.id) updated else it }
            android.widget.Toast.makeText(context, "专辑封面已更新", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure {
            android.widget.Toast.makeText(context, "封面设置失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val metadataWriteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val target = ui.metadataPendingTrack
        ui.metadataPendingTrack = null
        if (result.resultCode == android.app.Activity.RESULT_OK && target != null) {
            scope.launch {
                val writeResult = withContext(Dispatchers.IO) {
                    runCatching {
                        require(target.uri.scheme == "content" && target.uri.authority == MediaStore.AUTHORITY) {
                            "当前歌曲不是系统媒体库中的本地音频"
                        }
                        Mp3Id3Writer.write(
                            context, target.uri,
                            ui.metadataTitle.trim(), ui.metadataArtist.trim(), ui.metadataAlbum.trim(),
                            ui.metadataAlbumArtist.trim(), ui.metadataComposer.trim(), ui.metadataYear.trim(),
                            ui.metadataTrackNumber.trim(), ui.metadataDiscNumber.trim()
                        )
                    }
                }
                writeResult.onSuccess {
                    // Embedded ID3 tags are already written and read back successfully.
                    // Refresh MediaStore's searchable columns as a secondary index only.
                    runCatching {
                        val values = android.content.ContentValues().apply {
                            put(MediaStore.Audio.Media.TITLE, ui.metadataTitle.trim())
                            put(MediaStore.Audio.Media.ARTIST, ui.metadataArtist.trim())
                            put(MediaStore.Audio.Media.ALBUM, ui.metadataAlbum.trim())
                        }
                        context.contentResolver.update(target.uri, values, null, null)
                    }
                    val baseTrack = ui.tracks.firstOrNull { it.id == target.id } ?: target
                    val updated = baseTrack.copy(
                        title = ui.metadataTitle.trim().ifBlank { baseTrack.title },
                        artist = ui.metadataArtist.trim().ifBlank { baseTrack.artist },
                        album = ui.metadataAlbum.trim().ifBlank { baseTrack.album }
                    )
                    ui.tracks = ui.tracks.map { if (it.id == target.id) updated else it }
                    ui.queueTracks = ui.queueTracks.map { if (it.id == target.id) updated else it }
                    if (ui.currentTrackId == target.id) {
                        ui.currentTitle = updated.title
                        ui.currentArtist = updated.artist
                    }
                    ui.metadataMessage = "MP3 文件标签已写入并校验（歌曲、歌手、专辑及已填写的扩展字段）。"
                    android.widget.Toast.makeText(context, ui.metadataMessage, android.widget.Toast.LENGTH_SHORT).show()
                }.onFailure {
                    android.widget.Toast.makeText(
                        context, "标签保存失败：${it.message}", android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else if (target != null) {
            android.widget.Toast.makeText(context, "未获得修改音乐文件的授权", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun readMetadataColumn(track: Track, column: String): String = runCatching {
        context.contentResolver.query(track.uri, arrayOf(column), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        } ?: ""
    }.getOrDefault("")

    fun requestMetadataWrite(track: Track) {
        if (Build.VERSION.SDK_INT < 30) {
            android.widget.Toast.makeText(context, "标签编辑需要 Android 11 或更高版本的系统媒体授权", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            ui.metadataPendingTrack = track
            val request = MediaStore.createWriteRequest(context.contentResolver, listOf(track.uri))
            metadataWriteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            ui.metadataPendingTrack = null
            android.widget.Toast.makeText(context, "无法请求标签修改权限：${it.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    val cueImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val cuePath = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }?.takeIf { it.isNotBlank() } ?: run {
                val documentId = runCatching { android.provider.DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty()
                when {
                    documentId.startsWith("raw:", true) -> documentId.substringAfter(':')
                    documentId.startsWith("primary:", true) -> File(
                        android.os.Environment.getExternalStorageDirectory(),
                        documentId.substringAfter(':')
                    ).absolutePath
                    else -> error("系统没有提供 CUE 文件的本地路径。请从手机内部存储的音乐文件夹选择 CUE。")
                }
            }
            val cueFile = File(cuePath)
            val sheet = CueSheetParser.parse(context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("无法读取 CUE 文件"))
            val imported = mutableListOf<Track>()
            sheet.files.forEach { cueAudio ->
                val normalizedCueName = cueAudio.name.replace('\\', '/')
                val resolvedCueName = if (Regex("^[A-Za-z]:/").containsMatchIn(normalizedCueName)) normalizedCueName.substringAfterLast('/') else normalizedCueName
                val cueAudioFile = File(resolvedCueName).let { if (it.isAbsolute) it else File(cueFile.parentFile, resolvedCueName) }
                val audioPath = cueAudioFile.canonicalPath
                val audio = context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION),
                    "${MediaStore.Audio.Media.DATA} = ?", arrayOf(audioPath), null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val id = c.getLong(0)
                        arrayOf(id.toString(), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4).toString())
                    } else null
                } ?: error("找不到 CUE 对应的音频文件：${cueAudio.name}。请确认音频已被系统扫描并授予音乐访问权限。")
                val sourceId = audio[0].toLong()
                val sourceUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, sourceId)
                val mediaDuration = audio[4].toLongOrNull() ?: 0L
                cueAudio.clipRanges().forEach { (cueTrack, range) ->
                    val end = range.endMs?.coerceAtMost(mediaDuration.takeIf { it > 0L } ?: Long.MAX_VALUE)
                    val effectiveEnd = end?.takeIf { it > range.startMs }
                    val clipDuration = (effectiveEnd ?: mediaDuration.takeIf { it > range.startMs } ?: range.startMs) - range.startMs
                    val stable = (sourceId.toString() + ":" + cueTrack.number + ":" + cuePath).hashCode().toLong().let { if (it == Long.MIN_VALUE) Long.MIN_VALUE + 1 else -kotlin.math.abs(it) - 2L }
                    imported += Track(
                        stable,
                        cueTrack.title.ifBlank { "Track ${cueTrack.number.toString().padStart(2, '0')}" },
                        cueTrack.performer.ifBlank { sheet.performer.ifBlank { audio[2].ifBlank { "未知歌手" } } },
                        sheet.title.ifBlank { audio[3].ifBlank { cueFile.nameWithoutExtension } },
                        cueFile.parentFile?.name ?: "CUE 分轨",
                        clipDuration.coerceAtLeast(0L),
                        sourceUri,
                        source = "CUE分轨",
                        sourceId = cuePath + "#" + cueTrack.number,
                        clipStartMs = range.startMs,
                        clipEndMs = effectiveEnd
                    )
                }
            }
            require(imported.isNotEmpty()) { "CUE 中没有可导入的音轨" }
            val retainedCue = ui.tracks.filterNot { it.source == "CUE分轨" && it.sourceId?.substringBeforeLast('#') == cuePath }
            val allCue = (retainedCue.filter { it.source == "CUE分轨" } + imported).distinctBy { it.id }
            playerPrefs.edit().putString("cue_tracks", writeCatalogTracks(allCue)).apply()
            ui.tracks = retainedCue + imported
            ui.activePlaylist = "本地音乐"
            ui.settingsMessage = "已导入 ${imported.size} 首 CUE 分轨。"
        }.onFailure { ui.settingsMessage = "CUE 导入失败：" + (it.message ?: "文件格式或权限错误") }
    }
    val m3uImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("无法读取 M3U 文件")
            val parsed = M3uPlaylistCodec.parse(raw)
            val trackPaths = ui.tracks.mapNotNull { track ->
                val path = runCatching {
                    context.contentResolver.query(track.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
                path?.let { it to track }
            }
            val byUri = ui.tracks.associateBy { it.uri.toString() }
            val matched = parsed.entries.mapNotNull { entry ->
                val baseTrack = M3uTrackMatcher.match(entry.path, trackPaths, byUri)
                if (baseTrack == null) null else if (entry.clipStartMs == null) baseTrack else {
                    val start = entry.clipStartMs
                    val end = entry.clipEndMs
                    val stableId = (entry.path + ":" + start + ":" + end + ":" + entry.title).hashCode().toLong()
                    baseTrack.copy(
                        id = if (stableId >= 0L) -stableId - 2L else stableId,
                        title = entry.cueTitle.ifBlank { entry.title.substringBeforeLast(" - ").ifBlank { baseTrack.title } },
                        artist = entry.cueArtist.ifBlank { baseTrack.artist },
                        album = entry.cueAlbum.ifBlank { baseTrack.album },
                        ui.duration = entry.durationSeconds.takeIf { it > 0L }?.times(1000L) ?: ((end ?: baseTrack.ui.duration) - start).coerceAtLeast(0L),
                        source = "CUE分轨",
                        sourceId = "m3u:" + entry.path + "#" + start,
                        clipStartMs = start,
                        clipEndMs = end
                    )
                }
            }.distinctBy { it.id }
            require(matched.isNotEmpty()) { "歌单中的路径没有匹配到本机曲库歌曲" }
            val displayName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "导入歌单.m3u"
            val baseName = File(displayName).nameWithoutExtension.ifBlank { "导入歌单" }
            var name = baseName
            var suffix = 2
            while (name in ui.playlistSnapshot.playlists) { name = "$baseName ($suffix)"; suffix++ }
            savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists + (name to matched.map { it.id })))
            ui.activePlaylist = name
            ui.settingsMessage = "已导入歌单「$name」：匹配 ${matched.size}/${parsed.entries.size} 首。"
        }.onFailure { ui.settingsMessage = "M3U 导入失败：" + (it.message ?: "文件格式或路径错误") }
    }
    val m3uExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) runCatching {
            val exportTracks = when {
                ui.activePlaylist == "我喜欢的音乐" -> ui.tracks.filter { it.id in ui.playlistSnapshot.favorites }
                ui.activePlaylist == "本地音乐" -> ui.tracks
                else -> ui.tracks.filter { it.id in ui.playlistSnapshot.playlists[ui.activePlaylist].orEmpty() }
            }
            val entries = exportTracks.mapNotNull { track ->
                val path = context.contentResolver.query(track.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: track.uri.toString().takeIf { it.startsWith("content://") }
                path?.let { M3uEntry(it, track.title + " - " + track.artist, track.ui.duration.takeIf { d -> d > 0L }?.div(1000L) ?: -1L, track.clipStartMs, track.clipEndMs, track.title, track.artist, track.album) }
            }
            val encoded = M3uPlaylistCodec.encode(entries)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(encoded) } ?: error("无法写入 M3U 文件")
            ui.settingsMessage = "已导出 ${entries.size} 首歌曲。"
        }.onFailure { ui.settingsMessage = "M3U 导出失败：" + (it.message ?: "未知错误") }
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            val root = org.json.JSONObject()
            root.put("format", "QianqianPlayerBackup")
            root.put("version", 1)
            root.put("createdAt", System.currentTimeMillis())
            root.put("playlists", PlaylistStore.export(ui.playlistSnapshot))
            listOf("qianqian_player", "qianqian_lyrics", "qianqian_stats").forEach { prefName ->
                val values = org.json.JSONObject()
                context.getSharedPreferences(prefName, android.content.Context.MODE_PRIVATE).all.forEach { (key, value) ->
                    when (value) {
                        is String -> values.put(key, value)
                        is Boolean -> values.put(key, value)
                        is Int -> values.put(key, value)
                        is Long -> values.put(key, value)
                        is Float -> values.put(key, value.toDouble())
                    }
                }
                root.put(prefName, values)
            }
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(root.toString(2)) }
                ?: error("无法写入备份文件")
            ui.settingsMessage = "备份已导出。"
        }.onFailure { ui.settingsMessage = "备份失败：" + (it.message ?: "未知错误") }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("无法读取备份文件")
            val root = org.json.JSONObject(raw)
            require(root.optString("format") == "QianqianPlayerBackup") { "不是千千静听备份文件" }
            val restored = PlaylistStore.restore(root.optString("playlists", "{}"))
            savePlaylistSnapshot(restored)
            listOf("qianqian_player", "qianqian_lyrics", "qianqian_stats").forEach { prefName ->
                val values = root.optJSONObject(prefName) ?: return@forEach
                val editor = context.getSharedPreferences(prefName, android.content.Context.MODE_PRIVATE).edit().clear()
                values.keys().forEach { key ->
                    when (val value = values.opt(key)) {
                        is String -> editor.putString(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Number -> editor.putFloat(key, value.toFloat())
                    }
                }
                editor.apply()
            }
            ui.settingsMessage = "备份已恢复。重启应用后可完整刷新设置与歌词缓存。"
        }.onFailure { ui.settingsMessage = "恢复失败：" + (it.message ?: "备份格式错误") }
    }
    LaunchedEffect(ui.currentTrackId, ui.currentTitle, ui.currentArtist) {
        if (ui.currentTrackId > 0L) {
            val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val history = runCatching { org.json.JSONArray(stats.getString("history_ids", "[]") ?: "[]") }.getOrDefault(org.json.JSONArray())
            val ordered = buildList {
                add(ui.currentTrackId)
                for (index in 0 until history.length()) {
                    val id = history.optLong(index, -1L)
                    if (id > 0L && id != ui.currentTrackId) add(id)
                }
            }.take(100)
            val savedHistory = org.json.JSONArray().apply { ordered.forEach(::put) }
            stats.edit().putInt("plays_" + ui.currentTrackId, stats.getInt("plays_" + ui.currentTrackId, 0) + 1)
                .putLong("last_" + ui.currentTrackId, now)
                .putString("history_ids", savedHistory.toString()).apply()
            ui.statsRefresh++
        }
    }
    LaunchedEffect(ui.sleepDeadlineMs) {
        if (ui.sleepDeadlineMs > 0L) {
            while (true) {
                val remainingMs = ui.sleepDeadlineMs - System.currentTimeMillis()
                if (remainingMs <= 0L) break
                ui.sleepRemainingMinutes = ((remainingMs + 59_999L) / 60_000L).toInt()
                delay(1000)
            }
            player()?.pause()
            context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().remove("sleep_deadline").apply()
            ui.sleepRemainingMinutes = 0
            ui.sleepDeadlineMs = 0L
        }
    }
    val lyricExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(ui.lyricEditorText.toByteArray(Charsets.UTF_8)) }
            ui.lyricsMessage = "LRC 文件已导出"
        }.onFailure { ui.lyricsMessage = "导出失败：${it.message ?: "无法写入文件"}" }
    }
    val lyricPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ui.currentTrackId >= 0L) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val selectedTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId } ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
            val isLocalTrack = selectedTrack?.source == "本地音乐"
            if (isLocalTrack) {
                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                    .putString("track_$ui.currentTrackId", uri.toString()).putString("source_$ui.currentTrackId", "local").apply()
                ui.lyricsSource = "local"
            } else {
                ui.lyricsSource = "auto"
            }
            val raw = runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty() }.getOrDefault("")
            ui.lyrics = LrcParser.parse(raw)
            ui.enhancedLyrics = EnhancedLrcParser.parse(raw)
            ui.plainLyricsText = if (ui.lyrics.isEmpty()) raw else ""
            selectedTrack?.let { LyricsCache(context).put(it, raw, "auto") }
            ui.lyricsCacheRevision++
            ui.lyricsOpen = true
        }
    }
    // Artwork is resolved together with the automatic lyric lookup so a track never needs a manual cover search.
    LaunchedEffect(ui.currentTrackId, ui.currentTitle, ui.currentArtist, ui.queueTracks) {
        ui.lyrics = emptyList()
        ui.enhancedLyrics = emptyList()
        ui.plainLyricsText = ""
        ui.lyricEditorOpen = false
        ui.lyricEditorText = ""
        ui.translatedLines = emptyList()
        if (ui.currentTrackId != -1L && ui.currentTitle.isNotBlank()) {
            ui.currentArtwork = null
            val preferredArtwork = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }?.artworkUrl
            val activeLyricTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }
                ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
            val isLocalTrack = activeLyricTrack?.source == "本地音乐"
            ui.currentArtwork = runCatching {
                ArtworkRepository.load(
                    context, ui.currentTrackId, ui.currentTitle, ui.currentArtist, preferredArtwork,
                    activeLyricTrack?.uri?.takeIf { isLocalTrack && it.scheme == "content" },
                    allowExternalLookup = isLocalTrack
                )
            }.getOrNull()
            val prefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
            ui.lyricsOffsetMs = prefs.getLong("offset_$ui.currentTrackId", 0L)
            ui.translationEndpoint = prefs.getString("translation_endpoint", "") ?: ""
            ui.translationTarget = prefs.getString("translation_target", "zh") ?: "zh"
            ui.translatedLines = runCatching {
                val saved = org.json.JSONArray(prefs.getString("translation_$ui.currentTrackId", "[]") ?: "[]")
                List(saved.length()) { index -> saved.optString(index) }
            }.getOrDefault(emptyList())
            ui.lyricsSource = if (isLocalTrack) prefs.getString("source_$ui.currentTrackId", "auto") ?: "auto" else "auto"
            val local = if (isLocalTrack) prefs.getString("track_$ui.currentTrackId", null) else null
            val stableLyricsCache = LyricsCache(context)
            val cachedOnline = if (isLocalTrack) {
                if (ui.lyricsSource == "auto") {
                    activeLyricTrack?.let { stableLyricsCache.get(it, "auto") }
                        ?: stableLyricsCache.get(ui.currentTrackId, "auto")
                        ?: stableLyricsCache.get(ui.currentTrackId, prefs.getString("source_$ui.currentTrackId", "LRCLIB") ?: "LRCLIB")
                        ?: prefs.getString("online_$ui.currentTrackId", null)
                } else {
                    activeLyricTrack?.let { stableLyricsCache.get(it, ui.lyricsSource) }
                        ?: stableLyricsCache.get(ui.currentTrackId, ui.lyricsSource)
                        ?: prefs.getString("online_$ui.currentTrackId", null)
                            ?.takeIf { prefs.getString("source_$ui.currentTrackId", "") == ui.lyricsSource }
                }
            } else {
                activeLyricTrack?.let { stableLyricsCache.get(it, "auto") }
            }
            val autoLookupSuppressed = activeLyricTrack?.let { stableLyricsCache.hasNoMatch(it, "auto") } == true
            val localRaw = local?.let { runCatching { context.contentResolver.openInputStream(android.net.Uri.parse(it))?.bufferedReader(Charsets.UTF_8)?.use { reader -> reader.readText() } }.getOrNull() }
            val raw = when (ui.lyricsSource) {
                "local" -> localRaw
                "auto" -> localRaw ?: cachedOnline
                "edited" -> prefs.getString("edited_$ui.currentTrackId", null) ?: cachedOnline
                else -> cachedOnline
            }
            ui.lyrics = raw?.let { LrcParser.parse(it) }.orEmpty()
            ui.enhancedLyrics = raw?.let { EnhancedLrcParser.parse(it) }.orEmpty()
            ui.plainLyricsText = if (ui.lyrics.isEmpty()) raw.orEmpty() else ""

            // Auto-match ui.lyrics only after local and cached ui.lyrics have missed.
            if (raw.isNullOrBlank() && ui.currentTitle.isNotBlank() && activeLyricTrack != null && !autoLookupSuppressed) {
                ui.lyricsLoading = true
                ui.lyricsMessage = "正在自动匹配《${ui.currentTitle}》的歌词…"
                val matchResult = runCatching {
                    val trackDuration = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }?.ui.duration ?: ui.duration
                    if (isLocalTrack) LyricsRepository.autoMatch(ui.currentTitle, ui.currentArtist, trackDuration.takeIf { it > 0L })
                    else LyricsRepository.forOnlineTrack(activeLyricTrack)
                }
                val matched = matchResult.getOrNull()
                if (matched != null) {
                    val matchedRaw = matched.syncedLyrics ?: matched.plainLyrics.orEmpty()
                    if (matchedRaw.isNotBlank()) {
                        if (isLocalTrack) {
                            LyricsCache(context).put(ui.currentTrackId, matchedRaw, matched.source)
                            LyricsCache(context).put(ui.currentTrackId, matchedRaw, "auto")
                            prefs.edit()
                                .putString("online_$ui.currentTrackId", matchedRaw)
                                .putString("source_$ui.currentTrackId", matched.source)
                                .apply()
                        }
                        activeLyricTrack.let { stableLyricsCache.put(it, matchedRaw, "auto") }
                        ui.lyricsSource = matched.source
                        ui.lyrics = LrcParser.parse(matchedRaw)
                        ui.enhancedLyrics = EnhancedLrcParser.parse(matchedRaw)
                        ui.plainLyricsText = if (ui.lyrics.isEmpty()) matchedRaw else ""
                        ui.lyricsMessage = "已自动匹配 · ${matched.source}"
                        ui.lyricsCacheRevision++
                    } else {
                        activeLyricTrack?.let { stableLyricsCache.markNoMatch(it) }
                        ui.lyricsMessage = "未获取到有效歌词，可手动搜索"
                    }
                } else if (matchResult.isSuccess) {
                    activeLyricTrack?.let { stableLyricsCache.markNoMatch(it) }
                    ui.lyricsMessage = "暂未匹配到歌词，可手动搜索；自动匹配结果已缓存 12 小时"
                } else {
                    ui.lyricsMessage = "歌词服务暂时连接失败，可稍后重试；本次不会缓存失败结果"
                }
                ui.lyricsLoading = false
            } else if (raw.isNullOrBlank() && autoLookupSuppressed) {
                ui.lyricsMessage = "已缓存暂无匹配结果，可手动搜索"
            }
        }
    }
    LaunchedEffect(ui.tracks, ui.catalogLoaded) {
        if (!ui.playbackRestoreAttempted && ui.catalogLoaded) {
            ui.playbackRestoreAttempted = true
            val savedId = playerPrefs.getLong("last_track_id", -1L)
            val savedPosition = playerPrefs.getLong("last_position_ms", 0L)
            // Relaunch restores the last track and seek ui.position, never resumes playback automatically.
            val savedWasPlaying = false
            val serializedQueue = readCatalogTracks(playerPrefs, "last_queue_tracks")
            val savedTrack = serializedQueue.firstOrNull { it.id == savedId }
                ?: ui.tracks.firstOrNull { it.id == savedId }
            if (savedTrack != null) {
                val queueIds = runCatching {
                    val array = org.json.JSONArray(playerPrefs.getString("last_queue_ids", "[]"))
                    (0 until array.length()).map { array.getLong(it) }
                }.getOrDefault(emptyList())
                val restoredQueue = if (serializedQueue.isNotEmpty()) serializedQueue.distinctBy { it.id } else {
                    queueIds.mapNotNull { id -> ui.tracks.firstOrNull { it.id == id } }
                        .distinctBy { it.id }.ifEmpty { listOf(savedTrack) }
                }
                val restoreTrack = restoredQueue.firstOrNull { it.id == savedId } ?: savedTrack
                for (attempt in 0 until 40) {
                    if (player() != null) break
                    delay(250)
                }
                if (player() != null && player()?.mediaItemCount == 0) {
                    ui.queueTracks = restoredQueue
                    playerPrefs.edit().putBoolean("restore_without_autoplay", true).apply()
                    onPlay(restoreTrack, restoredQueue)
                    // Online streams must be re-resolved before seeking; a fixed short delay
                    // races the asynchronous provider request and used to leave playback at 0.
                    for (attempt in 0 until 180) {
                        if (player()?.currentMediaItem?.mediaId == restoreTrack.id.toString()) break
                        delay(100)
                    }
                    val restoredPlayer = player()
                    val safePosition = savedPosition.coerceAtMost((restoreTrack.ui.duration - 1000L).coerceAtLeast(0L))
                    if (restoredPlayer?.currentMediaItem?.mediaId == restoreTrack.id.toString()) {
                        restoredPlayer.playWhenReady = false
                        if (safePosition > 0L) restoredPlayer.seekTo(safePosition)
                        restoredPlayer.playWhenReady = false
                        restoredPlayer.pause()
                    }
                    playerPrefs.edit()
                        .putLong("last_position_ms", safePosition)
                        .putBoolean("last_was_playing", false)
                        .remove("restore_without_autoplay")
                        .apply()
                    ui.currentTrackId = restoreTrack.id
                    ui.currentTitle = restoreTrack.title
                    ui.currentArtist = restoreTrack.artist
                    ui.position = safePosition
                }
            }
        }
    }
    LaunchedEffect(player, audioEffects) {
        var lastProgressSave = 0L
        while (true) {
            val active = player()
            if (active != null) {
                ui.audioSessionId = playerPrefs.getInt("audio_session_id", 0).coerceAtLeast(0)
                ui.position = active.currentPosition.coerceAtLeast(0L)
                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                    .putLong("display_position", ui.position).apply()
                ui.duration = active.ui.duration.takeIf { it > 0L } ?: 0L
                active.currentMediaItem?.mediaId?.toLongOrNull()?.let { mediaId ->
                    if (mediaId != ui.currentTrackId) ui.currentTrackId = mediaId
                }
                // Online provider IDs are intentionally negative; only -1 means no active track.
                if (active.currentMediaItem != null && ui.currentTrackId != -1L &&
                    System.currentTimeMillis() - lastProgressSave >= 1000L) {
                    playerPrefs.edit()
                        .putLong("last_track_id", ui.currentTrackId)
                        .putLong("last_position_ms", ui.position)
                        .putBoolean("last_was_playing", active.isPlaying || active.playWhenReady)
                        .putBoolean("shuffle_enabled", active.shuffleModeEnabled)
                        .putInt("repeat_mode", active.ui.repeatMode)
                        .putFloat("player_volume", active.volume)
                        .putInt("last_queue_index", active.currentMediaItemIndex.coerceAtLeast(0))
                        .apply()
                    lastProgressSave = System.currentTimeMillis()
                }
                ui.shuffleEnabled = active.shuffleModeEnabled
                ui.repeatMode = active.ui.repeatMode
                active.currentMediaItem?.mediaMetadata?.let { metadata ->
                    metadata.title?.toString()?.takeIf { it.isNotBlank() }?.let { ui.currentTitle = it }
                    metadata.artist?.toString()?.takeIf { it.isNotBlank() }?.let { ui.currentArtist = it }
                }
            }
            ui.spectrumBars = audioEffects?.latestSpectrum?.take(28).orEmpty()
            ui.waveformBars = audioEffects?.latestWaveform?.take(28).orEmpty()
            delay(120)
        }
    }
    LaunchedEffect(Unit) {
        val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(context, audioPermission) != PackageManager.PERMISSION_GRANTED) {
            ui.catalogLoaded = true
            return@LaunchedEffect
        }
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA)
        val found = mutableListOf<Track>()
        context.contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val ui.duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val data = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            while (c.moveToNext()) {
                val key = c.getLong(id)
                val path = if (data >= 0) c.getString(data).orEmpty() else ""
                val folderName = java.io.File(path).parentFile?.name?.ifBlank { "音乐" } ?: "音乐"
                found += Track(key, c.getString(title) ?: "未知歌曲", c.getString(artist) ?: "未知歌手", c.getString(album) ?: "未知专辑", folderName, c.getLong(ui.duration), ContentUris.withAppendedId(collection, key))
            }
        }
        val savedCueTracks = readCatalogTracks(playerPrefs, "cue_tracks").filter { it.source == "CUE分轨" }
        ui.tracks = (found.filterNot { it.id in ui.playlistSnapshot.hiddenLocalIds } + savedCueTracks.filterNot { it.id in ui.playlistSnapshot.hiddenLocalIds })
            .distinctBy { it.id }
            .map { track -> track.copy(artworkUrl = playerPrefs.getString("artwork_override_${track.id}", null) ?: track.artworkUrl) }
        ui.catalogLoaded = true
    }
    val accentOptions = listOf(
        Triple("classic_gold", "经典金棕", Color(0xFFA77A43)),
        Triple("qianqian_blue", "千千蓝", Color(0xFF397FC4)),
        Triple("jade_green", "翡翠绿", Color(0xFF398B72)),
        Triple("wine_red", "酒红", Color(0xFF9B4B52)),
        Triple("violet", "紫罗兰", Color(0xFF8068AD)),
        Triple("black_gold", "黑金", Color(0xFFB08A48))
    )
    val accentColor = accentOptions.firstOrNull { it.first == ui.themeAccentId }?.third ?: Color(0xFFA77A43)
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme(
        primary = accentColor, onPrimary = Color(0xFF21170E),
        secondary = accentColor.copy(alpha = 0.82f), onSecondary = Color(0xFF21170E),
        background = Color(0xFF121212), surface = Color(0xFF1E1E1E),
        surfaceVariant = Color(0xFF2A2A2A), onSurface = Color(0xFFF2F2F2),
        onSurfaceVariant = Color(0xFFBDBDBD), outline = Color(0xFF555555),
        outlineVariant = Color(0xFF3A3A3A)
    ) else lightColorScheme(
        primary = accentColor, onPrimary = Color.White,
        secondary = accentColor.copy(alpha = 0.86f), onSecondary = Color.White,
        background = Color.White, surface = Color.White,
        surfaceVariant = Color(0xFFF5F5F5), onSurface = Color(0xFF202124),
        onSurfaceVariant = Color(0xFF5F6368), outline = Color(0xFFDADCE0),
        outlineVariant = Color(0xFFE8EAED)
    )) {
        val appColors = MaterialTheme.colorScheme
        val pageBackground = if (darkTheme) Color(0xFF121212) else Color.White
        androidx.compose.runtime.SideEffect {
            (context as? android.app.Activity)?.window?.let { activeWindow ->
                activeWindow.statusBarColor = android.graphics.Color.TRANSPARENT
                WindowInsetsControllerCompat(activeWindow, activeWindow.decorView).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
        Box(Modifier.fillMaxSize().background(pageBackground)) {
            if (ui.backgroundBitmap != null) {
                Image(
                    bitmap = ui.backgroundBitmap!!.asImageBitmap(),
                    contentDescription = "自定义应用背景",
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = ui.backgroundScale
                        scaleY = ui.backgroundScale
                    },
                    contentScale = ContentScale.Crop,
                    alpha = 1f
                )
            }
            val liquidBackdrop = rememberGraphicsLayer()
            val liquidBackdropState = remember { LiquidGlassBackdropState(liquidBackdrop) }
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides liquidBackdropState) {
                Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxSize()
                        .statusBarsPadding()
                        .onGloballyPositioned { liquidBackdropState.originInRoot = it.positionInRoot() }
                        .drawWithContent {
                            liquidBackdrop.record { this@drawWithContent.drawContent() }
                            drawLayer(liquidBackdrop)
                        }
                ) {
            if (ui.mainTab == 0) {
                val activeIndex = ui.lyrics.indexOfLast { it.timeMs + ui.lyricsOffsetMs <= ui.position }
                ClassicHomeScreen(
                    modifier = Modifier.weight(1f),
                    darkMode = darkTheme,
                    hasCustomBackground = ui.backgroundBitmap != null,
                    ui.tracks = visiblePlaylistTracks,
                    ui.currentTitle = ui.currentTitle,
                    ui.currentArtist = ui.currentArtist,
                    ui.currentTrackId = ui.currentTrackId,
                    ui.currentArtwork = ui.currentArtwork,
                    ui.position = ui.position,
                    ui.duration = ui.duration,
                    isPlaying = isPlaying(),
                    ui.shuffleEnabled = ui.shuffleEnabled,
                    ui.repeatMode = ui.repeatMode,
                    spectrum = ui.spectrumBars,
                    waveform = ui.waveformBars,
                    lyricLines = ui.lyrics.mapIndexed { index, line ->
                        val translation = ui.translatedLines.getOrNull(index)?.takeIf { ui.showLyricTranslation && it.isNotBlank() }
                        if (translation == null) line.text else line.text + "\n" + translation
                    },
                    ui.lyricFontSizeSp = ui.lyricFontSizeSp,
                    ui.lyricLineSpacingDp = ui.lyricLineSpacingDp,
                    activeLyricIndex = activeIndex,
                    localTrackCount = ui.tracks.size,
                    onPlay = { track, list ->
                        ui.currentTitle = track.title
                        ui.currentArtist = track.artist
                        ui.currentTrackId = track.id
                        ui.queueTracks = list
                        onPlay(track, list)
                    },
                    onControl = v7SkinControlHandler,
                    onSeek = { ui.position = it; player()?.seekTo(it) },
                    onShuffle = {
                        val next = !ui.shuffleEnabled
                        player()?.shuffleModeEnabled = next
                        playerPrefs.edit().putBoolean("shuffle_enabled", next).apply()
                    },
                    onRepeat = {
                        val next = when (ui.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                        player()?.ui.repeatMode = next
                        playerPrefs.edit().putInt("repeat_mode", next).apply()
                    },
                    onLyrics = { ui.lyricsOpen = true },
                    onFullScreenLyrics = { ui.fullScreenLyricsOpen = true },
                    onQueue = { ui.queueOpen = true },
                    onEqualizer = { ui.equalizerDialogOpen = true },
                    onSettings = { ui.mainTab = 4 },
                    onLyricsAdjust = { ui.lyricsOpen = true },
                    onSkins = { ui.themeDialogOpen = true },
                    ui.activePlaylist = ui.activePlaylist,
                    ui.remotePlaylistLoading = ui.remotePlaylistLoading,
                    playlistNames = buildList {
                        add("##本地歌单")
                        add("本地音乐")
                        add("我喜欢的音乐")
                        addAll(ui.playlistSnapshot.playlists.keys.toList())
                        val neteaseLists = ui.remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_NETEASE }
                        if (neteaseLists.isNotEmpty()) {
                            add("##网易云音乐")
                            addAll(neteaseLists.map { remotePlaylistLabel(it) })
                        }
                        val biliLists = ui.remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_BILIBILI }
                        if (biliLists.isNotEmpty()) {
                            add("##哔哩哔哩")
                            addAll(biliLists.map { remotePlaylistLabel(it) })
                        }
                    },
                    localPlaylistNames = ui.playlistSnapshot.playlists.keys,
                    favoriteIds = ui.playlistSnapshot.favorites,
                    playlistCounts = ui.playlistSnapshot.playlists.mapValues { it.value.size } +
                        ui.remotePlaylists.associate { remotePlaylistLabel(it) to it.trackCount },
                    onSelectPlaylist = { name ->
                        val remote = ui.remotePlaylists.firstOrNull { remotePlaylistLabel(it) == name }
                        if (remote != null) {
                            ui.activePlaylist = name
                            ui.remotePlaylistTracks = emptyList()
                            ui.remotePlaylistLoading = true
                            scope.launch {
                                val providerId = if (remote.source == OnlineMusicRepository.PROVIDER_BILIBILI) "bilibili" else "netease"
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        OnlineMusicRepository.playlistTracks(remote, PlatformAuthStore.cookies(context, providerId))
                                    }
                                }
                                ui.remotePlaylistTracks = result.getOrDefault(emptyList())
                                ui.remotePlaylistLoading = false
                                result.exceptionOrNull()?.let {
                                    android.widget.Toast.makeText(context, "歌单加载失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        } else {
                            ui.activePlaylist = name
                            ui.remotePlaylistTracks = emptyList()
                        }
                    },
                    onToggleFavorite = { id ->
                        val next = ui.playlistSnapshot.copy(favorites = if (id in ui.playlistSnapshot.favorites) ui.playlistSnapshot.favorites - id else ui.playlistSnapshot.favorites + id)
                        savePlaylistSnapshot(next)
                    },
                    onCreatePlaylist = { name ->
                        val clean = name.trim()
                        if (clean.isNotEmpty() && clean !in listOf("本地音乐", "我喜欢的音乐") && clean !in ui.playlistSnapshot.playlists.keys)
                            savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists + (clean to emptyList())))
                    },
                    onRenamePlaylist = { oldName, newName ->
                        val clean = newName.trim()
                        if (clean.isNotEmpty() && clean !in listOf("本地音乐", "我喜欢的音乐") && (clean == oldName || clean !in ui.playlistSnapshot.playlists.keys)) {
                            val updated = (ui.playlistSnapshot.playlists - oldName) + (clean to ui.playlistSnapshot.playlists[oldName].orEmpty())
                            savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = updated))
                            ui.activePlaylist = clean
                        }
                    },
                    onDeletePlaylist = { name ->
                        savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists - name))
                        if (ui.activePlaylist == name) ui.activePlaylist = "本地音乐"
                    },
                    onAddToPlaylist = { id, name ->
                        val old = ui.playlistSnapshot.playlists[name].orEmpty()
                        savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists + (name to (old + id).distinct())))
                    },
                    onRemoveFromPlaylist = { id, name ->
                        when (name) {
                            "我喜欢的音乐" -> savePlaylistSnapshot(ui.playlistSnapshot.copy(favorites = ui.playlistSnapshot.favorites - id))
                            "本地音乐" -> {
                                savePlaylistSnapshot(ui.playlistSnapshot.copy(hiddenLocalIds = ui.playlistSnapshot.hiddenLocalIds + id, favorites = ui.playlistSnapshot.favorites - id, playlists = ui.playlistSnapshot.playlists.mapValues { it.value - id }))
                                ui.tracks = ui.tracks.filterNot { it.id == id }
                            }
                            else -> savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists + (name to ui.playlistSnapshot.playlists[name].orEmpty().filterNot { it == id })))
                        }
                    },
                    onRemoveManyFromPlaylist = { ids, name ->
                        when (name) {
                            "我喜欢的音乐" -> savePlaylistSnapshot(ui.playlistSnapshot.copy(favorites = ui.playlistSnapshot.favorites - ids.toSet()))
                            "本地音乐" -> {
                                savePlaylistSnapshot(ui.playlistSnapshot.copy(hiddenLocalIds = ui.playlistSnapshot.hiddenLocalIds + ids, favorites = ui.playlistSnapshot.favorites - ids.toSet(), playlists = ui.playlistSnapshot.playlists.mapValues { it.value - ids.toSet() }))
                                ui.tracks = ui.tracks.filterNot { it.id in ids }
                            }
                            else -> savePlaylistSnapshot(ui.playlistSnapshot.copy(playlists = ui.playlistSnapshot.playlists + (name to ui.playlistSnapshot.playlists[name].orEmpty().filterNot { it in ids })))
                        }
                    },
                    onRemoveFromLibrary = { ids ->
                        savePlaylistSnapshot(ui.playlistSnapshot.copy(hiddenLocalIds = ui.playlistSnapshot.hiddenLocalIds + ids, favorites = ui.playlistSnapshot.favorites - ids, playlists = ui.playlistSnapshot.playlists.mapValues { (_, values) -> values - ids }))
                        ui.tracks = ui.tracks.filterNot { it.id in ids }
                    },
                    onDownload = { downloadCurrentTrack() },
                    onEditMetadata = { track ->
                        ui.metadataEditTrack = track
                        ui.metadataAutoFillLoading = false
                        ui.metadataMessage = ""
                        ui.metadataTitle = track.title
                        ui.metadataArtist = track.artist
                        ui.metadataAlbum = track.album
                        ui.metadataAlbumArtist = readMetadataColumn(track, "album_artist")
                        ui.metadataComposer = readMetadataColumn(track, "composer")
                        ui.metadataYear = readMetadataColumn(track, "year")
                        ui.metadataTrackNumber = readMetadataColumn(track, "track")
                        ui.metadataDiscNumber = readMetadataColumn(track, "disc_number")
                    },
                    onEditArtwork = { track ->
                        ui.artworkTargetTrack = track
                        artworkPickerLauncher.launch(arrayOf("image/*"))
                    },
                    onlinePlaylists = ui.remotePlaylists,
                    onAddToOnlinePlaylist = { track, playlist ->
                        scope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) { OnlineMusicRepository.addTrackToPlaylist(playlist, track, PlatformAuthStore.cookies(context, "netease")) }
                            }
                            result.onSuccess {
                                android.widget.Toast.makeText(context, "已添加到在线歌单「" + playlist.title + "」", android.widget.Toast.LENGTH_SHORT).show()
                                ui.remotePlaylists = ui.remotePlaylists.map { if (it.id == playlist.id && it.source == playlist.source) it.copy(trackCount = it.trackCount + 1) else it }
                            }.onFailure {
                                android.widget.Toast.makeText(context, "在线歌单添加失败：" + (it.message ?: "未知错误"), android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    activeSkin = null,
                    equalizerState = EqualizerSkinState(audioEffects, ui.effectsRefresh)
                )
            }
            

            if (ui.mainTab == 2) {
                DiscoverMusicPage(
                    modifier = Modifier.weight(1f),
                    pageBackground = pageBackground,
                    appColors = appColors,
                    darkTheme = darkTheme,
                    provider = ui.onlineProvider,
                    query = ui.onlineQuery,
                    results = ui.onlineResults,
                    featured = ui.onlineFeatured,
                    featuredLoading = ui.onlineFeaturedLoading,
                    loading = ui.onlineLoading,
                    message = ui.onlineMessage,
                    radar = ui.onlineRadar,
                    newRank = ui.onlineNewRank,
                    hotRank = ui.onlineHotRank,
                    localTracks = ui.tracks,
                    onProviderChange = { ui.onlineProvider = it; ui.onlineResults = emptyList(); ui.onlineMessage = "搜索" + it + "曲库" },
                    onQueryChange = { ui.onlineQuery = it },
                    onRefresh = {
                        ui.onlineFeaturedLoading = true
                        scope.launch {
                            ui.onlineFeatured = withContext(Dispatchers.IO) {
                                OnlineMusicRepository.featuredPlaylists(if (ui.onlineProvider == OnlineMusicRepository.PROVIDER_ALL) OnlineMusicRepository.PROVIDER_NETEASE else ui.onlineProvider, PlatformAuthStore.cookies(context, "netease"))
                            }
                            ui.onlineFeaturedLoading = false
                        }
                    },
                    onSearch = {
                        ui.onlineLoading = true
                        ui.onlineMessage = if (ui.onlineProvider == OnlineMusicRepository.PROVIDER_ALL) "正在搜索全部可用平台…" else "正在连接" + ui.onlineProvider + "…"
                        scope.launch {
                            val cookieProvider = if (ui.onlineProvider == OnlineMusicRepository.PROVIDER_BILIBILI) "bilibili" else "netease"
                            val result = runCatching {
                                OnlineMusicRepository.search(ui.onlineQuery.trim(), ui.onlineProvider, PlatformAuthStore.cookies(context, cookieProvider))
                            }
                            ui.onlineResults = result.getOrDefault(emptyList())
                            ui.onlineMessage = result.exceptionOrNull()?.message ?: buildString {
                                append("找到 ").append(ui.onlineResults.size).append(" 首歌曲")
                                }
                            ui.onlineLoading = false
                        }
                    },
                    onPlaylistClick = { playlist ->
                        ui.onlineQuery = playlist.title
                        ui.onlineLoading = true
                        scope.launch {
                            val result = runCatching {
                                OnlineMusicRepository.playlistTracks(playlist, PlatformAuthStore.cookies(context, "netease"))
                            }
                            ui.onlineResults = result.getOrDefault(emptyList())
                            ui.onlineMessage = result.exceptionOrNull()?.message ?: "歌单「${playlist.title}」· ${ui.onlineResults.size} 首"
                            ui.onlineLoading = false
                        }
                    },
                    onTrackClick = { track, list ->
                        ui.currentTitle = track.title; ui.currentArtist = track.artist; ui.currentTrackId = track.id
                        ui.queueTracks = list; onPlay(track, list); ui.mainTab = 0
                    }
                )
            }
            if (ui.mainTab == 1) {
                LocalTrackSearchPage(
                    modifier = Modifier.weight(1f),
                    ui.tracks = ui.tracks,
                    query = ui.exploreQuery,
                    ui.lyricsCacheRevision = ui.lyricsCacheRevision,
                    appColors = appColors,
                    pageBackground = pageBackground,
                    onQueryChange = { ui.exploreQuery = it },
                    onTrackClick = { track, matches ->
                        ui.currentTitle = track.title
                        ui.currentArtist = track.artist
                        ui.currentTrackId = track.id
                        ui.queueTracks = matches
                        onPlay(track, matches)
                        ui.mainTab = 0
                    }
                )
            }
            if (ui.mainTab == 4 && !ui.settingsOpen && !ui.settingsInfoOpen) {
                SettingsHomePage(
                    modifier = Modifier.weight(1f),
                    darkTheme = darkTheme,
                    appColors = appColors,
                    onSelectItem = { item ->
                        when (item) {
                            "播放与定时" -> { ui.settingsSection = 0; ui.settingsOpen = true }
                            "下载与存储" -> {
                                ui.settingsInfoAction = item
                                val selected = playerPrefs.getString("download_tree_uri", null)
                                ui.settingsMessage = "在线歌曲下载会保存到你选择的目录。当前目录：" + if (selected.isNullOrBlank()) "尚未设置" else "已设置"
                                ui.settingsInfoOpen = true
                            }
                            "关于千千静听" -> {
                                ui.settingsInfoAction = item
                                ui.updateStatus = "尚未检查更新"
                                ui.updateAvailable = false
                                ui.settingsInfoOpen = true
                            }
                            "播放体验" -> { ui.settingsSection = 3; ui.settingsOpen = true }
                            "设备与小窗" -> { ui.settingsSection = 5; ui.settingsOpen = true }
                            "音效与均衡器" -> { ui.settingsSection = 1; ui.settingsOpen = true }
                            "曲库与音乐来源" -> { ui.settingsSection = 2; ui.settingsOpen = true }
                            "歌词与字幕" -> { ui.settingsSection = 4; ui.settingsOpen = true }
                            "主题与背景" -> ui.themeDialogOpen = true
                            "播放统计" -> ui.historyOpen = true
                            else -> {
                                ui.settingsInfoAction = item
                                ui.settingsMessage = when (item) {
                                    "下载与存储" -> {
                                        val bytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
                                            (context.externalCacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)
                                        "当前临时缓存约 " + (bytes / 1024 / 1024) + " MB。清理只会删除临时缓存，不会删除本地音乐。"
                                    }
                                    "播放统计" -> {
                                        val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
                                        val total = ui.tracks.sumOf { stats.getInt("plays_" + it.id, 0) }
                                        val top = ui.tracks.sortedByDescending { stats.getInt("plays_" + it.id, 0) }.take(8)
                                            .filter { stats.getInt("plays_" + it.id, 0) > 0 }
                                            .joinToString("\n") { it.title + " · " + stats.getInt("plays_" + it.id, 0) + " 次" }
                                        "累计播放记录：$total 次\n\n常听歌曲：\n" + top.ifBlank { "暂无播放记录" }
                                    }
                                    else -> "当前版本暂无更多设置。"
                                }
                                ui.settingsInfoOpen = true
                            }
                        }
                    }
                )
            }
            if (ui.mainTab == 3) {
                Column(Modifier.weight(1f).fillMaxWidth().background(pageBackground).verticalScroll(rememberScrollState()).padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 96.dp)) {
                    Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFFF29A3D), Color(0xFFA94F12)))).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Settings, null, tint = Color.White)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("设置中心", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text("分类管理 · 独立设置页面", color = Color(0xFFFFE2C2), fontSize = 10.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    listOf("播放与定时", "音效与均衡器", "曲库与音乐来源", "播放体验", "设备与小窗", "歌词与字幕").forEachIndexed { index, label ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).background(appColors.surface, RoundedCornerShape(14.dp)).clickable { ui.settingsSection = when (label) { "播放与定时" -> 0; "音效与均衡器" -> 1; "曲库与音乐来源" -> 2; "播放体验" -> 3; "歌词与字幕" -> 4; else -> 5 }; ui.settingsOpen = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(when(index) { 0 -> Icons.Default.Timer; 1 -> Icons.Default.Equalizer; else -> Icons.Default.AccountCircle }, null, tint = appColors.primary, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(14.dp)); Text(label, Modifier.weight(1f), color = appColors.onSurface, fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = appColors.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(appColors.surface, RoundedCornerShape(14.dp)).clickable { ui.lyricsOpen = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Subtitles, null, tint = appColors.primary); Spacer(Modifier.width(14.dp)); Text("歌词设置", Modifier.weight(1f), color = appColors.onSurface, fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = appColors.onSurfaceVariant)
                    }
                }
            }
                } // full-height page scene; the floating capsule overlays it.
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 34.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                val tabItems = listOf(
                    Triple("播放", Icons.Default.GraphicEq, 0),
                    Triple("曲库", Icons.Default.LibraryMusic, 2),
                    Triple("设置", Icons.Default.Settings, 4)
                )
                val selectedIndex = tabItems.indexOfFirst { it.third == ui.mainTab }.coerceAtLeast(0)
                BoxWithConstraints(
                    Modifier.fillMaxWidth().height(62.dp)
                        .shadow(18.dp, RoundedCornerShape(32.dp), clip = false)
                        .clip(RoundedCornerShape(32.dp))
                        .liquidGlassBackdropSurface(darkTheme)
                        .border(1.dp, appColors.outline.copy(alpha = if (darkTheme) .38f else .48f), RoundedCornerShape(32.dp))
                        .padding(5.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { point ->
                                    val slot = size.width / 3f
                                    ui.mainTab = listOf(0, 2, 4)[(point.x / slot).toInt().coerceIn(0, 2)]
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val slot = size.width / 3f
                                    ui.mainTab = listOf(0, 2, 4)[(change.ui.position.x / slot).toInt().coerceIn(0, 2)]
                                }
                            )
                        }
                ) {
                    val tabWidth = maxWidth / 3
                    val indicatorOffset by androidx.compose.animation.core.animateDpAsState(
                        targetValue = tabWidth * selectedIndex,
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 520f),
                        label = "liquid-tab-ui.position"
                    )
                    val lensScale = remember { androidx.compose.animation.core.Animatable(1f) }
                    LaunchedEffect(selectedIndex) {
                        lensScale.snapTo(1.13f)
                        lensScale.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 720f))
                    }
                    Box(
                        Modifier.offset(x = indicatorOffset).width(tabWidth).fillMaxHeight()
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                            .shadow(8.dp, RoundedCornerShape(28.dp), clip = false)
                            .graphicsLayer { scaleX = lensScale.value; scaleY = 1f + (lensScale.value - 1f) * 0.62f }
                            .clip(RoundedCornerShape(28.dp))
                            .background(Brush.verticalGradient(listOf(
                                appColors.surfaceVariant.copy(alpha = if (darkTheme) .76f else .82f),
                                appColors.primary.copy(alpha = if (darkTheme) .20f else .10f),
                                appColors.surface.copy(alpha = if (darkTheme) .64f else .88f)
                            )))
                            .border(1.dp, appColors.outline.copy(alpha = if (darkTheme) .34f else .40f), RoundedCornerShape(28.dp))
                    )
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        tabItems.forEach { item ->
                            val selected = ui.mainTab == item.third
                            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp))
                                .clickable { ui.mainTab = item.third }.padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(item.second, contentDescription = item.first,
                                    tint = if (selected) appColors.primary else appColors.onSurfaceVariant, modifier = Modifier.size(21.dp))
                                Text(item.first, color = if (selected) appColors.primary else appColors.onSurfaceVariant,
                                    fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
                }
            }
            } // LocalLiquidGlassBackdrop provider
            if (ui.lyricsOpen) {
                val activeLyric = ui.lyrics.indexOfLast { it.timeMs + ui.lyricsOffsetMs <= ui.position }
                GlassAlertDialog(
                    containerColor = appColors.surface,
                    titleContentColor = appColors.onSurface,
                    textContentColor = appColors.onSurface,
                    onDismissRequest = { ui.lyricsOpen = false },
                    title = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("同步歌词", modifier = Modifier.weight(1f))
                        }
                    },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("歌词来源", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.width(8.dp))
                                val selectedTrackForLyrics = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }
                                    ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                                val localLyricsTrack = selectedTrackForLyrics?.source == "本地音乐"
                                val lyricSourceOptions = if (localLyricsTrack) {
                                    listOf("auto" to "自动选择", "local" to "本地歌词", "edited" to "手动编辑",
                                        "网易云音乐" to "网易云音乐", "LRCLIB" to "LRCLIB",
                                        "AMLL TTML（网易云/QQ 聚合）" to "AMLL TTML",
                                        "酷狗音乐" to "酷狗音乐", "QQ音乐" to "QQ音乐", "Lyrics.ovh" to "Lyrics.ovh")
                                } else listOf("auto" to "当前播放平台")
                                Box {
                                    TextButton(onClick = { ui.lyricsSourceMenu = true }) {
                                        Text(when (ui.lyricsSource) {
                                            "local" -> "本地歌词"; "edited" -> "手动编辑"; "LRCLIB" -> "LRCLIB"
                                            "网易云音乐" -> "网易云音乐"; "酷狗音乐" -> "酷狗音乐"; "QQ音乐" -> "QQ音乐"
                                            "Lyrics.ovh" -> "Lyrics.ovh"; "AMLL TTML（网易云/QQ 聚合）" -> "AMLL TTML"
                                            else -> if (localLyricsTrack) "自动选择" else "当前播放平台"
                                        })
                                        Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                    GlassDropdownMenu(expanded = ui.lyricsSourceMenu, onDismissRequest = { ui.lyricsSourceMenu = false }) {
                                        lyricSourceOptions.forEach { (value, label) ->
                                            DropdownMenuItem(text = { Text(label) }, onClick = {
                                                ui.lyricsSource = value
                                                ui.lyricsSourceMenu = false
                                                val prefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
                                                if (localLyricsTrack) prefs.edit().putString("source_$ui.currentTrackId", value).apply()
                                                val localUri = if (localLyricsTrack) prefs.getString("track_$ui.currentTrackId", null) else null
                                                val localRaw = localUri?.let { uri -> runCatching { context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull() }
                                                val lyricCache = LyricsCache(context)
                                                val onlineRaw = if (localLyricsTrack) {
                                                    selectedTrackForLyrics?.let { lyricCache.get(it, value) }
                                                        ?: lyricCache.get(ui.currentTrackId, value)
                                                        ?: selectedTrackForLyrics?.let { lyricCache.get(it, "LRCLIB") }
                                                        ?: lyricCache.get(ui.currentTrackId, "LRCLIB")
                                                        ?: prefs.getString("online_$ui.currentTrackId", null)
                                                } else selectedTrackForLyrics?.let { lyricCache.get(it, "auto") }
                                                val selectedRaw = if (localLyricsTrack) {
                                                    when (value) { "local" -> localRaw; "auto" -> localRaw ?: onlineRaw; else -> onlineRaw }
                                                } else onlineRaw
                                                ui.lyrics = selectedRaw?.let { LrcParser.parse(it) }.orEmpty()
                                                ui.enhancedLyrics = selectedRaw?.let { EnhancedLrcParser.parse(it) }.orEmpty()
                                                ui.plainLyricsText = if (ui.lyrics.isEmpty()) selectedRaw.orEmpty() else ""
                                                ui.translatedLines = emptyList()
                                                ui.lyricsMessage = if (selectedRaw == null) "当前来源暂无缓存歌词，请先匹配或导入。" else "已切换歌词来源"
                                            })
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = {
                                    ui.lyricEditorText = if (ui.plainLyricsText.isNotBlank()) ui.plainLyricsText else LrcEditor.serialize(ui.lyrics)
                                    ui.lyricEditorOpen = true
                                }) { Text("编辑歌词") }
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                colors = CardDefaults.cardColors(containerColor = appColors.surfaceVariant),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                    Text("歌词时间微调 · 实时预览", color = appColors.onSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("当前偏移：${if (ui.lyricsOffsetMs >= 0) "+" else ""}${ui.lyricsOffsetMs} ms", color = appColors.onSurface, fontSize = 12.sp)
                                    Slider(
                                        value = (ui.lyricsOffsetMs / 1000f).coerceIn(-10f, 10f),
                                        onValueChange = { value ->
                                            ui.lyricsOffsetMs = (value * 1000f).toLong()
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$ui.currentTrackId", ui.lyricsOffsetMs).apply()
                                        },
                                        valueRange = -10f..10f
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = {
                                            ui.lyricsOffsetMs -= 500L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$ui.currentTrackId", ui.lyricsOffsetMs).apply()
                                        }) { Text("提前 0.5 秒") }
                                        Text(" ${if (ui.lyricsOffsetMs >= 0) "+" else ""}${ui.lyricsOffsetMs} ms ", color = appColors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        TextButton(onClick = {
                                            ui.lyricsOffsetMs += 500L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$ui.currentTrackId", ui.lyricsOffsetMs).apply()
                                        }) { Text("延后 0.5 秒") }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                        TextButton(onClick = {
                                            ui.lyricsOffsetMs = 0L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$ui.currentTrackId", 0L).apply()
                                        }) { Text("恢复默认") }
                                    }
                                }
                            }
                            LyricsLinesList(
                                ui.lyrics = ui.lyrics,
                                ui.enhancedLyrics = ui.enhancedLyrics,
                                plainText = ui.plainLyricsText,
                                ui.translatedLines = ui.translatedLines,
                                positionMs = ui.position,
                                offsetMs = ui.lyricsOffsetMs,
                                colors = appColors
                            )
                            if (ui.lyrics.isNotEmpty()) {
                                OutlinedTextField(value = ui.translationEndpoint, onValueChange = {
                                    ui.translationEndpoint = it
                                    context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_endpoint", it).apply()
                                }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("LibreTranslate 服务 HTTPS 地址（可选）") })
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(value = ui.translationTarget, onValueChange = {
                                        ui.translationTarget = it
                                        context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_target", it).apply()
                                    }, modifier = Modifier.weight(1f).widthIn(min = 0.dp), singleLine = true, label = { Text("目标语言") })
                                    TextButton(modifier = Modifier.widthIn(min = 76.dp), contentPadding = PaddingValues(horizontal = 6.dp), enabled = !ui.translationLoading && ui.translationEndpoint.startsWith("https://"), onClick = {
                                        ui.translationLoading = true
                                        scope.launch {
                                            val result = runCatching { LyricsRepository.translate(ui.lyrics.joinToString("\n") { it.text }, ui.translationTarget, ui.translationEndpoint) }
                                            ui.translatedLines = result.getOrNull()?.lines().orEmpty()
                                            if (result.isSuccess) {
                                                val saved = org.json.JSONArray()
                                                ui.translatedLines.forEach { saved.put(it) }
                                                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_$ui.currentTrackId", saved.toString()).apply()
                                            }
                                            ui.lyricsMessage = result.exceptionOrNull()?.message ?: "翻译完成"
                                            ui.translationLoading = false
                                        }
                                    }) { Text(if (ui.translationLoading) "翻译中" else "翻译歌词") }
                                }
                            }
                            if (ui.lyricsMessage.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(ui.lyricsMessage, color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            }
                            if (ui.lyricsLoading) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (ui.onlineLyrics.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("在线搜索结果", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                                    items(ui.onlineLyrics) { item ->
                                        Text(item.title + " · " + item.artist,
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                val raw = item.syncedLyrics ?: item.plainLyrics.orEmpty()
                                                val parsed = LrcParser.parse(raw)
                                                ui.lyrics = parsed
                                                ui.enhancedLyrics = EnhancedLrcParser.parse(raw)
                                                ui.plainLyricsText = if (parsed.isEmpty()) raw else ""
                                                val lyricCache = LyricsCache(context)
                                                val selectedTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId }
                                                    ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                                                selectedTrack?.let { lyricCache.put(it, raw, "auto") }
                                                if (selectedTrack?.source == "本地音乐") {
                                                    context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                                                        .putString("online_$ui.currentTrackId", raw).putString("source_$ui.currentTrackId", item.source).apply()
                                                    lyricCache.put(ui.currentTrackId, raw, item.source)
                                                    lyricCache.put(ui.currentTrackId, raw, "auto")
                                                }
                                                ui.lyricsSource = item.source
                                                ui.lyricsOffsetMs = 0L
                                                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$ui.currentTrackId", 0L).apply()
                                                ui.translatedLines = emptyList()
                                                ui.lyricsMessage = if (item.syncedLyrics != null) "已应用并缓存同步歌词" else "已应用普通歌词（不保证逐句同步）"
                                                ui.lyricsCacheRevision++
                                                ui.onlineLyrics = emptyList()
                                            }.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Row {
                            TextButton(onClick = {
                                ui.lyricsLoading = true
                                ui.lyricsMessage = "正在自动匹配歌词…"
                                scope.launch {
                                    val selectedTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId } ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                                    val match = runCatching {
                                        selectedTrack?.let { if (it.source == "本地音乐") LyricsRepository.autoMatch(ui.currentTitle, ui.currentArtist, ui.duration.takeIf { d -> d > 0L }) else LyricsRepository.forOnlineTrack(it) }
                                    }.getOrNull()
                                    val raw = match?.syncedLyrics ?: match?.plainLyrics
                                    if (!raw.isNullOrBlank()) {
                                        ui.lyrics = LrcParser.parse(raw)
                                        ui.enhancedLyrics = EnhancedLrcParser.parse(raw)
                                        ui.plainLyricsText = if (ui.lyrics.isEmpty()) raw else ""
                                        val matchedSource = match?.source ?: selectedTrack?.source ?: "未知来源"
                                        selectedTrack?.let { LyricsCache(context).put(it, raw, "auto") }
                                        if (selectedTrack?.source == "本地音乐") {
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                                                .putString("online_$ui.currentTrackId", raw).putString("source_$ui.currentTrackId", matchedSource).apply()
                                            LyricsCache(context).put(ui.currentTrackId, raw, matchedSource)
                                            LyricsCache(context).put(ui.currentTrackId, raw, "auto")
                                        }
                                        ui.lyricsSource = matchedSource
                                        ui.lyricsOffsetMs = 0L
                                        ui.lyricsMessage = if (match?.syncedLyrics != null) "已自动匹配并缓存同步歌词" else "已匹配普通歌词（无逐句时间戳）"
                                    } else {
                                        ui.lyricsMessage = "未找到合适歌词，请手动搜索或导入 LRC。"
                                    }
                                    ui.lyricsLoading = false
                                }
                            }) { Text("自动匹配") }
                            TextButton(onClick = {
                                ui.lyricsLoading = true
                                val selectedTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId } ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                                ui.lyricsMessage = if (selectedTrack?.source == "本地音乐") "正在搜索本地歌曲的歌词补全来源…" else "正在从当前播放平台获取歌词…"
                                scope.launch {
                                    val results = if (selectedTrack?.source == "本地音乐") {
                                        runCatching { LyricsRepository.search(ui.currentTitle, ui.currentArtist, ui.duration.takeIf { it > 0L }) }.getOrDefault(emptyList())
                                    } else {
                                        val match = runCatching { selectedTrack?.let { LyricsRepository.forOnlineTrack(it) } }.getOrNull()
                                        if (match == null) emptyList() else listOf(match)
                                    }
                                    ui.onlineLyrics = results
                                    ui.lyricsLoading = false
                                    ui.lyricsMessage = if (results.isEmpty()) "当前来源暂未提供歌词；不会转用其他平台搜索。" else "当前来源找到 ${results.size} 条歌词"
                                }
                            }) { Text(if ((ui.queueTracks.firstOrNull { it.id == ui.currentTrackId } ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId })?.source == "本地音乐") "多源搜索" else "当前平台") }
                            TextButton(onClick = { lyricPicker.launch(arrayOf("*/*")) }) { Text("导入 LRC") }
                        }
                    },
                    dismissButton = { TextButton(onClick = { ui.lyricsOpen = false }) { Text("关闭") } }
                )
            }
            if (ui.fullScreenLyricsOpen) {
                FullScreenLyricsDialog(
                    title = ui.currentTitle,
                    artist = ui.currentArtist,
                    lines = ui.lyrics.map { it.text }.ifEmpty { ui.plainLyricsText.lines().filter { it.isNotBlank() } },
                    activeIndex = ui.lyrics.indexOfLast { it.timeMs + ui.lyricsOffsetMs <= ui.position },
                    onDismiss = { ui.fullScreenLyricsOpen = false }
                )
            }
            if (ui.lyricEditorOpen) {
                LyricsEditorDialog(
                    text = ui.lyricEditorText,
                    onTextChange = { ui.lyricEditorText = it },
                    onExport = { lyricExportLauncher.launch("${ui.currentTitle.ifBlank { "ui.lyrics" }}.lrc") },
                    onDismiss = { ui.lyricEditorOpen = false },
                    onSave = {
                        if (!LrcEditor.validate(ui.lyricEditorText)) {
                            ui.lyricsMessage = "歌词内容为空"
                        } else {
                            val editedTrack = ui.queueTracks.firstOrNull { it.id == ui.currentTrackId } ?: ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                            if (editedTrack?.source == "本地音乐") {
                                persistEditedLyrics(context, ui.currentTrackId, ui.lyricEditorText)
                                LyricsCache(context).put(editedTrack, ui.lyricEditorText, "auto")
                                ui.lyricsSource = "edited"
                            } else {
                                editedTrack?.let { LyricsCache(context).put(it, ui.lyricEditorText, "auto") }
                                ui.lyricsSource = "auto"
                            }
                            ui.lyricsCacheRevision++
                            ui.lyrics = LrcParser.parse(ui.lyricEditorText)
                            ui.enhancedLyrics = EnhancedLrcParser.parse(ui.lyricEditorText)
                            ui.plainLyricsText = if (ui.lyrics.isEmpty()) ui.lyricEditorText else ""
                            ui.lyricsMessage = "已保存当前歌曲的手动歌词"
                            ui.lyricEditorOpen = false
                        }
                    }
                )
            }
            ui.metadataEditTrack?.let { track ->
                SongMetadataEditorDialog(
                    track = track, colors = appColors,
                    title = ui.metadataTitle, artist = ui.metadataArtist, album = ui.metadataAlbum,
                    albumArtist = ui.metadataAlbumArtist, composer = ui.metadataComposer,
                    year = ui.metadataYear, trackNumber = ui.metadataTrackNumber, discNumber = ui.metadataDiscNumber,
                    onTitleChange = { ui.metadataTitle = it }, onArtistChange = { ui.metadataArtist = it },
                    onAlbumChange = { ui.metadataAlbum = it }, onAlbumArtistChange = { ui.metadataAlbumArtist = it },
                    onComposerChange = { ui.metadataComposer = it }, onYearChange = { ui.metadataYear = it },
                    onTrackNumberChange = { ui.metadataTrackNumber = it }, onDiscNumberChange = { ui.metadataDiscNumber = it },
                    autoFillLoading = ui.metadataAutoFillLoading,
                    message = ui.metadataMessage,
                    onAutoFill = {
                        if (!ui.metadataAutoFillLoading) {
                            ui.metadataAutoFillLoading = true
                            ui.metadataMessage = "正在按歌曲名、歌手、专辑和时长匹配网易云曲库…"
                            scope.launch {
                                val matchResult = runCatching {
                                    withContext(Dispatchers.IO) {
                                        val neteaseMatch = NeteaseApi.matchLocalTrack(
                                            track.title, track.artist, track.album, track.ui.duration,
                                            PlatformAuthStore.cookies(context, "netease")
                                        )
                                        val fallbackMatch = if (neteaseMatch == null || neteaseMatch.title.isBlank() ||
                                            neteaseMatch.artist.isBlank() || neteaseMatch.album.isBlank()) {
                                            OnlineMusicRepository.matchOtherPlatformTrack(track.title, track.artist, track.album, track.ui.duration)
                                        } else null
                                        neteaseMatch to fallbackMatch
                                    }
                                }
                                matchResult.onSuccess { pair ->
                                    val neteaseMatch = pair.first
                                    val fallbackMatch = pair.second
                                    val match = neteaseMatch ?: fallbackMatch
                                    if (match != null) {
                                        ui.metadataTitle = neteaseMatch?.title?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.title?.takeIf { it.isNotBlank() } ?: ui.metadataTitle
                                        ui.metadataArtist = neteaseMatch?.artist?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.artist?.takeIf { it.isNotBlank() } ?: ui.metadataArtist
                                        ui.metadataAlbum = neteaseMatch?.album?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.album?.takeIf { it.isNotBlank() } ?: ui.metadataAlbum
                                        val cover = neteaseMatch?.artworkUrl?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
                                            ?: fallbackMatch?.artworkUrl?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
                                        cover?.let {
                                            val enrichedTrack = track.copy(title = ui.metadataTitle, artist = ui.metadataArtist, album = ui.metadataAlbum, artworkUrl = it)
                                            ui.tracks = ui.tracks.map { item -> if (item.id == track.id) enrichedTrack else item }
                                            ui.queueTracks = ui.queueTracks.map { item -> if (item.id == track.id) enrichedTrack else item }
                                            playerPrefs.edit().putString("artwork_override_${track.id}", it).apply()
                                        }
                                        val source = neteaseMatch?.source ?: fallbackMatch?.source ?: "其他平台"
                                        ui.metadataMessage = "已匹配${source}曲库：${ui.metadataTitle} · ${ui.metadataArtist}。请核对后保存。"
                                    } else {
                                        ui.metadataMessage = "网易云、QQ 音乐和酷狗音乐均未找到足够可信的匹配结果，未自动修改任何字段。"
                                    }
                                }.onFailure { error ->
                                    ui.metadataMessage = "多平台匹配失败：${error.message ?: "网络错误"}"
                                }
                                ui.metadataAutoFillLoading = false
                            }
                        }
                    },
                    onDismiss = { ui.metadataEditTrack = null },
                    onSave = { ui.metadataPendingTrack = track; ui.metadataEditTrack = null; requestMetadataWrite(track) }
                )
            }
            if (ui.equalizerDialogOpen) {
                PlayerEqualizerDialog(
                    context = context,
                    colors = appColors,
                    audioEffects = audioEffects,
                    ui.effectsRefresh = ui.effectsRefresh,
                    ui.effectsEnabled = ui.effectsEnabled,
                    ui.bassStrength = ui.bassStrength,
                    ui.virtualizerStrength = ui.virtualizerStrength,
                    onDismiss = { ui.equalizerDialogOpen = false },
                    onRequestVisualizerPermission = onRequestVisualizerPermission,
                    onPersistBands = ::persistEqualizerBands,
                    onRefresh = { ui.effectsRefresh++ },
                    onEffectsEnabledChange = { enabled ->
                        ui.effectsEnabled = enabled
                        playerPrefs.edit().putBoolean("effects_enabled", enabled).apply()
                        audioEffects?.setEnabled(enabled)
                    },
                    onBassStrengthChange = { strength ->
                        ui.bassStrength = strength
                        playerPrefs.edit().putInt("bass_strength", strength.toInt()).apply()
                        audioEffects?.setBassStrength(strength.toInt())
                    },
                    onVirtualizerStrengthChange = { strength ->
                        ui.virtualizerStrength = strength
                        playerPrefs.edit().putInt("virtualizer_strength", strength.toInt()).apply()
                        audioEffects?.setVirtualizerStrength(strength.toInt())
                    }
                )
            }
            if (ui.historyOpen) {
                val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
                val historyIds = runCatching {
                    val saved = org.json.JSONArray(stats.getString("history_ids", "[]") ?: "[]")
                    List(saved.length()) { index -> saved.optLong(index) }.distinct()
                }.getOrDefault(emptyList())
                val historyTracks = historyIds.mapNotNull { id -> ui.tracks.firstOrNull { it.id == id } }
                GlassAlertDialog(
                    containerColor = appColors.surface,
                    onDismissRequest = { ui.historyOpen = false },
                    title = { Text("播放历史") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                            Text("最近播放 · ${historyTracks.size} 首", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            if (historyTracks.isEmpty()) {
                                Text("暂无播放历史。播放本地歌曲后会自动记录。", modifier = Modifier.padding(vertical = 20.dp), color = appColors.onSurfaceVariant)
                            } else {
                                LazyColumn {
                                    items(historyTracks, key = { it.id }) { track ->
                                        Row(Modifier.fillMaxWidth().clickable {
                                            ui.currentTitle = track.title
                                            ui.currentArtist = track.artist
                                            ui.currentTrackId = track.id
                                            ui.queueTracks = historyTracks
                                            onPlay(track, historyTracks)
                                            ui.historyOpen = false
                                            ui.mainTab = 0
                                        }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(track.title, color = appColors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(track.artist, color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                            }
                                            Text("${stats.getInt("plays_" + track.id, 0)} 次", color = appColors.onSurfaceVariant, fontSize = 10.sp)
                                            IconButton(onClick = {
                                                val updated = org.json.JSONArray().apply { historyIds.filterNot { it == track.id }.forEach(::put) }
                                                stats.edit().putString("history_ids", updated.toString()).apply()
                                                ui.statsRefresh++
                                            }) { Icon(Icons.Default.Close, "从历史记录移除", tint = appColors.onSurfaceVariant) }
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { stats.edit().putString("history_ids", "[]").apply(); ui.historyOpen = false; ui.statsRefresh++ }) { Text("清空历史") } },
                    dismissButton = { TextButton(onClick = { ui.historyOpen = false }) { Text("关闭") } }
                )
            }
            if (ui.settingsInfoOpen) {
                Column(Modifier.fillMaxSize().background(pageBackground).statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { ui.settingsInfoOpen = false }) { Icon(Icons.Default.ArrowBack, "返回", tint = appColors.onSurface) }
                        Column(Modifier.weight(1f)) {
                            Text(ui.settingsInfoAction, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("设置详情", fontSize = 11.sp, color = appColors.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = appColors.outlineVariant)
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (ui.settingsInfoAction == "下载与存储") {
                            Text(ui.settingsMessage, color = appColors.onSurface)
                            Text("已缓存大小：" + "%.2f".format(ui.cacheBytes / 1024.0 / 1024.0) + " MB", fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                            Text("缓存仅包含应用临时文件，不包含你下载保存的歌曲。", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Text("在线播放缓存上限 · ${ui.streamCacheLimitMb} MB", fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                            Slider(value = ui.streamCacheLimitMb.toFloat(), onValueChange = {
                                ui.streamCacheLimitMb = it.toInt()
                                playerPrefs.edit().putInt("stream_cache_limit_mb", ui.streamCacheLimitMb).apply()
                            }, valueRange = 128f..2048f, steps = 14)
                            Text("新上限在播放器服务下次启动时生效。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            HorizontalDivider()
                            Text("下载音质", fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                            Text("网易云音乐", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                    FilterChip(selected = ui.downloadAudioQuality == value, onClick = {
                                        ui.downloadAudioQuality = value
                                        playerPrefs.edit().putString("download_audio_quality", value).apply()
                                    }, label = { Text(label, fontSize = 10.sp) })
                                }
                            }
                            Text("哔哩哔哩", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("80" to "高音质", "64" to "较高", "32" to "标准", "16" to "流畅").forEach { (value, label) ->
                                    FilterChip(selected = ui.downloadBiliQuality == value, onClick = {
                                        ui.downloadBiliQuality = value
                                        playerPrefs.edit().putString("download_bili_quality", value).apply()
                                    }, label = { Text(label, fontSize = 10.sp) })
                                }
                            }
                            Text("下载音质与在线播放音质独立；平台权限不支持时会自动降档。QQ 音乐下载音质受其音源接口限制。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            HorizontalDivider()
                            Text("下载目录", fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                            Text("选择在线歌曲的保存位置。", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Text("并发下载数：$ui.downloadConcurrency", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Slider(value = ui.downloadConcurrency.toFloat(), onValueChange = {
                                ui.downloadConcurrency = it.toInt().coerceIn(1, 4)
                                playerPrefs.edit().putInt("download_concurrency", ui.downloadConcurrency).apply()
                            }, valueRange = 1f..4f, steps = 2)
                            Button(onClick = {
                                val onlineTracks = ui.queueTracks.filter { !it.sourceId.isNullOrBlank() && it.source in setOf(
                                    OnlineMusicRepository.PROVIDER_NETEASE, OnlineMusicRepository.PROVIDER_QQ, OnlineMusicRepository.PROVIDER_BILIBILI
                                ) }
                                if (playerPrefs.getString("download_tree_uri", null).isNullOrBlank()) {
                                    android.widget.Toast.makeText(context, "请先选择下载目录", android.widget.Toast.LENGTH_SHORT).show()
                                } else if (onlineTracks.isEmpty()) {
                                    android.widget.Toast.makeText(context, "当前播放队列没有可下载的在线歌曲", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    DownloadQueueManager.enqueue(context, onlineTracks)
                                    ui.downloadQueueRefresh++
                                    android.widget.Toast.makeText(context, "已加入 ${onlineTracks.size} 首歌曲", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("批量加入当前播放队列") }
                            Text("下载任务", fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                            val downloadTasks = remember(ui.downloadQueueRefresh) { DownloadQueueManager.tasks(context) }
                            if (downloadTasks.any { it.status in setOf("completed", "cancelled", "failed") }) {
                                TextButton(onClick = {
                                    val removed = DownloadQueueManager.clearFinished(context)
                                    ui.downloadQueueRefresh++
                                    ui.downloadMessage = "已清理 $removed 条已结束任务记录"
                                }) { Text("清理已结束任务") }
                            }
                            if (downloadTasks.isEmpty()) {
                                Text("暂无下载任务", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            } else {
                                downloadTasks.forEach { task ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(task.title, color = appColors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(when(task.status) {
                                                    "queued" -> "等待中"; "resolving" -> "获取音源"; "downloading" -> "下载中 · ${task.progress}%"
                                                    "paused" -> "已暂停"; "completed" -> "已完成"; "cancelled" -> "已取消"
                                                    else -> "失败：${task.error}"
                                                } + if (task.downloadedBytes > 0L) " · ${task.downloadedBytes / (1024 * 1024)} MB" else "",
                                                    color = appColors.onSurfaceVariant, fontSize = 11.sp, maxLines = 2)
                                            }
                                            if (task.status == "downloading" || task.status == "queued" || task.status == "resolving") {
                                                TextButton(onClick = { DownloadQueueManager.pause(context, task.id); ui.downloadQueueRefresh++ }) { Text("暂停") }
                                            } else if (task.status == "paused" || task.status == "failed" || task.status == "cancelled") {
                                                TextButton(onClick = { DownloadQueueManager.resume(context, task.id); ui.downloadQueueRefresh++ }) { Text("继续") }
                                            }
                                            if (task.status != "completed" && task.status != "cancelled" && task.status != "failed") {
                                                TextButton(onClick = { DownloadQueueManager.cancel(context, task.id); ui.downloadQueueRefresh++ }) { Text("取消") }
                                            }
                                            if (task.status in setOf("completed", "cancelled", "failed")) {
                                                TextButton(onClick = { DownloadQueueManager.remove(context, task.id); ui.downloadQueueRefresh++ }) { Text("移除") }
                                            }
                                        }
                                        if (task.totalBytes > 0) LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                    }
                                    HorizontalDivider(color = appColors.outlineVariant)
                                }
                            }
                        } else if (ui.settingsInfoAction == "关于千千静听") {
                            val packageInfo = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
                            Text("千千静听 · Android", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("版本：" + (packageInfo.versionName ?: "未知") + "（" + packageInfo.versionCode + "）", color = appColors.onSurface)
                            Text("经典音乐播放器的 Android 复刻版本。", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            HorizontalDivider()
                            Text(ui.updateStatus, color = appColors.onSurfaceVariant, fontSize = 12.sp)
                        } else {
                            Text(ui.settingsMessage, color = appColors.onSurface)
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        when (ui.settingsInfoAction) {
                            "关于千千静听" -> {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { ui.openSourceLicensesOpen = true }, modifier = Modifier.weight(1f)) { Text("开源许可") }
                                    Button(enabled = !ui.updateChecking, onClick = {
                                        ui.updateChecking = true
                                        ui.updateStatus = "正在检查更新…"
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    val connection = java.net.URL("https://api.github.com/repos/yanglin950915-sketch/QianqianPlayer/releases/latest").openConnection() as java.net.HttpURLConnection
                                                    connection.connectTimeout = 10000
                                                    connection.readTimeout = 10000
                                                    connection.setRequestProperty("Accept", "application/vnd.github+json")
                                                    connection.setRequestProperty("User-Agent", "QianqianPlayer-Android")
                                                    try {
                                                        if (connection.responseCode == 404) null
                                                        else org.json.JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                                                    } finally { connection.disconnect() }
                                                }
                                            }
                                            ui.updateChecking = false
                                            result.onSuccess { release ->
                                                if (release == null) {
                                                    ui.updateAvailable = false
                                                    ui.updateStatus = "暂未发布正式版本，可前往 GitHub Releases 查看发布信息。"
                                                } else {
                                                    val tag = release.optString("tag_name", "最新版本")
                                                    ui.updatePageUrl = release.optString("html_url", "https://github.com/yanglin950915-sketch/QianqianPlayer/releases")
                                                    val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
                                                    ui.updateAvailable = tag.trimStart('v', 'V') != current.trimStart('v', 'V')
                                                    ui.updateStatus = if (ui.updateAvailable) "发现版本：" + tag + "（当前：" + current + "）" else "当前已是最新发布版本：" + current
                                                }
                                            }.onFailure { ui.updateStatus = "检查更新失败：" + (it.message ?: "网络连接异常") }
                                        }
                                    }, modifier = Modifier.weight(1f)) { Text(if (ui.updateChecking) "检查中" else "检查更新") }
                                }
                                if (ui.updateAvailable) Button(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(ui.updatePageUrl))) } }, modifier = Modifier.fillMaxWidth()) { Text("前往下载") }
                            }
                            "下载与存储" -> {
                                OutlinedButton(onClick = { downloadTreePicker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("选择下载目录") }
                                OutlinedButton(onClick = { playerPrefs.edit().remove("download_tree_uri").apply(); ui.settingsMessage = "已清除下载目录设置" }, modifier = Modifier.fillMaxWidth()) { Text("清除下载目录") }
                                Button(onClick = {
                                    PlayerMediaCache.clear()
                                    runCatching {
                                        context.cacheDir.listFiles()?.filter { it.name != "stream_audio_cache" }?.forEach { it.deleteRecursively() }
                                        context.externalCacheDir?.deleteRecursively()
                                    }
                                    ui.cacheBytes = 0L
                                    ui.settingsMessage = "临时缓存已清理，不会删除下载目录中的音乐。"
                                }, modifier = Modifier.fillMaxWidth()) { Text("清理缓存") }
                            }
                            "备份与恢复" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { backupLauncher.launch("QianqianPlayer-backup.json") }, modifier = Modifier.weight(1f)) { Text("导出备份") }
                                Button(onClick = { restoreLauncher.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.weight(1f)) { Text("导入备份") }
                            }
                        }
                    }
                }
            }
            if (ui.openSourceLicensesOpen) {
                GlassAlertDialog(
                    containerColor = appColors.surface,
                    titleContentColor = appColors.onSurface,
                    textContentColor = appColors.onSurface,
                    onDismissRequest = { ui.openSourceLicensesOpen = false },
                    title = { Text("开源许可") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("本应用使用的主要开源组件：", fontWeight = FontWeight.SemiBold)
                            Text("AndroidX / Jetpack Compose — Apache License 2.0")
                            Text("Kotlin / kotlinx.coroutines — Apache License 2.0")
                            Text("AndroidX Media3 — Apache License 2.0")
                            Text("ZXing — Apache License 2.0")
                            Text("各组件版权归其原作者所有，完整许可文本请以对应项目仓库及发行包附带的许可文件为准。", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                        }
                    },
                    confirmButton = { TextButton(onClick = { ui.openSourceLicensesOpen = false }) { Text("关闭") } }
                )
            }
            if (ui.themeDialogOpen) {
                GlassAlertDialog(
                    modifier = Modifier.widthIn(max = 440.dp),
                    containerColor = appColors.surface,
                    onDismissRequest = { ui.themeDialogOpen = false },
                    title = { Text("主题与背景", color = appColors.onSurface) },
                    text = {
                        Column(
                            Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (startupSafeMode) {
                                Text(
                                    "检测到上次启动异常，已临时使用默认主题并停用自定义背景。崩溃记录保存在 Android/data/com.qianqian.player/files/startup-crash.txt。",
                                    color = appColors.onSurfaceVariant,
                                    fontSize = 11.sp
                                )
                                OutlinedButton(
                                    onClick = {
                                        playerPrefs.edit().remove("startup_safe_mode").apply()
                                        (context as? android.app.Activity)?.recreate()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("重新启用主题与背景功能") }
                                HorizontalDivider(color = appColors.outlineVariant)
                            }
                            Text("默认主题色", color = appColors.onSurface, fontWeight = FontWeight.SemiBold)
                            accentOptions.chunked(3).forEach { rowOptions ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowOptions.forEach { (id, label, color) ->
                                        Column(
                                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                                .background(appColors.surfaceVariant.copy(alpha = 0.55f))
                                                .clickable {
                                                    ui.themeAccentId = id
                                                    playerPrefs.edit().putString("theme_accent", id).apply()
                                                }.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(color),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (ui.themeAccentId == id) Icon(Icons.Default.Check, null, tint = Color.White)
                                            }
                                            Spacer(Modifier.height(5.dp))
                                            Text(label, color = appColors.onSurface, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                    repeat(3 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            HorizontalDivider(color = appColors.outlineVariant)
                            Text("自定义背景", color = appColors.onSurface, fontWeight = FontWeight.SemiBold)
                            Text("选择手机相册中的图片作为应用背景。图片会自动裁剪适配屏幕，不会改变播放器布局。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            if (ui.backgroundBitmap != null) {
                                Image(
                                    bitmap = ui.backgroundBitmap!!.asImageBitmap(),
                                    contentDescription = "背景预览",
                                    modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { backgroundPickerLauncher.launch(arrayOf("image/*")) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.PhotoLibrary, null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (ui.backgroundBitmap == null) "从相册选择" else "更换图片")
                                }
                                if (ui.backgroundUri != null) {
                                    TextButton(onClick = {
                                        ui.backgroundUri = null
                                        ui.backgroundBitmap = null
                                        playerPrefs.edit().remove("custom_background_uri").apply()
                                    }) { Text("恢复默认") }
                                }
                            }
                            if (ui.backgroundBitmap != null) {
Text("背景缩放 · %.1f×".format(ui.backgroundScale), color = appColors.onSurface, fontSize = 12.sp)
                                Slider(
                                    value = ui.backgroundScale,
                                    onValueChange = {
                                        ui.backgroundScale = it
                                        playerPrefs.edit().putFloat("background_scale", it).apply()
                                    },
                                    valueRange = 1f..1.8f
                                )
                            }
                            HorizontalDivider(color = appColors.outlineVariant)
                            Text("界面模式", color = appColors.onSurface, fontWeight = FontWeight.SemiBold)
                            listOf("system" to "跟随系统", "light" to "白天模式", "dark" to "夜间模式").forEach { (value, label) ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        ui.themeMode = value
                                        playerPrefs.edit().putString("theme_mode", value).apply()
                                    }.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = ui.themeMode == value, onClick = {
                                        ui.themeMode = value
                                        playerPrefs.edit().putString("theme_mode", value).apply()
                                    })
                                    Spacer(Modifier.width(8.dp))
                                    Text(label, color = appColors.onSurface)
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { ui.themeDialogOpen = false }) { Text("完成") } }
                )
            }
            if (ui.settingsOpen) {
                Column(Modifier.fillMaxSize().background(pageBackground).statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { ui.settingsOpen = false }) { Icon(Icons.Default.ArrowBack, "返回", tint = appColors.onSurface) }
                        Column(Modifier.weight(1f)) {
                            Text(mapOf(0 to "播放与定时", 1 to "音效与均衡器", 2 to "曲库与音乐来源", 3 to "播放体验", 4 to "歌词与字幕", 5 to "设备与小窗")[ui.settingsSection] ?: "设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("设置详情", fontSize = 11.sp, color = appColors.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = appColors.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                            if (ui.settingsSection == 0) {
                            Text("播放辅助", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("播放速度 · ${"%.2f".format(ui.playbackSpeed)}×", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Slider(
                                value = ui.playbackSpeed,
                                onValueChange = { value ->
                                    ui.playbackSpeed = value
                                    playerPrefs.edit().putFloat("playback_speed", value).apply()
                                },
                                valueRange = 0.5f..2f
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                    TextButton(
                                        onClick = {
                                            ui.playbackSpeed = speed
                                            playerPrefs.edit().putFloat("playback_speed", speed).apply()
                                        },
                                        contentPadding = PaddingValues(horizontal = 5.dp)
                                    ) { Text("${speed}×", fontSize = 10.sp) }
                                }
                            }
                            HorizontalDivider()
                            Text(if (ui.sleepDeadlineMs > 0L) "睡眠定时：剩余 ${ui.sleepRemainingMinutes} 分钟" else "睡眠定时器：未启用", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf(15, 30, 45, 60, 90).forEach { minutes ->
                                    TextButton(onClick = {
                                        ui.sleepDeadlineMs = System.currentTimeMillis() + minutes * 60_000L
                                        context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().putLong("sleep_deadline", ui.sleepDeadlineMs).apply()
                                    }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("${minutes}分", fontSize = 11.sp) }
                                }
                                TextButton(onClick = {
                                    ui.sleepDeadlineMs = 0L
                                    context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().remove("sleep_deadline").apply()
                                }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("取消", fontSize = 11.sp) }
                            }
                            HorizontalDivider()
                            }
                            if (ui.settingsSection == 3) {
                                ReplayGainSettingsPanel(
                                    enabled = ui.replayGainEnabled,
                                    albumMode = ui.replayGainAlbumMode,
                                    colors = appColors,
                                    currentTrackTitle = ui.tracks.firstOrNull { it.id == ui.currentTrackId }?.title.orEmpty(),
                                    scanBusy = ui.replayGainScanBusy,
                                    scanMessage = ui.replayGainScanMessage,
                                    onEnabledChange = {
                                        ui.replayGainEnabled = it
                                        playerPrefs.edit().putBoolean("replaygain_enabled", it).apply()
                                    },
                                    onAlbumModeChange = {
                                        ui.replayGainAlbumMode = it
                                        playerPrefs.edit().putBoolean("replaygain_album_mode", it).apply()
                                    },
                                    onScanCurrent = {
                                        val target = ui.tracks.firstOrNull { it.id == ui.currentTrackId }
                                        if (target == null) {
                                            ui.replayGainScanMessage = "当前没有可扫描的本地歌曲"
                                        } else if (!ui.replayGainScanBusy) {
                                            ui.replayGainScanBusy = true
                                            ui.replayGainScanMessage = "正在通过 Android 音频解码器扫描…"
                                            scope.launch {
                                                runCatching { ReplayGainScanner.scan(context, target.uri) }
                                                    .onSuccess { result ->
                                                        playerPrefs.edit()
                                                            .putFloat("replaygain_scan_gain_${target.id}", result.gainDb)
                                                            .putFloat("replaygain_scan_peak_${target.id}", result.peak)
                                                            .apply()
                                                        ui.replayGainScanMessage = "扫描完成：增益 ${"%+.1f".format(result.gainDb)} dB · 峰值 ${"%.3f".format(result.peak)}"
                                                        ui.replayGainScanRevision++
                                                    }
                                                    .onFailure { error ->
                                                        ui.replayGainScanMessage = "扫描失败：${error.message ?: "格式不受系统解码器支持"}"
                                                    }
                                                ui.replayGainScanBusy = false
                                            }
                                        }
                                    }
                                )
                                HorizontalDivider()
                                Text("播放淡入淡出", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("播放淡入淡出", color = appColors.onSurface)
                                        Text("播放、暂停、切歌时柔和过渡，避免突然起停。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.playbackFadeEnabled, onCheckedChange = {
                                        ui.playbackFadeEnabled = it
                                        playerPrefs.edit().putBoolean("playback_fade_enabled", it).apply()
                                    })
                                }
                                Text("过渡时长 · ${ui.playbackFadeDuration} ms", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Slider(value = ui.playbackFadeDuration.toFloat(), onValueChange = {
                                    ui.playbackFadeDuration = it.toInt()
                                    playerPrefs.edit().putInt("playback_fade_duration", ui.playbackFadeDuration).apply()
                                }, valueRange = 200f..3000f, enabled = ui.playbackFadeEnabled)
                                HorizontalDivider()
                                Text("在线音质优先级", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("网易云音乐", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = ui.preferredAudioQuality == value, onClick = {
                                            ui.preferredAudioQuality = value
                                            playerPrefs.edit().putString("audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = 10.sp) })
                                    }
                                }
                                Text("B站音质", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("80" to "高音质", "64" to "较高", "32" to "标准", "16" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = ui.preferredBiliQuality == value, onClick = {
                                            ui.preferredBiliQuality = value
                                            playerPrefs.edit().putString("bili_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = 10.sp) })
                                    }
                                }
                                Text("音质会按网络类型分别选择；若账号权限或曲目不支持，会自动向下回退。QQ 音乐目前由平台接口返回可用音源。", color = appColors.onSurfaceVariant, fontSize = 10.sp)
                                Text("Wi-Fi 在线音质", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = ui.wifiAudioQuality == value, onClick = {
                                            ui.wifiAudioQuality = value
                                            playerPrefs.edit().putString("wifi_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = 10.sp) })
                                    }
                                }
                                Text("移动网络在线音质", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = ui.mobileAudioQuality == value, onClick = {
                                            ui.mobileAudioQuality = value
                                            playerPrefs.edit().putString("mobile_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = 10.sp) })
                                    }
                                }
                                HorizontalDivider()
                                Text("下载网络策略", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("仅在 Wi-Fi 下下载", color = appColors.onSurface)
                                        Text("开启后，移动网络下会阻止当前歌曲下载。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.downloadOnlyWifi, onCheckedChange = {
                                        ui.downloadOnlyWifi = it
                                        playerPrefs.edit().putBoolean("download_only_wifi", it).apply()
                                    })
                                }
                                HorizontalDivider()
                            }
                            if (ui.settingsSection == 5) {
                                Text("小窗与后台播放", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("竖屏画中画窗口显示封面、歌曲信息、进度和播放控制。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                PipSettingRow(enabled = ui.pictureInPictureEnabled, onEnabledChange = { enabled ->
                                    ui.pictureInPictureEnabled = enabled
                                    playerPrefs.edit().putBoolean("pip_enabled", enabled).apply()
                                    onPipSettingChanged(enabled)
                                })
                                HorizontalDivider()
                                Text("音频焦点", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("允许与其他应用同时播放", color = appColors.onSurface)
                                        Text("开启后不主动抢占系统音频焦点，可与其他播放器、游戏或应用同时出声；部分应用仍可能自行暂停。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.mixWithOtherApps, onCheckedChange = { enabled ->
                                        ui.mixWithOtherApps = enabled
                                        playerPrefs.edit().putBoolean("mix_with_other_apps", enabled).apply()
                                        runCatching {
                                            context.startService(
                                                Intent(context, PlaybackService::class.java)
                                                    .setAction(PlaybackService.ACTION_UPDATE_AUDIO_FOCUS)
                                            )
                                        }
                                    })
                                }
                                HorizontalDivider()
                                Text("连续播放", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("无缝播放", color = appColors.onSurface)
                                        Text("连续播放队列时尽量减少曲目之间的空隙；具体效果受音源编码和解码器影响。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.gaplessPlayback, onCheckedChange = { enabled ->
                                        ui.gaplessPlayback = enabled
                                        playerPrefs.edit().putBoolean("gapless_playback", enabled).apply()
                                        runCatching {
                                            context.startService(
                                                Intent(context, PlaybackService::class.java)
                                                    .setAction(PlaybackService.ACTION_UPDATE_GAPLESS)
                                            )
                                        }
                                    })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("播放失败自动跳过", color = appColors.onSurface)
                                        Text("当前曲目解码或网络播放失败时，尝试继续播放队列下一首。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.autoSkipFailedTrack, onCheckedChange = {
                                        ui.autoSkipFailedTrack = it
                                        playerPrefs.edit().putBoolean("auto_skip_failed_track", it).apply()
                                    })
                                }
                                HorizontalDivider()
                                Text("蓝牙与车载", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("蓝牙耳机连接自动播放", color = appColors.onSurface)
                                        Text("检测到蓝牙耳机音频输出后，若队列中有歌曲则自动播放。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.headsetAutoPlay, onCheckedChange = {
                                        ui.headsetAutoPlay = it
                                        ui.bluetoothAutoPlay = it || ui.carAutoPlay
                                        playerPrefs.edit().putBoolean("bluetooth_headset_auto_play", it)
                                            .putBoolean("bluetooth_auto_play", ui.bluetoothAutoPlay).apply()
                                    })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("车载蓝牙连接自动播放", color = appColors.onSurface)
                                        Text("按蓝牙设备名称进行车载设备识别，部分车机可能需要手动调整。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.carAutoPlay, onCheckedChange = {
                                        ui.carAutoPlay = it
                                        ui.bluetoothAutoPlay = it || ui.headsetAutoPlay
                                        playerPrefs.edit().putBoolean("bluetooth_car_auto_play", it)
                                            .putBoolean("bluetooth_auto_play", ui.bluetoothAutoPlay).apply()
                                    })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("耳机/蓝牙断开自动暂停", color = appColors.onSurface)
                                        Text("由 Android 音频设备状态处理，避免拔出耳机后继续外放。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF27834A))
                                }
                                HorizontalDivider()
                                Text("蓝牙外接歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("播放器会向系统媒体会话提供歌曲标题、歌手和专辑信息。标准蓝牙车机通常不支持歌词字段；歌词显示需要车机厂商协议支持，无法由播放器单方面保证。", color = appColors.onSurfaceVariant, fontSize = 11.sp)

                            }
                            if (ui.settingsSection == 4) {
                                Text("歌词显示", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("当前歌词字号 · ${ui.lyricFontSizeSp} sp", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Slider(value = ui.lyricFontSizeSp.toFloat(), onValueChange = {
                                    ui.lyricFontSizeSp = it.toInt()
                                    playerPrefs.edit().putInt("lyric_font_size", ui.lyricFontSizeSp).apply()
                                }, valueRange = 13f..28f, steps = 14)
                                Text("歌词行距 · ${ui.lyricLineSpacingDp} dp", color = appColors.onSurfaceVariant, fontSize = 12.sp)
                                Slider(value = ui.lyricLineSpacingDp.toFloat(), onValueChange = {
                                    ui.lyricLineSpacingDp = it.toInt()
                                    playerPrefs.edit().putInt("lyric_line_spacing", ui.lyricLineSpacingDp).apply()
                                }, valueRange = 0f..24f, steps = 11)
                                HorizontalDivider()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("显示已匹配的翻译歌词", color = appColors.onSurface)
                                        Text("仅在当前歌曲存在对应翻译时显示，不会自动生成翻译。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.showLyricTranslation, onCheckedChange = {
                                        ui.showLyricTranslation = it
                                        playerPrefs.edit().putBoolean("show_lyric_translation", it).apply()
                                    })
                                }
                                Text("通知栏歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("在通知栏显示当前歌词", color = appColors.onSurface)
                                        Text("与当前播放进度同步；Android 13 及以上需要通知权限。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.notificationLyricsEnabled, onCheckedChange = { enabled ->
                                        if (enabled && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                            (context as? ComponentActivity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7702)
                                        }
                                        ui.notificationLyricsEnabled = enabled
                                    })
                                }
                                Text("悬浮歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("显示桌面悬浮歌词", color = appColors.onSurface)
                                        Text("需要允许千千静听显示在其他应用上层；关闭开关即可移除悬浮窗。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                    }
                                    Switch(checked = ui.floatingLyricsEnabled, onCheckedChange = { enabled ->
                                        if (enabled && !android.provider.Settings.canDrawOverlays(context)) {
                                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + context.packageName))
                                            runCatching { context.startActivity(intent) }
                                        }
                                        ui.floatingLyricsEnabled = enabled
                                    })
                                }
                                HorizontalDivider()
                                Text("歌词来源与同步", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("歌词来源选择、单曲时间偏移和歌词重新匹配可在播放页的歌词面板中操作；每首歌曲的偏移会单独保存。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                                Text("悬浮歌词与车机歌词取决于系统悬浮窗授权和车机协议，本版本不会显示无法保证生效的开关。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            }
                            if (ui.settingsSection == 1) {
                                EqualizerSettingsPanel(
                                    context = context, colors = appColors, audioEffects = audioEffects,
                                    ui.effectsRefresh = ui.effectsRefresh, ui.effectsEnabled = ui.effectsEnabled,
                                    ui.bassStrength = ui.bassStrength, ui.virtualizerStrength = ui.virtualizerStrength,
                                    onRequestVisualizerPermission = onRequestVisualizerPermission,
                                    onPersistBands = ::persistEqualizerBands,
                                    onRefresh = { ui.effectsRefresh++ },
                                    onEffectsEnabledChange = { enabled ->
                                        ui.effectsEnabled = enabled
                                        playerPrefs.edit().putBoolean("effects_enabled", enabled).apply()
                                        audioEffects?.setEnabled(enabled)
                                    },
                                    onBassStrengthChange = { strength ->
                                        ui.bassStrength = strength
                                        playerPrefs.edit().putInt("bass_strength", strength.toInt()).apply()
                                        audioEffects?.setBassStrength(strength.toInt())
                                    },
                                    onVirtualizerStrengthChange = { strength ->
                                        ui.virtualizerStrength = strength
                                        playerPrefs.edit().putInt("virtualizer_strength", strength.toInt()).apply()
                                        audioEffects?.setVirtualizerStrength(strength.toInt())
                                    }
                                )
                            }
                            if (ui.settingsSection == 2) {
                            Text("本地歌单与分轨", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("兼容常见 M3U/M3U8 歌单；CUE 可将整张无损专辑按 INDEX 时间拆分为独立曲目。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { m3uImportLauncher.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/x-mpegURL", "text/plain", "*/*")) }, modifier = Modifier.weight(1f)) { Text("导入 M3U") }
                                OutlinedButton(onClick = { m3uExportLauncher.launch((ui.activePlaylist.takeIf { it !in listOf("本地音乐", "我喜欢的音乐") } ?: "千千静听歌单") + ".m3u") }, modifier = Modifier.weight(1f)) { Text("导出当前歌单") }
                            }
                            Button(onClick = { cueImportLauncher.launch(arrayOf("application/x-cue", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("导入 CUE 并生成分轨") }
                            if (ui.settingsMessage.isNotBlank()) Text(ui.settingsMessage, color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            HorizontalDivider()
                            Text("第三方平台账号", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            listOf("netease" to "网易云音乐", "qq" to "QQ音乐", "kugou" to "酷狗音乐", "bilibili" to "哔哩哔哩").forEach { (provider, label) ->
                                val account = remember(ui.accountRefresh, provider) { PlatformAuthStore.state(context, provider) }
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 7.dp)
                                        .background(appColors.surfaceVariant, RoundedCornerShape(14.dp)).padding(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(label, fontWeight = FontWeight.SemiBold, color = appColors.onSurface)
                                            Text(
                                                if (account.loggedIn) {
                                                    if (provider == "qq" || provider == "kugou") "已获取登录凭据 · ${account.accountName}"
                                                    else "已登录 · ${account.accountName}"
                                                } else "未登录",
                                                color = if (account.loggedIn) Color(0xFF27834A) else appColors.onSurfaceVariant,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (account.loggedIn) {
                                            TextButton(onClick = {
                                                PlatformAuthStore.logout(context, provider)
                                                ui.accountRefresh++
                                                ui.authMessage = "$label 已退出登录"
                                            }) { Text("退出") }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (provider == "netease") {
                                            OutlinedButton(onClick = { ui.neteasePasswordDialogOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text("手机号/密码", fontSize = 10.sp) }
                                        }
                                        if (provider == "netease" || provider == "bilibili") {
                                            Button(
                                                onClick = { launchPlatformLogin(provider, "qr") },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) { Text("扫码登录", fontSize = 11.sp) }
                                        }
                                        OutlinedButton(
                                            onClick = { launchPlatformLogin(provider, "web") },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) { Text("网页登录", fontSize = 11.sp) }
                                        TextButton(onClick = {
                                            ui.cookieImportProvider = provider
                                            ui.cookieImportText = ""
                                            ui.cookieDialogOpen = true
                                        }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                            Text("导入 Cookie", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            if (ui.authBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (ui.authMessage.isNotBlank()) {
                                Text(ui.authMessage, color = appColors.onSurface, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            Text(
                                "网易云和哔哩哔哩支持扫码登录；QQ 音乐与酷狗音乐使用官方网页登录并读取完整 Cookie 字段。凭据使用 Android Keystore 加密保存在本机；QQ/酷狗当前仅校验必要凭据字段，不代表 VIP 音频播放权限。",
                                color = appColors.onSurfaceVariant, fontSize = 11.sp
                            )
                            Text(
                                "当前完成账号登录与凭据保存；平台曲库搜索、歌单和完整音频播放仍需分别接通对应适配器，不会把登录成功误报为播放已接通。",
                                color = appColors.onSurfaceVariant, fontSize = 11.sp
                            )
                            }

                        }

                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { ui.settingsOpen = false }) { Text("完成") }
                    }
                }
            }
            if (ui.neteasePasswordDialogOpen) {
                GlassAlertDialog(
                    onDismissRequest = { ui.neteasePasswordDialogOpen = false; ui.neteasePassword = "" },
                    title = { Text("网易云音乐 · 手机号密码登录") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("登录请求通过网易云 WebAPI 加密传输；密码只用于本次请求，不会保存在本机。若账号触发风控，请改用扫码登录。", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = ui.neteaseCountryCode, onValueChange = { ui.neteaseCountryCode = it.filter(Char::isDigit).take(4) }, modifier = Modifier.width(88.dp), singleLine = true, label = { Text("区号") })
                                OutlinedTextField(value = ui.neteasePhone, onValueChange = { ui.neteasePhone = it }, modifier = Modifier.weight(1f), singleLine = true, label = { Text("手机号") })
                            }
                            OutlinedTextField(value = ui.neteasePassword, onValueChange = { ui.neteasePassword = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("密码") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                        }
                    },
                    confirmButton = { TextButton(enabled = ui.neteasePhone.isNotBlank() && ui.neteasePassword.isNotBlank() && !ui.authBusy, onClick = { loginNeteaseWithPassword() }) { Text("登录") } },
                    dismissButton = { TextButton(onClick = { ui.neteasePasswordDialogOpen = false; ui.neteasePassword = "" }) { Text("取消") } }
                )
            }
            if (ui.cookieDialogOpen) {
                GlassAlertDialog(
                    onDismissRequest = { ui.cookieDialogOpen = false },
                    title = { Text("导入" + (mapOf("netease" to "网易云音乐", "bilibili" to "哔哩哔哩", "qq" to "QQ音乐", "kugou" to "酷狗音乐")[ui.cookieImportProvider] ?: "平台") + " Cookie") },
                    text = {
                        Column {
                            Text("粘贴从你本人已登录的浏览器复制的 Cookie 请求头。应用会先校验账号，再加密保存。", fontSize = 12.sp, color = appColors.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = ui.cookieImportText,
                                onValueChange = { ui.cookieImportText = it },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                                maxLines = 5,
                                placeholder = { Text("Cookie: key=value; key2=value2") }
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = ui.cookieImportText.isNotBlank() && !ui.authBusy,
                            onClick = {
                                val cookies = PlatformAuthStore.parseCookieHeader(ui.cookieImportText)
                                ui.cookieDialogOpen = false
                                importPlatformCookies(ui.cookieImportProvider, cookies)
                            }
                        ) { Text("校验并保存") }
                    },
                    dismissButton = {
                        TextButton(onClick = { ui.cookieDialogOpen = false }) { Text("取消") }
                    }
                )
            }
            if (ui.queueOpen) {
                GlassAlertDialog(
                    containerColor = appColors.surface,
                    titleContentColor = appColors.onSurface,
                    textContentColor = appColors.onSurfaceVariant,
                    onDismissRequest = { ui.queueOpen = false },
                    title = { Text("播放队列（${ui.queueTracks.size} 首）") },
                    text = {
                        LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                            itemsIndexed(ui.queueTracks, key = { _, item -> item.id }) { index, queued ->
                                QueueReorderRow(
                                    track = queued,
                                    index = index,
                                    onClick = {
                                        ui.currentTitle = queued.title
                                        ui.currentArtist = queued.artist
                                        ui.currentTrackId = queued.id
                                        onPlay(queued, ui.queueTracks)
                                        ui.queueOpen = false
                                    },
                                    onMove = { targetIndex ->
                                        val fromIndex = ui.queueTracks.indexOfFirst { it.id == queued.id }
                                        if (fromIndex >= 0 && targetIndex in ui.queueTracks.indices && targetIndex != fromIndex) {
                                            val reordered = ui.queueTracks.toMutableList().apply {
                                                add(targetIndex, removeAt(fromIndex))
                                            }
                                            ui.queueTracks = reordered
                                            player()?.moveMediaItem(fromIndex, targetIndex)
                                            playerPrefs.edit()
                                                .putString("last_queue_ids", org.json.JSONArray().apply { reordered.forEach { put(it.id) } }.toString())
                                                .putString("last_queue_tracks", writeCatalogTracks(reordered))
                                                .apply()
                                        }
                                    },
                                    onRemove = {
                                        val removeIndex = ui.queueTracks.indexOfFirst { it.id == queued.id }
                                        if (removeIndex >= 0) {
                                            val remaining = ui.queueTracks.toMutableList().apply { removeAt(removeIndex) }
                                            ui.queueTracks = remaining
                                            player()?.removeMediaItem(removeIndex)
                                            playerPrefs.edit()
                                                .putString("last_queue_ids", org.json.JSONArray().apply { remaining.forEach { put(it.id) } }.toString())
                                                .putString("last_queue_tracks", writeCatalogTracks(remaining))
                                                .apply()
                                        }
                                    },
                                    artistColor = appColors.onSurfaceVariant
                                )
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { ui.queueOpen = false }) { Text("关闭") } }
                )
            }
        }
}
}
}

@Composable
private fun LocalTrackSearchPage(
    modifier: Modifier = Modifier,
    tracks: List<Track>,
    query: String,
    lyricsCacheRevision: Int,
    appColors: ColorScheme,
    pageBackground: Color,
    onQueryChange: (String) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lyricPrefs = remember(context) { context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE) }
    var searchScope by remember { mutableStateOf("全部") }
    var sortMode by remember { mutableStateOf("匹配度") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val searchScopes = listOf("全部", "歌曲", "歌手", "专辑", "歌词", "文件夹")
    val sortModes = listOf("匹配度", "歌曲名", "歌手", "专辑", "时长")
    val matches = remember(tracks, query, searchScope, sortMode, lyricPrefs, lyricsCacheRevision) {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val filtered = tracks.filter { track ->
            val fields = when (searchScope) {
                "歌曲" -> listOf(track.title)
                "歌手" -> listOf(track.artist)
                "专辑" -> listOf(track.album)
                "歌词" -> listOf(
                    lyricPrefs.getString("online_${track.id}", "").orEmpty(),
                    lyricPrefs.getString("edited_${track.id}", "").orEmpty(),
                    LyricsCache(context).get(track, "auto").orEmpty()
                )
                "文件夹" -> listOf(track.folder)
                else -> listOf(
                    track.title, track.artist, track.album, track.folder,
                    lyricPrefs.getString("online_${track.id}", "").orEmpty(),
                    lyricPrefs.getString("edited_${track.id}", "").orEmpty(),
                    LyricsCache(context).get(track, "auto").orEmpty()
                )
            }
            terms.isEmpty() || terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
        }
        when (sortMode) {
            "歌曲名" -> filtered.sortedBy { it.title.lowercase() }
            "歌手" -> filtered.sortedWith(compareBy<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
            "专辑" -> filtered.sortedWith(compareBy<Track> { it.album.lowercase() }.thenBy { it.title.lowercase() })
            "时长" -> filtered.sortedByDescending { it.duration }
            else -> filtered.sortedWith(
                compareByDescending<Track> { track ->
                    if (terms.isEmpty()) 0 else terms.sumOf { term ->
                        (when {
                            track.title.equals(term, true) -> 100
                            track.title.startsWith(term, true) -> 60
                            track.title.contains(term, true) -> 40
                            track.artist.equals(term, true) -> 35
                            track.artist.contains(term, true) -> 25
                            track.album.contains(term, true) -> 15
                            track.folder.contains(term, true) -> 5
                            else -> 0
                        }).toLong()
                    }
                }.thenBy { it.title.lowercase() }
            )
        }
    }
    Column(modifier.fillMaxWidth().background(pageBackground).padding(14.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFFF29A3D), Color(0xFFA94F12))))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, tint = Color.White)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("音乐搜索", color = appColors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("歌曲 · 歌手 · 专辑 · 歌词 · 文件夹", color = Color(0xFFFFE2C2), fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索歌曲、歌手、专辑或歌词") },
            leadingIcon = { Icon(Icons.Default.Search, null) }
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索结果：${matches.size} 首", color = appColors.onSurfaceVariant,
                fontSize = 12.sp, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            Box {
                TextButton(onClick = { sortMenuOpen = true }) {
                    Icon(Icons.Default.Sort, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(sortMode, fontSize = 11.sp)
                }
                DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                    sortModes.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode) },
                            onClick = { sortMode = mode; sortMenuOpen = false },
                            leadingIcon = if (sortMode == mode) ({ Icon(Icons.Default.Check, null) }) else null
                        )
                    }
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
            items(searchScopes) { scope ->
                FilterChip(
                    selected = searchScope == scope,
                    onClick = { searchScope = scope },
                    label = { Text(scope, fontSize = 11.sp) }
                )
            }
        }
        LazyColumn {
            items(matches, key = { it.id }) { track ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp)).background(appColors.surface)
                        .clickable { onTrackClick(track, matches) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtwork(track, Modifier.size(46.dp), appColors.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist + " · " + track.album, color = appColors.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (track.folder.isNotBlank()) {
                            Text(track.folder, color = appColors.onSurfaceVariant.copy(alpha = .72f), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(formatDuration(track.duration), color = appColors.onSurfaceVariant, fontSize = 11.sp)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun DiscoverMusicPage(
    modifier: Modifier = Modifier,
    pageBackground: Color,
    appColors: androidx.compose.material3.ColorScheme,
    darkTheme: Boolean,
    provider: String,
    query: String,
    results: List<Track>,
    featured: List<OnlinePlaylist>,
    featuredLoading: Boolean,
    loading: Boolean,
    message: String,
    radar: List<Track>,
    newRank: List<Track>,
    hotRank: List<Track>,
    localTracks: List<Track>,
    onProviderChange: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onPlaylistClick: (OnlinePlaylist) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit
) {
    Column(modifier.fillMaxWidth().background(pageBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("发现音乐", color = appColors.onSurface, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("为你推荐 · 歌单 · 榜单 · 本地收藏", color = appColors.onSurfaceVariant, fontSize = 12.sp)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "刷新", tint = appColors.onSurfaceVariant) }
        }
        OutlinedTextField(
            value = query, onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, shape = RoundedCornerShape(18.dp),
            placeholder = { Text("搜索歌曲、歌手或专辑") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    if (query.isNotBlank()) {
                        IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, "清空")
                        }
                    }
                    IconButton(enabled = query.isNotBlank() && !loading, onClick = onSearch, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Search, "搜索")
                    }
                }
            }
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(OnlineMusicRepository.PROVIDER_ALL, OnlineMusicRepository.PROVIDER_NETEASE, OnlineMusicRepository.PROVIDER_QQ, OnlineMusicRepository.PROVIDER_KUGOU, OnlineMusicRepository.PROVIDER_BILIBILI)) { itemProvider ->
                        FilterChip(selected = provider == itemProvider, onClick = { onProviderChange(itemProvider) },
                            label = { Text(itemProvider, fontSize = 12.sp) },
                            leadingIcon = if (provider == itemProvider) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null)
                    }
                }
            }
            if (query.isBlank()) {
                item { CatalogPlaylistSection(playlists = featured, loading = featuredLoading, onPlaylistClick = onPlaylistClick) }
                item { CatalogTrackSection("雷达", "网易云音乐 · 个性化推荐", radar, onTrackClick) }
                item { CatalogTrackSection("新歌榜", "网易云音乐 · 云音乐新歌榜", newRank, onTrackClick) }
                item { CatalogTrackSection("热歌榜", "网易云音乐 · 云音乐热歌榜", hotRank, onTrackClick) }
                item {
                    val stats = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
                    val hotTracks = localTracks.sortedByDescending { stats.getInt("plays_" + it.id, 0) }.take(8)
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("最近常听", color = appColors.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f)); Text("本机播放记录", color = appColors.onSurfaceVariant, fontSize = 11.sp)
                        }
                        if (hotTracks.isEmpty()) {
                            Text("播放记录累积后，这里会自动整理常听歌曲。", color = appColors.onSurfaceVariant, fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(appColors.surface).padding(16.dp))
                        } else hotTracks.forEachIndexed { index, track ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .border(1.dp, appColors.outlineVariant, RoundedCornerShape(14.dp))
                                .background(appColors.surface.copy(alpha = if (darkTheme) .48f else .72f))
                                .clickable { onTrackClick(track, hotTracks) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text((index + 1).toString(), color = appColors.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(25.dp))
                                TrackArtwork(track, Modifier.size(42.dp), appColors.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, color = appColors.onSurface, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, color = appColors.onSurfaceVariant, fontSize = 10.sp)
                                }
                                Icon(Icons.Default.PlayArrow, null, tint = appColors.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索结果", color = appColors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f)); Text(message, color = appColors.onSurfaceVariant, fontSize = 10.sp)
                    }
                }
                items(results, key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(appColors.surface)
                        .clickable { onTrackClick(track, results) }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TrackArtwork(track, Modifier.size(46.dp), appColors.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = appColors.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist + " · " + track.album, color = appColors.onSurfaceVariant, fontSize = 11.sp, maxLines = 1)
                            Text(track.source, color = appColors.primary, fontSize = 9.sp)
                        }
                        Icon(Icons.Default.PlayCircle, "播放", tint = appColors.primary)
                    }
                }
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun SettingsHomePage(
    modifier: Modifier = Modifier,
    darkTheme: Boolean,
    appColors: ColorScheme,
    onSelectItem: (String) -> Unit
) {
    val settingsItems = listOf(
        Triple("播放与定时", "播放模式、睡眠定时、播放行为", Icons.Default.PlayCircle),
        Triple("播放体验", "淡入淡出、重播增益、在线音质与下载策略", Icons.Default.Tune),
        Triple("设备与小窗", "竖屏画中画、音频焦点、蓝牙与车载控制", Icons.Default.Smartphone),
        Triple("音效与均衡器", "十段均衡器、预设、低音增强、环绕声", Icons.Default.Equalizer),
        Triple("歌词与字幕", "歌词来源、同步偏移、翻译、歌词显示", Icons.Default.Subtitles),
        Triple("曲库与音乐来源", "在线曲库、音乐平台、搜索与来源管理", Icons.Default.LibraryMusic),
        Triple("下载与存储", "下载目录、缓存管理、离线音乐", Icons.Default.Download),
        Triple("播放统计", "收听记录、歌曲/歌手统计与报告", Icons.Default.BarChart),
        Triple("主题与背景", "默认主题色、自定义背景与显示模式", Icons.Default.Brush),
        Triple("关于千千静听", "版本信息、开源许可与更新", Icons.Default.Info)
    )
    var settingsSearch by remember { mutableStateOf("") }
    Column(modifier.fillMaxWidth().background(appColors.surface.copy(alpha = 0.01f))) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("设置", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = appColors.onSurface)
                Text("千千静听播放器设置", fontSize = 11.sp, color = appColors.onSurfaceVariant)
            }
        }
        OutlinedTextField(
            value = settingsSearch,
            onValueChange = { settingsSearch = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            singleLine = true,
            placeholder = { Text("搜索设置") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (settingsSearch.isNotEmpty()) {
                    IconButton(onClick = { settingsSearch = "" }) { Icon(Icons.Default.Close, "清除") }
                }
            }
        )
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp)
        ) {
            val visibleItems = settingsItems.filter {
                settingsSearch.isBlank() || it.first.contains(settingsSearch, true) || it.second.contains(settingsSearch, true)
            }
            items(visibleItems) { item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .background(appColors.surface, RoundedCornerShape(14.dp))
                        .clickable { onSelectItem(item.first) }
                        .padding(horizontal = 13.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(38.dp).background(
                            if (darkTheme) Color(0xFF4A2C19) else Color(0xFFFCE8D4),
                            RoundedCornerShape(11.dp)
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(item.third, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.first, color = appColors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(item.second, color = appColors.onSurfaceVariant, fontSize = 11.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = appColors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CatalogPlaylistSection(
    playlists: List<OnlinePlaylist>,
    loading: Boolean,
    onPlaylistClick: (OnlinePlaylist) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("推荐歌单", color = MaterialTheme.colorScheme.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(if (loading) "正在更新" else "为你精选", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        if (playlists.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = .55f)).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.QueueMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (loading) "正在整理推荐歌单…" else "暂时没有推荐歌单，稍后刷新试试。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
                items(playlists, key = { it.source + "_" + it.id }) { playlist ->
                    Column(
                        Modifier.width(148.dp).clip(RoundedCornerShape(16.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = .58f))
                            .clickable { onPlaylistClick(playlist) }.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
                            OnlinePlaylistCover(playlist.coverUrl, Modifier.fillMaxSize(), MaterialTheme.colorScheme.primary)
                            Box(Modifier.align(Alignment.BottomEnd).padding(7.dp)
                                .background(Color.Black.copy(alpha = .56f), CircleShape).padding(5.dp)) {
                                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                        Text(playlist.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
                        Text("${playlist.trackCount} 首 · ${playlist.creator.ifBlank { playlist.source }}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackArtwork(track: Track, modifier: Modifier = Modifier, fallbackTint: Color) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var bitmap by remember(track.id, track.source, track.artworkUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(track.id, track.source, track.artworkUrl, track.uri) {
        bitmap = ArtworkRepository.load(
            context, track.id, track.title, track.artist, track.artworkUrl,
            track.uri.takeIf { track.source == "本地音乐" && it.scheme == "content" },
            allowExternalLookup = track.source == "本地音乐"
        )
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "${track.title}专辑封面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (!track.artworkUrl.isNullOrBlank()) {
            OnlinePlaylistCover(track.artworkUrl.orEmpty(), Modifier.fillMaxSize(), fallbackTint)
        } else {
            Icon(Icons.Default.Album, null, tint = fallbackTint, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun OnlinePlaylistCover(url: String, modifier: Modifier = Modifier, fallbackTint: Color) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                try {
                    connection.connectTimeout = 8000
                    connection.readTimeout = 10000
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                    connection.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = "歌单封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Default.QueueMusic, null, tint = fallbackTint, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun CatalogTrackSection(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    onPlay: (Track, List<Track>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
        if (tracks.isEmpty()) {
            Text("榜单暂时不可用，请检查网络或网易云账号状态。",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .padding(14.dp))
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(end = 4.dp)) {
                items(tracks.take(12), key = { it.id }) { track ->
                    Column(
                        Modifier.width(132.dp).clip(RoundedCornerShape(15.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(15.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = .56f))
                            .clickable { onPlay(track, tracks) }.padding(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        OnlinePlaylistCover(track.artworkUrl.orEmpty(), Modifier.fillMaxWidth().aspectRatio(1f), MaterialTheme.colorScheme.primary)
                        Text(track.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun writeCatalogTracks(tracks: List<Track>): String = org.json.JSONArray().apply {
    tracks.forEach { track ->
        put(org.json.JSONObject().put("id", track.id).put("title", track.title).put("artist", track.artist)
            .put("album", track.album).put("folder", track.folder).put("duration", track.duration)
            .put("uri", track.uri.toString()).put("artwork", track.artworkUrl ?: "")
            .put("source", track.source).put("sourceId", track.sourceId ?: "")
            .put("clipStartMs", track.clipStartMs ?: -1L).put("clipEndMs", track.clipEndMs ?: -1L))
    }
}.toString()

private fun readCatalogTracks(prefs: android.content.SharedPreferences, key: String): List<Track> =
    runCatching {
        val array = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            Track(item.optLong("id"), item.optString("title"), item.optString("artist"), item.optString("album"),
                item.optString("folder"), item.optLong("duration"), android.net.Uri.parse(item.optString("uri")),
                item.optString("artwork").takeIf { it.isNotBlank() }, item.optString("source", "网易云音乐"),
                item.optString("sourceId").takeIf { it.isNotBlank() },
                item.optLong("clipStartMs", -1L).takeIf { it >= 0L },
                item.optLong("clipEndMs", -1L).takeIf { it >= 0L })
        }
    }.getOrDefault(emptyList())

private fun writeCatalogPlaylists(playlists: List<OnlinePlaylist>): String = org.json.JSONArray().apply {
    playlists.forEach { item ->
        put(org.json.JSONObject().put("id", item.id).put("title", item.title).put("creator", item.creator)
            .put("cover", item.coverUrl).put("count", item.trackCount).put("source", item.source))
    }
}.toString()

private fun readCatalogPlaylists(prefs: android.content.SharedPreferences, key: String): List<OnlinePlaylist> =
    runCatching {
        val array = org.json.JSONArray(prefs.getString(key, "[]") ?: "[]")
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            OnlinePlaylist(item.optString("id"), item.optString("title"), item.optString("creator"),
                item.optString("cover"), item.optInt("count"), item.optString("source"))
        }
    }.getOrDefault(emptyList())

private fun formatDuration(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }


@Composable
private fun PipMiniPlayer(
    title: String,
    artist: String,
    artwork: Bitmap?,
    position: Long,
    duration: Long,
    playing: Boolean,
    onControl: (String) -> Unit
) {
    val progress = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF17110C), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (artwork != null) {
                    Image(bitmap = artwork.asImageBitmap(), contentDescription = "专辑封面",
                        modifier = Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(11.dp)), contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(11.dp)).background(Color(0xFF49301D)),
                        contentAlignment = Alignment.Center) { Icon(Icons.Default.MusicNote, null, tint = Color.White, modifier = Modifier.size(38.dp)) }
                }
            }
            Text(title.ifBlank { "千千静听" }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(artist.ifBlank { "未知歌手" }, color = Color(0xFFCCBBAA), fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF59483A))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color(0xFFFFB36B)))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatPipTime(position), color = Color(0xFFBCA996), fontSize = 9.sp)
                    Text(formatPipTime(duration), color = Color(0xFFBCA996), fontSize = 9.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onControl("prev") }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Default.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(25.dp))
                }
                IconButton(onClick = { onControl("play") }, modifier = Modifier.size(48.dp)) {
                    Icon(if (playing) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                        "播放/暂停", tint = Color(0xFFFFB36B), modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = { onControl("next") }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Default.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(25.dp))
                }
            }
        }
    }
}

private fun formatPipTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1000L
    return "%02d:%02d".format(seconds / 60L, seconds % 60L)
}


@Composable
private fun PipSettingRow(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    Column {
        Text("小窗播放", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("后台时以小窗显示播放器", color = MaterialTheme.colorScheme.onSurface)
                Text("播放中按 Home 或手势返回桌面时进入系统画中画；点击系统画中画窗口的展开按钮即可返回应用。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
    }
}
