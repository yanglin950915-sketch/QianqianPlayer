package com.qianqian.player

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL

internal object PlaylistArtworkMemoryCache {
    // Keep enough decoded thumbnails alive while users move between the playlist
    // and catalog tabs. The previous 12 MB limit evicted covers during normal use.
    private val bitmaps = object : LruCache<String, Bitmap>(64 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val loadLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    fun get(url: String): Bitmap? = synchronized(bitmaps) { bitmaps.get(url) }

    suspend fun load(context: android.content.Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        get(url)?.let { return it }
        val lock = loadLocks.getOrPut(url) { kotlinx.coroutines.sync.Mutex() }
        return lock.withLock {
            get(url)?.let { return@withLock it }
            val cacheDir = java.io.File(context.cacheDir, "playlist_artwork").apply { mkdirs() }
            val key = java.security.MessageDigest.getInstance("SHA-256")
                .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            val cachedFile = java.io.File(cacheDir, "$key.img")
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    if (!cachedFile.isFile || cachedFile.length() == 0L) {
                        val temporary = java.io.File(cacheDir, "$key.tmp")
                        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8000
                            readTimeout = 10000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "Mozilla/5.0")
                        }
                        try {
                            if (connection.responseCode !in 200..299) return@runCatching null
                            connection.inputStream.use { input ->
                                temporary.outputStream().buffered().use { output -> input.copyTo(output) }
                            }
                            if (!temporary.renameTo(cachedFile)) {
                                temporary.copyTo(cachedFile, overwrite = true)
                                temporary.delete()
                            }
                        } finally {
                            connection.disconnect()
                        }
                    }
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(cachedFile.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        cachedFile.delete()
                        return@runCatching null
                    }
                    var sample = 1
                    while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) sample *= 2
                    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    android.graphics.BitmapFactory.decodeFile(cachedFile.absolutePath, options)
                }.getOrNull()
            } ?: return@withLock null
            synchronized(bitmaps) { bitmaps.put(url, decoded) }
            decoded
        }
    }
}

@Composable
internal fun PlaylistHomeScreen(
    modifier: Modifier,
    pageBackground: Color,
    appColors: androidx.compose.material3.ColorScheme,
    darkTheme: Boolean,
    allTracks: List<Track>,
    selectedTracks: List<Track>,
    currentTrackId: Long,
    currentTitle: String,
    currentArtist: String,
    currentArtwork: Bitmap?,
    activePlaylist: String,
    playlistNames: List<String>,
    localPlaylistNames: Set<String>,
    favoriteIds: Set<Long>,
    playlistCounts: Map<String, Int>,
    onlinePlaylists: List<OnlinePlaylist>,
    remotePlaylistLoading: Boolean,
    onSelectPlaylist: (String) -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onToggleFavorite: (Long) -> Unit
) {
    var detail by remember { mutableStateOf<String?>(null) }
    // Keep the source list alive while its detail screen is shown.
    val homeListState = rememberLazyListState()
    val detailListState = rememberLazyListState()
    val statusBarScrollRequest = LocalStatusBarScrollRequest.current
    val statusBarScrollTab = LocalStatusBarScrollTab.current
    LaunchedEffect(statusBarScrollRequest, detail, statusBarScrollTab) {
        if (statusBarScrollRequest > 0 && statusBarScrollTab == 0) {
            if (detail == null) {
                if (homeListState.layoutInfo.totalItemsCount > 0) homeListState.animateScrollToItem(0)
            } else if (detailListState.layoutInfo.totalItemsCount > 0) {
                detailListState.animateScrollToItem(0)
            }
        }
    }
    LaunchedEffect(detail, selectedTracks, currentTrackId) {
        if (detail != null && selectedTracks.isNotEmpty()) {
            val playingIndex = selectedTracks.indexOfFirst { it.id == currentTrackId }
            if (playingIndex >= 0) detailListState.scrollToItem(playingIndex)
        }
    }
    BackHandler(enabled = detail != null) { detail = null }
    var createOpen by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var menuTarget by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val localNames = playlistNames.filter {
        !it.startsWith("##") && listOf("网易云 · ", "哔哩哔哩 · ", "QQ音乐 · ", "酷狗音乐 · ").none(it::startsWith)
    }
    fun remoteLabel(playlist: OnlinePlaylist): String =
        when (playlist.source) {
            OnlineMusicRepository.PROVIDER_BILIBILI -> "哔哩哔哩 · "
            OnlineMusicRepository.PROVIDER_QQ -> "QQ音乐 · "
            OnlineMusicRepository.PROVIDER_KUGOU -> "酷狗音乐 · "
            else -> "网易云 · "
        } + playlist.title
    val remoteNames = onlinePlaylists.map(::remoteLabel)
    val text = glassPalette().textPrimary
    val muted = glassPalette().textSecondary
    val accent = appColors.primary
    Column(modifier.fillMaxSize().background(pageBackground)) {
        AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            targetState = detail,
            transitionSpec = {
                if (targetState == null) {
                    (slideInHorizontally(tween(AppMotion.navigationMs)) { -it / 7 } + fadeIn(tween(AppMotion.dialogMs))) togetherWith
                        (slideOutHorizontally(tween(AppMotion.navigationMs)) { it / 5 } + fadeOut(tween(AppMotion.quickMs)))
                } else {
                    (slideInHorizontally(tween(AppMotion.navigationMs)) { it } + fadeIn(tween(AppMotion.dialogMs))) togetherWith
                        (slideOutHorizontally(tween(AppMotion.navigationMs)) { -it / 7 } + fadeOut(tween(AppMotion.quickMs)))
                }
            },
            label = "playlist-source-navigation"
        ) { visibleDetail ->
        if (visibleDetail == null) {
            Column(Modifier.fillMaxSize()) {
            AppSearchField(
                value = search,
                onValueChange = { search = it },
                placeholder = "搜索我的歌单",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                trailingActions = {
                    IconButton(onClick = { createOpen = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Add, "新建歌单", tint = accent)
                    }
                }
            )
            LazyColumn(
                state = homeListState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("快捷入口", color = text, fontSize = AppTypography.sectionTitle, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text("${allTracks.size} 首本地音乐", color = muted, fontSize = AppTypography.caption)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PlaylistQuickCard(
                            Modifier.weight(1f), "我喜欢的音乐", "${favoriteIds.size} 首",
                            Icons.Default.Favorite, listOf(Color(0xFFE86B78), Color(0xFFB94D72))
                        ) { detail = "我喜欢的音乐"; onSelectPlaylist("我喜欢的音乐") }
                        PlaylistQuickCard(
                            Modifier.weight(1f), "本地音乐", "${allTracks.size} 首",
                            Icons.Default.LibraryMusic, listOf(Color(0xFF6C9DEB), Color(0xFF536DCB))
                        ) { detail = "本地音乐"; onSelectPlaylist("本地音乐") }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("创建的歌单", color = text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { createOpen = true }) { Text("新建") }
                    }
                    val names = localNames.filter { it !in listOf("本地音乐", "我喜欢的音乐") && it.contains(search, true) }
                    if (names.isEmpty()) {
                        Text(if (search.isBlank()) "还没有自建歌单，点击右上角 + 创建。" else "没有找到匹配的歌单",
                            color = muted, fontSize = AppTypography.body,
                            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp))
                    } else {
                        names.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { name ->
                                    PlaylistGridCard(
                                        Modifier.weight(1f), name, "${playlistCounts[name] ?: 0} 首",
                                        currentArtwork, accent,
                                        onClick = { detail = name; onSelectPlaylist(name) },
                                        onMore = { menuTarget = name }
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("在线歌单", color = text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Text(if (remotePlaylistLoading) "正在同步" else "${onlinePlaylists.size} 个", color = muted, fontSize = 11.sp)
                    }
                    if (onlinePlaylists.isEmpty()) {
                        Text("登录音乐平台后，你收藏的在线歌单会显示在这里。", color = muted, fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(16.dp))
                    } else {
                        onlinePlaylists.filter { it.title.contains(search, true) }.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { playlist ->
                                    val label = remoteLabel(playlist)
                                    PlaylistRemoteGridCard(Modifier.weight(1f), playlist, accent) {
                                        detail = label
                                        onSelectPlaylist(label)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { detail = null }) { Icon(Icons.Default.ArrowBack, "返回歌单", tint = text) }
                    Column(Modifier.weight(1f)) {
                        Text(visibleDetail!!.substringAfter(" · ", visibleDetail), color = text, fontSize = AppTypography.pageTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (remotePlaylistLoading) "正在加载歌单…" else "${selectedTracks.size} 首音乐", color = muted, fontSize = 11.sp)
                    }
                    if (visibleDetail?.let { it in localPlaylistNames } == true) {
                        Box {
                            IconButton(onClick = { menuTarget = visibleDetail }) { Icon(Icons.Default.MoreVert, "歌单操作", tint = muted) }
                        }
                    }
                }
                if (selectedTracks.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (remotePlaylistLoading) Icons.Default.Sync else Icons.Default.QueueMusic, null, tint = muted, modifier = Modifier.size(42.dp))
                            Text(if (remotePlaylistLoading) "正在读取音乐" else "这个歌单还没有音乐", color = muted)
                        }
                    }
                } else {
                    LazyColumn(state = detailListState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 112.dp)) {
                    items(selectedTracks, key = { it.id }) { track ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { onPlay(track, selectedTracks) }
                                .padding(horizontal = 5.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaylistTrackArtwork(track, Modifier.size(48.dp), accent)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = text, fontSize = AppTypography.body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (track.id == currentTrackId) Icon(Icons.Default.VolumeUp, null, tint = accent, modifier = Modifier.size(18.dp))
                            IconButton(onClick = { onToggleFavorite(track.id) }) {
                                Icon(if (track.id in favoriteIds) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "收藏", tint = if (track.id in favoriteIds) accent else muted)
                            }
                        }
                    }
                }
            }
        }
            }
        }
    }
    if (createOpen) GlassAlertDialog(
        onDismissRequest = { createOpen = false },
        title = { Text("新建歌单") },
        text = { OutlinedTextField(value = createName, onValueChange = { createName = it }, singleLine = true, placeholder = { Text("输入歌单名称") }) },
        confirmButton = { TextButton(onClick = { val name = createName.trim(); if (name.isNotEmpty()) { onCreatePlaylist(name); createName = ""; createOpen = false } }) { Text("创建") } },
        dismissButton = { TextButton(onClick = { createOpen = false }) { Text("取消") } }
    )
    if (renameTarget != null) GlassAlertDialog(
        onDismissRequest = { renameTarget = null },
        title = { Text("重命名歌单") },
        text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { val old = renameTarget!!; val next = renameValue.trim(); if (next.isNotEmpty()) { onRenamePlaylist(old, next); detail = next }; renameTarget = null }) { Text("保存") } },
        dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } }
    )
    if (menuTarget != null) GlassAlertDialog(
        onDismissRequest = { menuTarget = null },
        title = { Text(menuTarget!!) },
        text = {
            Column {
                TextButton(onClick = { renameValue = menuTarget!!; renameTarget = menuTarget; menuTarget = null }, modifier = Modifier.fillMaxWidth()) {
                    Text("重命名歌单", modifier = Modifier.fillMaxWidth())
                }
                TextButton(onClick = { onDeletePlaylist(menuTarget!!); menuTarget = null; detail = null }, modifier = Modifier.fillMaxWidth()) {
                    Text("删除歌单", modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = { menuTarget = null }) { Text("关闭") } }
    )
}

@Composable
private fun PlaylistQuickCard(
    modifier: Modifier, title: String, subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector, colors: List<Color>, onClick: () -> Unit
) {
    Row(modifier.height(82.dp).clip(RoundedCornerShape(17.dp))
        .background(Brush.linearGradient(colors)).clickable(onClick = onClick)
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = .82f), fontSize = AppTypography.micro)
        }
    }
}

@Composable
private fun PlaylistGridCard(
    modifier: Modifier, title: String, subtitle: String, artwork: Bitmap?,
    accent: Color, onClick: () -> Unit, onMore: () -> Unit
) {
    Column(modifier.padding(bottom = 10.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
        .clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.38f).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(accent.copy(alpha = .85f), accent.copy(alpha = .35f))))) {
            if (artwork != null) Image(artwork.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Icon(Icons.Default.QueueMusic, null, tint = Color.White.copy(alpha = .9f), modifier = Modifier.align(Alignment.Center).size(38.dp))
            IconButton(onClick = onMore, modifier = Modifier.align(Alignment.TopEnd).size(32.dp)) {
                Icon(Icons.Default.MoreHoriz, "更多", tint = Color.White)
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(title, color = glassPalette().textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = glassPalette().textSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun PlaylistRemoteGridCard(modifier: Modifier, playlist: OnlinePlaylist, accent: Color, onClick: () -> Unit) {
    Column(modifier.padding(bottom = 10.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
        .clickable(onClick = onClick).padding(8.dp)) {
        PlaylistRemoteCover(playlist.coverUrl, Modifier.fillMaxWidth().aspectRatio(1.38f), accent)
        Spacer(Modifier.height(7.dp))
        Text(playlist.title, color = glassPalette().textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${playlist.trackCount} 首 · ${playlist.creator}", color = glassPalette().textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlaylistTrackArtwork(track: Track, modifier: Modifier, accent: Color) {
    val context = LocalContext.current
    var bitmap by remember(track.id, track.artworkUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(track.id, track.artworkUrl) {
        bitmap = ArtworkRepository.load(context, track.id, track.title, track.artist, track.artworkUrl,
            track.uri.takeIf { track.source == "本地音乐" && it.scheme == "content" },
            allowExternalLookup = track.source == "本地音乐")
    }
    Box(modifier.clip(RoundedCornerShape(11.dp)).background(accent.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Icons.Default.MusicNote, null, tint = accent, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun PlaylistRemoteCover(url: String, modifier: Modifier, accent: Color) {
    val context = LocalContext.current
    var bitmap by remember(url) { mutableStateOf(PlaylistArtworkMemoryCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap == null && url.isNotBlank()) {
            bitmap = PlaylistArtworkMemoryCache.load(context, url)
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Icons.Default.QueueMusic, null, tint = accent, modifier = Modifier.size(30.dp))
    }
}
