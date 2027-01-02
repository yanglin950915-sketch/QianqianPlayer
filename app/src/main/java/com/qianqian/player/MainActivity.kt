package com.qianqian.player

import android.Manifest
import android.content.ContentUris
import android.content.res.Configuration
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
private const val EXTRA_OPEN_DOWNLOADS = "open_downloads_page"

data class Track(val id: Long, val title: String, val artist: String, val album: String, val folder: String, val duration: Long, val uri: android.net.Uri, val artworkUrl: String? = null, val source: String = "本地音乐", val sourceId: String? = null, val clipStartMs: Long? = null, val clipEndMs: Long? = null)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var openHomeRequest by mutableIntStateOf(0)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) recreate() }
    private val visualizerPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) recreate() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) openHomeRequest = 2
        else if (intent.getBooleanExtra(EXTRA_OPEN_HOME, false)) openHomeRequest = 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startupSafeMode = getSharedPreferences("qianqian_player", MODE_PRIVATE)
            .getBoolean("startup_safe_mode", false)
        applyEdgeToEdgeSystemBars()
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) openHomeRequest = 2
        else if (intent.getBooleanExtra(EXTRA_OPEN_HOME, false)) openHomeRequest = 1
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
                val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                controller?.shuffleModeEnabled = prefs.getBoolean("shuffle_enabled", false)
                controller?.repeatMode = prefs.getInt("repeat_mode", Player.REPEAT_MODE_OFF)
                controller?.volume = prefs.getFloat("player_volume", 1f).coerceIn(0f, 1f)
            }
        }, ContextCompat.getMainExecutor(this))
        setContent {
            PlayerHome(
            startupSafeMode = startupSafeMode,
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
                            "这首音乐暂时无法获取可播放音频地址，可能受版权、账号权限或平台限制。",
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
                            // Keep audio fade-out, but UI state is updated optimistically by
                            // PlayerHome so the button and cover animate immediately.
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
                    action.startsWith("quality:") -> {
                        val bits = action.substringAfter("quality:").split(":", limit = 2)
                        val provider = bits.getOrNull(0).orEmpty()
                        val quality = bits.getOrNull(1).orEmpty()
                        if (quality.isNotBlank() && provider in setOf("netease", "bilibili")) lifecycleScope.launch {
                            val active = controller ?: return@launch
                            val prefs = getSharedPreferences("qianqian_player", MODE_PRIVATE)
                            if (provider == "bilibili") prefs.edit().putString("bili_audio_quality", quality).apply()
                            else prefs.edit().putString("audio_quality", quality).putString("wifi_audio_quality", quality).putString("mobile_audio_quality", quality).apply()
                            val savedQueue = readCatalogTracks(prefs, "last_queue_tracks")
                            val currentId = active.currentMediaItem?.mediaId?.toLongOrNull() ?: return@launch
                            if (savedQueue.none { it.id == currentId }) return@launch
                            val positionMs = active.currentPosition.coerceAtLeast(0L)
                            val wasPlaying = active.isPlaying
                            val resolved = runCatching { withContext(Dispatchers.IO) {
                                OnlineMusicRepository.resolveQueue(savedQueue,
                                    PlatformAuthStore.cookies(this@MainActivity, "netease"),
                                    PlatformAuthStore.cookies(this@MainActivity, "bilibili"),
                                    preferredAudioQuality = prefs.getString("audio_quality", "exhigh") ?: "exhigh",
                                    preferredBiliQuality = prefs.getString("bili_audio_quality", "80") ?: "80")
                            } }.getOrElse {
                                android.widget.Toast.makeText(this@MainActivity, "音质切换失败：${it.message ?: "音源解析失败"}", android.widget.Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            val playable = resolved.filter { item -> item.source !in setOf(OnlineMusicRepository.PROVIDER_NETEASE, OnlineMusicRepository.PROVIDER_QQ, OnlineMusicRepository.PROVIDER_KUGOU, OnlineMusicRepository.PROVIDER_BILIBILI) || item.uri.scheme in setOf("http", "https") }
                            val index = playable.indexOfFirst { it.id == currentId }
                            if (index < 0) {
                                android.widget.Toast.makeText(this@MainActivity, "当前歌曲无法按所选音质重新解析", android.widget.Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            val items = playable.map { item ->
                                val metadata = MediaMetadata.Builder().setTitle(item.title).setArtist(item.artist).setAlbumTitle(item.album)
                                item.artworkUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }?.let { metadata.setArtworkUri(android.net.Uri.parse(it)) }
                                MediaItem.Builder().setMediaId(item.id.toString()).setUri(item.uri).setMediaMetadata(metadata.build())
                                    .apply {
                                        item.clipStartMs?.let { start ->
                                            val clipping = androidx.media3.common.MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start.coerceAtLeast(0L))
                                            item.clipEndMs?.takeIf { it > start }?.let(clipping::setEndPositionMs)
                                            setClippingConfiguration(clipping.build())
                                        }
                                    }.build()
                            }
                            active.setMediaItems(items, index, positionMs)
                            active.prepare()
                            if (wasPlaying) active.play() else active.pause()
                            prefs.edit().putString("last_queue_tracks", writeCatalogTracks(playable))
                                .putString("last_queue_ids", org.json.JSONArray().apply { playable.forEach { put(it.id) } }.toString())
                                .putLong("last_track_id", currentId).putInt("last_queue_index", index).apply()
                            android.widget.Toast.makeText(this@MainActivity, "音质已切换", android.widget.Toast.LENGTH_SHORT).show()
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
        val lyricPrefs = getSharedPreferences("qianqian_lyrics", MODE_PRIVATE)
        if (lyricPrefs.getBoolean("notification_lyrics_enabled", false) ||
            (lyricPrefs.getBoolean("floating_lyrics_enabled", false) && android.provider.Settings.canDrawOverlays(this))
        ) {
            runCatching { startService(Intent(this, LyricsDisplayService::class.java)) }
        }
    }
    override fun onDestroy() { controllerFuture?.let { MediaController.releaseFuture(it) }; controller = null; super.onDestroy() }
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
                Text("自动读取音乐增益标签", color = colors.onSurface)
                Text(
                    "支持 FLAC Vorbis Comment、MP3 ID3 TXXX 与 APEv2；未写入标签的音乐保持原音量。",
                    color = colors.onSurfaceVariant,
                    fontSize = AppTypography.secondary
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
            Text(if (scanBusy) "正在扫描当前音乐…" else "扫描当前音乐增益")
        }
        if (scanMessage.isNotBlank()) {
            Text(scanMessage, color = colors.onSurfaceVariant, fontSize = AppTypography.secondary)
        }
        Text(
            "扫描结果保存在本机并用于无内嵌增益标签的音乐；这是 Android 解码器的 RMS/峰值估算，不会改写原音频文件。",
            color = colors.onSurfaceVariant,
            fontSize = AppTypography.caption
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
        Text(plainText.ifBlank { "这首音乐还没有歌词。可以在线搜索，或导入本地 .lrc 文件。" }, color = colors.onSurfaceVariant)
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
                        fontSize = if (index == activeIndex) AppTypography.sectionTitle else AppTypography.cardTitle,
                        fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Normal,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                } else {
                    Text(
                        lyrics[index].text,
                        color = if (index == activeIndex) colors.primary else colors.onSurfaceVariant,
                        fontSize = if (index == activeIndex) AppTypography.sectionTitle else AppTypography.cardTitle,
                        fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Normal,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                translatedLines.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = colors.onSurfaceVariant, fontSize = AppTypography.body, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
            Text(track.artist, color = artistColor, fontSize = AppTypography.body)
        }
        Text(formatDuration(track.duration), color = artistColor, fontSize = AppTypography.secondary)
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
    Text(if (audioEffects == null) "等待播放器音频会话启动后启用均衡器" else "经典竖向推子 · 实时调节播放音效", color = colors.onSurfaceVariant, fontSize = AppTypography.secondary)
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
            TextButton(onClick = { applyPreset(values) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(name, fontSize = AppTypography.caption) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        presets.drop(4).forEach { (name, values) ->
            TextButton(onClick = { applyPreset(values) }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text(name, fontSize = AppTypography.caption) }
        }
        TextButton(onClick = {
            audioEffects?.let { fx -> for (i in 0 until fx.bandCount) fx.setBandLevel(i, 0); onPersistBands(fx) }
            onRefresh()
        }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("重置", fontSize = AppTypography.caption) }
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
                        Text(label, modifier = Modifier.width(54.dp), color = colors.onSurface, fontSize = AppTypography.secondary, maxLines = 1)
                        Slider(value = level, onValueChange = {
                            level = it
                            audioEffects.setBandLevel(band, it.toInt())
                            onPersistBands(audioEffects)
                        }, valueRange = range.first.toFloat()..range.last.toFloat(), modifier = Modifier.weight(1f).height(28.dp),
                            colors = SliderDefaults.colors(thumbColor = colors.primary, activeTrackColor = colors.primary, inactiveTrackColor = colors.outlineVariant))
                        Text("%+.1f".format(level / 100f), modifier = Modifier.width(42.dp), color = colors.onSurfaceVariant, fontSize = AppTypography.caption, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
    } else Text("当前设备暂未提供可用的均衡器频段。", color = colors.onSurfaceVariant, fontSize = AppTypography.secondary)
    HorizontalDivider()
    Text("低音增强", color = colors.onSurface, fontSize = AppTypography.body)
    Slider(value = bassStrength, onValueChange = onBassStrengthChange, valueRange = 0f..1000f)
    Text("环绕声", color = colors.onSurface, fontSize = AppTypography.body)
    Slider(value = virtualizerStrength, onValueChange = onVirtualizerStrengthChange, valueRange = 0f..1000f)
    HorizontalDivider()
    Spacer(Modifier.height(8.dp))
    Text("鲸云音效", color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = AppTypography.body)
    Text("基于 Android 原生音效引擎实时调节；效果受手机音频硬件与耳机影响。", color = colors.onSurfaceVariant, fontSize = AppTypography.secondary)
    val whalePresets = listOf(
        Triple("3D 环绕", listOf(0, 0, 1, 1, 0, 0, 1, 2, 2, 1), 220 to 850),
        Triple("迷幻电音", listOf(5, 4, 2, 0, -2, 1, 3, 5, 6, 5), 820 to 520),
        Triple("纯净 ACG", listOf(-2, -1, 0, 1, 2, 3, 3, 2, 1, 0), 260 to 180),
        Triple("清澈人声", listOf(-3, -2, -1, 1, 4, 5, 4, 2, 0, -1), 120 to 120),
        Triple("LiveHouse", listOf(3, 2, 1, 0, 1, 2, 3, 3, 2, 1), 360 to 720)
    )
    val selectedWhalePreset = remember { mutableStateOf(context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).getString("whale_sound_preset", "自定义") ?: "自定义") }
    FilterChip(
        selected = selectedWhalePreset.value == "关闭",
        onClick = {
            audioEffects?.let { fx ->
                for (i in 0 until fx.bandCount) fx.setBandLevel(i, 0)
                fx.setBassStrength(0)
                fx.setVirtualizerStrength(0)
                onPersistBands(fx)
            }
            onBassStrengthChange(0f)
            onVirtualizerStrengthChange(0f)
            selectedWhalePreset.value = "关闭"
            context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE)
                .edit().putString("whale_sound_preset", "关闭").apply()
            onRefresh()
        },
        label = { Text("关闭音效", fontSize = AppTypography.caption) },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(6.dp))
    whalePresets.chunked(3).forEach { rowPresets ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            rowPresets.forEach { (name, bands, strengths) ->
                FilterChip(
                    selected = selectedWhalePreset.value == name,
                    onClick = {
                        audioEffects?.let { fx ->
                            for (i in 0 until fx.bandCount) {
                                val sourceIndex = if (fx.bandCount <= 1) 0 else (i * 9f / (fx.bandCount - 1)).toInt().coerceIn(0, 9)
                                fx.setBandLevel(i, bands[sourceIndex] * 100)
                            }
                            fx.setBassStrength(strengths.first)
                            fx.setVirtualizerStrength(strengths.second)
                            onPersistBands(fx)
                        }
                        onBassStrengthChange(strengths.first.toFloat())
                        onVirtualizerStrengthChange(strengths.second.toFloat())
                        selectedWhalePreset.value = name
                        context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE)
                            .edit().putString("whale_sound_preset", name).apply()
                        onRefresh()
                    },
                    label = { Text(name, fontSize = AppTypography.caption) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (rowPresets.size < 3) Spacer(Modifier.weight((3 - rowPresets.size).toFloat()))
        }
    }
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
        onDismissRequest = onDismiss,
        title = { Text("编辑音乐标签") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(track.title, color = colors.onSurfaceVariant, fontSize = AppTypography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                OutlinedButton(onClick = onAutoFill, enabled = !autoFillLoading, modifier = Modifier.fillMaxWidth()) {
                    if (autoFillLoading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在在线匹配…")
                    } else {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("在线匹配补全")
                    }
                }
                if (message.isNotBlank()) Text(message, color = colors.onSurfaceVariant, fontSize = AppTypography.caption)
                OutlinedTextField(value = title, onValueChange = onTitleChange, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), label = { Text("音乐名称") }, singleLine = true)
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
                Text("保存时会请求系统媒体写入授权；实际可写字段由 Android 和音频格式决定。", color = colors.onSurfaceVariant, fontSize = AppTypography.caption)
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("保存标签") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}


@Composable
private fun PersistentTabLayer(
    route: Int,
    selectedTab: Int,
    animateTransitions: Boolean = true,
    content: @Composable (Modifier) -> Unit
) {
    val selected = selectedTab == route
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (animateTransitions) androidx.compose.animation.core.tween(durationMillis = AppMotion.quickMs) else androidx.compose.animation.core.snap(),
        label = "top-level-tab-alpha-$route"
    )
    val offset by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 0f else 1f,
        animationSpec = if (animateTransitions) androidx.compose.animation.core.tween(durationMillis = AppMotion.standardMs) else androidx.compose.animation.core.snap(),
        label = "top-level-tab-offset-$route"
    )
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha
                translationX = size.width * offset * 1.04f
            }
            .zIndex(if (selected) 1f else 0f)
    ) {
        content(Modifier.fillMaxSize())
    }
}

@Composable
private fun PlayerTabScene(
    visitedTabs: Set<Int>,
    mainTab: Int,
    animateTabTransitions: Boolean = true,
    darkTheme: Boolean,
    appColors: androidx.compose.material3.ColorScheme,
    settingsVisible: Boolean,
    classicTabContent: @Composable (Modifier) -> Unit,
    discoverTabContent: @Composable (Modifier) -> Unit,
    localSearchTabContent: @Composable (Modifier) -> Unit,
    settingsTabContent: @Composable (Modifier) -> Unit,
    settingsHubTabContent: @Composable (Modifier) -> Unit,
    miniPlayerVisible: Boolean,
    miniTitle: String,
    miniArtist: String,
    miniArtwork: Bitmap?,
    miniIsPlaying: Boolean,
    miniPosition: Long,
    miniDuration: Long,
    onMiniOpen: () -> Unit,
    onMiniControl: (String) -> Unit,
    onMainTabChange: (Int) -> Unit
) {
    val liquidBackdrop = rememberGraphicsLayer()
    val liquidBackdropState = remember { LiquidGlassBackdropState(liquidBackdrop) }
    CompositionLocalProvider(
        LocalLiquidGlassBackdrop provides liquidBackdropState,
    ) {
        // The system can resize this activity into a floating window without changing
        // the physical display size. Measure the constraints actually granted to Compose.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compactWindow = maxWidth < 360.dp || maxHeight < 520.dp
            val navigationSpace = (if (compactWindow) 54.dp else 76.dp) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val bottomNavigationSpace = navigationSpace + if (miniPlayerVisible) 66.dp else 0.dp
            Column(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .onGloballyPositioned { liquidBackdropState.originInRoot = it.positionInRoot() }
                    .drawWithContent {
                        liquidBackdrop.record { this@drawWithContent.drawContent() }
                        drawLayer(liquidBackdrop)
                    }
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomNavigationSpace)) {
                    if (0 in visitedTabs) PersistentTabLayer(route = 0, selectedTab = mainTab, animateTransitions = animateTabTransitions, content = classicTabContent)
                    if (2 in visitedTabs) PersistentTabLayer(route = 2, selectedTab = mainTab, animateTransitions = animateTabTransitions, content = discoverTabContent)
                    if (1 in visitedTabs) PersistentTabLayer(route = 1, selectedTab = mainTab, animateTransitions = animateTabTransitions, content = localSearchTabContent)
                    if (4 in visitedTabs) PersistentTabLayer(route = 4, selectedTab = mainTab, animateTransitions = animateTabTransitions) { page ->
                        if (settingsVisible) settingsTabContent(page)
                    }
                    if (3 in visitedTabs) PersistentTabLayer(route = 3, selectedTab = mainTab, animateTransitions = animateTabTransitions, content = settingsHubTabContent)
                }
            }
            if (miniPlayerVisible) {
                MiniPlayerSurface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = navigationSpace + 5.dp),
                    title = miniTitle, artist = miniArtist, artwork = miniArtwork,
                    darkTheme = darkTheme,
                    isPlaying = miniIsPlaying, position = miniPosition, duration = miniDuration,
                    onOpen = onMiniOpen, onControl = onMiniControl
                )
            }
            PlayerBottomNavigation(
                modifier = Modifier.align(Alignment.BottomCenter),
                mainTab = mainTab,
                darkTheme = darkTheme,
                appColors = appColors,
                compact = compactWindow,
                onMainTabChange = onMainTabChange
            )
        }
    }
}

@Composable
private fun PlayerBottomNavigation(
    modifier: Modifier = Modifier,
    mainTab: Int,
    darkTheme: Boolean,
    appColors: androidx.compose.material3.ColorScheme,
    compact: Boolean = false,
    onMainTabChange: (Int) -> Unit
) {
    Box(modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 34.dp, vertical = if (compact) 3.dp else 7.dp), contentAlignment = Alignment.Center) {
            val tabItems = listOf(
                Triple("我的歌单", Icons.Default.QueueMusic, 0),
                Triple("曲库", Icons.Default.LibraryMusic, 2),
                Triple("设置", Icons.Default.Settings, 4)
            )
            val selectedIndex = tabItems.indexOfFirst { it.third == mainTab }.coerceAtLeast(0)
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(if (compact) 48.dp else 62.dp)
                    .shadow(18.dp, RoundedCornerShape(32.dp), clip = false)
                    .clip(RoundedCornerShape(32.dp))
                    .liquidGlassBackdropSurface(darkTheme)
                    .padding(5.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { point ->
                                val slot = size.width / 3f
                                onMainTabChange(listOf(0, 2, 4)[(point.x / slot).toInt().coerceIn(0, 2)])
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val slot = size.width / 3f
                                onMainTabChange(listOf(0, 2, 4)[(change.position.x / slot).toInt().coerceIn(0, 2)])
                            }
                        )
                    }
            ) {
                val tabWidth = maxWidth / 3
                val indicatorOffset by androidx.compose.animation.core.animateDpAsState(
                    targetValue = tabWidth * selectedIndex,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 520f),
                    label = "liquid-tab-position"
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
                            if (darkTheme) Color(0x663D4855) else Color(0x70FFFFFF),
                            if (darkTheme) Color(0x4A2C3540) else Color(0x35F5F8FA),
                            if (darkTheme) Color(0x5A202A35) else Color(0x58C8D6E2)
                        )))
                        .border(1.dp, Brush.verticalGradient(listOf(
                            Color.White.copy(alpha = if (darkTheme) .58f else .82f),
                            if (darkTheme) Color(0x667E91A4) else Color(0x66899AA8),
                            Color.White.copy(alpha = if (darkTheme) .18f else .30f)
                        )), RoundedCornerShape(28.dp))
                        
                )
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    tabItems.forEach { item ->
                        val selected = mainTab == item.third
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp))
                                .clickable { onMainTabChange(item.third) }.padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(item.second, contentDescription = item.first,
                                tint = if (selected) appColors.primary else if (darkTheme) Color(0xFFE6E9EF) else Color(0xFF263A4B),
                                modifier = Modifier.size(if (compact) 18.dp else 21.dp))
                            Text(item.first,
                                color = if (darkTheme) Color(0xFFF8FAFC) else if (selected) glassPalette().textPrimary else Color(0xFF263A4B),
                                fontSize = if (compact) AppTypography.micro else AppTypography.caption,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerHome(openHomeRequest: Int, onPlay: (Track, List<Track>) -> Unit, onControl: (String) -> Unit, isPlaying: () -> Boolean, player: () -> Player?, onRequestVisualizerPermission: () -> Unit, startupSafeMode: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerPrefs = remember(context) { context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    val floatingLyricsPrefs = remember(context) { context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var playlistSnapshot by remember { mutableStateOf(PlaylistStore.load(context)) }
    var activePlaylist by remember { mutableStateOf("本地音乐") }
    // Keep player panel scroll positions alive while the user visits other tabs.
    val playerPlaylistListState = rememberLazyListState()
    val playerLyricListState = rememberLazyListState()
    var remotePlaylists by remember { mutableStateOf(emptyList<OnlinePlaylist>()) }
    var remotePlaylistTracks by remember { mutableStateOf(emptyList<Track>()) }
    val remotePlaylistLoadingState = remember { mutableStateOf(false) }
    // Read the state in PlayerHome, not inside the retained composable tab lambda.
    val remotePlaylistLoading = remotePlaylistLoadingState.value
    fun remotePlaylistLabel(playlist: OnlinePlaylist): String =
        when (playlist.source) {
            OnlineMusicRepository.PROVIDER_BILIBILI -> "哔哩哔哩 · "
            OnlineMusicRepository.PROVIDER_QQ -> "QQ音乐 · "
            OnlineMusicRepository.PROVIDER_KUGOU -> "酷狗音乐 · "
            else -> "网易云 · "
        } + playlist.title
    fun savePlaylistSnapshot(next: PlaylistSnapshot) {
        playlistSnapshot = next
        PlaylistStore.save(context, next)
    }


    val selectedRemotePlaylist = remotePlaylists.firstOrNull { remotePlaylistLabel(it) == activePlaylist }
    val visiblePlaylistTracks = when {
        selectedRemotePlaylist != null -> remotePlaylistTracks
        activePlaylist == "我喜欢的音乐" -> tracks.filter { it.id in playlistSnapshot.favorites }
        activePlaylist == "本地音乐" -> tracks
        else -> tracks.filter { it.id in playlistSnapshot.playlists[activePlaylist].orEmpty() }
    }
    var visualPlayingOverride by remember { mutableStateOf<Boolean?>(null) }
    val displayedIsPlaying = visualPlayingOverride ?: isPlaying()
    val handlePlayerControl: (String) -> Unit = { action ->
        if (action == "play") {
            visualPlayingOverride = !isPlaying()
        }
        onControl(action)
    }
    LaunchedEffect(visualPlayingOverride) {
        if (visualPlayingOverride != null) {
            val fadeMs = playerPrefs.getInt("playback_fade_duration", 700).toLong().coerceIn(200L, 3000L)
            delay(fadeMs + 150L)
            visualPlayingOverride = null
        }
    }
    var currentTitle by remember { mutableStateOf("欢迎使用千千静听") }
    var currentArtist by remember { mutableStateOf("扫描本地音乐，开始播放") }
    var currentArtwork by remember { mutableStateOf<Bitmap?>(null) }
    var selectedTab by remember { mutableStateOf(0) }
    var mainTab by remember { mutableStateOf(0) }
    var tabBeforeExpandedPlayer by remember { mutableStateOf(0) }
    var expandedPlayerOpen by remember { mutableStateOf(false) }
    var suppressTabTransitions by remember { mutableStateOf(false) }
    LaunchedEffect(suppressTabTransitions) {
        if (suppressTabTransitions) {
            delay(500)
            suppressTabTransitions = false
        }
    }
    val closeExpandedPlayer = {
        suppressTabTransitions = true
        if (mainTab != tabBeforeExpandedPlayer) mainTab = tabBeforeExpandedPlayer
        expandedPlayerOpen = false
    }
    var playerRotationActive by remember { mutableStateOf(false) }
    var manualLandscapeMode by remember { mutableStateOf(false) }
    var keepScreenOnLandscape by remember { mutableStateOf(playerPrefs.getBoolean("keep_screen_on_landscape", true)) }
    // Start returning to portrait at the same time as the expanded player
    // exit transition. Delaying this until after the shrink made landscape
    // dismissal look like two separate actions.
    LaunchedEffect(expandedPlayerOpen) {
        if (expandedPlayerOpen) {
            playerRotationActive = true
        } else {
            playerRotationActive = false
            manualLandscapeMode = false
        }
    }
    var systemAutoRotateEnabled by remember {
        mutableStateOf(runCatching {
            android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        }.getOrDefault(false))
    }
    val hostActivity = remember(context) { context.findHostActivity() }
    // Keep ordinary app pages portrait; rotation is enabled only while the player is expanded.
    DisposableEffect(hostActivity, playerRotationActive, manualLandscapeMode) {
        if (hostActivity != null) {
            fun applyPlayerRotationPolicy() {
                val autoRotate = runCatching {
                    android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                }.getOrDefault(false)
                systemAutoRotateEnabled = autoRotate
                hostActivity.requestedOrientation = when {
                    !playerRotationActive -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    manualLandscapeMode -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    autoRotate -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER
                    else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = applyPlayerRotationPolicy()
            }
            context.contentResolver.registerContentObserver(
                android.provider.Settings.System.getUriFor(android.provider.Settings.System.ACCELEROMETER_ROTATION),
                false, observer
            )
            applyPlayerRotationPolicy()
            onDispose { context.contentResolver.unregisterContentObserver(observer) }
        } else onDispose { }
    }
    // Compose a destination the first time it is visited, then keep it alive off-screen.
    var visitedTabs by remember { mutableStateOf(setOf(0)) }
    val settingsHomeListState = rememberLazyListState()
    LaunchedEffect(mainTab) {
        visitedTabs = visitedTabs + mainTab
    }
    var settingsSection by remember { mutableStateOf(0) }
    var exploreQuery by remember { mutableStateOf("") }
    var onlineQuery by remember { mutableStateOf("") }
    var onlineProvider by remember { mutableStateOf(OnlineMusicRepository.PROVIDER_ALL) }
    var onlineResults by remember { mutableStateOf(emptyList<Track>()) }
    var catalogSelectedPlaylist by remember { mutableStateOf<OnlinePlaylist?>(null) }
    var onlineFeatured by remember { mutableStateOf(readCatalogPlaylists(playerPrefs, "catalog_featured")) }

    fun updateCachedPlaylistCount(playlist: OnlinePlaylist, actualCount: Int) {
        if (actualCount < 0) return
        remotePlaylists = remotePlaylists.map { item ->
            if (item.id == playlist.id && item.source == playlist.source) item.copy(trackCount = actualCount) else item
        }
        onlineFeatured = onlineFeatured.map { item ->
            if (item.id == playlist.id && item.source == playlist.source) item.copy(trackCount = actualCount) else item
        }
        playerPrefs.edit().putString("catalog_featured", writeCatalogPlaylists(onlineFeatured)).apply()
    }
    var onlineRadar by remember { mutableStateOf(readCatalogTracks(playerPrefs, "catalog_radar")) }
    var onlineHotRank by remember { mutableStateOf(readCatalogTracks(playerPrefs, "catalog_hot")) }
    var onlineNewRank by remember { mutableStateOf(readCatalogTracks(playerPrefs, "catalog_new")) }
    var onlineFeaturedLoading by remember { mutableStateOf(false) }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineMessage by remember { mutableStateOf("搜索在线音乐曲库") }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var shuffleEnabled by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableFloatStateOf(playerPrefs.getFloat("playback_speed", 1f).coerceIn(0.5f, 2f)) }
    var replayGainEnabled by remember { mutableStateOf(playerPrefs.getBoolean("replaygain_enabled", true)) }
    var replayGainAlbumMode by remember { mutableStateOf(playerPrefs.getBoolean("replaygain_album_mode", false)) }
    var replayGainScanBusy by remember { mutableStateOf(false) }
    var replayGainScanMessage by remember { mutableStateOf("") }
    var replayGainScanRevision by remember { mutableStateOf(0) }
    var playbackFadeEnabled by remember { mutableStateOf(playerPrefs.getBoolean("playback_fade_enabled", true)) }
    var playbackFadeDuration by remember { mutableStateOf(playerPrefs.getInt("playback_fade_duration", 700).coerceIn(200, 3000)) }
    var preferredAudioQuality by remember { mutableStateOf(playerPrefs.getString("audio_quality", "exhigh") ?: "exhigh") }
    var preferredBiliQuality by remember { mutableStateOf(playerPrefs.getString("bili_audio_quality", "80") ?: "80") }
    var bluetoothAutoPlay by remember { mutableStateOf(playerPrefs.getBoolean("bluetooth_auto_play", false)) }
    var headsetAutoPlay by remember { mutableStateOf(playerPrefs.getBoolean("bluetooth_headset_auto_play", false)) }
    var carAutoPlay by remember { mutableStateOf(playerPrefs.getBoolean("bluetooth_car_auto_play", false)) }
    var gaplessPlayback by remember { mutableStateOf(playerPrefs.getBoolean("gapless_playback", true)) }
    var mixWithOtherApps by remember { mutableStateOf(playerPrefs.getBoolean("mix_with_other_apps", false)) }
    var autoSkipFailedTrack by remember { mutableStateOf(playerPrefs.getBoolean("auto_skip_failed_track", true)) }
    var streamCacheLimitMb by remember { mutableStateOf(playerPrefs.getInt("stream_cache_limit_mb", 256).coerceIn(64, 1024)) }
    var wifiAudioQuality by remember { mutableStateOf(playerPrefs.getString("wifi_audio_quality", "exhigh") ?: "exhigh") }
    var mobileAudioQuality by remember { mutableStateOf(playerPrefs.getString("mobile_audio_quality", "higher") ?: "higher") }
    var downloadOnlyWifi by remember { mutableStateOf(playerPrefs.getBoolean("download_only_wifi", false)) }
    var downloadAudioQuality by remember { mutableStateOf(playerPrefs.getString("download_audio_quality", "higher") ?: "higher") }
    var downloadBiliQuality by remember { mutableStateOf(playerPrefs.getString("download_bili_quality", "80") ?: "80") }
    var lyricFontSizeSp by remember { mutableStateOf(playerPrefs.getInt("lyric_font_size", 17).coerceIn(13, 28)) }
    var lyricLineSpacingDp by remember { mutableStateOf(playerPrefs.getInt("lyric_line_spacing", 8).coerceIn(0, 24)) }
    var showLyricTranslation by remember { mutableStateOf(playerPrefs.getBoolean("show_lyric_translation", true)) }
    var notificationLyricsEnabled by remember { mutableStateOf(floatingLyricsPrefs.getBoolean("notification_lyrics_enabled", playerPrefs.getBoolean("notification_lyrics_enabled", false))) }
    var floatingLyricsEnabled by remember { mutableStateOf(floatingLyricsPrefs.getBoolean("floating_lyrics_enabled", playerPrefs.getBoolean("floating_lyrics_enabled", false))) }
    var queueOpen by remember { mutableStateOf(false) }
    var queueTracks by remember { mutableStateOf(emptyList<Track>()) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var currentTrackId by remember { mutableLongStateOf(-1L) }
    var catalogLoaded by remember { mutableStateOf(false) }
    var catalogAutoRefreshAttemptedProviders by remember { mutableStateOf(emptySet<String>()) }
    var playbackRestoreAttempted by remember { mutableStateOf(false) }
    var lyricsCacheRevision by remember { mutableStateOf(0) }
    var lyrics by remember { mutableStateOf(emptyList<LrcLine>()) }
    var enhancedLyrics by remember { mutableStateOf(emptyList<EnhancedLyricLine>()) }
    var plainLyricsText by remember { mutableStateOf("") }
    var lyricsOpen by remember { mutableStateOf(false) }
    var fullScreenLyricsOpen by remember { mutableStateOf(false) }
    var lyricEditorOpen by remember { mutableStateOf(false) }
    var lyricEditorText by remember { mutableStateOf("") }
    var onlineLyrics by remember { mutableStateOf(emptyList<OnlineLyric>()) }
    var lyricSearchTitle by remember { mutableStateOf("") }
    var lyricSearchArtist by remember { mutableStateOf("") }
    var lyricsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(lyricsOpen, currentTrackId) {
        if (lyricsOpen) {
            lyricSearchTitle = currentTitle
            lyricSearchArtist = currentArtist
            onlineLyrics = emptyList()
        }
    }
    var lyricsMessage by remember { mutableStateOf("") }
    var lyricsSource by remember { mutableStateOf("auto") }
    var lyricsSourceMenu by remember { mutableStateOf(false) }
    var lyricsOffsetMs by remember { mutableLongStateOf(0L) }
    var translationEndpoint by remember { mutableStateOf("") }
    var translationTarget by remember { mutableStateOf("zh") }
    var translatedLines by remember { mutableStateOf(emptyList<String>()) }
    var translationLoading by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsInfoOpen by remember { mutableStateOf(false) }
    BackHandler(
        enabled = expandedPlayerOpen || settingsInfoOpen || settingsOpen || selectedGroup != null || mainTab != 0
    ) {
        when {
            expandedPlayerOpen -> closeExpandedPlayer()
            settingsInfoOpen -> settingsInfoOpen = false
            settingsOpen -> settingsOpen = false
            selectedGroup != null -> selectedGroup = null
            mainTab != 0 -> mainTab = 0
        }
    }
    var settingsMessage by remember { mutableStateOf("") }
    var metadataEditTrack by remember { mutableStateOf<Track?>(null) }
    var metadataPendingTrack by remember { mutableStateOf<Track?>(null) }
    var metadataTitle by remember { mutableStateOf("") }
    var metadataArtist by remember { mutableStateOf("") }
    var metadataAlbum by remember { mutableStateOf("") }
    var metadataAlbumArtist by remember { mutableStateOf("") }
    var metadataComposer by remember { mutableStateOf("") }
    var metadataYear by remember { mutableStateOf("") }
    var metadataTrackNumber by remember { mutableStateOf("") }
    var metadataDiscNumber by remember { mutableStateOf("") }
    var metadataMessage by remember { mutableStateOf("") }
    var metadataAutoFillLoading by remember { mutableStateOf(false) }
    var artworkTargetTrack by remember { mutableStateOf<Track?>(null) }
    var settingsInfoAction by remember { mutableStateOf("") }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var streamCacheBytes by remember { mutableLongStateOf(0L) }
    var otherCacheBytes by remember { mutableLongStateOf(0L) }
    var openSourceLicensesOpen by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("尚未检查更新") }
    var updateAvailable by remember { mutableStateOf(false) }
    var updatePageUrl by remember { mutableStateOf("https://github.com/yanglin950915-sketch/QianqianPlayer/releases") }
    var releaseNotes by remember { mutableStateOf("") }
    var releaseNotesVersion by remember { mutableStateOf("") }
    var releaseNotesLoading by remember { mutableStateOf(false) }
    var statsRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(settingsInfoOpen, settingsInfoAction) {
        if (settingsInfoOpen && settingsInfoAction == "关于千千静听") {
            releaseNotesLoading = true
            val releaseResult = withContext(Dispatchers.IO) {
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
            releaseResult.onSuccess { release ->
                releaseNotes = release?.optString("body").orEmpty().ifBlank { "该版本暂未提供更新说明，请前往 GitHub Releases 查看。" }
                releaseNotesVersion = release?.optString("tag_name").orEmpty()
                if (release != null) updatePageUrl = release.optString("html_url", updatePageUrl)
            }.onFailure {
                releaseNotes = "获取更新内容失败，请检查网络后重试，或前往 GitHub Releases 查看。"
            }
            releaseNotesLoading = false
        }
        if (settingsInfoOpen && settingsInfoAction == "下载与存储") {
            val cacheSizes = withContext(Dispatchers.IO) {
                val streamDir = java.io.File(context.cacheDir, "stream_audio_cache")
                val streamBytes = streamDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val otherBytes = context.cacheDir.listFiles().orEmpty()
                    .filter { it.name != "stream_audio_cache" }
                    .sumOf { file -> if (file.isDirectory) file.walkTopDown().filter { it.isFile }.sumOf { it.length() } else file.length() } +
                    (context.externalCacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)
                Triple(streamBytes + otherBytes, streamBytes, otherBytes)
            }
            cacheBytes = cacheSizes.first
            streamCacheBytes = cacheSizes.second
            otherCacheBytes = cacheSizes.third
        }
    }
    var historyOpen by remember { mutableStateOf(false) }
    var themeDialogOpen by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(if (startupSafeMode) "system" else playerPrefs.getString("theme_mode", "system") ?: "system") }
    var themeAccentId by remember { mutableStateOf(if (startupSafeMode) "classic_gold" else playerPrefs.getString("theme_accent", "classic_gold") ?: "classic_gold") }
    var backgroundUri by remember { mutableStateOf(if (startupSafeMode) null else playerPrefs.getString("custom_background_uri", null)?.let(android.net.Uri::parse)) }
    var backgroundBitmap by remember { mutableStateOf<Bitmap?>(null) }
    
    var backgroundScale by remember { mutableFloatStateOf(playerPrefs.getFloat("background_scale", 1f).coerceIn(1f, 1.8f)) }
    var backgroundBlurEnabled by remember { mutableStateOf(playerPrefs.getBoolean("background_blur_enabled", false)) }
    val backgroundPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            backgroundUri = uri
            playerPrefs.edit().putString("custom_background_uri", uri.toString()).apply()
        }
    }
    LaunchedEffect(backgroundUri) {
        val uri = backgroundUri
        backgroundBitmap = null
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
            backgroundBitmap = decoded
            if (decoded == null) {
                // A stale/revoked URI or unsupported image must never block app startup.
                playerPrefs.edit().remove("custom_background_uri").apply()
                backgroundUri = null
            }
        }
    }
    val darkTheme = when (themeMode) { "light" -> false; "dark" -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    var sleepDeadlineMs by remember { mutableLongStateOf(context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).getLong("sleep_deadline", 0L)) }
    var sleepRemainingMinutes by remember { mutableStateOf(0) }
    LaunchedEffect(openHomeRequest) {
        when (openHomeRequest) {
            1 -> mainTab = 0
            2 -> {
                mainTab = 2
                settingsInfoAction = "下载与存储"
                settingsMessage = "下载通知已打开下载任务列表。"
                settingsInfoOpen = true
            }
        }
    }
    LaunchedEffect(Unit) {
        DownloadQueueManager.restoreAfterAppLaunch(context)
    }
    var effectsEnabled by remember { mutableStateOf(playerPrefs.getBoolean("effects_enabled", true)) }
    var bassStrength by remember { mutableFloatStateOf(playerPrefs.getInt("bass_strength", 350).toFloat()) }
    var virtualizerStrength by remember { mutableFloatStateOf(playerPrefs.getInt("virtualizer_strength", 250).toFloat()) }
    var effectsRefresh by remember { mutableStateOf(0) }
    var equalizerDialogOpen by remember { mutableStateOf(false) }
    var spectrumBars by remember { mutableStateOf(emptyList<Float>()) }
    var waveformBars by remember { mutableStateOf(emptyList<Float>()) }
    var audioSessionId by remember { mutableStateOf(0) }
    val audioEffects = remember(audioSessionId) { audioSessionId.takeIf { it > 0 }?.let { AudioEffects(it) } }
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
    LaunchedEffect(audioEffects, effectsEnabled, bassStrength, virtualizerStrength) {
        audioEffects?.let { fx ->
            fx.setEnabled(effectsEnabled)
            fx.setBassStrength(bassStrength.toInt())
            fx.setVirtualizerStrength(playerPrefs.getInt("virtualizer_strength", virtualizerStrength.toInt()).coerceIn(0, 1000))
            fx.setPreampGain(playerPrefs.getInt("eq_preamp_gain", 0).coerceIn(0, 1200))
        }
    }
    LaunchedEffect(audioEffects, currentTrackId, replayGainEnabled, replayGainAlbumMode, tracks, replayGainScanRevision) {
        val fx = audioEffects ?: return@LaunchedEffect
        fx.setLoudnessEnabled(
            replayGainEnabled || playerPrefs.getInt("eq_preamp_gain", 0).coerceIn(0, 1200) > 0
        )
        if (!replayGainEnabled) {
            fx.setReplayGainGain(null)
        } else {
            val localTrack = tracks.firstOrNull { it.id == currentTrackId }
            val gain = if (localTrack != null) withContext(Dispatchers.IO) {
                ReplayGainReader.read(context, localTrack.uri)?.gainDb(
                    useAlbumGain = replayGainAlbumMode
                ) ?: playerPrefs.getFloat("replaygain_scan_gain_${localTrack.id}", Float.NaN)
                    .takeIf { it.isFinite() }
            } else null
            fx.setReplayGainGain(gain)
        }
    }
    LaunchedEffect(playbackSpeed, player) {
        player()?.setPlaybackParameters(PlaybackParameters(playbackSpeed, 1f))
    }
    LaunchedEffect(lyrics, currentTitle, lyricsOffsetMs) {
        val lyricPrefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
        val encoded = org.json.JSONArray().apply {
            lyrics.forEach { put("${it.timeMs}|${it.text}") }
        }
        lyricPrefs.edit().putString("display_lines", encoded.toString())
            .putString("display_title", currentTitle)
            .putLong("display_offset", lyricsOffsetMs).apply()
        if (notificationLyricsEnabled || floatingLyricsEnabled) {
            runCatching { context.startService(Intent(context, LyricsDisplayService::class.java)) }
        }
    }
    LaunchedEffect(notificationLyricsEnabled, floatingLyricsEnabled) {
        val displayPrefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
        displayPrefs.edit()
            .putBoolean("notification_lyrics_enabled", notificationLyricsEnabled)
            .putBoolean("floating_lyrics_enabled", floatingLyricsEnabled).apply()
        playerPrefs.edit()
            .putBoolean("notification_lyrics_enabled", notificationLyricsEnabled)
            .putBoolean("floating_lyrics_enabled", floatingLyricsEnabled).apply()
        if (notificationLyricsEnabled || floatingLyricsEnabled) {
            runCatching { context.startService(Intent(context, LyricsDisplayService::class.java)) }
        } else {
            runCatching { context.stopService(Intent(context, LyricsDisplayService::class.java)) }
        }
    }
    val scope = rememberCoroutineScope()
    var downloadMessage by remember { mutableStateOf("") }
    val downloadTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            playerPrefs.edit().putString("download_tree_uri", uri.toString()).apply()
            downloadMessage = "下载目录已设置"
            android.widget.Toast.makeText(context, downloadMessage, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    var downloadConcurrency by remember { mutableStateOf(playerPrefs.getInt("download_concurrency", 2).coerceIn(1, 4)) }
    var downloadQueueRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(settingsInfoOpen, settingsInfoAction) {
        while (settingsInfoOpen && settingsInfoAction == "下载与存储") {
            downloadQueueRefresh++
            delay(700)
        }
    }
    fun downloadCurrentTrack() {
        val sourceTrack = queueTracks.firstOrNull { it.id == currentTrackId }
        if (sourceTrack == null || sourceTrack.sourceId.isNullOrBlank()) {
            android.widget.Toast.makeText(context, "当前音乐没有可下载的在线来源", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (playerPrefs.getString("download_tree_uri", null).isNullOrBlank()) {
            android.widget.Toast.makeText(context, "请先在设置 > 下载与存储中选择下载目录", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        DownloadQueueManager.enqueue(context, listOf(sourceTrack))
        downloadQueueRefresh++
        android.widget.Toast.makeText(context, "已加入下载队列", android.widget.Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(mainTab, onlineProvider) {
        val cachePrefs = playerPrefs
        val providerCacheKey = "catalog_last_refresh_" + onlineProvider
        val cacheAge = System.currentTimeMillis() - cachePrefs.getLong(providerCacheKey, 0L)
        val qqCountsNeedRefresh = onlineFeatured.any {
            it.source == OnlineMusicRepository.PROVIDER_QQ && it.trackCount < 0
        }
        val kugouCountsNeedRefresh = onlineFeatured.any {
            it.source == OnlineMusicRepository.PROVIDER_KUGOU && it.trackCount < 0
        }
        if (mainTab == 2 && onlineProvider !in catalogAutoRefreshAttemptedProviders &&
            (cacheAge >= 6L * 60L * 60L * 1000L || qqCountsNeedRefresh || kugouCountsNeedRefresh)) {
            catalogAutoRefreshAttemptedProviders = catalogAutoRefreshAttemptedProviders + onlineProvider
            scope.launch {
            onlineFeaturedLoading = true
            val accountProvider = when (onlineProvider) {
                OnlineMusicRepository.PROVIDER_KUGOU -> "kugou"
                OnlineMusicRepository.PROVIDER_QQ -> "qq"
                OnlineMusicRepository.PROVIDER_BILIBILI -> "bilibili"
                else -> "netease"
            }
            val cookies = PlatformAuthStore.cookies(context, accountProvider)
            val results = withContext(Dispatchers.IO) {
                Triple(
                    runCatching { OnlineMusicRepository.featuredPlaylists(onlineProvider, cookies) },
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
                    onlineFeatured = value
                    cachePrefs.edit().putString("catalog_featured", writeCatalogPlaylists(value)).apply()
                    refreshedAny = true
                }
            }
            results.second.onSuccess { value ->
                if (value.isNotEmpty()) {
                    onlineRadar = value
                    cachePrefs.edit().putString("catalog_radar", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            results.third.first.onSuccess { value ->
                if (value.isNotEmpty()) {
                    onlineHotRank = value
                    cachePrefs.edit().putString("catalog_hot", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            results.third.second.onSuccess { value ->
                if (value.isNotEmpty()) {
                    onlineNewRank = value
                    cachePrefs.edit().putString("catalog_new", writeCatalogTracks(value)).apply()
                    refreshedAny = true
                }
            }
            if (refreshedAny) cachePrefs.edit()
                .putLong(providerCacheKey, System.currentTimeMillis())
                .putLong("catalog_last_refresh", System.currentTimeMillis()).apply()
            onlineFeaturedLoading = false
            }
        }
    }
    var accountRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(accountRefresh) {
        remotePlaylists = emptyList()
        val providers = listOf(
            "netease" to OnlineMusicRepository.PROVIDER_NETEASE,
            "bilibili" to OnlineMusicRepository.PROVIDER_BILIBILI,
            "kugou" to OnlineMusicRepository.PROVIDER_KUGOU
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
        remotePlaylists = loaded
        if (selectedRemotePlaylist != null && loaded.none { remotePlaylistLabel(it) == activePlaylist }) {
            activePlaylist = "本地音乐"
            remotePlaylistTracks = emptyList()
        }
    }
    var authBusy by remember { mutableStateOf(false) }
    var authMessage by remember { mutableStateOf("") }
    var cookieDialogOpen by remember { mutableStateOf(false) }
    var cookieImportProvider by remember { mutableStateOf("netease") }
    var cookieImportText by remember { mutableStateOf("") }
    var neteasePasswordDialogOpen by remember { mutableStateOf(false) }
    var neteasePhone by remember { mutableStateOf("") }
    var neteaseCountryCode by remember { mutableStateOf("86") }
    var neteasePassword by remember { mutableStateOf("") }

    fun importPlatformCookies(provider: String, cookies: Map<String, String>) {
        authBusy = true
        authMessage = if (provider == "qq" || provider == "kugou") "正在检查登录凭据字段…" else "正在校验平台账号…"
        scope.launch {
            val result = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PlatformAuthStore.validate(provider, cookies)
                }
            }
            result.onSuccess { accountName ->
                runCatching { PlatformAuthStore.save(context, provider, cookies, accountName) }
                    .onSuccess {
                        accountRefresh++
                        authMessage = if (provider == "qq" || provider == "kugou") "登录凭据已保存：$accountName" else "登录成功：$accountName"
                    }
                    .onFailure { authMessage = "安全保存凭据失败：${it.message}" }
            }.onFailure { authMessage = it.message ?: "账号校验失败" }
            authBusy = false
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
            authMessage = "登录已取消"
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
        if (neteasePhone.isBlank() || neteasePassword.isBlank() || authBusy) return
        authBusy = true
        authMessage = "正在获取网易云设备校验并登录…"
        val phone = neteasePhone.trim()
        val countryCode = neteaseCountryCode.trim().removePrefix("+").ifBlank { "86" }
        val password = neteasePassword
        neteasePassword = ""
        neteasePasswordDialogOpen = false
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
                    .onSuccess { accountRefresh++; authMessage = "网易云登录成功：" + login.accountName; neteasePhone = "" }
                    .onFailure { authMessage = "登录凭据安全保存失败：" + it.message }
            }.onFailure { authMessage = it.message ?: "网易云登录失败" }
            authBusy = false
        }
    }

    val artworkPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = artworkTargetTrack
        artworkTargetTrack = null
        if (uri != null && target != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val value = uri.toString()
            playerPrefs.edit().putString("artwork_override_${target.id}", value).apply()
            val updated = target.copy(artworkUrl = value)
            tracks = tracks.map { if (it.id == target.id) updated else it }
            queueTracks = queueTracks.map { if (it.id == target.id) updated else it }
            android.widget.Toast.makeText(context, "专辑封面已更新", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure {
            android.widget.Toast.makeText(context, "封面设置失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val metadataWriteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val target = metadataPendingTrack
        metadataPendingTrack = null
        if (result.resultCode == android.app.Activity.RESULT_OK && target != null) {
            scope.launch {
                val writeResult = withContext(Dispatchers.IO) {
                    runCatching {
                        require(target.uri.scheme == "content" && target.uri.authority == MediaStore.AUTHORITY) {
                            "当前音乐不是系统媒体库中的本地音频"
                        }
                        Mp3Id3Writer.write(
                            context, target.uri,
                            metadataTitle.trim(), metadataArtist.trim(), metadataAlbum.trim(),
                            metadataAlbumArtist.trim(), metadataComposer.trim(), metadataYear.trim(),
                            metadataTrackNumber.trim(), metadataDiscNumber.trim()
                        )
                    }
                }
                writeResult.onSuccess {
                    // Embedded ID3 tags are already written and read back successfully.
                    // Refresh MediaStore's searchable columns as a secondary index only.
                    runCatching {
                        val values = android.content.ContentValues().apply {
                            put(MediaStore.Audio.Media.TITLE, metadataTitle.trim())
                            put(MediaStore.Audio.Media.ARTIST, metadataArtist.trim())
                            put(MediaStore.Audio.Media.ALBUM, metadataAlbum.trim())
                        }
                        context.contentResolver.update(target.uri, values, null, null)
                    }
                    val baseTrack = tracks.firstOrNull { it.id == target.id } ?: target
                    val updated = baseTrack.copy(
                        title = metadataTitle.trim().ifBlank { baseTrack.title },
                        artist = metadataArtist.trim().ifBlank { baseTrack.artist },
                        album = metadataAlbum.trim().ifBlank { baseTrack.album }
                    )
                    tracks = tracks.map { if (it.id == target.id) updated else it }
                    queueTracks = queueTracks.map { if (it.id == target.id) updated else it }
                    if (currentTrackId == target.id) {
                        currentTitle = updated.title
                        currentArtist = updated.artist
                        runCatching {
                            context.startService(android.content.Intent(context, PlaybackService::class.java).apply {
                                action = PlaybackService.ACTION_UPDATE_CURRENT_METADATA
                                putExtra(PlaybackService.EXTRA_METADATA_TRACK_ID, target.id)
                                putExtra(PlaybackService.EXTRA_METADATA_TITLE, updated.title)
                                putExtra(PlaybackService.EXTRA_METADATA_ARTIST, updated.artist)
                                putExtra(PlaybackService.EXTRA_METADATA_ALBUM, updated.album)
                            })
                        }
                    }
                    metadataMessage = "音乐标签已写入并校验（音乐、歌手、专辑及已填写的扩展字段）。"
                    android.widget.Toast.makeText(context, metadataMessage, android.widget.Toast.LENGTH_SHORT).show()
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
            metadataPendingTrack = track
            val request = MediaStore.createWriteRequest(context.contentResolver, listOf(track.uri))
            metadataWriteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            metadataPendingTrack = null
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
            val retainedCue = tracks.filterNot { it.source == "CUE分轨" && it.sourceId?.substringBeforeLast('#') == cuePath }
            val allCue = (retainedCue.filter { it.source == "CUE分轨" } + imported).distinctBy { it.id }
            playerPrefs.edit().putString("cue_tracks", writeCatalogTracks(allCue)).apply()
            tracks = retainedCue + imported
            activePlaylist = "本地音乐"
            settingsMessage = "已导入 ${imported.size} 首 CUE 分轨。"
        }.onFailure { settingsMessage = "CUE 导入失败：" + (it.message ?: "文件格式或权限错误") }
    }
    val m3uImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("无法读取 M3U 文件")
            val parsed = M3uPlaylistCodec.parse(raw)
            val trackPaths = tracks.mapNotNull { track ->
                val path = runCatching {
                    context.contentResolver.query(track.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
                path?.let { it to track }
            }
            val byUri = tracks.associateBy { it.uri.toString() }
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
                        duration = entry.durationSeconds.takeIf { it > 0L }?.times(1000L) ?: ((end ?: baseTrack.duration) - start).coerceAtLeast(0L),
                        source = "CUE分轨",
                        sourceId = "m3u:" + entry.path + "#" + start,
                        clipStartMs = start,
                        clipEndMs = end
                    )
                }
            }.distinctBy { it.id }
            require(matched.isNotEmpty()) { "歌单中的路径没有匹配到本机曲库音乐" }
            val displayName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "导入歌单.m3u"
            val baseName = File(displayName).nameWithoutExtension.ifBlank { "导入歌单" }
            var name = baseName
            var suffix = 2
            while (name in playlistSnapshot.playlists) { name = "$baseName ($suffix)"; suffix++ }
            savePlaylistSnapshot(playlistSnapshot.copy(playlists = playlistSnapshot.playlists + (name to matched.map { it.id })))
            activePlaylist = name
            settingsMessage = "已导入歌单「$name」：匹配 ${matched.size}/${parsed.entries.size} 首。"
        }.onFailure { settingsMessage = "M3U 导入失败：" + (it.message ?: "文件格式或路径错误") }
    }
    val m3uExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) runCatching {
            val exportTracks = when {
                activePlaylist == "我喜欢的音乐" -> tracks.filter { it.id in playlistSnapshot.favorites }
                activePlaylist == "本地音乐" -> tracks
                else -> tracks.filter { it.id in playlistSnapshot.playlists[activePlaylist].orEmpty() }
            }
            val entries = exportTracks.mapNotNull { track ->
                val path = context.contentResolver.query(track.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: track.uri.toString().takeIf { it.startsWith("content://") }
                path?.let { M3uEntry(it, track.title + " - " + track.artist, track.duration.takeIf { d -> d > 0L }?.div(1000L) ?: -1L, track.clipStartMs, track.clipEndMs, track.title, track.artist, track.album) }
            }
            val encoded = M3uPlaylistCodec.encode(entries)
            context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(encoded) } ?: error("无法写入 M3U 文件")
            settingsMessage = "已导出 ${entries.size} 首音乐。"
        }.onFailure { settingsMessage = "M3U 导出失败：" + (it.message ?: "未知错误") }
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            val root = org.json.JSONObject()
            root.put("format", "QianqianPlayerBackup")
            root.put("version", 1)
            root.put("createdAt", System.currentTimeMillis())
            root.put("playlists", PlaylistStore.export(playlistSnapshot))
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
            settingsMessage = "备份已导出。"
        }.onFailure { settingsMessage = "备份失败：" + (it.message ?: "未知错误") }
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
            settingsMessage = "备份已恢复。重启应用后可完整刷新设置与歌词缓存。"
        }.onFailure { settingsMessage = "恢复失败：" + (it.message ?: "备份格式错误") }
    }
    LaunchedEffect(currentTrackId, currentTitle, currentArtist) {
        if (currentTrackId > 0L) {
            val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val history = runCatching { org.json.JSONArray(stats.getString("history_ids", "[]") ?: "[]") }.getOrDefault(org.json.JSONArray())
            val ordered = buildList {
                add(currentTrackId)
                for (index in 0 until history.length()) {
                    val id = history.optLong(index, -1L)
                    if (id > 0L && id != currentTrackId) add(id)
                }
            }.take(100)
            val savedHistory = org.json.JSONArray().apply { ordered.forEach(::put) }
            stats.edit().putInt("plays_" + currentTrackId, stats.getInt("plays_" + currentTrackId, 0) + 1)
                .putLong("last_" + currentTrackId, now)
                .putString("history_ids", savedHistory.toString()).apply()
            statsRefresh++
        }
    }
    LaunchedEffect(sleepDeadlineMs) {
        if (sleepDeadlineMs > 0L) {
            while (true) {
                val remainingMs = sleepDeadlineMs - System.currentTimeMillis()
                if (remainingMs <= 0L) break
                sleepRemainingMinutes = ((remainingMs + 59_999L) / 60_000L).toInt()
                delay(1000)
            }
            player()?.pause()
            context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().remove("sleep_deadline").apply()
            sleepRemainingMinutes = 0
            sleepDeadlineMs = 0L
        }
    }
    val lyricExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(lyricEditorText.toByteArray(Charsets.UTF_8)) }
            lyricsMessage = "LRC 文件已导出"
        }.onFailure { lyricsMessage = "导出失败：${it.message ?: "无法写入文件"}" }
    }
    val lyricPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && currentTrackId >= 0L) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val selectedTrack = queueTracks.firstOrNull { it.id == currentTrackId } ?: tracks.firstOrNull { it.id == currentTrackId }
            val isLocalTrack = selectedTrack?.source == "本地音乐"
            if (isLocalTrack) {
                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                    .putString("track_$currentTrackId", uri.toString()).putString("source_$currentTrackId", "local").apply()
                lyricsSource = "local"
            } else {
                lyricsSource = "auto"
            }
            val raw = runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty() }.getOrDefault("")
            lyrics = LrcParser.parse(raw)
            enhancedLyrics = EnhancedLrcParser.parse(raw)
            plainLyricsText = if (lyrics.isEmpty()) raw else ""
            selectedTrack?.let { LyricsCache(context).put(it, raw, "auto") }
            lyricsCacheRevision++
            lyricsOpen = true
        }
    }
    // Artwork is resolved together with the automatic lyric lookup so a track never needs a manual cover search.
    LaunchedEffect(currentTrackId, currentTitle, currentArtist, queueTracks) {
        lyrics = emptyList()
        enhancedLyrics = emptyList()
        plainLyricsText = ""
        lyricEditorOpen = false
        lyricEditorText = ""
        translatedLines = emptyList()
        if (currentTrackId != -1L && currentTitle.isNotBlank()) {
            currentArtwork = null
            val preferredArtwork = queueTracks.firstOrNull { it.id == currentTrackId }?.artworkUrl
            val activeLyricTrack = queueTracks.firstOrNull { it.id == currentTrackId }
                ?: tracks.firstOrNull { it.id == currentTrackId }
            val isLocalTrack = activeLyricTrack?.source == "本地音乐"
            currentArtwork = runCatching {
                ArtworkRepository.load(
                    context, currentTrackId, currentTitle, currentArtist, preferredArtwork,
                    activeLyricTrack?.uri?.takeIf { isLocalTrack && it.scheme == "content" },
                    allowExternalLookup = isLocalTrack
                )
            }.getOrNull()
            val prefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
            lyricsOffsetMs = prefs.getLong("offset_$currentTrackId", 0L)
            translationEndpoint = prefs.getString("translation_endpoint", "") ?: ""
            translationTarget = prefs.getString("translation_target", "zh") ?: "zh"
            translatedLines = runCatching {
                val saved = org.json.JSONArray(prefs.getString("translation_$currentTrackId", "[]") ?: "[]")
                List(saved.length()) { index -> saved.optString(index) }
            }.getOrDefault(emptyList())
            lyricsSource = if (isLocalTrack) prefs.getString("source_$currentTrackId", "auto") ?: "auto" else "auto"
            val local = if (isLocalTrack) prefs.getString("track_$currentTrackId", null) else null
            val stableLyricsCache = LyricsCache(context)
            val cachedOnline = if (isLocalTrack) {
                if (lyricsSource == "auto") {
                    activeLyricTrack?.let { stableLyricsCache.get(it, "auto") }
                        ?: stableLyricsCache.get(currentTrackId, "auto")
                        ?: stableLyricsCache.get(currentTrackId, prefs.getString("source_$currentTrackId", "LRCLIB") ?: "LRCLIB")
                        ?: prefs.getString("online_$currentTrackId", null)
                } else {
                    activeLyricTrack?.let { stableLyricsCache.get(it, lyricsSource) }
                        ?: stableLyricsCache.get(currentTrackId, lyricsSource)
                        ?: prefs.getString("online_$currentTrackId", null)
                            ?.takeIf { prefs.getString("source_$currentTrackId", "") == lyricsSource }
                }
            } else {
                activeLyricTrack?.let { stableLyricsCache.get(it, "auto") }
            }
            val autoLookupSuppressed = activeLyricTrack?.let { stableLyricsCache.hasNoMatch(it, "auto") } == true
            val localRaw = local?.let { runCatching { context.contentResolver.openInputStream(android.net.Uri.parse(it))?.bufferedReader(Charsets.UTF_8)?.use { reader -> reader.readText() } }.getOrNull() }
            val raw = when (lyricsSource) {
                "local" -> localRaw
                "auto" -> localRaw ?: cachedOnline
                "edited" -> prefs.getString("edited_$currentTrackId", null) ?: cachedOnline
                else -> cachedOnline
            }
            lyrics = raw?.let { LrcParser.parse(it) }.orEmpty()
            enhancedLyrics = raw?.let { EnhancedLrcParser.parse(it) }.orEmpty()
            plainLyricsText = if (lyrics.isEmpty()) raw.orEmpty() else ""

            // Auto-match lyrics only after local and cached lyrics have missed.
            if (raw.isNullOrBlank() && currentTitle.isNotBlank() && activeLyricTrack != null && !autoLookupSuppressed) {
                lyricsLoading = true
                lyricsMessage = "正在自动匹配《${currentTitle}》的歌词…"
                val matchResult = runCatching {
                    val trackDuration = queueTracks.firstOrNull { it.id == currentTrackId }?.duration ?: duration
                    if (isLocalTrack) LyricsRepository.autoMatch(currentTitle, currentArtist, trackDuration.takeIf { it > 0L })
                    else LyricsRepository.forOnlineTrack(activeLyricTrack)
                }
                val matched = matchResult.getOrNull()
                if (matched != null) {
                    val matchedRaw = matched.syncedLyrics ?: matched.plainLyrics.orEmpty()
                    if (matchedRaw.isNotBlank()) {
                        if (isLocalTrack) {
                            LyricsCache(context).put(currentTrackId, matchedRaw, matched.source)
                            LyricsCache(context).put(currentTrackId, matchedRaw, "auto")
                            prefs.edit()
                                .putString("online_$currentTrackId", matchedRaw)
                                .putString("source_$currentTrackId", matched.source)
                                .apply()
                        }
                        activeLyricTrack.let { stableLyricsCache.put(it, matchedRaw, "auto") }
                        lyricsSource = matched.source
                        lyrics = LrcParser.parse(matchedRaw)
                        enhancedLyrics = EnhancedLrcParser.parse(matchedRaw)
                        plainLyricsText = if (lyrics.isEmpty()) matchedRaw else ""
                        lyricsMessage = "已自动匹配 · ${matched.source}"
                        lyricsCacheRevision++
                    } else {
                        activeLyricTrack?.let { stableLyricsCache.markNoMatch(it) }
                        lyricsMessage = "未获取到有效歌词，可手动搜索"
                    }
                } else if (matchResult.isSuccess) {
                    activeLyricTrack?.let { stableLyricsCache.markNoMatch(it) }
                    lyricsMessage = "暂未匹配到歌词，可手动搜索；自动匹配结果已缓存 12 小时"
                } else {
                    lyricsMessage = "歌词服务暂时连接失败，可稍后重试；本次不会缓存失败结果"
                }
                lyricsLoading = false
            } else if (raw.isNullOrBlank() && autoLookupSuppressed) {
                lyricsMessage = "已缓存暂无匹配结果，可手动搜索"
            }
        }
    }
    LaunchedEffect(tracks, catalogLoaded) {
        if (!playbackRestoreAttempted && catalogLoaded) {
            playbackRestoreAttempted = true
            val savedId = playerPrefs.getLong("last_track_id", -1L)
            val savedPosition = playerPrefs.getLong("last_position_ms", 0L)
            // Relaunch restores the last track and seek position, never resumes playback automatically.
            val savedWasPlaying = false
            val serializedQueue = readCatalogTracks(playerPrefs, "last_queue_tracks")
            val savedTrack = serializedQueue.firstOrNull { it.id == savedId }
                ?: tracks.firstOrNull { it.id == savedId }
            if (savedTrack != null) {
                val queueIds = runCatching {
                    val array = org.json.JSONArray(playerPrefs.getString("last_queue_ids", "[]"))
                    (0 until array.length()).map { array.getLong(it) }
                }.getOrDefault(emptyList())
                val restoredQueue = if (serializedQueue.isNotEmpty()) serializedQueue.distinctBy { it.id } else {
                    queueIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
                        .distinctBy { it.id }.ifEmpty { listOf(savedTrack) }
                }
                val restoreTrack = restoredQueue.firstOrNull { it.id == savedId } ?: savedTrack
                for (attempt in 0 until 40) {
                    if (player() != null) break
                    delay(250)
                }
                if (player() != null && player()?.mediaItemCount == 0) {
                    queueTracks = restoredQueue
                    // Protect the saved seek position while an online provider resolves its stream.
                    // The progress observer must not persist the temporary zero position.
                    playerPrefs.edit()
                        .putBoolean("restore_position_pending", true)
                        .putBoolean("restore_without_autoplay", true)
                        .apply()
                    onPlay(restoreTrack, restoredQueue)
                    // Online sources are resolved asynchronously. Do not seek as soon as the
                    // MediaItem appears: at that point ExoPlayer may still have an empty
                    // timeline, and the seek can be discarded (especially for remote streams).
                    var restoreReady = false
                    for (attempt in 0 until 300) {
                        val active = player()
                        if (active?.currentMediaItem?.mediaId == restoreTrack.id.toString() &&
                            active.playbackState == Player.STATE_READY) {
                            restoreReady = true
                            break
                        }
                        delay(100)
                    }
                    val restoredPlayer = player()
                    if (restoreReady && restoredPlayer?.currentMediaItem?.mediaId == restoreTrack.id.toString()) {
                        restoredPlayer.playWhenReady = false
                        val actualDuration = restoredPlayer.duration
                            .takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET }
                        // Some online catalogue entries report duration=0. Prefer the resolved
                        // stream duration; if neither source knows it, preserve the saved seek
                        // position instead of incorrectly clamping it back to zero.
                        val knownDuration = actualDuration ?: restoreTrack.duration.takeIf { it > 0L }
                        val safePosition = if (knownDuration != null) {
                            savedPosition.coerceAtMost((knownDuration - 1000L).coerceAtLeast(0L))
                        } else {
                            savedPosition.coerceAtLeast(0L)
                        }
                        if (safePosition > 0L) {
                            restoredPlayer.seekTo(safePosition)
                            // Let Media3 apply the pending seek before the UI/prefs are updated.
                            for (attempt in 0 until 30) {
                                if (kotlin.math.abs(restoredPlayer.currentPosition - safePosition) < 1500L) break
                                delay(100)
                            }
                        }
                        restoredPlayer.playWhenReady = false
                        restoredPlayer.pause()
                        playerPrefs.edit()
                            .putLong("last_position_ms", safePosition)
                            .putBoolean("last_was_playing", false)
                            .remove("restore_without_autoplay")
                            .remove("restore_position_pending")
                            .apply()
                        currentTrackId = restoreTrack.id
                        currentTitle = restoreTrack.title
                        currentArtist = restoreTrack.artist
                        position = safePosition
                    } else {
                        // Keep the previously saved position if the provider has not finished
                        // preparing; a later app launch can retry resolution without data loss.
                        playerPrefs.edit()
                            .putLong("last_position_ms", savedPosition.coerceAtLeast(0L))
                            .putBoolean("last_was_playing", false)
                            .remove("restore_without_autoplay")
                            .remove("restore_position_pending")
                            .apply()
                    }
                } else {
                    playerPrefs.edit().remove("restore_position_pending").apply()
                }
            }
        }
    }
    LaunchedEffect(player, audioEffects) {
        var lastProgressSave = 0L
        while (true) {
            val active = player()
            if (active != null) {
                audioSessionId = playerPrefs.getInt("audio_session_id", 0).coerceAtLeast(0)
                position = active.currentPosition.coerceAtLeast(0L)
                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                    .putLong("display_position", position).apply()
                duration = active.duration.takeIf { it > 0L } ?: 0L
                active.currentMediaItem?.mediaId?.toLongOrNull()?.let { mediaId ->
                    if (mediaId != currentTrackId) currentTrackId = mediaId
                }
                // Online provider IDs are intentionally negative; only -1 means no active track.
                if (active.currentMediaItem != null && currentTrackId != -1L &&
                    !playerPrefs.getBoolean("restore_position_pending", false) &&
                    System.currentTimeMillis() - lastProgressSave >= 1000L) {
                    playerPrefs.edit()
                        .putLong("last_track_id", currentTrackId)
                        .putLong("last_position_ms", position)
                        .putBoolean("last_was_playing", active.isPlaying || active.playWhenReady)
                        .putBoolean("shuffle_enabled", active.shuffleModeEnabled)
                        .putInt("repeat_mode", active.repeatMode)
                        .putFloat("player_volume", active.volume)
                        .putInt("last_queue_index", active.currentMediaItemIndex.coerceAtLeast(0))
                        .apply()
                    lastProgressSave = System.currentTimeMillis()
                }
                shuffleEnabled = active.shuffleModeEnabled
                repeatMode = active.repeatMode
                active.currentMediaItem?.mediaMetadata?.let { metadata ->
                    metadata.title?.toString()?.takeIf { it.isNotBlank() }?.let { currentTitle = it }
                    metadata.artist?.toString()?.takeIf { it.isNotBlank() }?.let { currentArtist = it }
                }
            }
            spectrumBars = audioEffects?.latestSpectrum?.take(28).orEmpty()
            waveformBars = audioEffects?.latestWaveform?.take(28).orEmpty()
            delay(120)
        }
    }
    LaunchedEffect(Unit) {
        val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(context, audioPermission) != PackageManager.PERMISSION_GRANTED) {
            catalogLoaded = true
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
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val data = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            while (c.moveToNext()) {
                val key = c.getLong(id)
                val path = if (data >= 0) c.getString(data).orEmpty() else ""
                val folderName = java.io.File(path).parentFile?.name?.ifBlank { "音乐" } ?: "音乐"
                found += Track(key, c.getString(title) ?: "未知音乐", c.getString(artist) ?: "未知歌手", c.getString(album) ?: "未知专辑", folderName, c.getLong(duration), ContentUris.withAppendedId(collection, key))
            }
        }
        val savedCueTracks = readCatalogTracks(playerPrefs, "cue_tracks").filter { it.source == "CUE分轨" }
        tracks = (found.filterNot { it.id in playlistSnapshot.hiddenLocalIds } + savedCueTracks.filterNot { it.id in playlistSnapshot.hiddenLocalIds })
            .distinctBy { it.id }
            .map { track -> track.copy(artworkUrl = playerPrefs.getString("artwork_override_${track.id}", null) ?: track.artworkUrl) }
        catalogLoaded = true
    }
    val accentOptions = listOf(
        Triple("classic_gold", "经典金棕", Color(0xFFA77A43)),
        Triple("qianqian_blue", "千千蓝", Color(0xFF397FC4)),
        Triple("jade_green", "翡翠绿", Color(0xFF398B72)),
        Triple("wine_red", "酒红", Color(0xFF9B4B52)),
        Triple("violet", "紫罗兰", Color(0xFF8068AD)),
        Triple("black_gold", "黑金", Color(0xFFB08A48))
    )
    val accentColor = accentOptions.firstOrNull { it.first == themeAccentId }?.third ?: Color(0xFFA77A43)
    val themeAccentColor = adaptiveAccent(accentColor, darkTheme)
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme(
        primary = themeAccentColor, onPrimary = readableOn(themeAccentColor),
        primaryContainer = themeAccentColor.copy(alpha = .24f), onPrimaryContainer = Color(0xFFF7EEE4),
        secondary = themeAccentColor, onSecondary = readableOn(themeAccentColor),
        secondaryContainer = themeAccentColor.copy(alpha = .20f), onSecondaryContainer = Color(0xFFF7EEE4),
        tertiary = themeAccentColor, onTertiary = readableOn(themeAccentColor),
        tertiaryContainer = themeAccentColor.copy(alpha = .18f), onTertiaryContainer = Color(0xFFF7EEE4),
        background = Color.Black, onBackground = Color(0xFFF5F5F5),
        surface = Color(0xFF191B1F), onSurface = Color(0xFFF2F2F2),
        surfaceVariant = Color(0xFF282B30), onSurfaceVariant = Color(0xFFBFC3CA),
        outline = Color(0xFFB0BBC7), outlineVariant = Color(0xFF84919F)
    ) else lightColorScheme(
        primary = accentColor, onPrimary = readableOn(accentColor),
        primaryContainer = themeAccentColor.copy(alpha = .13f), onPrimaryContainer = Color(0xFF202832),
        secondary = accentColor, onSecondary = readableOn(accentColor),
        secondaryContainer = themeAccentColor.copy(alpha = .11f), onSecondaryContainer = Color(0xFF202832),
        tertiary = accentColor, onTertiary = readableOn(accentColor),
        tertiaryContainer = themeAccentColor.copy(alpha = .10f), onTertiaryContainer = Color(0xFF202832),
        background = Color.White, onBackground = Color(0xFF202124),
        surface = Color.White, onSurface = Color(0xFF202124),
        surfaceVariant = Color(0xFFF3F4F6), onSurfaceVariant = Color(0xFF5F6368),
        outline = Color(0xFF65717D), outlineVariant = Color(0xFF8996A4)
    ), typography = AppTypography.material) {
        val appColors = MaterialTheme.colorScheme
        val pageBackground = if (backgroundBitmap != null) { if (darkTheme) Color(0xC4000000) else Color(0xC4F7F9FC) } else if (darkTheme) Color.Black else Color.White

        val classicTabContent: @Composable (Modifier) -> Unit = { pageModifier ->
            PlaylistHomeScreen(
                modifier = pageModifier,
                pageBackground = if (backgroundBitmap != null) Color.Transparent else pageBackground,
                appColors = appColors,
                darkTheme = darkTheme,
                allTracks = tracks,
                selectedTracks = visiblePlaylistTracks,
                currentTrackId = currentTrackId,
                currentTitle = currentTitle,
                currentArtist = currentArtist,
                currentArtwork = currentArtwork,
                activePlaylist = activePlaylist,
                playlistNames = buildList {
                    add("##本地歌单")
                    add("本地音乐")
                    add("我喜欢的音乐")
                    addAll(playlistSnapshot.playlists.keys.toList())
                    remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_NETEASE }.takeIf { it.isNotEmpty() }?.let { add("##网易云音乐") }
                    addAll(remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_NETEASE }.map { remotePlaylistLabel(it) })
                    remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_BILIBILI }.takeIf { it.isNotEmpty() }?.let { add("##哔哩哔哩") }
                    addAll(remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_BILIBILI }.map { remotePlaylistLabel(it) })
                    remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_QQ }.takeIf { it.isNotEmpty() }?.let { add("##QQ音乐") }
                    addAll(remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_QQ }.map { remotePlaylistLabel(it) })
                    remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_KUGOU }.takeIf { it.isNotEmpty() }?.let { add("##酷狗音乐") }
                    addAll(remotePlaylists.filter { it.source == OnlineMusicRepository.PROVIDER_KUGOU }.map { remotePlaylistLabel(it) })
                },
                localPlaylistNames = playlistSnapshot.playlists.keys,
                favoriteIds = playlistSnapshot.favorites,
                playlistCounts = playlistSnapshot.playlists.mapValues { it.value.size } +
                    remotePlaylists.associate { remotePlaylistLabel(it) to it.trackCount },
                onlinePlaylists = remotePlaylists,
                remotePlaylistLoading = remotePlaylistLoading,
                onSelectPlaylist = { name ->
                    val remote = remotePlaylists.firstOrNull { remotePlaylistLabel(it) == name }
                    if (remote != null) {
                        activePlaylist = name
                        remotePlaylistTracks = emptyList()
                        remotePlaylistLoadingState.value = true
                        scope.launch {
                            val providerId = when (remote.source) {
                                OnlineMusicRepository.PROVIDER_BILIBILI -> "bilibili"
                                OnlineMusicRepository.PROVIDER_QQ -> "qq"
                                OnlineMusicRepository.PROVIDER_KUGOU -> "kugou"
                                else -> "netease"
                            }
                            val result = runCatching {
                                withContext(Dispatchers.IO) {
                                    OnlineMusicRepository.playlistTracks(remote, PlatformAuthStore.cookies(context, providerId))
                                }
                            }
                            remotePlaylistTracks = result.getOrDefault(emptyList())
                            if (result.isSuccess && remote.source == OnlineMusicRepository.PROVIDER_QQ) updateCachedPlaylistCount(remote, result.getOrThrow().size)
                            remotePlaylistLoadingState.value = false
                            result.exceptionOrNull()?.let {
                                android.widget.Toast.makeText(context, "歌单加载失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        activePlaylist = name
                        remotePlaylistTracks = emptyList()
                    }
                },
                onPlay = { track, list ->
                    currentTitle = track.title
                    currentArtist = track.artist
                    currentTrackId = track.id
                    queueTracks = list
                    onPlay(track, list)
                },
                onCreatePlaylist = { name ->
                    val clean = name.trim()
                    if (clean.isNotEmpty() && clean !in listOf("本地音乐", "我喜欢的音乐") && clean !in playlistSnapshot.playlists.keys)
                        savePlaylistSnapshot(playlistSnapshot.copy(playlists = playlistSnapshot.playlists + (clean to emptyList())))
                },
                onRenamePlaylist = { oldName, newName ->
                    val clean = newName.trim()
                    if (clean.isNotEmpty() && clean !in listOf("本地音乐", "我喜欢的音乐") && (clean == oldName || clean !in playlistSnapshot.playlists.keys)) {
                        val updated = (playlistSnapshot.playlists - oldName) + (clean to playlistSnapshot.playlists[oldName].orEmpty())
                        savePlaylistSnapshot(playlistSnapshot.copy(playlists = updated))
                        activePlaylist = clean
                    }
                },
                onDeletePlaylist = { name ->
                    savePlaylistSnapshot(playlistSnapshot.copy(playlists = playlistSnapshot.playlists - name))
                    if (activePlaylist == name) activePlaylist = "本地音乐"
                },
                onToggleFavorite = { id ->
                    savePlaylistSnapshot(playlistSnapshot.copy(favorites =
                        if (id in playlistSnapshot.favorites) playlistSnapshot.favorites - id else playlistSnapshot.favorites + id))
                }
            )
        }

        val discoverTabContent: @Composable (Modifier) -> Unit = { pageModifier ->
                DiscoverMusicPage(
                    modifier = pageModifier,
                    pageBackground = if (backgroundBitmap != null) Color.Transparent else pageBackground,
                    appColors = appColors,
                    darkTheme = darkTheme,
                    provider = onlineProvider,
                    selectedPlaylist = catalogSelectedPlaylist,
                    onPlaylistBack = { catalogSelectedPlaylist = null },
                    query = onlineQuery,
                    results = onlineResults,
                    featured = if (onlineProvider == OnlineMusicRepository.PROVIDER_ALL) onlineFeatured else onlineFeatured.filter { it.source == onlineProvider },
                    featuredLoading = onlineFeaturedLoading,
                    loading = onlineLoading,
                    message = onlineMessage,
                    radar = onlineRadar,
                    newRank = onlineNewRank,
                    hotRank = onlineHotRank,
                    localTracks = tracks,
                    onProviderChange = { onlineProvider = it; onlineResults = emptyList(); onlineMessage = "搜索" + it + "曲库" },
                    onQueryChange = { onlineQuery = it },
                    onRefresh = {
                        onlineFeaturedLoading = true
                        scope.launch {
                            val accountProvider = when (onlineProvider) {
                                OnlineMusicRepository.PROVIDER_KUGOU -> "kugou"
                                OnlineMusicRepository.PROVIDER_QQ -> "qq"
                                OnlineMusicRepository.PROVIDER_BILIBILI -> "bilibili"
                                else -> "netease"
                            }
                            onlineFeatured = withContext(Dispatchers.IO) {
                                OnlineMusicRepository.featuredPlaylists(onlineProvider, PlatformAuthStore.cookies(context, accountProvider))
                            }
                            playerPrefs.edit().putString("catalog_featured", writeCatalogPlaylists(onlineFeatured))
                                .putLong("catalog_last_refresh_" + onlineProvider, System.currentTimeMillis()).apply()
                            onlineFeaturedLoading = false
                        }
                    },
                    onSearch = {
                        onlineLoading = true
                        onlineMessage = if (onlineProvider == OnlineMusicRepository.PROVIDER_ALL) "正在搜索全部可用平台…" else "正在连接" + onlineProvider + "…"
                        scope.launch {
                            val cookieProvider = if (onlineProvider == OnlineMusicRepository.PROVIDER_BILIBILI) "bilibili" else "netease"
                            val result = runCatching {
                                OnlineMusicRepository.search(onlineQuery.trim(), onlineProvider, PlatformAuthStore.cookies(context, cookieProvider))
                            }
                            onlineResults = result.getOrDefault(emptyList())
                            onlineMessage = result.exceptionOrNull()?.message ?: buildString {
                                append("找到 ").append(onlineResults.size).append(" 首音乐")
                                }
                            onlineLoading = false
                        }
                    },
                    onPlaylistClick = { playlist ->
                        catalogSelectedPlaylist = playlist
                        onlineLoading = true
                        scope.launch {
                            val accountProvider = when (playlist.source) {
                                OnlineMusicRepository.PROVIDER_KUGOU -> "kugou"
                                OnlineMusicRepository.PROVIDER_QQ -> "qq"
                                OnlineMusicRepository.PROVIDER_BILIBILI -> "bilibili"
                                else -> "netease"
                            }
                            val result = runCatching {
                                OnlineMusicRepository.playlistTracks(playlist, PlatformAuthStore.cookies(context, accountProvider))
                            }
                            onlineResults = result.getOrDefault(emptyList())
                            if (result.isSuccess && playlist.source == OnlineMusicRepository.PROVIDER_QQ) updateCachedPlaylistCount(playlist, result.getOrThrow().size)
                            onlineMessage = result.exceptionOrNull()?.message ?: "歌单「${playlist.title}」· ${onlineResults.size} 首"
                            onlineLoading = false
                        }
                    },
                    onTrackClick = { track, list ->
                        currentTitle = track.title; currentArtist = track.artist; currentTrackId = track.id
                        queueTracks = list; onPlay(track, list)
                    }
                )
            
        }

        val localSearchTabContent: @Composable (Modifier) -> Unit = { pageModifier ->
                LocalTrackSearchPage(
                    modifier = pageModifier,
                    tracks = tracks,
                    query = exploreQuery,
                    lyricsCacheRevision = lyricsCacheRevision,
                    appColors = appColors,
                    pageBackground = pageBackground,
                    onQueryChange = { exploreQuery = it },
                    onTrackClick = { track, matches ->
                            currentTitle = track.title
                        currentArtist = track.artist
                        currentTrackId = track.id
                        queueTracks = matches
                        onPlay(track, matches)
                    }
                )
            
        }

        val settingsTabContent: @Composable (Modifier) -> Unit = { pageModifier ->
                SettingsHomePage(
                    modifier = pageModifier,
                    listState = settingsHomeListState,
                    darkTheme = darkTheme,
                    appColors = appColors,
                    onSelectItem = { item ->
                        when (item) {
                            "播放与定时" -> { settingsSection = 0; settingsOpen = true }
                            "下载与存储" -> {
                                settingsInfoAction = item
                                val selected = playerPrefs.getString("download_tree_uri", null)
                                settingsMessage = "在线音乐下载会保存到你选择的目录。当前目录：" + if (selected.isNullOrBlank()) "尚未设置" else "已设置"
                                settingsInfoOpen = true
                            }
                            "关于千千静听" -> {
                                settingsInfoAction = item
                                updateStatus = "尚未检查更新"
                                updateAvailable = false
                                settingsInfoOpen = true
                            }
                            "播放体验" -> { settingsSection = 3; settingsOpen = true }
                            "设备与播放", "设备与小窗" -> { settingsSection = 5; settingsOpen = true }
                            "音效与均衡器" -> { settingsSection = 1; settingsOpen = true }
                            "曲库与音乐来源" -> { settingsSection = 2; settingsOpen = true }
                            "歌词与字幕" -> { settingsSection = 4; settingsOpen = true }
                            "主题与背景" -> themeDialogOpen = true
                            "播放统计" -> historyOpen = true
                            else -> {
                                settingsInfoAction = item
                                settingsMessage = when (item) {
                                    "下载与存储" -> {
                                        val bytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
                                            (context.externalCacheDir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L)
                                        "当前临时缓存约 " + (bytes / 1024 / 1024) + " MB。清理只会删除临时缓存，不会删除本地音乐。"
                                    }
                                    "播放统计" -> {
                                        val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
                                        val total = tracks.sumOf { stats.getInt("plays_" + it.id, 0) }
                                        val top = tracks.sortedByDescending { stats.getInt("plays_" + it.id, 0) }.take(8)
                                            .filter { stats.getInt("plays_" + it.id, 0) > 0 }
                                            .joinToString("\n") { it.title + " · " + stats.getInt("plays_" + it.id, 0) + " 次" }
                                        "累计播放记录：$total 次\n\n常听音乐：\n" + top.ifBlank { "暂无播放记录" }
                                    }
                                    else -> "当前版本暂无更多设置。"
                                }
                                settingsInfoOpen = true
                            }
                        }
                    }
                )
            
        }

        val settingsHubTabContent: @Composable (Modifier) -> Unit = { pageModifier ->
            SettingsHubTabContent(
                modifier = pageModifier,
                pageBackground = pageBackground,
                appColors = appColors,
                onOpenSection = { settingsSection = it; settingsOpen = true },
                onOpenLyrics = { lyricsOpen = true }
            )
        }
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
            if (backgroundBitmap != null) {
                Image(
                    bitmap = backgroundBitmap!!.asImageBitmap(),
                    contentDescription = "自定义应用背景",
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val blurScale = if (backgroundBlurEnabled) 1.045f else 1f
                        scaleX = backgroundScale * blurScale
                        scaleY = backgroundScale * blurScale
                    }.then(if (backgroundBlurEnabled) Modifier.blur(18.dp) else Modifier),
                    contentScale = ContentScale.Crop,
                    alpha = 1f
                )
            }
            PlayerTabScene(
                visitedTabs = visitedTabs,
                mainTab = mainTab,
                animateTabTransitions = !suppressTabTransitions,
                darkTheme = darkTheme,
                appColors = appColors,
                settingsVisible = !settingsOpen && !settingsInfoOpen,
                classicTabContent = classicTabContent,
                discoverTabContent = discoverTabContent,
                localSearchTabContent = localSearchTabContent,
                settingsTabContent = settingsTabContent,
                settingsHubTabContent = settingsHubTabContent,
                miniPlayerVisible = currentTrackId != -1L,
                miniTitle = currentTitle, miniArtist = currentArtist, miniArtwork = currentArtwork,
                miniIsPlaying = displayedIsPlaying, miniPosition = position, miniDuration = duration,
                onMiniOpen = { tabBeforeExpandedPlayer = mainTab; manualLandscapeMode = false; expandedPlayerOpen = true }, onMiniControl = handlePlayerControl,
                onMainTabChange = { mainTab = it }
            )
            val activeTrackForActions = queueTracks.firstOrNull { it.id == currentTrackId }
                ?: tracks.firstOrNull { it.id == currentTrackId }
            val canRemoveCurrentTrackFromActivePlaylist = when {
                activePlaylist == "本地音乐" -> false
                selectedRemotePlaylist != null -> remotePlaylistTracks.any { it.id == currentTrackId }
                activePlaylist == "我喜欢的音乐" -> currentTrackId in playlistSnapshot.favorites
                else -> currentTrackId in playlistSnapshot.playlists[activePlaylist].orEmpty()
            }
            ExpandedPlayerLayer(
                visible = expandedPlayerOpen,
                systemAutoRotateEnabled = systemAutoRotateEnabled,
                manualLandscapeMode = manualLandscapeMode,
                keepScreenOnLandscape = keepScreenOnLandscape,
                onRequestManualLandscape = { manualLandscapeMode = true },
                onExitManualLandscape = { manualLandscapeMode = false },
                title = currentTitle, artist = currentArtist, artwork = currentArtwork,
                isPlaying = displayedIsPlaying, position = position, duration = duration,
                spectrum = spectrumBars, waveform = waveformBars, lyricLines = lyrics.map { it.text },
                activeLyricIndex = lyrics.indexOfLast { it.timeMs + lyricsOffsetMs <= position },
                shuffleEnabled = shuffleEnabled, repeatMode = repeatMode,
                isFavorite = activeTrackForActions?.let { it.id in playlistSnapshot.favorites } == true,
                activePlaylist = activePlaylist,
                canRemoveFromPlaylist = canRemoveCurrentTrackFromActivePlaylist,
                isLocalTrack = activeTrackForActions?.source == "本地音乐",
                currentSource = activeTrackForActions?.source ?: "本地音乐",
                onClose = { closeExpandedPlayer() }, onControl = handlePlayerControl,
                onSeek = { position = it; player()?.seekTo(it) },
                onShuffle = { val next = !shuffleEnabled; player()?.shuffleModeEnabled = next; playerPrefs.edit().putBoolean("shuffle_enabled", next).apply() },
                onRepeat = { val next = when (repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }; player()?.repeatMode = next; playerPrefs.edit().putInt("repeat_mode", next).apply() },
                onQueue = { queueOpen = true },
                onLyrics = { fullScreenLyricsOpen = true },
                onLyricsSync = { lyricsOpen = true },
                onEqualizer = { equalizerDialogOpen = true },
                onDownload = { downloadCurrentTrack() },
                onToggleFavorite = {
                    activeTrackForActions?.let { track ->
                        savePlaylistSnapshot(playlistSnapshot.copy(favorites =
                            if (track.id in playlistSnapshot.favorites) playlistSnapshot.favorites - track.id
                            else playlistSnapshot.favorites + track.id))
                    }
                },
                onAddToPlaylist = { addToPlaylistTrack = activeTrackForActions },
                onEditMetadata = {
                    activeTrackForActions?.takeIf { it.source == "本地音乐" }?.let { track ->
                        metadataEditTrack = track
                        metadataAutoFillLoading = false
                        metadataMessage = ""
                        metadataTitle = track.title
                        metadataArtist = track.artist
                        metadataAlbum = track.album
                        metadataAlbumArtist = readMetadataColumn(track, "album_artist")
                        metadataComposer = readMetadataColumn(track, "composer")
                        metadataYear = readMetadataColumn(track, "year")
                        metadataTrackNumber = readMetadataColumn(track, "track")
                        metadataDiscNumber = readMetadataColumn(track, "disc_number")
                    }
                },
                onEditArtwork = {
                    activeTrackForActions?.takeIf { it.source == "本地音乐" }?.let { track ->
                        artworkTargetTrack = track
                        artworkPickerLauncher.launch(arrayOf("image/*"))
                    }
                },
                onRemoveFromPlaylist = {
                    activeTrackForActions?.let { track ->
                        when (activePlaylist) {
                            "我喜欢的音乐" -> savePlaylistSnapshot(playlistSnapshot.copy(favorites = playlistSnapshot.favorites - track.id))
                            "本地音乐" -> {
                                savePlaylistSnapshot(playlistSnapshot.copy(hiddenLocalIds = playlistSnapshot.hiddenLocalIds + track.id,
                                    favorites = playlistSnapshot.favorites - track.id,
                                    playlists = playlistSnapshot.playlists.mapValues { it.value - track.id }))
                                tracks = tracks.filterNot { it.id == track.id }
                            }
                            else -> savePlaylistSnapshot(playlistSnapshot.copy(playlists = playlistSnapshot.playlists +
                                (activePlaylist to playlistSnapshot.playlists[activePlaylist].orEmpty().filterNot { it == track.id })))
                        }
                    }
                }
            )
            PlayerOverlaySlot {
            addToPlaylistTrack?.let { target ->
                GlassAlertDialog(
                    onDismissRequest = { addToPlaylistTrack = null },
                    title = { Text("收藏到歌单") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                            Text(target.title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.caption)
                            TextButton(onClick = {
                                savePlaylistSnapshot(playlistSnapshot.copy(favorites = playlistSnapshot.favorites + target.id))
                                addToPlaylistTrack = null
                            }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.Favorite, null); Spacer(Modifier.width(8.dp)); Text("我喜欢的音乐", modifier = Modifier.weight(1f))
                            }
                            playlistSnapshot.playlists.keys.forEach { name ->
                                TextButton(onClick = {
                                    val old = playlistSnapshot.playlists[name].orEmpty()
                                    savePlaylistSnapshot(playlistSnapshot.copy(playlists = playlistSnapshot.playlists +
                                        (name to (old + target.id).distinct())))
                                    addToPlaylistTrack = null
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.QueueMusic, null); Spacer(Modifier.width(8.dp)); Text(name, modifier = Modifier.weight(1f))
                                }
                            }
                            if (playlistSnapshot.playlists.isEmpty()) Text("还没有自建歌单，请先在「我的歌单」页面创建。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    confirmButton = { TextButton(onClick = { addToPlaylistTrack = null }) { Text("关闭") } }
                )
            }
            }
            PlayerOverlaySlot {
            if (lyricsOpen) {
                val activeLyric = lyrics.indexOfLast { it.timeMs + lyricsOffsetMs <= position }
                val lyricsDialogLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                // Keep the platform dialog width unchanged in landscape; use the available
                // vertical space instead so the lyric list has more room above the actions.
                val lyricsDialogHeight = (LocalConfiguration.current.screenHeightDp - 24).coerceAtLeast(260).dp
                GlassAdaptiveAlertDialog(
                    onDismissRequest = { lyricsOpen = false },
                    landscapeHeight = if (lyricsDialogLandscape) lyricsDialogHeight else null,
                    title = {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("同步歌词", modifier = Modifier.weight(1f))
                        }
                    },
                    text = {
                        Column(
                            Modifier
                                .then(if (lyricsDialogLandscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth().heightIn(max = 430.dp))
                                .verticalScroll(rememberScrollState())
                        ) {
                            OutlinedTextField(value = lyricSearchTitle, onValueChange = { lyricSearchTitle = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("音乐名称") })
                            OutlinedTextField(value = lyricSearchArtist, onValueChange = { lyricSearchArtist = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("歌手") })
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("歌词来源", color = glassPalette().accentText(MaterialTheme.colorScheme.primary), fontWeight = FontWeight.Medium)
                                Spacer(Modifier.width(8.dp))
                                val selectedTrackForLyrics = queueTracks.firstOrNull { it.id == currentTrackId }
                                    ?: tracks.firstOrNull { it.id == currentTrackId }
                                val localLyricsTrack = selectedTrackForLyrics?.source == "本地音乐"
                                val lyricSourceOptions = if (localLyricsTrack) {
                                    listOf("auto" to "自动选择", "local" to "本地歌词", "edited" to "手动编辑",
                                        "网易云音乐" to "网易云音乐", "LRCLIB" to "LRCLIB",
                                        "AMLL TTML（网易云/QQ 聚合）" to "AMLL TTML",
                                        "酷狗音乐" to "酷狗音乐", "QQ音乐" to "QQ音乐", "Lyrics.ovh" to "Lyrics.ovh")
                                } else listOf("auto" to "当前播放平台")
                                Box {
                                    TextButton(onClick = { lyricsSourceMenu = true }) {
                                        Text(when (lyricsSource) {
                                            "local" -> "本地歌词"; "edited" -> "手动编辑"; "LRCLIB" -> "LRCLIB"
                                            "网易云音乐" -> "网易云音乐"; "酷狗音乐" -> "酷狗音乐"; "QQ音乐" -> "QQ音乐"
                                            "Lyrics.ovh" -> "Lyrics.ovh"; "AMLL TTML（网易云/QQ 聚合）" -> "AMLL TTML"
                                            else -> if (localLyricsTrack) "自动选择" else "当前播放平台"
                                        })
                                        Icon(Icons.Default.ArrowDropDown, null)
                                    }
                                    GlassDropdownMenu(expanded = lyricsSourceMenu, onDismissRequest = { lyricsSourceMenu = false }) {
                                        lyricSourceOptions.forEach { (value, label) ->
                                            DropdownMenuItem(text = { Text(label) }, onClick = {
                                                lyricsSource = value
                                                lyricsSourceMenu = false
                                                val prefs = context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE)
                                                if (localLyricsTrack) prefs.edit().putString("source_$currentTrackId", value).apply()
                                                val localUri = if (localLyricsTrack) prefs.getString("track_$currentTrackId", null) else null
                                                val localRaw = localUri?.let { uri -> runCatching { context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull() }
                                                val lyricCache = LyricsCache(context)
                                                val onlineRaw = if (localLyricsTrack) {
                                                    selectedTrackForLyrics?.let { lyricCache.get(it, value) }
                                                        ?: lyricCache.get(currentTrackId, value)
                                                        ?: selectedTrackForLyrics?.let { lyricCache.get(it, "LRCLIB") }
                                                        ?: lyricCache.get(currentTrackId, "LRCLIB")
                                                        ?: prefs.getString("online_$currentTrackId", null)
                                                } else selectedTrackForLyrics?.let { lyricCache.get(it, "auto") }
                                                val selectedRaw = if (localLyricsTrack) {
                                                    when (value) { "local" -> localRaw; "auto" -> localRaw ?: onlineRaw; else -> onlineRaw }
                                                } else onlineRaw
                                                lyrics = selectedRaw?.let { LrcParser.parse(it) }.orEmpty()
                                                enhancedLyrics = selectedRaw?.let { EnhancedLrcParser.parse(it) }.orEmpty()
                                                plainLyricsText = if (lyrics.isEmpty()) selectedRaw.orEmpty() else ""
                                                translatedLines = emptyList()
                                                lyricsMessage = if (selectedRaw == null) "当前来源暂无缓存歌词，请先匹配或导入。" else "已切换歌词来源"
                                            })
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = {
                                    lyricEditorText = if (plainLyricsText.isNotBlank()) plainLyricsText else LrcEditor.serialize(lyrics)
                                    lyricEditorOpen = true
                                }) { Text("编辑歌词") }
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                colors = CardDefaults.cardColors(containerColor = appColors.surfaceVariant),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                    Text("歌词时间微调 · 实时预览", color = glassPalette().textPrimary, fontWeight = FontWeight.Bold, fontSize = AppTypography.body)
                                    Text("当前偏移：${if (lyricsOffsetMs >= 0) "+" else ""}${lyricsOffsetMs} ms", color = glassPalette().textPrimary, fontSize = AppTypography.body)
                                    Slider(
                                        value = (lyricsOffsetMs / 1000f).coerceIn(-10f, 10f),
                                        onValueChange = { value ->
                                            lyricsOffsetMs = (value * 1000f).toLong()
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$currentTrackId", lyricsOffsetMs).apply()
                                        },
                                        valueRange = -10f..10f
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = {
                                            lyricsOffsetMs -= 500L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$currentTrackId", lyricsOffsetMs).apply()
                                        }) { Text("提前 0.5 秒") }
                                        Text(" ${if (lyricsOffsetMs >= 0) "+" else ""}${lyricsOffsetMs} ms ", color = glassPalette().textPrimary, fontSize = AppTypography.secondary, fontWeight = FontWeight.Bold)
                                        TextButton(onClick = {
                                            lyricsOffsetMs += 500L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$currentTrackId", lyricsOffsetMs).apply()
                                        }) { Text("延后 0.5 秒") }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                        TextButton(onClick = {
                                            lyricsOffsetMs = 0L
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$currentTrackId", 0L).apply()
                                        }) { Text("恢复默认") }
                                    }
                                }
                            }
                            LyricsLinesList(
                                lyrics = lyrics,
                                enhancedLyrics = enhancedLyrics,
                                plainText = plainLyricsText,
                                translatedLines = translatedLines,
                                positionMs = position,
                                offsetMs = lyricsOffsetMs,
                                colors = glassDialogColorScheme()
                            )
                            if (lyrics.isNotEmpty()) {
                                OutlinedTextField(value = translationEndpoint, onValueChange = {
                                    translationEndpoint = it
                                    context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_endpoint", it).apply()
                                }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("LibreTranslate 服务 HTTPS 地址（可选）") })
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(value = translationTarget, onValueChange = {
                                        translationTarget = it
                                        context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_target", it).apply()
                                    }, modifier = Modifier.weight(1f).widthIn(min = 0.dp), singleLine = true, label = { Text("目标语言") })
                                    TextButton(modifier = Modifier.widthIn(min = 76.dp), contentPadding = PaddingValues(horizontal = 6.dp), enabled = !translationLoading && translationEndpoint.startsWith("https://"), onClick = {
                                        translationLoading = true
                                        scope.launch {
                                            val result = runCatching { LyricsRepository.translate(lyrics.joinToString("\n") { it.text }, translationTarget, translationEndpoint) }
                                            translatedLines = result.getOrNull()?.lines().orEmpty()
                                            if (result.isSuccess) {
                                                val saved = org.json.JSONArray()
                                                translatedLines.forEach { saved.put(it) }
                                                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putString("translation_$currentTrackId", saved.toString()).apply()
                                            }
                                            lyricsMessage = result.exceptionOrNull()?.message ?: "翻译完成"
                                            translationLoading = false
                                        }
                                    }) { Text(if (translationLoading) "翻译中" else "翻译歌词") }
                                }
                            }
                            if (lyricsMessage.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(lyricsMessage, color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            }
                            if (lyricsLoading) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (onlineLyrics.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text("在线搜索结果", fontWeight = FontWeight.Bold, color = glassPalette().accentText(MaterialTheme.colorScheme.primary))
                                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                                    items(onlineLyrics) { item ->
                                        Column(
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                val raw = item.syncedLyrics ?: item.plainLyrics.orEmpty()
                                                val parsed = LrcParser.parse(raw)
                                                lyrics = parsed
                                                enhancedLyrics = EnhancedLrcParser.parse(raw)
                                                plainLyricsText = if (parsed.isEmpty()) raw else ""
                                                val lyricCache = LyricsCache(context)
                                                val selectedTrack = queueTracks.firstOrNull { it.id == currentTrackId }
                                                    ?: tracks.firstOrNull { it.id == currentTrackId }
                                                selectedTrack?.let { lyricCache.put(it, raw, "auto") }
                                                if (selectedTrack?.source == "本地音乐") {
                                                    context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                                                        .putString("online_$currentTrackId", raw).putString("source_$currentTrackId", item.source).apply()
                                                    lyricCache.put(currentTrackId, raw, item.source)
                                                    lyricCache.put(currentTrackId, raw, "auto")
                                                }
                                                lyricsSource = item.source
                                                lyricsOffsetMs = 0L
                                                context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit().putLong("offset_$currentTrackId", 0L).apply()
                                                translatedLines = emptyList()
                                                lyricsMessage = if (item.syncedLyrics != null) "已应用并缓存同步歌词" else "已应用普通歌词（不保证逐句同步）"
                                                lyricsCacheRevision++
                                                onlineLyrics = emptyList()
                                            }.padding(vertical = 8.dp)
                                        ) {
                                            Text(item.title + " · " + item.artist, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                                            Text(item.source + " · " + if (item.syncedLyrics != null) "同步歌词" else "普通歌词", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.caption)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Column {
                            Row {
                            TextButton(onClick = {
                                lyricsLoading = true
                                lyricsMessage = "正在自动匹配歌词…"
                                scope.launch {
                                    val selectedTrack = queueTracks.firstOrNull { it.id == currentTrackId } ?: tracks.firstOrNull { it.id == currentTrackId }
                                    val match = runCatching {
                                        selectedTrack?.let { if (it.source == "本地音乐") LyricsRepository.autoMatch(currentTitle, currentArtist, duration.takeIf { d -> d > 0L }) else LyricsRepository.forOnlineTrack(it) }
                                    }.getOrNull()
                                    val raw = match?.syncedLyrics ?: match?.plainLyrics
                                    if (!raw.isNullOrBlank()) {
                                        lyrics = LrcParser.parse(raw)
                                        enhancedLyrics = EnhancedLrcParser.parse(raw)
                                        plainLyricsText = if (lyrics.isEmpty()) raw else ""
                                        val matchedSource = match?.source ?: selectedTrack?.source ?: "未知来源"
                                        selectedTrack?.let { LyricsCache(context).put(it, raw, "auto") }
                                        if (selectedTrack?.source == "本地音乐") {
                                            context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE).edit()
                                                .putString("online_$currentTrackId", raw).putString("source_$currentTrackId", matchedSource).apply()
                                            LyricsCache(context).put(currentTrackId, raw, matchedSource)
                                            LyricsCache(context).put(currentTrackId, raw, "auto")
                                        }
                                        lyricsSource = matchedSource
                                        lyricsOffsetMs = 0L
                                        lyricsMessage = if (match?.syncedLyrics != null) "已自动匹配并缓存同步歌词" else "已匹配普通歌词（无逐句时间戳）"
                                    } else {
                                        lyricsMessage = "未找到合适歌词，请手动搜索或导入 LRC。"
                                    }
                                    lyricsLoading = false
                                }
                            }) { Text("自动匹配") }
                            TextButton(onClick = {
                                val searchTitle = lyricSearchTitle.trim()
                                val searchArtist = lyricSearchArtist.trim()
                                if (searchTitle.isBlank()) {
                                    lyricsMessage = "请先输入音乐名称。"
                                } else {
                                    lyricsLoading = true
                                    onlineLyrics = emptyList()
                                    lyricsMessage = "正在搜索多个歌词来源…"
                                    scope.launch {
                                        val results = runCatching {
                                            LyricsRepository.search(searchTitle, searchArtist, duration.takeIf { it > 0L })
                                        }.getOrDefault(emptyList())
                                        onlineLyrics = results
                                        lyricsLoading = false
                                        lyricsMessage = if (results.isEmpty()) "没有找到匹配的歌词，请调整音乐名称或歌手后重试。" else "找到 ${results.size} 条结果，请选择要使用的歌词。"
                                    }
                                }
                            }) { Text("搜索歌词") }
                            TextButton(onClick = { lyricPicker.launch(arrayOf("*/*")) }) { Text("导入 LRC") }
                            }
                        }
                    },
                    dismissButton = {
                        Column {
                            TextButton(onClick = { lyricsOpen = false }) { Text("关闭") }
                        }
                    }
                )
            }
            }
            PlayerOverlaySlot {
            if (fullScreenLyricsOpen) {
                FullScreenLyricsDialog(
                    title = currentTitle,
                    artist = currentArtist,
                    artwork = currentArtwork,
                    lines = lyrics.map { it.text }.ifEmpty { plainLyricsText.lines().filter { it.isNotBlank() } },
                    activeIndex = lyrics.indexOfLast { it.timeMs + lyricsOffsetMs <= position },
                    onLyricsSync = { lyricsOpen = true },
                    onDismiss = { fullScreenLyricsOpen = false }
                )
            }
            }
            PlayerOverlaySlot {
            if (lyricEditorOpen) {
                LyricsEditorDialog(
                    text = lyricEditorText,
                    onTextChange = { lyricEditorText = it },
                    onExport = { lyricExportLauncher.launch("${currentTitle.ifBlank { "lyrics" }}.lrc") },
                    onDismiss = { lyricEditorOpen = false },
                    onSave = {
                        if (!LrcEditor.validate(lyricEditorText)) {
                            lyricsMessage = "歌词内容为空"
                        } else {
                            val editedTrack = queueTracks.firstOrNull { it.id == currentTrackId } ?: tracks.firstOrNull { it.id == currentTrackId }
                            if (editedTrack?.source == "本地音乐") {
                                persistEditedLyrics(context, currentTrackId, lyricEditorText)
                                LyricsCache(context).put(editedTrack, lyricEditorText, "auto")
                                lyricsSource = "edited"
                            } else {
                                editedTrack?.let { LyricsCache(context).put(it, lyricEditorText, "auto") }
                                lyricsSource = "auto"
                            }
                            lyricsCacheRevision++
                            lyrics = LrcParser.parse(lyricEditorText)
                            enhancedLyrics = EnhancedLrcParser.parse(lyricEditorText)
                            plainLyricsText = if (lyrics.isEmpty()) lyricEditorText else ""
                            lyricsMessage = "已保存当前音乐的手动歌词"
                            lyricEditorOpen = false
                        }
                    }
                )
            }
            }
            PlayerOverlaySlot {
            metadataEditTrack?.let { track ->
                SongMetadataEditorDialog(
                    track = track, colors = glassDialogColorScheme(),
                    title = metadataTitle, artist = metadataArtist, album = metadataAlbum,
                    albumArtist = metadataAlbumArtist, composer = metadataComposer,
                    year = metadataYear, trackNumber = metadataTrackNumber, discNumber = metadataDiscNumber,
                    onTitleChange = { metadataTitle = it }, onArtistChange = { metadataArtist = it },
                    onAlbumChange = { metadataAlbum = it }, onAlbumArtistChange = { metadataAlbumArtist = it },
                    onComposerChange = { metadataComposer = it }, onYearChange = { metadataYear = it },
                    onTrackNumberChange = { metadataTrackNumber = it }, onDiscNumberChange = { metadataDiscNumber = it },
                    autoFillLoading = metadataAutoFillLoading,
                    message = metadataMessage,
                    onAutoFill = {
                        if (!metadataAutoFillLoading) {
                            metadataAutoFillLoading = true
                            metadataMessage = "正在按音乐名、歌手、专辑和时长匹配网易云曲库…"
                            scope.launch {
                                val matchResult = runCatching {
                                    withContext(Dispatchers.IO) {
                                        val neteaseMatch = NeteaseApi.matchLocalTrack(
                                            track.title, track.artist, track.album, track.duration,
                                            PlatformAuthStore.cookies(context, "netease")
                                        )
                                        val fallbackMatch = if (neteaseMatch == null || neteaseMatch.title.isBlank() ||
                                            neteaseMatch.artist.isBlank() || neteaseMatch.album.isBlank()) {
                                            OnlineMusicRepository.matchOtherPlatformTrack(track.title, track.artist, track.album, track.duration)
                                        } else null
                                        neteaseMatch to fallbackMatch
                                    }
                                }
                                matchResult.onSuccess { pair ->
                                    val neteaseMatch = pair.first
                                    val fallbackMatch = pair.second
                                    val match = neteaseMatch ?: fallbackMatch
                                    if (match != null) {
                                        metadataTitle = neteaseMatch?.title?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.title?.takeIf { it.isNotBlank() } ?: metadataTitle
                                        metadataArtist = neteaseMatch?.artist?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.artist?.takeIf { it.isNotBlank() } ?: metadataArtist
                                        metadataAlbum = neteaseMatch?.album?.takeIf { it.isNotBlank() }
                                            ?: fallbackMatch?.album?.takeIf { it.isNotBlank() } ?: metadataAlbum
                                        val cover = neteaseMatch?.artworkUrl?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
                                            ?: fallbackMatch?.artworkUrl?.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
                                        cover?.let {
                                            val enrichedTrack = track.copy(title = metadataTitle, artist = metadataArtist, album = metadataAlbum, artworkUrl = it)
                                            tracks = tracks.map { item -> if (item.id == track.id) enrichedTrack else item }
                                            queueTracks = queueTracks.map { item -> if (item.id == track.id) enrichedTrack else item }
                                            playerPrefs.edit().putString("artwork_override_${track.id}", it).apply()
                                        }
                                        val source = neteaseMatch?.source ?: fallbackMatch?.source ?: "其他平台"
                                        metadataMessage = "已匹配${source}曲库：${metadataTitle} · ${metadataArtist}。请核对后保存。"
                                    } else {
                                        metadataMessage = "网易云、QQ 音乐和酷狗音乐均未找到足够可信的匹配结果，未自动修改任何字段。"
                                    }
                                }.onFailure { error ->
                                    metadataMessage = "多平台匹配失败：${error.message ?: "网络错误"}"
                                }
                                metadataAutoFillLoading = false
                            }
                        }
                    },
                    onDismiss = { metadataEditTrack = null },
                    onSave = { metadataPendingTrack = track; metadataEditTrack = null; requestMetadataWrite(track) }
                )
            }
            }
            PlayerOverlaySlot {
            if (equalizerDialogOpen) {
                PlayerEqualizerDialog(
                    context = context,
                    colors = glassDialogColorScheme(),
                    audioEffects = audioEffects,
                    effectsRefresh = effectsRefresh,
                    effectsEnabled = effectsEnabled,
                    bassStrength = bassStrength,
                    virtualizerStrength = virtualizerStrength,
                    onDismiss = { equalizerDialogOpen = false },
                    onRequestVisualizerPermission = onRequestVisualizerPermission,
                    onPersistBands = ::persistEqualizerBands,
                    onRefresh = { effectsRefresh++ },
                    onEffectsEnabledChange = { enabled ->
                        effectsEnabled = enabled
                        playerPrefs.edit().putBoolean("effects_enabled", enabled).apply()
                        audioEffects?.setEnabled(enabled)
                    },
                    onBassStrengthChange = { strength ->
                        bassStrength = strength
                        playerPrefs.edit().putInt("bass_strength", strength.toInt()).apply()
                        audioEffects?.setBassStrength(strength.toInt())
                    },
                    onVirtualizerStrengthChange = { strength ->
                        virtualizerStrength = strength
                        playerPrefs.edit().putInt("virtualizer_strength", strength.toInt()).apply()
                        audioEffects?.setVirtualizerStrength(strength.toInt())
                    }
                )
            }
            }
            PlayerOverlaySlot {
            if (historyOpen) {
                val stats = context.getSharedPreferences("qianqian_stats", android.content.Context.MODE_PRIVATE)
                val historyIds = runCatching {
                    val saved = org.json.JSONArray(stats.getString("history_ids", "[]") ?: "[]")
                    List(saved.length()) { index -> saved.optLong(index) }.distinct()
                }.getOrDefault(emptyList())
                val historyTracks = historyIds.mapNotNull { id -> tracks.firstOrNull { it.id == id } }
                GlassAlertDialog(
                    onDismissRequest = { historyOpen = false },
                    title = { Text("播放历史") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                            Text("最近播放 · ${historyTracks.size} 首", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            if (historyTracks.isEmpty()) {
                                Text("暂无播放历史。播放本地音乐后会自动记录。", modifier = Modifier.padding(vertical = 20.dp), color = glassPalette().textSecondary)
                            } else {
                                LazyColumn {
                                    items(historyTracks, key = { it.id }) { track ->
                                        Row(Modifier.fillMaxWidth().clickable {
                                            currentTitle = track.title
                                            currentArtist = track.artist
                                            currentTrackId = track.id
                                            queueTracks = historyTracks
                                            onPlay(track, historyTracks)
                                            historyOpen = false
                                        }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(track.title, color = glassPalette().textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(track.artist, color = glassPalette().textSecondary, fontSize = AppTypography.secondary)
                                            }
                                            Text("${stats.getInt("plays_" + track.id, 0)} 次", color = glassPalette().textSecondary, fontSize = AppTypography.caption)
                                            IconButton(onClick = {
                                                val updated = org.json.JSONArray().apply { historyIds.filterNot { it == track.id }.forEach(::put) }
                                                stats.edit().putString("history_ids", updated.toString()).apply()
                                                statsRefresh++
                                            }) { Icon(Icons.Default.Close, "从历史记录移除", tint = glassPalette().subtle) }
                                        }
                                        HorizontalDivider()
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { stats.edit().putString("history_ids", "[]").apply(); historyOpen = false; statsRefresh++ }) { Text("清空历史") } },
                    dismissButton = { TextButton(onClick = { historyOpen = false }) { Text("关闭") } }
                )
            }
            }
            PlayerOverlaySlot {
            AnimatedVisibility(
                visible = settingsInfoOpen,
                enter = slideInHorizontally(tween(360)) { it } + fadeIn(tween(220)),
                exit = slideOutHorizontally(tween(300)) { it } + fadeOut(tween(180))
            ) {
                Column(Modifier.fillMaxSize().background(pageBackground).statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { settingsInfoOpen = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = glassPalette().icon, modifier = Modifier.size(21.dp))
                        }
                        Text(settingsInfoAction, modifier = Modifier.weight(1f), fontSize = AppTypography.sectionTitle,
                            fontWeight = FontWeight.Bold, color = glassPalette().textPrimary)
                    }
                    Column(
                        Modifier.fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CompositionLocalProvider(
                            androidx.compose.material3.LocalContentColor provides glassPalette().textPrimary
                        ) {
                        if (settingsInfoAction == "下载与存储") {
                            Text(settingsMessage, color = glassPalette().textPrimary)
                            Text("临时缓存总量：" + "%.2f".format(cacheBytes / 1024.0 / 1024.0) + " MB", fontWeight = FontWeight.SemiBold, color = glassPalette().textPrimary)
                            Text("在线播放音频：" + "%.2f".format(streamCacheBytes / 1024.0 / 1024.0) + " MB", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Text("封面、歌词及其他临时文件：" + "%.2f".format(otherCacheBytes / 1024.0 / 1024.0) + " MB", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Text("缓存仅包含应用临时文件，不包含你下载保存的音乐。在线播放音频会按最近最少使用策略自动淘汰。", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Text("在线播放缓存上限 · ${streamCacheLimitMb} MB", fontWeight = FontWeight.SemiBold, color = glassPalette().textPrimary)
                            Slider(value = streamCacheLimitMb.toFloat(), onValueChange = {
                                streamCacheLimitMb = it.toInt()
                                playerPrefs.edit().putInt("stream_cache_limit_mb", streamCacheLimitMb).apply()
                            }, valueRange = 64f..1024f, steps = 14)
                            Text("默认上限已调整为 256 MB；缓存采用最近最少使用淘汰策略。新上限在播放器服务下次启动时生效。", color = glassPalette().textSecondary, fontSize = AppTypography.secondary)
                            HorizontalDivider()
                            Text("下载音质", fontWeight = FontWeight.SemiBold, color = glassPalette().textPrimary)
                            Text("网易云音乐", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                    FilterChip(selected = downloadAudioQuality == value, onClick = {
                                        downloadAudioQuality = value
                                        playerPrefs.edit().putString("download_audio_quality", value).apply()
                                    }, label = { Text(label, fontSize = AppTypography.caption) })
                                }
                            }
                            Text("哔哩哔哩", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                listOf("80" to "高音质", "64" to "较高", "32" to "标准", "16" to "流畅").forEach { (value, label) ->
                                    FilterChip(selected = downloadBiliQuality == value, onClick = {
                                        downloadBiliQuality = value
                                        playerPrefs.edit().putString("download_bili_quality", value).apply()
                                    }, label = { Text(label, fontSize = AppTypography.caption) })
                                }
                            }
                            Text("下载音质与在线播放音质独立；平台权限不支持时会自动降档。QQ 音乐下载音质受其音源接口限制。", color = glassPalette().textSecondary, fontSize = AppTypography.secondary)
                            HorizontalDivider()
                            Text("下载目录", fontWeight = FontWeight.SemiBold, color = glassPalette().textPrimary)
                            Text("选择在线音乐的保存位置。", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Text("并发下载数：$downloadConcurrency", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            Slider(value = downloadConcurrency.toFloat(), onValueChange = {
                                downloadConcurrency = it.toInt().coerceIn(1, 4)
                                playerPrefs.edit().putInt("download_concurrency", downloadConcurrency).apply()
                            }, valueRange = 1f..4f, steps = 2)
                            Button(onClick = {
                                val onlineTracks = queueTracks.filter { !it.sourceId.isNullOrBlank() && it.source in setOf(
                                    OnlineMusicRepository.PROVIDER_NETEASE, OnlineMusicRepository.PROVIDER_QQ, OnlineMusicRepository.PROVIDER_BILIBILI
                                ) }
                                if (playerPrefs.getString("download_tree_uri", null).isNullOrBlank()) {
                                    android.widget.Toast.makeText(context, "请先选择下载目录", android.widget.Toast.LENGTH_SHORT).show()
                                } else if (onlineTracks.isEmpty()) {
                                    android.widget.Toast.makeText(context, "当前播放队列没有可下载的在线音乐", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    DownloadQueueManager.enqueue(context, onlineTracks)
                                    downloadQueueRefresh++
                                    android.widget.Toast.makeText(context, "已加入 ${onlineTracks.size} 首音乐", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("批量加入当前播放队列") }
                            Text("下载任务", fontWeight = FontWeight.SemiBold, color = glassPalette().textPrimary)
                            val downloadTasks = remember(downloadQueueRefresh) { DownloadQueueManager.tasks(context) }
                            if (downloadTasks.any { it.status in setOf("completed", "cancelled", "failed") }) {
                                TextButton(onClick = {
                                    val removed = DownloadQueueManager.clearFinished(context)
                                    downloadQueueRefresh++
                                    downloadMessage = "已清理 $removed 条已结束任务记录"
                                }) { Text("清理已结束任务") }
                            }
                            if (downloadTasks.isEmpty()) {
                                Text("暂无下载任务", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                            } else {
                                downloadTasks.forEach { task ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(task.title, color = glassPalette().textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(when(task.status) {
                                                    "queued" -> "等待中"; "resolving" -> "获取音源"; "downloading" -> "下载中 · ${task.progress}%"
                                                    "paused" -> "已暂停"; "completed" -> "已完成"; "cancelled" -> "已取消"
                                                    else -> "失败：${task.error}"
                                                } + if (task.downloadedBytes > 0L) " · ${task.downloadedBytes / (1024 * 1024)} MB" else "",
                                                    color = glassPalette().textSecondary, fontSize = AppTypography.secondary, maxLines = 2)
                                            }
                                            if (task.status == "downloading" || task.status == "queued" || task.status == "resolving") {
                                                TextButton(onClick = { DownloadQueueManager.pause(context, task.id); downloadQueueRefresh++ }) { Text("暂停") }
                                            } else if (task.status == "paused" || task.status == "failed" || task.status == "cancelled") {
                                                TextButton(onClick = { DownloadQueueManager.resume(context, task.id); downloadQueueRefresh++ }) { Text("继续") }
                                            }
                                            if (task.status != "completed" && task.status != "cancelled" && task.status != "failed") {
                                                TextButton(onClick = { DownloadQueueManager.cancel(context, task.id); downloadQueueRefresh++ }) { Text("取消") }
                                            }
                                            if (task.status in setOf("completed", "cancelled", "failed")) {
                                                TextButton(onClick = { DownloadQueueManager.remove(context, task.id); downloadQueueRefresh++ }) { Text("移除") }
                                            }
                                        }
                                        if (task.totalBytes > 0) LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                                    }
                                    HorizontalDivider(color = appColors.outlineVariant)
                                }
                            }
                        } else if (settingsInfoAction == "关于千千静听") {
                            val packageInfo = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
                            val appVersion = packageInfo.versionName ?: "未知"
                            @Suppress("DEPRECATION")
                            val buildNumber = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                                        .background(Brush.linearGradient(listOf(Color(0xFFF28A3C), Color(0xFFD95B32))))
                                        .padding(20.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .18f)),
                                        contentAlignment = Alignment.Center) {
                                        Image(
                                            painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_launcher_foreground),
                                            contentDescription = "千千静听应用图标", modifier = Modifier.size(66.dp), contentScale = ContentScale.Fit
                                        )
                                    }
                                    Spacer(Modifier.width(16.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Text("千千静听", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                        Text("经典重现 · 为移动而生", color = Color.White.copy(alpha = .88f), fontSize = AppTypography.secondary)
                                        Surface(color = Color.White.copy(alpha = .20f), shape = RoundedCornerShape(50)) {
                                            Text("版本 $appVersion", modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                                color = Color.White, fontSize = AppTypography.caption, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("应用信息", color = glassPalette().textPrimary, fontSize = AppTypography.cardTitle, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("应用名称", color = glassPalette().textSecondary)
                                        Text("千千静听·复刻版", color = glassPalette().textPrimary, fontWeight = FontWeight.Medium)
                                    }
                                    HorizontalDivider(color = glassPalette().divider.copy(alpha = .6f))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("运行平台", color = glassPalette().textSecondary)
                                        Text("Android", color = glassPalette().textPrimary, fontWeight = FontWeight.Medium)
                                    }
                                    HorizontalDivider(color = glassPalette().divider.copy(alpha = .6f))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("构建编号", color = glassPalette().textSecondary)
                                        Text(buildNumber.toString(), color = glassPalette().textPrimary, fontWeight = FontWeight.Medium)
                                    }
                                }
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface)
                                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("更新内容", fontWeight = FontWeight.Bold, color = glassPalette().textPrimary, fontSize = AppTypography.cardTitle)
                                    }
                                    if (releaseNotesLoading) {
                                        Text("正在从 GitHub 获取最新版本更新内容…", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                                    } else {
                                        if (releaseNotesVersion.isNotBlank()) {
                                            Text(releaseNotesVersion, color = MaterialTheme.colorScheme.primary, fontSize = AppTypography.secondary, fontWeight = FontWeight.SemiBold)
                                        }
                                        releaseNotes.lines().filter { it.isNotBlank() }.forEach { rawLine ->
                                            val line = rawLine.trim()
                                            val displayLine = line.trimStart('#').trim().removePrefix("- ").removePrefix("* ").removePrefix("+ ")
                                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(if (line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) "•" else "",
                                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                                Text(displayLine, color = glassPalette().textSecondary, fontSize = AppTypography.body)
                                            }
                                        }
                                    }
                                }
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface)
                                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("版本更新", fontWeight = FontWeight.Bold, color = glassPalette().textPrimary, fontSize = AppTypography.cardTitle)
                                    }
                                    Text(updateStatus, color = glassPalette().textSecondary, fontSize = AppTypography.body)
                                }
                            }                        } else {
                            Text(settingsMessage, color = glassPalette().textPrimary)
                        }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 16.dp)) {
                        when (settingsInfoAction) {
                            "关于千千静听" -> {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { openSourceLicensesOpen = true }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Info, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("开源许可", maxLines = 1)
                                    }
                                    TextButton(enabled = !updateChecking, onClick = {
                                        updateChecking = true
                                        updateStatus = "正在检查更新…"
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
                                            updateChecking = false
                                            result.onSuccess { release ->
                                                if (release == null) {
                                                    updateAvailable = false
                                                    updateStatus = "暂未发布正式版本，可前往 GitHub Releases 查看发布信息。"
                                                } else {
                                                    val tag = release.optString("tag_name", "最新版本")
                                                    updatePageUrl = release.optString("html_url", "https://github.com/yanglin950915-sketch/QianqianPlayer/releases")
                                                    val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
                                                    updateAvailable = tag.trimStart('v', 'V') != current.trimStart('v', 'V')
                                                    updateStatus = if (updateAvailable) "发现版本：" + tag + "（当前：" + current + "）" else "当前已是最新发布版本：" + current
                                                }
                                            }.onFailure { updateStatus = "检查更新失败：" + (it.message ?: "网络连接异常") }
                                        }
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.SystemUpdate, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text(if (updateChecking) "检查中" else "检查更新", maxLines = 1)
                                    }
                                    if (updateAvailable) TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(updatePageUrl))) } }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Download, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text("前往下载", maxLines = 1)
                                    }
                                }
                            }
                            "下载与存储" -> {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { downloadTreePicker.launch(null) }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)); Text("选择目录", maxLines = 1)
                                    }
                                    TextButton(onClick = { playerPrefs.edit().remove("download_tree_uri").apply(); settingsMessage = "已清除下载目录设置" }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Clear, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)); Text("清除目录", maxLines = 1)
                                    }
                                    TextButton(onClick = {
                                        PlayerMediaCache.clear()
                                        runCatching {
                                            context.cacheDir.listFiles()?.filter { it.name != "stream_audio_cache" }?.forEach { it.deleteRecursively() }
                                            context.externalCacheDir?.deleteRecursively()
                                        }
                                        cacheBytes = 0L
                                        streamCacheBytes = 0L
                                        otherCacheBytes = 0L
                                        settingsMessage = "临时缓存已清理，不会删除下载目录中的音乐。"
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(4.dp)); Text("清理缓存", maxLines = 1)
                                    }
                                }
                            }
                            "备份与恢复" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { backupLauncher.launch("QianqianPlayer-backup.json") }, modifier = Modifier.weight(1f)) { Text("导出备份") }
                                Button(onClick = { restoreLauncher.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.weight(1f)) { Text("导入备份") }
                            }
                        }
                    }
                }
            }
            }
            PlayerOverlaySlot {
            if (openSourceLicensesOpen) {
                GlassAlertDialog(
                    onDismissRequest = { openSourceLicensesOpen = false },
                    title = { Text("开源许可") },
                    text = {
                        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("本应用使用的主要开源组件：", fontWeight = FontWeight.SemiBold)
                            Text("AndroidX / Jetpack Compose — Apache License 2.0")
                            Text("Kotlin / kotlinx.coroutines — Apache License 2.0")
                            Text("AndroidX Media3 — Apache License 2.0")
                            Text("ZXing — Apache License 2.0")
                            Text("各组件版权归其原作者所有，完整许可文本请以对应项目仓库及发行包附带的许可文件为准。", color = glassPalette().textSecondary, fontSize = AppTypography.body)
                        }
                    },
                    confirmButton = { TextButton(onClick = { openSourceLicensesOpen = false }) { Text("关闭") } }
                )
            }
            }
            PlayerThemeDialog(
                visible = themeDialogOpen,
                onDismiss = { themeDialogOpen = false },
                colors = glassDialogColorScheme(),
                startupSafeMode = startupSafeMode,
                onResetSafeMode = {
                    playerPrefs.edit().remove("startup_safe_mode").apply()
                    (context as? android.app.Activity)?.recreate()
                },
                accentOptions = accentOptions,
                themeAccentId = themeAccentId,
                onThemeAccentChange = { id ->
                    themeAccentId = id
                    playerPrefs.edit().putString("theme_accent", id).apply()
                },
                backgroundBitmap = backgroundBitmap,
                onPickBackground = { backgroundPickerLauncher.launch(arrayOf("image/*")) },
                backgroundUri = backgroundUri,
                onClearBackground = {
                    backgroundUri = null
                    backgroundBitmap = null
                    playerPrefs.edit().remove("custom_background_uri").apply()
                },
                backgroundScale = backgroundScale,
                backgroundBlurEnabled = backgroundBlurEnabled,
                onBackgroundBlurEnabledChange = { enabled ->
                    backgroundBlurEnabled = enabled
                    playerPrefs.edit().putBoolean("background_blur_enabled", enabled).apply()
                },
                onBackgroundScaleChange = {
                    backgroundScale = it
                    playerPrefs.edit().putFloat("background_scale", it).apply()
                },
                themeMode = themeMode,
                onThemeModeChange = { mode ->
                    themeMode = mode
                    playerPrefs.edit().putString("theme_mode", mode).apply()
                }
            )
            PlayerOverlaySlot {
            AnimatedVisibility(
                visible = settingsOpen,
                enter = slideInHorizontally(tween(360)) { it } + fadeIn(tween(220)),
                exit = slideOutHorizontally(tween(300)) { it } + fadeOut(tween(180))
            ) {
                Column(
                    Modifier.fillMaxSize()
                        .background(pageBackground)
                        .statusBarsPadding()
                ) {
                    // HyperOS-style detail-page navigation: transparent app bar,
                    // consistent back affordance and a clear, large page title.
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .padding(start = 8.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { settingsOpen = false }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = appColors.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            mapOf(
                                0 to "播放与定时",
                                1 to "音效与均衡器",
                                2 to "曲库与音乐来源",
                                3 to "播放体验",
                                4 to "歌词与字幕",
                                5 to "设备与播放"
                            )[settingsSection] ?: "设置",
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = appColors.onSurface,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    Box(
                        Modifier.weight(1f).fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(24.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 18.dp)
                        ) {
                            if (settingsSection == 0) {
                            Text("播放辅助", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("播放速度 · ${"%.2f".format(playbackSpeed)}×", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                            Slider(
                                value = playbackSpeed,
                                onValueChange = { value ->
                                    playbackSpeed = value
                                    playerPrefs.edit().putFloat("playback_speed", value).apply()
                                },
                                valueRange = 0.5f..2f
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                                    TextButton(
                                        onClick = {
                                            playbackSpeed = speed
                                            playerPrefs.edit().putFloat("playback_speed", speed).apply()
                                        },
                                        contentPadding = PaddingValues(horizontal = 5.dp)
                                    ) { Text("${speed}×", fontSize = AppTypography.caption) }
                                }
                            }
                            HorizontalDivider()
                            Text(if (sleepDeadlineMs > 0L) "睡眠定时：剩余 ${sleepRemainingMinutes} 分钟" else "睡眠定时器：未启用", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf(15, 30, 45, 60, 90).forEach { minutes ->
                                    TextButton(onClick = {
                                        sleepDeadlineMs = System.currentTimeMillis() + minutes * 60_000L
                                        context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().putLong("sleep_deadline", sleepDeadlineMs).apply()
                                    }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("${minutes}分", fontSize = AppTypography.secondary) }
                                }
                                TextButton(onClick = {
                                    sleepDeadlineMs = 0L
                                    context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit().remove("sleep_deadline").apply()
                                }, contentPadding = PaddingValues(horizontal = 5.dp)) { Text("取消", fontSize = AppTypography.secondary) }
                            }
                            HorizontalDivider()
                            }
                            if (settingsSection == 3) {
                                ReplayGainSettingsPanel(
                                    enabled = replayGainEnabled,
                                    albumMode = replayGainAlbumMode,
                                    colors = appColors,
                                    currentTrackTitle = tracks.firstOrNull { it.id == currentTrackId }?.title.orEmpty(),
                                    scanBusy = replayGainScanBusy,
                                    scanMessage = replayGainScanMessage,
                                    onEnabledChange = {
                                        replayGainEnabled = it
                                        playerPrefs.edit().putBoolean("replaygain_enabled", it).apply()
                                    },
                                    onAlbumModeChange = {
                                        replayGainAlbumMode = it
                                        playerPrefs.edit().putBoolean("replaygain_album_mode", it).apply()
                                    },
                                    onScanCurrent = {
                                        val target = tracks.firstOrNull { it.id == currentTrackId }
                                        if (target == null) {
                                            replayGainScanMessage = "当前没有可扫描的本地音乐"
                                        } else if (!replayGainScanBusy) {
                                            replayGainScanBusy = true
                                            replayGainScanMessage = "正在通过 Android 音频解码器扫描…"
                                            scope.launch {
                                                runCatching { ReplayGainScanner.scan(context, target.uri) }
                                                    .onSuccess { result ->
                                                        playerPrefs.edit()
                                                            .putFloat("replaygain_scan_gain_${target.id}", result.gainDb)
                                                            .putFloat("replaygain_scan_peak_${target.id}", result.peak)
                                                            .apply()
                                                        replayGainScanMessage = "扫描完成：增益 ${"%+.1f".format(result.gainDb)} dB · 峰值 ${"%.3f".format(result.peak)}"
                                                        replayGainScanRevision++
                                                    }
                                                    .onFailure { error ->
                                                        replayGainScanMessage = "扫描失败：${error.message ?: "格式不受系统解码器支持"}"
                                                    }
                                                replayGainScanBusy = false
                                            }
                                        }
                                    }
                                )
                                HorizontalDivider()
                                Text("播放淡入淡出", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("播放淡入淡出", color = appColors.onSurface)
                                        Text("播放、暂停、切歌时柔和过渡，避免突然起停。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = playbackFadeEnabled, onCheckedChange = {
                                        playbackFadeEnabled = it
                                        playerPrefs.edit().putBoolean("playback_fade_enabled", it).apply()
                                    })
                                }
                                Text("过渡时长 · ${playbackFadeDuration} ms", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Slider(value = playbackFadeDuration.toFloat(), onValueChange = {
                                    playbackFadeDuration = it.toInt()
                                    playerPrefs.edit().putInt("playback_fade_duration", playbackFadeDuration).apply()
                                }, valueRange = 200f..3000f, enabled = playbackFadeEnabled)
                                HorizontalDivider()
                                Text("在线音质优先级", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("网易云音乐", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = preferredAudioQuality == value, onClick = {
                                            preferredAudioQuality = value
                                            playerPrefs.edit().putString("audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = AppTypography.caption) })
                                    }
                                }
                                Text("B站音质", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("80" to "高音质", "64" to "较高", "32" to "标准", "16" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = preferredBiliQuality == value, onClick = {
                                            preferredBiliQuality = value
                                            playerPrefs.edit().putString("bili_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = AppTypography.caption) })
                                    }
                                }
                                Text("音质会按网络类型分别选择；若账号权限或曲目不支持，会自动向下回退。QQ 音乐目前由平台接口返回可用音源。", color = appColors.onSurfaceVariant, fontSize = AppTypography.caption)
                                Text("Wi-Fi 在线音质", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = wifiAudioQuality == value, onClick = {
                                            wifiAudioQuality = value
                                            playerPrefs.edit().putString("wifi_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = AppTypography.caption) })
                                    }
                                }
                                Text("移动网络在线音质", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅").forEach { (value, label) ->
                                        FilterChip(selected = mobileAudioQuality == value, onClick = {
                                            mobileAudioQuality = value
                                            playerPrefs.edit().putString("mobile_audio_quality", value).apply()
                                        }, label = { Text(label, fontSize = AppTypography.caption) })
                                    }
                                }
                                HorizontalDivider()
                                Text("下载网络策略", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("仅在 Wi-Fi 下下载", color = appColors.onSurface)
                                        Text("开启后，移动网络下会阻止当前音乐下载。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = downloadOnlyWifi, onCheckedChange = {
                                        downloadOnlyWifi = it
                                        playerPrefs.edit().putBoolean("download_only_wifi", it).apply()
                                    })
                                }
                                HorizontalDivider()
                            }
                            if (settingsSection == 5) {
                                Text("屏幕与显示", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("横屏播放时保持屏幕常亮", color = appColors.onSurface)
                                        Text("进入横屏播放界面时防止屏幕自动熄灭；关闭后遵循系统的自动锁屏设置。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = keepScreenOnLandscape, onCheckedChange = { enabled ->
                                        keepScreenOnLandscape = enabled
                                        playerPrefs.edit().putBoolean("keep_screen_on_landscape", enabled).apply()
                                    })
                                }
                                HorizontalDivider()
                                Text("后台播放", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("退出应用或切换到其他应用后，音乐继续通过系统媒体通知和锁屏控件播放。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                HorizontalDivider()
                                Text("音频焦点", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("允许与其他应用同时播放", color = appColors.onSurface)
                                        Text("开启后不主动抢占系统音频焦点，可与其他播放器、游戏或应用同时出声；部分应用仍可能自行暂停。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = mixWithOtherApps, onCheckedChange = { enabled ->
                                        mixWithOtherApps = enabled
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
                                        Text("连续播放队列时尽量减少曲目之间的空隙；具体效果受音源编码和解码器影响。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = gaplessPlayback, onCheckedChange = { enabled ->
                                        gaplessPlayback = enabled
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
                                        Text("当前曲目解码或网络播放失败时，尝试继续播放队列下一首。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = autoSkipFailedTrack, onCheckedChange = {
                                        autoSkipFailedTrack = it
                                        playerPrefs.edit().putBoolean("auto_skip_failed_track", it).apply()
                                    })
                                }
                                HorizontalDivider()
                                Text("蓝牙与车载", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("蓝牙耳机连接自动播放", color = appColors.onSurface)
                                        Text("检测到蓝牙耳机音频输出后，若队列中有音乐则自动播放。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = headsetAutoPlay, onCheckedChange = {
                                        headsetAutoPlay = it
                                        bluetoothAutoPlay = it || carAutoPlay
                                        playerPrefs.edit().putBoolean("bluetooth_headset_auto_play", it)
                                            .putBoolean("bluetooth_auto_play", bluetoothAutoPlay).apply()
                                    })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("车载蓝牙连接自动播放", color = appColors.onSurface)
                                        Text("按蓝牙设备名称进行车载设备识别，部分车机可能需要手动调整。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = carAutoPlay, onCheckedChange = {
                                        carAutoPlay = it
                                        bluetoothAutoPlay = it || headsetAutoPlay
                                        playerPrefs.edit().putBoolean("bluetooth_car_auto_play", it)
                                            .putBoolean("bluetooth_auto_play", bluetoothAutoPlay).apply()
                                    })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("耳机/蓝牙断开自动暂停", color = appColors.onSurface)
                                        Text("由 Android 音频设备状态处理，避免拔出耳机后继续外放。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF27834A))
                                }
                                HorizontalDivider()
                                Text("蓝牙外接歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("播放器会向系统媒体会话提供音乐标题、歌手和专辑信息。标准蓝牙车机通常不支持歌词字段；歌词显示需要车机厂商协议支持，无法由播放器单方面保证。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)

                            }
                            if (settingsSection == 4) {
                                Text("歌词显示", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("当前歌词字号 · ${lyricFontSizeSp} sp", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Slider(value = lyricFontSizeSp.toFloat(), onValueChange = {
                                    lyricFontSizeSp = it.toInt()
                                    playerPrefs.edit().putInt("lyric_font_size", lyricFontSizeSp).apply()
                                }, valueRange = 13f..28f, steps = 14)
                                Text("歌词行距 · ${lyricLineSpacingDp} dp", color = appColors.onSurfaceVariant, fontSize = AppTypography.body)
                                Slider(value = lyricLineSpacingDp.toFloat(), onValueChange = {
                                    lyricLineSpacingDp = it.toInt()
                                    playerPrefs.edit().putInt("lyric_line_spacing", lyricLineSpacingDp).apply()
                                }, valueRange = 0f..24f, steps = 11)
                                HorizontalDivider()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("显示已匹配的翻译歌词", color = appColors.onSurface)
                                        Text("仅在当前音乐存在对应翻译时显示，不会自动生成翻译。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = showLyricTranslation, onCheckedChange = {
                                        showLyricTranslation = it
                                        playerPrefs.edit().putBoolean("show_lyric_translation", it).apply()
                                    })
                                }
                                Text("通知栏歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("在通知栏显示当前歌词", color = appColors.onSurface)
                                        Text("与当前播放进度同步；Android 13 及以上需要通知权限。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = notificationLyricsEnabled, onCheckedChange = { enabled ->
                                        if (enabled && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                            (context as? ComponentActivity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7702)
                                        }
                                        notificationLyricsEnabled = enabled
                                    })
                                }
                                Text("悬浮歌词", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("显示桌面悬浮歌词", color = appColors.onSurface)
                                        Text("需要允许千千静听显示在其他应用上层；关闭开关即可移除悬浮窗。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                    }
                                    Switch(checked = floatingLyricsEnabled, onCheckedChange = { enabled ->
                                        if (enabled && !android.provider.Settings.canDrawOverlays(context)) {
                                            val intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + context.packageName))
                                            runCatching { context.startActivity(intent) }
                                        }
                                        floatingLyricsEnabled = enabled
                                    })
                                }
                                if (floatingLyricsEnabled) {
                                    Text(
                                        "点击歌词浮层呼出快捷工具栏，按住歌词可拖动定位；工具栏支持字号、文字与底色、单/双行、透明度和描边调整。",
                                        color = appColors.onSurfaceVariant,
                                        fontSize = AppTypography.secondary
                                    )
                                }
                                HorizontalDivider()
                                Text("歌词来源与同步", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                                Text("歌词来源选择、单曲时间偏移和歌词重新匹配可在播放页的歌词面板中操作；每首音乐的偏移会单独保存。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                                Text("悬浮歌词需要系统悬浮窗授权；车机歌词取决于车机协议，播放器无法单方面保证。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                            }
                            if (settingsSection == 1) {
                                EqualizerSettingsPanel(
                                    context = context, colors = appColors, audioEffects = audioEffects,
                                    effectsRefresh = effectsRefresh, effectsEnabled = effectsEnabled,
                                    bassStrength = bassStrength, virtualizerStrength = virtualizerStrength,
                                    onRequestVisualizerPermission = onRequestVisualizerPermission,
                                    onPersistBands = ::persistEqualizerBands,
                                    onRefresh = { effectsRefresh++ },
                                    onEffectsEnabledChange = { enabled ->
                                        effectsEnabled = enabled
                                        playerPrefs.edit().putBoolean("effects_enabled", enabled).apply()
                                        audioEffects?.setEnabled(enabled)
                                    },
                                    onBassStrengthChange = { strength ->
                                        bassStrength = strength
                                        playerPrefs.edit().putInt("bass_strength", strength.toInt()).apply()
                                        audioEffects?.setBassStrength(strength.toInt())
                                    },
                                    onVirtualizerStrengthChange = { strength ->
                                        virtualizerStrength = strength
                                        playerPrefs.edit().putInt("virtualizer_strength", strength.toInt()).apply()
                                        audioEffects?.setVirtualizerStrength(strength.toInt())
                                    }
                                )
                            }
                            if (settingsSection == 2) {
                            Text("本地歌单与分轨", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            Text("兼容常见 M3U/M3U8 歌单；CUE 可将整张无损专辑按 INDEX 时间拆分为独立曲目。", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { m3uImportLauncher.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/x-mpegURL", "text/plain", "*/*")) }, modifier = Modifier.weight(1f)) { Text("导入 M3U") }
                                OutlinedButton(onClick = { m3uExportLauncher.launch((activePlaylist.takeIf { it !in listOf("本地音乐", "我喜欢的音乐") } ?: "千千静听歌单") + ".m3u") }, modifier = Modifier.weight(1f)) { Text("导出当前歌单") }
                            }
                            Button(onClick = { cueImportLauncher.launch(arrayOf("application/x-cue", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("导入 CUE 并生成分轨") }
                            if (settingsMessage.isNotBlank()) Text(settingsMessage, color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                            HorizontalDivider()
                            Text("第三方平台账号", fontWeight = FontWeight.Bold, color = appColors.onSurface)
                            listOf("netease" to "网易云音乐", "qq" to "QQ音乐", "kugou" to "酷狗音乐", "bilibili" to "哔哩哔哩").forEach { (provider, label) ->
                                val account = remember(accountRefresh, provider) { PlatformAuthStore.state(context, provider) }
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
                                                fontSize = AppTypography.secondary
                                            )
                                        }
                                        if (account.loggedIn) {
                                            TextButton(onClick = {
                                                PlatformAuthStore.logout(context, provider)
                                                accountRefresh++
                                                authMessage = "$label 已退出登录"
                                            }) { Text("退出") }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (provider == "netease") {
                                            OutlinedButton(onClick = { neteasePasswordDialogOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text("手机号/密码", fontSize = AppTypography.caption) }
                                        }
                                        if (provider == "netease" || provider == "bilibili" || provider == "kugou") {
                                            Button(
                                                onClick = { launchPlatformLogin(provider, "qr") },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) { Text("扫码登录", fontSize = AppTypography.secondary) }
                                        }
                                        OutlinedButton(
                                            onClick = { launchPlatformLogin(provider, "web") },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) { Text("网页登录", fontSize = AppTypography.secondary) }
                                        TextButton(onClick = {
                                            cookieImportProvider = provider
                                            cookieImportText = ""
                                            cookieDialogOpen = true
                                        }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                            Text("导入 Cookie", fontSize = AppTypography.secondary)
                                        }
                                    }
                                }
                            }
                            if (authBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (authMessage.isNotBlank()) {
                                Text(authMessage, color = appColors.onSurface, fontSize = AppTypography.secondary, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            Text(
                                "网易云、哔哩哔哩和酷狗音乐支持官方扫码登录；QQ 音乐仍使用网页登录。酷狗网页手机号登录也会尝试从登录接口响应中提取 token/userid。凭据使用 Android Keystore 加密保存在本机。",
                                color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary
                            )
                            Text(
                                "当前完成账号登录与凭据保存；平台曲库搜索、歌单和完整音频播放仍需分别接通对应适配器，不会把登录成功误报为播放已接通。",
                                color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary
                            )
                            }

                        }

                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            }
            PlatformCredentialDialogs(
                colors = glassDialogColorScheme(),
                authBusy = authBusy,
                neteasePasswordDialogOpen = neteasePasswordDialogOpen,
                onNeteasePasswordDialogOpenChange = { neteasePasswordDialogOpen = it },
                neteaseCountryCode = neteaseCountryCode,
                onNeteaseCountryCodeChange = { neteaseCountryCode = it },
                neteasePhone = neteasePhone,
                onNeteasePhoneChange = { neteasePhone = it },
                neteasePassword = neteasePassword,
                onNeteasePasswordChange = { neteasePassword = it },
                onLoginNetease = ::loginNeteaseWithPassword,
                cookieDialogOpen = cookieDialogOpen,
                onCookieDialogOpenChange = { cookieDialogOpen = it },
                cookieImportProvider = cookieImportProvider,
                cookieImportText = cookieImportText,
                onCookieImportTextChange = { cookieImportText = it },
                onImportCookies = ::importPlatformCookies
            )
            if (queueOpen) {
                PlayerQueueDialog(
                    queueTracks = queueTracks,
                    onQueueTracksChange = { queueTracks = it },
                    player = player,
                    playerPrefs = playerPrefs,
                    artistColor = glassPalette().textSecondary,
                    onSelectTrack = { queued ->
                        currentTitle = queued.title
                        currentArtist = queued.artist
                        currentTrackId = queued.id
                        onPlay(queued, queueTracks)
                        queueOpen = false
                    },
                    onDismiss = { queueOpen = false }
                )
            }
        }
}
}


@Composable
private fun PlayerQueueDialog(
    queueTracks: List<Track>,
    onQueueTracksChange: (List<Track>) -> Unit,
    player: () -> Player?,
    playerPrefs: android.content.SharedPreferences,
    artistColor: Color,
    onSelectTrack: (Track) -> Unit,
    onDismiss: () -> Unit
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("播放队列（${queueTracks.size} 首）") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(queueTracks, key = { _, item -> item.id }) { index, queued ->
                    QueueReorderRow(
                        track = queued,
                        index = index,
                        onClick = { onSelectTrack(queued) },
                        onMove = { targetIndex ->
                            val fromIndex = queueTracks.indexOfFirst { it.id == queued.id }
                            if (fromIndex >= 0 && targetIndex in queueTracks.indices && targetIndex != fromIndex) {
                                val reordered = queueTracks.toMutableList().apply {
                                    add(targetIndex, removeAt(fromIndex))
                                }
                                onQueueTracksChange(reordered)
                                player()?.moveMediaItem(fromIndex, targetIndex)
                                playerPrefs.edit()
                                    .putString("last_queue_ids", org.json.JSONArray().apply { reordered.forEach { put(it.id) } }.toString())
                                    .putString("last_queue_tracks", writeCatalogTracks(reordered))
                                    .apply()
                            }
                        },
                        onRemove = {
                            val removeIndex = queueTracks.indexOfFirst { it.id == queued.id }
                            if (removeIndex >= 0) {
                                val remaining = queueTracks.toMutableList().apply { removeAt(removeIndex) }
                                onQueueTracksChange(remaining)
                                player()?.removeMediaItem(removeIndex)
                                playerPrefs.edit()
                                    .putString("last_queue_ids", org.json.JSONArray().apply { remaining.forEach { put(it.id) } }.toString())
                                    .putString("last_queue_tracks", writeCatalogTracks(remaining))
                                    .apply()
                            }
                        },
                        artistColor = artistColor
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}


@Composable
private fun PlatformCredentialDialogs(
    colors: ColorScheme,
    authBusy: Boolean,
    neteasePasswordDialogOpen: Boolean,
    onNeteasePasswordDialogOpenChange: (Boolean) -> Unit,
    neteaseCountryCode: String,
    onNeteaseCountryCodeChange: (String) -> Unit,
    neteasePhone: String,
    onNeteasePhoneChange: (String) -> Unit,
    neteasePassword: String,
    onNeteasePasswordChange: (String) -> Unit,
    onLoginNetease: () -> Unit,
    cookieDialogOpen: Boolean,
    onCookieDialogOpenChange: (Boolean) -> Unit,
    cookieImportProvider: String,
    cookieImportText: String,
    onCookieImportTextChange: (String) -> Unit,
    onImportCookies: (String, Map<String, String>) -> Unit
) {
    if (neteasePasswordDialogOpen) {
        GlassAlertDialog(
            onDismissRequest = {
                onNeteasePasswordDialogOpenChange(false)
                onNeteasePasswordChange("")
            },
            title = { Text("网易云音乐 · 手机号密码登录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "登录请求通过网易云 WebAPI 加密传输；密码只用于本次请求，不会保存在本机。若账号触发风控，请改用扫码登录。",
                        color = colors.onSurfaceVariant,
                        fontSize = AppTypography.secondary
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = neteaseCountryCode,
                            onValueChange = { onNeteaseCountryCodeChange(it.filter(Char::isDigit).take(4)) },
                            modifier = Modifier.width(88.dp),
                            singleLine = true,
                            label = { Text("区号") }
                        )
                        OutlinedTextField(
                            value = neteasePhone,
                            onValueChange = onNeteasePhoneChange,
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("手机号") }
                        )
                    }
                    OutlinedTextField(
                        value = neteasePassword,
                        onValueChange = onNeteasePasswordChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("密码") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = neteasePhone.isNotBlank() && neteasePassword.isNotBlank() && !authBusy,
                    onClick = onLoginNetease
                ) { Text("登录") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onNeteasePasswordDialogOpenChange(false)
                    onNeteasePasswordChange("")
                }) { Text("取消") }
            }
        )
    }
    if (cookieDialogOpen) {
        GlassAlertDialog(
            onDismissRequest = { onCookieDialogOpenChange(false) },
            title = {
                Text(
                    "导入" + (mapOf(
                        "netease" to "网易云音乐",
                        "bilibili" to "哔哩哔哩",
                        "qq" to "QQ音乐",
                        "kugou" to "酷狗音乐"
                    )[cookieImportProvider] ?: "平台") + " Cookie"
                )
            },
            text = {
                Column {
                    Text(
                        "粘贴从你本人已登录的浏览器复制的 Cookie 请求头。应用会先校验账号，再加密保存。",
                        fontSize = AppTypography.body,
                        color = colors.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cookieImportText,
                        onValueChange = onCookieImportTextChange,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5,
                        placeholder = { Text("Cookie: key=value; key2=value2") }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cookieImportText.isNotBlank() && !authBusy,
                    onClick = {
                        val cookies = PlatformAuthStore.parseCookieHeader(cookieImportText)
                        onCookieDialogOpenChange(false)
                        onImportCookies(cookieImportProvider, cookies)
                    }
                ) { Text("校验并保存") }
            },
            dismissButton = {
                TextButton(onClick = { onCookieDialogOpenChange(false) }) { Text("取消") }
            }
        )
    }
}


@Composable
private fun PlayerThemeDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    colors: ColorScheme,
    startupSafeMode: Boolean,
    onResetSafeMode: () -> Unit,
    accentOptions: List<Triple<String, String, Color>>,
    themeAccentId: String,
    onThemeAccentChange: (String) -> Unit,
    backgroundBitmap: Bitmap?,
    onPickBackground: () -> Unit,
    backgroundUri: android.net.Uri?,
    onClearBackground: () -> Unit,
    backgroundScale: Float,
    backgroundBlurEnabled: Boolean,
    onBackgroundBlurEnabledChange: (Boolean) -> Unit,
    onBackgroundScaleChange: (Float) -> Unit,
    themeMode: String,
    onThemeModeChange: (String) -> Unit
) {
    if (!visible) return
    GlassAlertDialog(
        modifier = Modifier.widthIn(max = 440.dp),
        onDismissRequest = onDismiss,
        title = { Text("主题与背景", color = colors.onSurface) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (startupSafeMode) {
                    Text(
                        "检测到上次启动异常，已临时使用默认主题并停用自定义背景。崩溃记录保存在 Android/data/com.qianqian.player/files/startup-crash.txt。",
                        color = colors.onSurfaceVariant,
                        fontSize = AppTypography.secondary
                    )
                    OutlinedButton(onClick = onResetSafeMode, modifier = Modifier.fillMaxWidth()) {
                        Text("重新启用主题与背景功能")
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
                Text("默认主题色", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                accentOptions.chunked(3).forEach { rowOptions ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowOptions.forEach { (id, label, color) ->
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .background(colors.surfaceVariant.copy(alpha = 0.55f))
                                    .clickable { onThemeAccentChange(id) }.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(color),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (themeAccentId == id) Icon(Icons.Default.Check, null, tint = readableOn(color))
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(label, color = colors.onSurface, fontSize = AppTypography.caption, maxLines = 1)
                            }
                        }
                        repeat(3 - rowOptions.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
                Text("自定义背景", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                Text(
                    "选择手机相册中的图片作为应用背景。图片会自动裁剪适配屏幕，不会改变播放器布局。",
                    color = colors.onSurfaceVariant,
                    fontSize = AppTypography.secondary
                )
                if (backgroundBitmap != null) {
                    Image(
                        bitmap = backgroundBitmap.asImageBitmap(),
                        contentDescription = "背景预览",
                        modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickBackground, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PhotoLibrary, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (backgroundBitmap == null) "从相册选择" else "更换图片")
                    }
                    if (backgroundUri != null) {
                        TextButton(onClick = onClearBackground) { Text("恢复默认") }
                    }
                }
                if (backgroundBitmap != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("高斯模糊", color = colors.onSurface, fontWeight = FontWeight.Medium)
                            Text("柔化背景细节，突出前景内容", color = colors.onSurfaceVariant, fontSize = AppTypography.caption)
                        }
                        Switch(checked = backgroundBlurEnabled, onCheckedChange = onBackgroundBlurEnabledChange)
                    }
                    Text("背景缩放 · %.1f×".format(backgroundScale), color = colors.onSurface, fontSize = AppTypography.body)
                    Slider(value = backgroundScale, onValueChange = onBackgroundScaleChange, valueRange = 1f..1.8f)
                }
                HorizontalDivider(color = colors.outlineVariant)
                Text("界面模式", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                listOf("system" to "跟随系统", "light" to "白天模式", "dark" to "夜间模式").forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onThemeModeChange(value) }.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = themeMode == value, onClick = { onThemeModeChange(value) })
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = colors.onSurface)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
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
    val searchListState = rememberLazyListState()
    val lyricPrefs = remember(context) { context.getSharedPreferences("qianqian_lyrics", android.content.Context.MODE_PRIVATE) }
    var searchScope by remember { mutableStateOf("全部") }
    var sortMode by remember { mutableStateOf("匹配度") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    val searchScopes = listOf("全部", "音乐", "歌手", "专辑", "歌词", "文件夹")
    val sortModes = listOf("匹配度", "音乐名", "歌手", "专辑", "时长")
    val matches = remember(tracks, query, searchScope, sortMode, lyricPrefs, lyricsCacheRevision) {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val filtered = tracks.filter { track ->
            val fields = when (searchScope) {
                "音乐" -> listOf(track.title)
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
            "音乐名" -> filtered.sortedBy { it.title.lowercase() }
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
                .background(Brush.verticalGradient(listOf(appColors.primary, appColors.secondary)))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, tint = appColors.onPrimary)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("音乐搜索", color = appColors.onPrimary, fontSize = AppTypography.sectionTitle, fontWeight = FontWeight.Bold)
                Text("音乐 · 歌手 · 专辑 · 歌词 · 文件夹", color = appColors.onPrimary.copy(alpha = .78f), fontSize = AppTypography.caption)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = adaptiveSearchFieldColors(),
            placeholder = { Text("搜索音乐、歌手、专辑或歌词") },
            leadingIcon = { Icon(Icons.Default.Search, null) }
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索结果：${matches.size} 首", color = appColors.onSurfaceVariant,
                fontSize = AppTypography.body, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            Box {
                TextButton(onClick = { sortMenuOpen = true }) {
                    Icon(Icons.Default.Sort, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(sortMode, fontSize = AppTypography.secondary)
                }
                GlassDropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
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
                    label = { Text(scope, fontSize = AppTypography.secondary) }
                )
            }
        }
        LazyColumn(state = searchListState) {
            items(matches, key = { it.id }) { track ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                        .clickable { onTrackClick(track, matches) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackArtwork(track, Modifier.size(46.dp), appColors.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = glassPalette().textPrimary, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist + " · " + track.album, color = glassPalette().textSecondary, fontSize = AppTypography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (track.folder.isNotBlank()) {
                            Text(track.folder, color = glassPalette().textSecondary, fontSize = AppTypography.micro, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(formatDuration(track.duration), color = glassPalette().textSecondary, fontSize = AppTypography.secondary)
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
    selectedPlaylist: OnlinePlaylist? = null,
    onPlaylistBack: () -> Unit = {},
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
    // Handle Back before the app-level tab handler so catalog details return to the catalog.
    BackHandler(enabled = selectedPlaylist != null) { onPlaylistBack() }
    // Keep both catalog scroll positions while moving between catalog and playlist detail.
    val catalogHomeListState = rememberLazyListState()
    val catalogDetailListState = rememberLazyListState()
    if (selectedPlaylist != null) {
        Column(modifier.fillMaxSize().background(pageBackground)) {
            AnimatedContent(
                targetState = selectedPlaylist,
                transitionSpec = {
                    (slideInHorizontally(tween(AppMotion.navigationMs)) { it } + fadeIn(tween(AppMotion.dialogMs))) togetherWith
                        (slideOutHorizontally(tween(AppMotion.navigationMs)) { -it / 7 } + fadeOut(tween(AppMotion.quickMs)))
                },
                label = "catalog-playlist-detail"
            ) { playlist ->
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onPlaylistBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回曲库", tint = glassPalette().textPrimary)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(playlist.title, color = glassPalette().textPrimary, fontSize = AppTypography.pageTitle,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (loading) "正在加载歌单…" else "${results.size} 首音乐",
                                color = glassPalette().textSecondary, fontSize = AppTypography.caption)
                        }
                    }
                    if (loading && results.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                CircularProgressIndicator()
                                Text("正在读取歌单", color = glassPalette().textSecondary)
                            }
                        }
                    } else if (results.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(message.ifBlank { "这个歌单暂时没有音乐" }, color = glassPalette().textSecondary)
                        }
                    } else {
                        LazyColumn(
                            state = catalogDetailListState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp)
                        ) {
                            items(results, key = { it.id }) { track ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .clickable { onTrackClick(track, results) }
                                        .padding(horizontal = 5.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TrackArtwork(track, Modifier.size(48.dp), appColors.primary)
                                    Spacer(Modifier.width(11.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(track.title, color = glassPalette().textPrimary, fontSize = AppTypography.body,
                                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(track.artist, color = glassPalette().textSecondary, fontSize = AppTypography.caption,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }
    Column(modifier.fillMaxWidth().background(pageBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "刷新", tint = appColors.onSurfaceVariant) }
        }
        AppSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "搜索音乐、歌手或专辑",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            trailingActions = {
                IconButton(enabled = query.isNotBlank() && !loading, onClick = onSearch, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Search, "搜索")
                }
            }
        )
        LazyColumn(
            state = catalogHomeListState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(OnlineMusicRepository.PROVIDER_ALL, OnlineMusicRepository.PROVIDER_NETEASE, OnlineMusicRepository.PROVIDER_QQ, OnlineMusicRepository.PROVIDER_KUGOU, OnlineMusicRepository.PROVIDER_BILIBILI)) { itemProvider ->
                        FilterChip(
                            selected = provider == itemProvider,
                            onClick = { onProviderChange(itemProvider) },
                            label = { Text(itemProvider, fontSize = AppTypography.body) },
                            leadingIcon = if (provider == itemProvider) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                            colors = FilterChipDefaults.filterChipColors(
                                labelColor = Color(0xFF263A4B),
                                iconColor = Color(0xFF263A4B),
                                selectedLabelColor = Color(0xFF172B3B),
                                selectedLeadingIconColor = Color(0xFF172B3B),
                                containerColor = Color(0xFFEAF0F5),
                                selectedContainerColor = appColors.primary.copy(alpha = 0.20f)
                            )
                        )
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
                            Text("最近常听", color = appColors.onSurface, fontSize = AppTypography.pageTitle, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f)); Text("本机播放记录", color = appColors.onSurfaceVariant, fontSize = AppTypography.secondary)
                        }
                        if (hotTracks.isEmpty()) {
                            Text("播放记录累积后，这里会自动整理常听音乐。", color = glassPalette().textSecondary, fontSize = AppTypography.body,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp)).padding(16.dp))
                        } else hotTracks.forEachIndexed { index, track ->
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                                .clickable { onTrackClick(track, hotTracks) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text((index + 1).toString(), color = glassPalette().accentText(appColors.primary), fontSize = AppTypography.body, fontWeight = FontWeight.Bold, modifier = Modifier.width(25.dp))
                                TrackArtwork(track, Modifier.size(42.dp), appColors.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, color = glassPalette().textPrimary, fontSize = AppTypography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, color = glassPalette().textSecondary, fontSize = AppTypography.caption)
                                }
                                Icon(Icons.Default.PlayArrow, null, tint = glassPalette().icon)
                            }
                        }
                    }
                }
            } else {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索结果", color = appColors.onSurface, fontSize = AppTypography.sectionTitle, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f)); Text(message, color = appColors.onSurfaceVariant, fontSize = AppTypography.caption)
                    }
                }
                items(results, key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                        .clickable { onTrackClick(track, results) }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TrackArtwork(track, Modifier.size(46.dp), appColors.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = glassPalette().textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist + " · " + track.album, color = glassPalette().textSecondary, fontSize = AppTypography.secondary, maxLines = 1)
                            Text(track.source, color = glassPalette().accentText(appColors.primary), fontSize = AppTypography.micro)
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
    listState: LazyListState,
    darkTheme: Boolean,
    appColors: ColorScheme,
    onSelectItem: (String) -> Unit
) {
    val settingsItems = listOf(
        Triple("播放与定时", "播放控制、定时停止与淡入淡出", Icons.Default.PlayCircle),
        Triple("播放体验", "音质选择、播放优先级与播放行为", Icons.Default.Tune),
        Triple("设备与播放", "耳机、蓝牙车机与后台播放", Icons.Default.Headphones),
        Triple("音效与均衡器", "均衡器、低音增强与音频效果", Icons.Default.Equalizer),
        Triple("歌词与字幕", "歌词来源、显示样式与同步调整", Icons.Default.Subtitles),
        Triple("曲库与音乐来源", "在线平台、账号授权与曲库搜索", Icons.Default.LibraryMusic),
        Triple("下载与存储", "下载任务、保存目录与缓存空间", Icons.Default.Download),
        Triple("播放统计", "播放历史、收听次数与常听音乐", Icons.Default.BarChart),
        Triple("主题与背景", "日夜模式、主题颜色与背景外观", Icons.Default.Brush),
        Triple("关于千千静听", "应用版本、更新记录与开源许可", Icons.Default.Info)
    )
    val iconTints = listOf(
        Color(0xFFE58A36), Color(0xFF6688D8), Color(0xFF35A6A0),
        Color(0xFF9A72D6), Color(0xFFDB718B), Color(0xFF4B9BCE)
    )
    var settingsSearch by remember { mutableStateOf("") }
    val groups = listOf(
        "播放设置" to listOf("播放与定时", "播放体验", "设备与播放"),
        "音效与歌词" to listOf("音效与均衡器", "歌词与字幕"),
        "音乐与曲库" to listOf("曲库与音乐来源", "下载与存储", "播放统计"),
        "外观与应用" to listOf("主题与背景", "关于千千静听")
    )
    val cardColor = MaterialTheme.colorScheme.surface
    val primaryText = if (darkTheme) Color(0xFFF5F5F5) else Color(0xFF17191D)
    val secondaryText = if (darkTheme) Color(0xFF9A9DA5) else Color(0xFF858A93)
    val sectionText = if (darkTheme) Color(0xFF9AA9BC) else Color(0xFF8999AC)

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item {
            Text(
                "设置",
                color = primaryText,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, bottom = 18.dp)
            )
            AppSearchField(
                value = settingsSearch,
                onValueChange = { settingsSearch = it },
                placeholder = "搜索设置",
                modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)
            )
        }
        groups.forEach { (groupTitle, names) ->
            val groupItems = settingsItems.filter {
                it.first in names && (settingsSearch.isBlank() ||
                    it.first.contains(settingsSearch, true) || it.second.contains(settingsSearch, true))
            }
            if (groupItems.isNotEmpty()) {
                item {
                    Text(
                        groupTitle,
                        color = sectionText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 5.dp, top = 8.dp, bottom = 10.dp)
                    )
                    Column(
                        Modifier.fillMaxWidth()
                            .background(cardColor, RoundedCornerShape(24.dp))
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        groupItems.forEachIndexed { index, entry ->
                            val tint = iconTints[settingsItems.indexOf(entry) % iconTints.size]
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 78.dp)
                                    .clickable { onSelectItem(entry.first) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(42.dp)
                                        .background(tint.copy(alpha = if (darkTheme) .22f else .13f), RoundedCornerShape(14.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(entry.third, null, tint = tint, modifier = Modifier.size(23.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(
                                    Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        entry.first,
                                        color = primaryText,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 16.sp
                                    )
                                    Text(
                                        entry.second,
                                        color = secondaryText,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                                Icon(
                                    Icons.Default.ChevronRight,
                                    null,
                                    tint = if (darkTheme) Color(0xFF777C85) else Color(0xFFB0B3B9),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            if (index != groupItems.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 56.dp),
                                    color = if (darkTheme) Color.White.copy(alpha = .08f) else Color(0xFFECEDEF),
                                    thickness = 0.7.dp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        if (settingsItems.none {
                settingsSearch.isBlank() || it.first.contains(settingsSearch, true) || it.second.contains(settingsSearch, true)
            }) {
            item {
                Text(
                    "没有找到相关设置",
                    color = secondaryText,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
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
            Text("推荐歌单", color = MaterialTheme.colorScheme.onSurface, fontSize = AppTypography.pageTitle, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(if (loading) "正在更新" else "为你精选", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.secondary)
        }
        if (playlists.isEmpty()) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.QueueMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (loading) "正在整理推荐歌单…" else "暂时没有推荐歌单，稍后刷新试试。", color = glassPalette().textSecondary, fontSize = AppTypography.body)
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
                items(playlists, key = { it.source + "_" + it.id }) { playlist ->
                    Column(
                        Modifier.width(148.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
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
                        Text(playlist.title, color = glassPalette().textPrimary, fontSize = AppTypography.body,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
                        val countLabel = when {
                            playlist.trackCount > 0 -> "${playlist.trackCount} 首"
                            playlist.source == OnlineMusicRepository.PROVIDER_QQ -> "数量读取失败"
                            playlist.trackCount == 0 -> "数量未知"
                            else -> "数量读取失败"
                        }
                        Text("${playlist.source} · $countLabel · ${playlist.creator.ifBlank { playlist.source }}",
                            color = glassPalette().textSecondary, fontSize = AppTypography.caption,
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
    val context = androidx.compose.ui.platform.LocalContext.current
    var bitmap by remember(url) { mutableStateOf(PlaylistArtworkMemoryCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap == null && url.isNotBlank()) {
            bitmap = PlaylistArtworkMemoryCache.load(context, url)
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
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = AppTypography.pageTitle, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.caption)
        }
        if (tracks.isEmpty()) {
            Text("榜单暂时不可用，请检查网络或网易云账号状态。",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.body,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .padding(14.dp))
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp), contentPadding = PaddingValues(end = 4.dp)) {
                items(tracks.take(12), key = { it.id }) { track ->
                    Column(
                        Modifier.width(132.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(15.dp))
                            .clickable { onPlay(track, tracks) }.padding(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        OnlinePlaylistCover(track.artworkUrl.orEmpty(), Modifier.fillMaxWidth().aspectRatio(1f), MaterialTheme.colorScheme.primary)
                        Text(track.title, color = glassPalette().textPrimary, fontSize = AppTypography.secondary,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, color = glassPalette().textSecondary, fontSize = AppTypography.caption,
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
            val source = item.optString("source")
            val savedCount = item.optInt("count", -1)
            // Old catalog caches stored an unknown QQ count as zero; do not present that stale value as real.
            val count = if (source == OnlineMusicRepository.PROVIDER_QQ && savedCount <= 0) -1 else savedCount
            OnlinePlaylist(item.optString("id"), item.optString("title"), item.optString("creator"),
                item.optString("cover"), count, source)
        }
    }.getOrDefault(emptyList())


private fun formatExpandedPlayerTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%02d:%02d".format(seconds / 60L, seconds % 60L)
}

@Composable
private fun MiniPlayerSurface(
    modifier: Modifier, title: String, artist: String, artwork: Bitmap?,
    darkTheme: Boolean,
    isPlaying: Boolean, position: Long, duration: Long,
    onOpen: () -> Unit, onControl: (String) -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val miniSurface = if (darkTheme) Color(0xFF252B35) else Color(0xFFFCFCFE)
    val miniOutline = if (darkTheme) Color.White.copy(alpha = 0.30f) else Color(0xFF344054).copy(alpha = 0.24f)
    Column(modifier.fillMaxWidth().padding(horizontal = 18.dp)
        .shadow(8.dp, shape)
        .background(miniSurface, shape)
        .border(1.dp, miniOutline, shape)
        .clickable(onClick = onOpen).padding(horizontal = 9.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                if (artwork != null) Image(artwork.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Default.Album, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title.ifBlank { "千千静听" }, color = glassPalette().textPrimary, fontWeight = FontWeight.SemiBold, fontSize = AppTypography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist.ifBlank { "未知艺术家" }, color = glassPalette().textSecondary, fontSize = AppTypography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { onControl("prev") }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.SkipPrevious, "上一首", tint = glassPalette().icon, modifier = Modifier.size(20.dp)) }
            IconButton(onClick = { onControl("play") }, modifier = Modifier.size(38.dp)) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp)) }
            IconButton(onClick = { onControl("next") }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.SkipNext, "下一首", tint = glassPalette().icon, modifier = Modifier.size(20.dp)) }
        }
    }
}


internal fun artworkDominantColor(bitmap: Bitmap?): Color {
    if (bitmap == null || bitmap.isRecycled) return Color(0xFF34445A)
    return runCatching {
        val buckets = HashMap<Int, Int>()
        val stepX = (bitmap.width / 28).coerceAtLeast(1)
        val stepY = (bitmap.height / 28).coerceAtLeast(1)
        for (y in 0 until bitmap.height step stepY) for (x in 0 until bitmap.width step stepX) {
            val pixel = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(pixel) < 180) continue
            val r = android.graphics.Color.red(pixel)
            val g = android.graphics.Color.green(pixel)
            val b = android.graphics.Color.blue(pixel)
            val hi = maxOf(r, g, b)
            val lo = minOf(r, g, b)
            if (hi - lo < 18 && hi > 220) continue
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            buckets[key] = (buckets[key] ?: 0) + 1
        }
        val key = buckets.maxByOrNull { it.value }?.key ?: return@runCatching Color(0xFF34445A)
        val r = (((key shr 8) and 15) * 16 + 8) / 255f
        val g = (((key shr 4) and 15) * 16 + 8) / 255f
        val b = ((key and 15) * 16 + 8) / 255f
        Color((r * .72f + .05f).coerceIn(0f, 1f), (g * .72f + .05f).coerceIn(0f, 1f), (b * .72f + .05f).coerceIn(0f, 1f))
    }.getOrDefault(Color(0xFF34445A))
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AudioQualitySelector(currentSource: String, modifier: Modifier = Modifier, onQualitySelected: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    val bili = currentSource == OnlineMusicRepository.PROVIDER_BILIBILI
    val netease = currentSource == OnlineMusicRepository.PROVIDER_NETEASE
    val supported = bili || netease
    val options = if (bili) listOf("80" to "高音质", "64" to "较高", "32" to "标准", "16" to "流畅")
        else listOf("exhigh" to "超高", "higher" to "较高", "standard" to "标准", "lower" to "流畅")
    val key = if (bili) "bili_audio_quality" else "audio_quality"
    var selected by remember(currentSource) { mutableStateOf(prefs.getString(key, if (bili) "80" else "exhigh") ?: if (bili) "80" else "exhigh") }
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == selected }?.second ?: if (supported) options.first().second else if (currentSource == "本地音乐") "原文件" else "自动"
    Surface(modifier.clip(RoundedCornerShape(50)).clickable { open = true }, color = Color.White.copy(alpha = .15f),
        shape = RoundedCornerShape(50), border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .22f))) {
        Text("音质 · $label  ⌄", Modifier.padding(horizontal = 11.dp, vertical = 5.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
    if (open) androidx.compose.material3.ModalBottomSheet(onDismissRequest = { open = false },
        sheetMaxWidth = 320.dp,
        containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Text("当前歌曲音质", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(when {
                netease -> "网易云音乐 · 在线播放"
                bili -> "哔哩哔哩 · 在线播放"
                currentSource == OnlineMusicRepository.PROVIDER_QQ -> "QQ音乐 · 当前音源由平台自动选择"
                currentSource == OnlineMusicRepository.PROVIDER_KUGOU -> "酷狗音乐 · 当前音源由平台自动选择"
                else -> "本地音乐 · 音质由原始音频文件决定"
            }, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp, bottom = 14.dp))
            if (supported) options.forEach { (value, name) ->
                val chosen = selected == value
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                    selected = value
                    if (bili) prefs.edit().putString("bili_audio_quality", value).apply()
                    else prefs.edit().putString("audio_quality", value).putString("wifi_audio_quality", value).putString("mobile_audio_quality", value).apply()
                    onQualitySelected("${if (bili) "bilibili" else "netease"}:$value")
                    open = false
                }.padding(horizontal = 14.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                    if (chosen) Icon(Icons.Default.CheckCircle, "当前选择", tint = MaterialTheme.colorScheme.primary)
                }
            } else Text("此音源暂不提供手动音质档位，播放器使用平台当前可用音源。", color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp, modifier = Modifier.padding(vertical = 14.dp))
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlayerExpandedScreen(
    systemAutoRotateEnabled: Boolean,
    manualLandscapeMode: Boolean,
    keepScreenOnLandscape: Boolean,
    onRequestManualLandscape: () -> Unit,
    onExitManualLandscape: () -> Unit,
    title: String, artist: String, artwork: Bitmap?, isPlaying: Boolean,
    position: Long, duration: Long, spectrum: List<Float>, waveform: List<Float>,
    lyricLines: List<String>, activeLyricIndex: Int, shuffleEnabled: Boolean, repeatMode: Int,
    isFavorite: Boolean, activePlaylist: String, canRemoveFromPlaylist: Boolean, isLocalTrack: Boolean, currentSource: String,
    onClose: () -> Unit, onControl: (String) -> Unit, onSeek: (Long) -> Unit,
    onShuffle: () -> Unit, onRepeat: () -> Unit, onQueue: () -> Unit,
    onLyrics: () -> Unit, onLyricsSync: () -> Unit, onEqualizer: () -> Unit,
    onDownload: () -> Unit, onToggleFavorite: () -> Unit, onAddToPlaylist: () -> Unit,
    onEditMetadata: () -> Unit, onEditArtwork: () -> Unit, onRemoveFromPlaylist: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val total = duration.coerceAtLeast(1L)
    val context = androidx.compose.ui.platform.LocalContext.current
    val hostActivity = remember(context) { context.findHostActivity() }
    val visualizerPrefs = remember(context) { context.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    var visualizerMode by remember(context) {
        mutableStateOf(visualizerPrefs.getString("visualizer_mode", "spectrum") ?: "spectrum")
    }
    // Avoid a perpetual Compose recomposition loop while the portrait player is paused.
    // The visualizer eases into a calm resting level and resumes reacting to live samples on play.
    val pulse by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isPlaying) 1f else .48f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = if (isPlaying) 180 else 220,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "expanded-tt-pulse"
    )
    var overflowOpen by remember { mutableStateOf(false) }
    val coverTint = remember(artwork) { artworkDominantColor(artwork) }
    val songMenuTextColor = if (glassPalette().isDark) Color(0xFFF8FAFC) else Color(0xFF17212B)
    val orientation = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    if (orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
        LandscapePlayerScreen(
            title = title, artist = artist, artwork = artwork,
            isPlaying = isPlaying, position = position, duration = duration,
            spectrum = spectrum, waveform = waveform, currentSource = currentSource,
            lyricLines = lyricLines, activeLyricIndex = activeLyricIndex,
            shuffleEnabled = shuffleEnabled, repeatMode = repeatMode, isFavorite = isFavorite,
            onControl = onControl, onSeek = onSeek,
            onShuffle = onShuffle, onRepeat = onRepeat, onToggleFavorite = onToggleFavorite,
            onLyricsSync = onLyricsSync, onEqualizer = onEqualizer,
            systemAutoRotateEnabled = systemAutoRotateEnabled,
            manualLandscapeMode = manualLandscapeMode,
            keepScreenOnLandscape = keepScreenOnLandscape,
            onExitManualLandscape = onExitManualLandscape,
            onCloseLandscape = onClose
        )
        return
    }
    // Consume unused-space taps without a clickable ripple, preventing both touch fallthrough and visual flashing.
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = {}) }) {
        // Compact mode preserves room for the spectrum and playback controls on short screens.
        val compactLayout = maxHeight < 520.dp
        val idleLayout = !isPlaying
        // Pause: deliberately larger cover. Playing: preserve the current cover size.
        // Use one measured width for the cover and every control row.
        val contentWidth = 0.92f
        val playerContentWidth = (maxWidth - 40.dp).coerceAtLeast(0.dp) * contentWidth
        // Keep all metadata and control rows at the paused-layout width.
        // Only the artwork changes size between paused and playing states.
        val contentLayoutWidth = minOf(playerContentWidth, if (compactLayout) 230.dp else 300.dp)
        val targetCoverSize = minOf(
            playerContentWidth,
            maxHeight * if (idleLayout) (if (compactLayout) 0.36f else 0.43f) else (if (compactLayout) 0.29f else 0.36f),
            if (idleLayout) (if (compactLayout) 230.dp else 300.dp) else (if (compactLayout) 194.dp else 258.dp)
        )
        val pauseCoverProgress by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (idleLayout) 1f else 0f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = 520,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            ),
            label = "portrait-cover-pause-progress"
        )
        val playingCoverSize = minOf(
            playerContentWidth,
            maxHeight * if (compactLayout) 0.29f else 0.36f,
            if (compactLayout) 194.dp else 258.dp
        )
        val pausedCoverSize = minOf(
            playerContentWidth,
            maxHeight * if (compactLayout) 0.36f else 0.43f,
            if (compactLayout) 230.dp else 300.dp
        )
        // A single animated progress drives both size and vertical position,
        // so the cover grows and moves down in the same frame.
        val coverSize = playingCoverSize + (pausedCoverSize - playingCoverSize) * pauseCoverProgress
        val coverDownOffset = (if (compactLayout) 10.dp else 16.dp) * pauseCoverProgress
        // Always paint an opaque base first. Tracks without artwork must never reveal
        // the screen behind the expanded player through the tinted gradient.
        Box(Modifier.fillMaxSize().background(Color(0xFF101722)))
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.18f; scaleY = 1.18f }.blur(42.dp)
            )
        }
        Box(Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(coverTint.copy(alpha = .82f), coverTint.copy(alpha = .90f), Color(0xE610141B)))
        ))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
        Box(Modifier.fillMaxWidth().height(if (compactLayout) 34.dp else 38.dp)) {
            // 标题独立居中，不受左右操作区宽度影响；两侧按钮向屏幕边缘收紧。
            Text("正在播放", modifier = Modifier.align(Alignment.Center),
                color = Color.White, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart).offset(x = (-10).dp)) {
                Icon(Icons.Default.KeyboardArrowDown, "收起播放页", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Row(Modifier.align(Alignment.CenterEnd).offset(x = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "横屏",
                    modifier = Modifier.clickable(onClick = onRequestManualLandscape)
                        .padding(horizontal = 9.dp, vertical = 10.dp),
                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                )
                Box {
                IconButton(onClick = { overflowOpen = true }) { Icon(Icons.Default.MoreVert, "音乐操作", tint = Color.White) }
                GlassDropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                    Text("音乐操作", color = songMenuTextColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp))
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Download, null) },
                        text = { Text("下载当前音乐", color = songMenuTextColor) },
                        onClick = { overflowOpen = false; onDownload() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null) },
                        text = { Text(if (isFavorite) "取消喜欢" else "添加到我喜欢的音乐", color = songMenuTextColor) },
                        onClick = { overflowOpen = false; onToggleFavorite() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) },
                        text = { Text("收藏到其他歌单", color = songMenuTextColor) },
                        onClick = { overflowOpen = false; onAddToPlaylist() }
                    )
                    if (isLocalTrack) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            text = { Text("编辑音乐标签", color = songMenuTextColor) },
                            onClick = { overflowOpen = false; onEditMetadata() }
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Image, null) },
                            text = { Text("更换专辑封面", color = songMenuTextColor) },
                            onClick = { overflowOpen = false; onEditArtwork() }
                        )
                    }
                    if (canRemoveFromPlaylist) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.RemoveCircleOutline, null) },
                            text = { Text("从当前歌单移除", color = songMenuTextColor) },
                            onClick = { overflowOpen = false; onRemoveFromPlaylist() }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Tune, null) },
                        text = { Text("歌词同步设置", color = songMenuTextColor) },
                        onClick = { overflowOpen = false; onLyricsSync() }
                    )
                }
            }
            }
        }
        Box(
            Modifier.offset(y = coverDownOffset).size(coverSize),
            contentAlignment = Alignment.Center
        ) {
            if (artwork != null) {
                Image(artwork.asImageBitmap(), "专辑封面",
                    Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).shadow(18.dp, RoundedCornerShape(22.dp)),
                    contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(colors.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Album, null, tint = colors.primary, modifier = Modifier.size(100.dp))
                }
            }
        }
        Column(
            Modifier.width(contentLayoutWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title.ifBlank { "千千静听" }, color = Color.White,
                fontSize = if (compactLayout) AppTypography.cardTitle else AppTypography.pageTitle,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(artist.ifBlank { "未知艺术家" }, color = Color.White.copy(alpha = .76f),
                fontSize = if (compactLayout) AppTypography.secondary else AppTypography.body,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        Row(Modifier.width(contentLayoutWidth).align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Text(formatExpandedPlayerTime(position), color = Color.White.copy(alpha = .82f), fontSize = 11.sp)
            Slider(value = position.coerceIn(0L, total).toFloat(), onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..total.toFloat(), modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = .32f)
                ),
                track = { sliderState ->
                    SliderDefaults.Track(sliderState = sliderState, modifier = Modifier.height(4.dp))
                },
                thumb = {})
            Text(formatExpandedPlayerTime(duration), color = Color.White.copy(alpha = .82f), fontSize = 11.sp)
        }
        AudioQualitySelector(currentSource, Modifier.align(Alignment.CenterHorizontally).offset(y = (-12).dp)) { onControl("quality:$it") }
        // Keep the visualizer slot mounted in both states so pausing does not remove
        // a whole layout subtree mid-frame; it fades to a quiet resting display instead.
        Box(
            Modifier.width(contentLayoutWidth).align(Alignment.CenterHorizontally)
                .height(if (compactLayout) 48.dp else 58.dp),
            contentAlignment = Alignment.Center
        ) {
        val spectrumAlpha by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (isPlaying) 1f else .18f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = if (isPlaying) 220 else 180,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            ),
            label = "portraitSpectrumAlpha"
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = spectrumAlpha }
                .clip(RoundedCornerShape(9.dp))
                .clickable(enabled = isPlaying) {
                    val modes = listOf("spectrum", "scope", "dream")
                    val nextMode = modes[(modes.indexOf(visualizerMode).coerceAtLeast(0) + 1) % modes.size]
                    visualizerMode = nextMode
                    visualizerPrefs.edit().putString("visualizer_mode", nextMode).apply()
                }
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            val isScope = visualizerMode == "scope"
            val values = when (visualizerMode) {
                "scope" -> if (waveform.isEmpty()) List(64) { .08f } else List(64) { i ->
                    kotlin.math.abs(waveform[(i * waveform.size / 64).coerceIn(0, waveform.lastIndex)])
                }
                "dream" -> if (spectrum.isEmpty()) List(64) { i -> .12f + ((i * 17 + 9) % 50) / 100f }
                    else List(64) { i -> (spectrum[i % spectrum.size] * (0.72f + (i % 5) * .07f)).coerceIn(0f, 1f) }
                else -> if (spectrum.isEmpty()) List(64) { i -> .10f + ((i * 29 + 13) % 48) / 100f }
                    else List(64) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = if (isScope) Alignment.CenterVertically else Alignment.Bottom) {
                values.forEach { raw ->
                    val height = (raw * if (isPlaying) pulse else .48f).coerceIn(.06f, .96f)
                    val barColors = when (visualizerMode) {
                        "scope" -> listOf(Color(0xAA6FD6D1), Color(0xAA3E9FAE))
                        "dream" -> listOf(Color(0xBCEB9C45), Color(0xBCEB5E73), Color(0xBC8666D8))
                        else -> listOf(colors.primary.copy(alpha = .92f), colors.secondary.copy(alpha = .72f))
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(height).background(Brush.verticalGradient(barColors), RoundedCornerShape(2.dp)))
                }
            }
            // Keep the visualizer artwork clean: no technical overlay labels.
        }
        }
        Row(Modifier.width(contentLayoutWidth).align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "随机播放", tint = if (shuffleEnabled) Color(0xFFFFC36A) else Color.White.copy(alpha = .82f)) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = { onControl("prev") }, modifier = Modifier.size(if (compactLayout) 44.dp else 50.dp)) { Icon(Icons.Default.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(32.dp)) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(if (compactLayout) 56.dp else 64.dp)
                        .aspectRatio(1f)
                        .clip(CircleShape)
                        .background(colors.primary)
                        .clickable { onControl("play") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = Color.White, modifier = Modifier.size(37.dp))
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = { onControl("next") }, modifier = Modifier.size(if (compactLayout) 44.dp else 50.dp)) { Icon(Icons.Default.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(32.dp)) }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = onRepeat) {
                    Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "循环模式", tint = if (repeatMode != Player.REPEAT_MODE_OFF) Color(0xFFFFC36A) else Color.White.copy(alpha = .82f))
                }
            }
        }
        Row(
            Modifier.width(contentLayoutWidth).align(Alignment.CenterHorizontally)
                .height(if (compactLayout) 38.dp else 44.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onLyrics, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Icon(Icons.Default.Lyrics, null, tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text("歌词秀", color = Color.White)
            }
            TextButton(onClick = onQueue, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Icon(Icons.Default.QueueMusic, null, tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text("播放列表", color = Color.White)
            }
            TextButton(onClick = onEqualizer, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                Icon(Icons.Default.Equalizer, null, tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text("均衡器", color = Color.White)
            }
        }
        }
    }
}

private fun formatDuration(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }




private data class ClassicHomeRenderState(
    val playlistListState: LazyListState,
    val lyricListState: LazyListState,
    val darkMode: Boolean,
    val hasCustomBackground: Boolean,
    val tracks: List<Track>,
    val currentTitle: String,
    val currentArtist: String,
    val currentTrackId: Long,
    val currentArtwork: Bitmap?,
    val position: Long,
    val duration: Long,
    val isPlaying: Boolean,
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
    val spectrum: List<Float>,
    val waveform: List<Float>,
    val lyricLines: List<String>,
    val lyricFontSizeSp: Int,
    val lyricLineSpacingDp: Int,
    val activeLyricIndex: Int,
    val localTrackCount: Int,
    val activePlaylist: String,
    val remotePlaylistLoading: Boolean,
    val playlistNames: List<String>,
    val localPlaylistNames: Set<String>,
    val favoriteIds: Set<Long>,
    val playlistCounts: Map<String, Int>,
    val onlinePlaylists: List<OnlinePlaylist>,
    val onPlay: (Track, List<Track>) -> Unit,
    val onControl: (String) -> Unit,
    val onSeek: (Long) -> Unit,
    val onShuffle: () -> Unit,
    val onRepeat: () -> Unit,
    val onLyrics: () -> Unit,
    val onFullScreenLyrics: () -> Unit,
    val onQueue: () -> Unit,
    val onEqualizer: () -> Unit,
    val onSettings: () -> Unit,
    val onLyricsAdjust: () -> Unit,
    val onSelectPlaylist: (String) -> Unit,
    val onToggleFavorite: (Long) -> Unit,
    val onCreatePlaylist: (String) -> Unit,
    val onRenamePlaylist: (String, String) -> Unit,
    val onDeletePlaylist: (String) -> Unit,
    val onAddToPlaylist: (Long, String) -> Unit,
    val onRemoveFromPlaylist: (Long, String) -> Unit,
    val onRemoveManyFromPlaylist: (List<Long>, String) -> Unit,
    val onRemoveFromLibrary: (List<Long>) -> Unit,
    val onDownload: () -> Unit,
    val onEditMetadata: (Track) -> Unit,
    val onEditArtwork: (Track) -> Unit,
    val onAddToOnlinePlaylist: (Track, OnlinePlaylist) -> Unit
)

@Composable
private fun ClassicHomeContent(pageModifier: Modifier, state: ClassicHomeRenderState) {
    ClassicHomeScreen(
        modifier = pageModifier,
        showPlayerPanel = false,
        playlistListState = state.playlistListState,
        lyricListState = state.lyricListState,
        darkMode = state.darkMode,
        hasCustomBackground = state.hasCustomBackground,
        tracks = state.tracks,
        currentTitle = state.currentTitle,
        currentArtist = state.currentArtist,
        currentTrackId = state.currentTrackId,
        currentArtwork = state.currentArtwork,
        position = state.position,
        duration = state.duration,
        isPlaying = state.isPlaying,
        shuffleEnabled = state.shuffleEnabled,
        repeatMode = state.repeatMode,
        spectrum = state.spectrum,
        waveform = state.waveform,
        lyricLines = state.lyricLines,
        lyricFontSizeSp = state.lyricFontSizeSp,
        lyricLineSpacingDp = state.lyricLineSpacingDp,
        activeLyricIndex = state.activeLyricIndex,
        localTrackCount = state.localTrackCount,
        onPlay = state.onPlay,
        onControl = state.onControl,
        onSeek = state.onSeek,
        onShuffle = state.onShuffle,
        onRepeat = state.onRepeat,
        onLyrics = state.onLyrics,
        onFullScreenLyrics = state.onFullScreenLyrics,
        onQueue = state.onQueue,
        onEqualizer = state.onEqualizer,
        onSettings = state.onSettings,
        onLyricsAdjust = state.onLyricsAdjust,
        activePlaylist = state.activePlaylist,
        remotePlaylistLoading = state.remotePlaylistLoading,
        playlistNames = state.playlistNames,
        localPlaylistNames = state.localPlaylistNames,
        favoriteIds = state.favoriteIds,
        playlistCounts = state.playlistCounts,
        onSelectPlaylist = state.onSelectPlaylist,
        onToggleFavorite = state.onToggleFavorite,
        onCreatePlaylist = state.onCreatePlaylist,
        onRenamePlaylist = state.onRenamePlaylist,
        onDeletePlaylist = state.onDeletePlaylist,
        onAddToPlaylist = state.onAddToPlaylist,
        onRemoveFromPlaylist = state.onRemoveFromPlaylist,
        onRemoveManyFromPlaylist = state.onRemoveManyFromPlaylist,
        onRemoveFromLibrary = state.onRemoveFromLibrary,
        onDownload = state.onDownload,
        onEditMetadata = state.onEditMetadata,
        onEditArtwork = state.onEditArtwork,
        onlinePlaylists = state.onlinePlaylists,
        onAddToOnlinePlaylist = state.onAddToOnlinePlaylist
    )
}

@Composable
private fun ExpandedPlayerLayer(
    visible: Boolean,
    systemAutoRotateEnabled: Boolean,
    manualLandscapeMode: Boolean,
    keepScreenOnLandscape: Boolean,
    onRequestManualLandscape: () -> Unit,
    onExitManualLandscape: () -> Unit,
    title: String,
    artist: String,
    artwork: Bitmap?,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    spectrum: List<Float>,
    waveform: List<Float>,
    lyricLines: List<String>,
    activeLyricIndex: Int,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    isFavorite: Boolean,
    activePlaylist: String,
    canRemoveFromPlaylist: Boolean,
    isLocalTrack: Boolean,
    currentSource: String,
    onClose: () -> Unit,
    onControl: (String) -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onQueue: () -> Unit,
    onLyrics: () -> Unit,
    onLyricsSync: () -> Unit,
    onEqualizer: () -> Unit,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onEditMetadata: () -> Unit,
    onEditArtwork: () -> Unit,
    onRemoveFromPlaylist: () -> Unit
) {
    // Keep Back on the expanded player ahead of handlers in the page underneath it.
    BackHandler(enabled = visible) { onClose() }
    // Keep the expanded surface visually connected to the mini-player beneath it.
    // Scaling toward the bottom edge makes both portrait and landscape dismissal feel
    // like the player is returning to its dock, instead of disappearing as a full page.
    val dockTransformOrigin = TransformOrigin(0.5f, 1f)
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(300)) +
            scaleIn(animationSpec = tween(380), initialScale = 0.94f, transformOrigin = dockTransformOrigin) +
            slideInVertically(tween(380)) { it / 5 },
        exit = fadeOut(tween(360)) +
            scaleOut(animationSpec = tween(420), targetScale = 0.84f, transformOrigin = dockTransformOrigin) +
            slideOutVertically(tween(420)) { it / 4 }
    ) {
    PlayerExpandedScreen(
        systemAutoRotateEnabled = systemAutoRotateEnabled,
        manualLandscapeMode = manualLandscapeMode,
        keepScreenOnLandscape = keepScreenOnLandscape,
        onRequestManualLandscape = onRequestManualLandscape,
        onExitManualLandscape = onExitManualLandscape,
        title = title, artist = artist, artwork = artwork,
        isPlaying = isPlaying, position = position, duration = duration,
        spectrum = spectrum, waveform = waveform, lyricLines = lyricLines,
        activeLyricIndex = activeLyricIndex,
        shuffleEnabled = shuffleEnabled, repeatMode = repeatMode,
        isFavorite = isFavorite, activePlaylist = activePlaylist, canRemoveFromPlaylist = canRemoveFromPlaylist, isLocalTrack = isLocalTrack, currentSource = currentSource,
        onClose = onClose, onControl = onControl, onSeek = onSeek,
        onShuffle = onShuffle, onRepeat = onRepeat, onQueue = onQueue,
        onLyrics = onLyrics, onLyricsSync = onLyricsSync, onEqualizer = onEqualizer,
        onDownload = onDownload, onToggleFavorite = onToggleFavorite,
        onAddToPlaylist = onAddToPlaylist, onEditMetadata = onEditMetadata,
        onEditArtwork = onEditArtwork, onRemoveFromPlaylist = onRemoveFromPlaylist
    )
    }
}


@Composable
private fun SettingsHubTabContent(
    modifier: Modifier,
    pageBackground: Color,
    appColors: androidx.compose.material3.ColorScheme,
    onOpenSection: (Int) -> Unit,
    onOpenLyrics: () -> Unit
) {
    Column(modifier.fillMaxWidth().background(pageBackground).verticalScroll(rememberScrollState())
        .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 96.dp)) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(18.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Settings, null, tint = glassPalette().icon)
            Spacer(Modifier.width(10.dp))
            Column {
                Text("设置中心", color = glassPalette().textPrimary, fontSize = AppTypography.pageTitle, fontWeight = FontWeight.Bold)
                Text("分类管理 · 独立设置页面", color = glassPalette().textSecondary, fontSize = AppTypography.caption)
            }
        }
        Spacer(Modifier.height(16.dp))
        listOf("播放与定时", "音效与均衡器", "曲库与音乐来源", "播放体验", "设备与播放", "歌词与字幕").forEachIndexed { index, label ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                .clickable { onOpenSection(when (label) { "播放与定时" -> 0; "音效与均衡器" -> 1; "曲库与音乐来源" -> 2; "播放体验" -> 3; "歌词与字幕" -> 4; else -> 5 }) }
                .padding(horizontal = 8.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(when (index) { 0 -> Icons.Default.Timer; 1 -> Icons.Default.Equalizer; else -> Icons.Default.AccountCircle }, null, tint = appColors.primary, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(14.dp))
                Text(label, Modifier.weight(1f), color = glassPalette().textPrimary, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Default.ChevronRight, null, tint = glassPalette().subtle)
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenLyrics).padding(horizontal = 8.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Subtitles, null, tint = appColors.primary)
            Spacer(Modifier.width(14.dp))
            Text("歌词设置", Modifier.weight(1f), color = glassPalette().textPrimary, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Default.ChevronRight, null, tint = glassPalette().subtle)
        }
    }
}


@Composable
private fun PlayerOverlaySlot(content: @Composable () -> Unit) {
    content()
}
