package com.qianqian.player

import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build

import androidx.compose.animation.core.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClassicHomeScreen(
    modifier: Modifier = Modifier,
    showPlayerPanel: Boolean = true,
    playlistListState: LazyListState,
    lyricListState: LazyListState,
    darkMode: Boolean = false,
    hasCustomBackground: Boolean = false,
    tracks: List<Track>,
    currentTitle: String,
    currentArtist: String,
    currentTrackId: Long,
    currentArtwork: Bitmap?,
    position: Long,
    duration: Long,
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    spectrum: List<Float>,
    waveform: List<Float> = emptyList(),
    lyricLines: List<String>,
    lyricFontSizeSp: Int = 17,
    lyricLineSpacingDp: Int = 8,
    activeLyricIndex: Int,
    localTrackCount: Int,
    onPlay: (Track, List<Track>) -> Unit,
    onControl: (String) -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLyrics: () -> Unit,
    onFullScreenLyrics: () -> Unit,
    onQueue: () -> Unit,
    onEqualizer: () -> Unit,
    onSettings: () -> Unit,
    onLyricsAdjust: () -> Unit,
    activePlaylist: String,
    remotePlaylistLoading: Boolean = false,
    playlistNames: List<String>,
    localPlaylistNames: Set<String>,
    favoriteIds: Set<Long>,
    playlistCounts: Map<String, Int>,
    onSelectPlaylist: (String) -> Unit,
    onToggleFavorite: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddToPlaylist: (Long, String) -> Unit,
    onRemoveFromPlaylist: (Long, String) -> Unit,
    onRemoveManyFromPlaylist: (List<Long>, String) -> Unit,
    onRemoveFromLibrary: (List<Long>) -> Unit,
    onDownload: () -> Unit,
    onEditMetadata: (Track) -> Unit,
    onEditArtwork: (Track) -> Unit,
    onlinePlaylists: List<OnlinePlaylist> = emptyList(),
    onAddToOnlinePlaylist: (Track, OnlinePlaylist) -> Unit = { _, _ -> }
) {
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val panelPrefs = remember(appContext) { appContext.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    var playlistVisible by remember(appContext) {
        mutableStateOf(panelPrefs.getBoolean("playlist_panel_visible", true))
    }
    var lyricsVisible by remember(appContext) {
        mutableStateOf(panelPrefs.getBoolean("lyrics_panel_visible", true))
    }
    var expandedPlaylistGroups by remember(appContext) {
        val saved = panelPrefs.getString("expanded_playlist_groups", null)
        mutableStateOf(
            if (saved == null) setOf("本地歌单")
            else saved.split("|").filter { it.isNotBlank() }.toSet()
        )
    }
    // Playlist and lyrics visibility are persisted independently.
    fun setPlaylistVisible(value: Boolean) {
        playlistVisible = value
        panelPrefs.edit().putBoolean("playlist_panel_visible", value).apply()
    }
    fun setLyricsVisible(value: Boolean) {
        lyricsVisible = value
        panelPrefs.edit().putBoolean("lyrics_panel_visible", value).apply()
    }
    var query by remember { mutableStateOf("") }
    var createPlaylistOpen by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var renamePlaylistOpen by remember { mutableStateOf(false) }
    var renamePlaylistName by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var manageMode by remember { mutableStateOf(false) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    var favoritePlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var playlistMenuName by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = manageMode) {
        manageMode = false
        selectedIds = emptySet()
    }
    // Close the in-list search field before allowing the system back action to leave the app.
    BackHandler(enabled = query.isNotEmpty()) {
        query = ""
    }
    val shown = remember(tracks, query) {
        tracks.filter { track ->
            query.isBlank() || track.title.contains(query, true) || track.artist.contains(query, true) || track.album.contains(query, true)
        }
    }
    LaunchedEffect(activeLyricIndex, lyricsVisible, playlistVisible) {
        if (activeLyricIndex >= 0 && activeLyricIndex < lyricLines.size) {
            val visible = lyricListState.layoutInfo.visibleItemsInfo.any { it.index == activeLyricIndex }
            if (!visible) lyricListState.scrollToItem(activeLyricIndex)
        }
    }
    val anim = rememberInfiniteTransition(label = "tt-spectrum")
    val pulse by anim.animateFloat(.7f, 1f, infiniteRepeatable(tween(AppMotion.spectrumPulseMs), RepeatMode.Reverse), label = "pulse")
    val playerPreferences = remember(appContext) { appContext.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE) }
    var visualizerMode by remember(appContext) {
        mutableStateOf(playerPreferences.getString("visualizer_mode", "spectrum") ?: "spectrum")
    }
    LaunchedEffect(currentTrackId, shown) {
        val selectedIndex = shown.indexOfFirst { it.id == currentTrackId }
        if (selectedIndex >= 0) {
            val visible = playlistListState.layoutInfo.visibleItemsInfo.any { it.index == selectedIndex }
            if (!visible) playlistListState.scrollToItem(selectedIndex)
        }
    }
    val appColors = MaterialTheme.colorScheme
    val artworkAccent = remember(currentArtwork) { currentArtwork?.let(::extractArtworkAccent) ?: Color(0xFFE87518) }
    val shellBrush = if (darkMode) listOf(Color(0xFF100D0B), Color(0xFF1B140F), Color(0xFF100D0B)) else listOf(Color(0xFFFFF8F0), Color(0xFFFFF3E7), Color(0xFFFFF8F0))
    val panelSurface = if (darkMode) Color(0xFF211A15) else Color(0xFFFDF8F2)
    val panelInnerSurface = if (darkMode) Color(0xFF17120E) else Color(0xFFFFFCF8)
    val panelText = if (darkMode) Color(0xFFF7EDE4) else Color(0xFF35271D)
    val panelMuted = if (darkMode) Color(0xFFCBB9A9) else Color(0xFF806D5D)
    val glassText = panelText
    val glassMuted = panelMuted
    val glassAccent = artworkAccent
    val playlistHighlight = artworkAccent
    val borderTone = if (darkMode) Color(0xFF594332) else Color(0xFFE1CDB9)
    val lyricGlassInactive = panelMuted
    val lyricGlassActive = artworkAccent
    val displaySurface = panelInnerSurface
    // Measure against the real space granted by the parent, not screenConfiguration:
    // the latter can include space unavailable to this page (system bars, split-screen,
    // navigation mode). The player card + top inset + panel gap together use 20%.
    // Keep the root Column bounded so its weighted playlist/lyrics panels share the rest.
    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
            .background(Brush.verticalGradient(if (hasCustomBackground) listOf(Color.Transparent, Color.Transparent, Color.Transparent) else shellBrush))
    ) {
        if (currentArtwork != null) {
            Image(
                bitmap = currentArtwork.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RenderEffect.createBlurEffect(48f, 48f, Shader.TileMode.CLAMP).asComposeRenderEffect() else null
                    alpha = if (darkMode) 0.30f else 0.22f
                }
            )
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(if (darkMode)
                    listOf(Color(0xDD100D0B), Color(0xE61B140F), Color(0xF0100D0B))
                else listOf(Color(0xDDFEF8F1), Color(0xE6FFF4E8), Color(0xF0FFF8F0)))
            ))
        }
        val compactWindow = maxWidth < 420.dp || maxHeight < 560.dp
        val availableWindowWidth = maxWidth
        val availableWindowHeight = maxHeight
        val headerGap = if (compactWindow) 5.dp else 9.dp
        // Give the player card a little more visual weight while keeping the
        // playlist/lyrics panels in the remaining weighted space below it.
        // The brand strip remains included in the overall player-area budget.
        val brandHeaderHeight = 30.dp
        val playerHeightRatio = when { maxHeight < 420.dp -> 0.56f; compactWindow -> 0.40f; else -> 0.32f }
        val playerHeaderHeight = (maxHeight * playerHeightRatio - 6.dp - headerGap - brandHeaderHeight).coerceAtLeast(36.dp)
        val playerContentScale = if (compactWindow) minOf(1f, availableWindowWidth.value / 390f, availableWindowHeight.value / 620f).coerceIn(0.72f, 1f) else 1f
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (compactWindow) 6.dp else 10.dp, vertical = if (compactWindow) 3.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(headerGap)
        ) {

            Row(
                Modifier.fillMaxWidth().height(brandHeaderHeight)
                    
                    .padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Headphones, contentDescription = "千千静听经典耳机图标",
                    tint = panelMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("千千静听·复刻版", color = panelText, fontSize = AppTypography.cardTitle * playerContentScale, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        


            if (showPlayerPanel) {
            // Modern mobile player: artwork and metadata first, a full-width visualizer,
            // a dedicated seek row, then clear primary and secondary transport actions.
            Box(
                Modifier.fillMaxWidth().height(playerHeaderHeight).clipToBounds()
                    .background(panelSurface, RoundedCornerShape(22.dp))
            ) {
                if (playerHeaderHeight <= 130.dp) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                            if (currentArtwork != null) Image(currentArtwork.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Icon(Icons.Default.Album, null, tint = glassAccent, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                            Text(currentTitle.ifBlank { "千千静听" }, color = glassText, fontSize = AppTypography.secondary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(currentArtist.ifBlank { "未知艺术家" }, color = glassMuted, fontSize = AppTypography.micro, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onControl("prev") }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.SkipPrevious, "上一首", tint = glassText) }
                        IconButton(onClick = { onControl("play") }, modifier = Modifier.size(32.dp)) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = glassAccent) }
                        IconButton(onClick = { onControl("next") }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.SkipNext, "下一首", tint = glassText) }
                    }
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f).height(2.dp).background(glassAccent))
                } else {
                    val artworkSize = (playerHeaderHeight * 0.42f).coerceIn(70.dp, 132.dp)
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                Modifier.size(artworkSize).shadow(8.dp, RoundedCornerShape(15.dp))
                                    .clip(RoundedCornerShape(15.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (currentArtwork != null) {
                                    Image(currentArtwork.asImageBitmap(), "当前歌曲专辑封面", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Box(Modifier.fillMaxSize().background(displaySurface), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Album, null, tint = glassAccent, modifier = Modifier.size(artworkSize * .56f))
                                    }
                                }
                            }
                            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                                Text("NOW PLAYING", color = glassAccent, fontSize = AppTypography.micro, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, maxLines = 1)
                                Spacer(Modifier.height(5.dp))
                                Text(currentTitle.ifBlank { "千千静听" }, color = glassText, fontSize = AppTypography.cardTitle * 1.08f, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text(currentArtist.ifBlank { "未知艺术家" }, color = glassMuted, fontSize = AppTypography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text(if (isPlaying) "正在播放" else "播放已暂停", color = glassMuted.copy(alpha = .82f), fontSize = AppTypography.micro, maxLines = 1)
                            }
                        }
                        Box(
                            Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(8.dp))
                                .background(displaySurface.copy(alpha = .18f))
                                .clickable {
                                    visualizerMode = when (visualizerMode) { "spectrum" -> "scope"; "scope" -> "dream"; else -> "spectrum" }
                                    playerPreferences.edit().putString("visualizer_mode", visualizerMode).apply()
                                }.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            val isScope = visualizerMode == "scope"
                            val values = when (visualizerMode) {
                                "scope" -> if (waveform.isEmpty()) List(64) { .08f } else List(64) { i -> kotlin.math.abs(waveform[(i * waveform.size / 64).coerceIn(0, waveform.lastIndex)]) }
                                "dream" -> if (spectrum.isEmpty()) List(64) { i -> .12f + ((i * 17 + 9) % 50) / 100f } else List(64) { i -> (spectrum[i % spectrum.size] * (0.72f + (i % 5) * .07f)).coerceIn(0f, 1f) }
                                else -> if (spectrum.isEmpty()) List(64) { i -> .10f + ((i * 29 + 13) % 48) / 100f } else List(64) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                            }
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = if (isScope) Alignment.CenterVertically else Alignment.Bottom) {
                                values.forEach { raw ->
                                    val height = (raw * if (isPlaying) pulse else .48f).coerceIn(.06f, .96f)
                                    val colors = when (visualizerMode) {
                                        "scope" -> listOf(Color(0xAA6FD6D1), Color(0xAA3E9FAE))
                                        "dream" -> listOf(Color(0xBCEB9C45), Color(0xBCEB5E73), Color(0xBC8666D8))
                                        else -> listOf(artworkAccent.copy(alpha = .92f), artworkAccent.copy(alpha = .72f))
                                    }
                                    Box(Modifier.weight(1f).fillMaxHeight(height).background(Brush.verticalGradient(colors), RoundedCornerShape(2.dp)))
                                }
                            }
                            Text(when (visualizerMode) { "scope" -> "SCOPE"; "dream" -> "DREAM"; else -> "SPECTRUM" }, Modifier.align(Alignment.TopEnd).padding(end = 3.dp), color = glassMuted.copy(alpha = .72f), fontSize = AppTypography.micro)
                        }
                        Row(Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(formatClassic(position), color = glassMuted, fontSize = AppTypography.micro, modifier = Modifier.width(35.dp), maxLines = 1, softWrap = false)
                            val seekProgress = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                            Box(
                                Modifier.weight(1f).height(18.dp)
                                    .pointerInput(duration) {
                                        detectTapGestures { point -> if (duration > 0L && size.width > 0) onSeek(((point.x / size.width).coerceIn(0f, 1f) * duration).toLong()) }
                                    }
                                    .pointerInput(duration) {
                                        detectDragGestures { change, _ ->
                                            if (duration > 0L && size.width > 0) onSeek(((change.position.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                                            change.consume()
                                        }
                                    }, contentAlignment = Alignment.CenterStart
                            ) {
                                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(borderTone.copy(alpha = .48f)))
                                Box(Modifier.fillMaxWidth(seekProgress).height(4.dp).clip(CircleShape).background(glassAccent))
                                Box(Modifier.fillMaxWidth(seekProgress).height(10.dp), contentAlignment = Alignment.CenterEnd) {
                                    Box(Modifier.size(9.dp).background(glassAccent, CircleShape).border(1.dp, Color.White.copy(alpha = .85f), CircleShape))
                                }
                            }
                            Text(formatClassic(duration), color = glassMuted, fontSize = AppTypography.micro, modifier = Modifier.width(35.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, softWrap = false)
                        }
                        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButton(onClick = { if (shuffleEnabled) { onShuffle(); onRepeat() } else if (repeatMode != 0) onRepeat() else onShuffle() }, modifier = Modifier.size(34.dp)) {
                                Icon(when { shuffleEnabled -> Icons.Default.ShuffleOn; repeatMode == 1 -> Icons.Default.RepeatOne; else -> Icons.Default.Repeat }, "随机/循环模式", tint = if (shuffleEnabled || repeatMode != 0) glassAccent else glassMuted, modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { onControl("prev") }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.SkipPrevious, "上一首", tint = glassText, modifier = Modifier.size(25.dp)) }
                            Box(Modifier.size(46.dp).background(glassAccent, CircleShape).clickable { onControl("play") }, contentAlignment = Alignment.Center) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = Color.White, modifier = Modifier.size(27.dp))
                            }
                            IconButton(onClick = { onControl("next") }, modifier = Modifier.size(38.dp)) { Icon(Icons.Default.SkipNext, "下一首", tint = glassText, modifier = Modifier.size(25.dp)) }
                            IconButton(onClick = onDownload, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.Download, "下载当前在线歌曲", tint = glassMuted, modifier = Modifier.size(19.dp)) }
                            IconButton(onClick = { setPlaylistVisible(!playlistVisible) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.QueueMusic, "音乐列表", tint = if (playlistVisible) glassAccent else glassMuted, modifier = Modifier.size(18.dp)) }
                            IconButton(onClick = { setLyricsVisible(!lyricsVisible) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Lyrics, "歌词秀", tint = if (lyricsVisible) glassAccent else glassMuted, modifier = Modifier.size(18.dp)) }
                            IconButton(onClick = onEqualizer, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Equalizer, "均衡器", tint = glassMuted, modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
                Text(if (isPlaying) "播放中" else "已暂停", Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 10.dp)
                    .background(glassMuted.copy(alpha = .14f), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
                    color = glassMuted, fontSize = 9.sp, maxLines = 1)
            }

        }

        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (playlistVisible) {
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .background(panelSurface, RoundedCornerShape(20.dp))
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                PanelCaption(if (activePlaylist == "本地音乐") "音乐列表" else activePlaylist.substringAfter(" · ", activePlaylist), if (remotePlaylistLoading) "正在加载" else "共 ${tracks.size} 首")
                if (query.isNotEmpty()) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().height(47.dp), singleLine = true, colors = adaptiveSearchFieldColors(), placeholder = { Text("查找歌曲、歌手或专辑", fontSize = AppTypography.secondary) })
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.width(88.dp).fillMaxHeight()) {
                        val visiblePlaylistNames = buildList {
                            var includeChildren = false
                            playlistNames.forEach { entry ->
                                if (entry.startsWith("##")) {
                                    add(entry)
                                    includeChildren = entry.removePrefix("##") in expandedPlaylistGroups
                                } else if (includeChildren) add(entry)
                            }
                        }
                        items(visiblePlaylistNames) { name ->
                            if (name.startsWith("##")) {
                                val groupName = name.removePrefix("##")
                                val expanded = groupName in expandedPlaylistGroups
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp))
                                                                                .clickable {
                                            expandedPlaylistGroups = (if (expanded) expandedPlaylistGroups - groupName else expandedPlaylistGroups + groupName).also { next ->
                                                panelPrefs.edit().putString("expanded_playlist_groups", next.sorted().joinToString("|")).apply()
                                            }
                                        }
                                        .padding(start = 5.dp, end = 3.dp, top = 8.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight, null,
                                        tint = panelMuted, modifier = Modifier.size(13.dp))
                                    Text(groupName, color = panelMuted, fontSize = AppTypography.micro, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                }
                            } else {
                                val selected = activePlaylist == name
                                val isRemote = name.startsWith("网易云 · ") || name.startsWith("哔哩哔哩 · ")
                                val count = when (name) {
                                    "本地音乐" -> localTrackCount
                                    "我喜欢的音乐" -> favoriteIds.size
                                    else -> playlistCounts[name] ?: 0
                                }
                                Column {
                                    Column(
                                        Modifier.fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { onSelectPlaylist(name); selectedIds = emptySet(); manageMode = false },
                                                onLongClick = {
                                                    onSelectPlaylist(name)
                                                    if (isRemote) { selectedIds = emptySet(); manageMode = false }
                                                    else if (name !in listOf("本地音乐", "我喜欢的音乐")) playlistMenuName = name
                                                    else { manageMode = true; selectedIds = emptySet() }
                                                }
                                            )
                                            .padding(start = 5.dp, end = 3.dp, top = 7.dp, bottom = 7.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (selected) Box(Modifier.width(3.dp).height(25.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)))
                                            Spacer(Modifier.width(if (selected) 4.dp else 7.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(if (isRemote) name.substringAfter(" · ", name) else name, color = if (selected) playlistHighlight else panelText, fontSize = AppTypography.micro, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text("$count 首", color = panelMuted, fontSize = AppTypography.micro)
                                            }
                                        }
                                        if (!isRemote) {
                                            GlassDropdownMenu(expanded = playlistMenuName == name, onDismissRequest = { playlistMenuName = null }) {
                                                DropdownMenuItem(text = { Text("重命名歌单") }, onClick = {
                                                    renamePlaylistName = name; renamePlaylistOpen = true; playlistMenuName = null
                                                })
                                                DropdownMenuItem(text = { Text("删除歌单") }, onClick = {
                                                    onDeletePlaylist(name); onSelectPlaylist("本地音乐"); playlistMenuName = null
                                                })
                                            }
                                        }
                                    }
                                    if (name == "我喜欢的音乐") {
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 36.dp).combinedClickable(
                                                onClick = { createPlaylistOpen = true },
                                                onLongClick = { createPlaylistOpen = true }
                                            ).padding(start = 5.dp, end = 3.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Spacer(Modifier.width(7.dp))
                                            Text("新建歌单", color = panelText, fontSize = AppTypography.caption, fontWeight = FontWeight.Medium, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 5.dp).background(borderTone.copy(alpha = if (darkMode) .85f else .75f)))
                    Spacer(Modifier.width(5.dp))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("#", Modifier.width(25.dp), color = panelMuted, fontSize = AppTypography.caption, fontWeight = FontWeight.SemiBold)
                            Text("歌曲信息", Modifier.weight(1f), color = panelMuted, fontSize = AppTypography.caption, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { query = if (query.isBlank()) " " else "" }, modifier = Modifier.size(25.dp)) { Icon(Icons.Default.Search, "搜索歌曲", tint = panelMuted, modifier = Modifier.size(15.dp)) }
                        }
                        LazyColumn(
                            state = playlistListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 3.dp, bottom = 96.dp)
                        ) {
                            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                                val selected = track.id == currentTrackId
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 3.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                                                                .combinedClickable(
                                            onClick = {
                                                if (manageMode) selectedIds = if (track.id in selectedIds) selectedIds - track.id else selectedIds + track.id
                                                else onPlay(track, shown)
                                            },
                                            onLongClick = {
                                                manageMode = true
                                                selectedIds = selectedIds + track.id
                                            }
                                        )
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (manageMode) {
                                        Checkbox(
                                            checked = track.id in selectedIds,
                                            onCheckedChange = { checked -> selectedIds = if (checked) selectedIds + track.id else selectedIds - track.id },
                                            modifier = Modifier.size(29.dp)
                                        )
                                    } else {
                                        Box(
                                            Modifier.width(3.dp).height(32.dp)
                                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(3.dp))
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            Modifier.size(34.dp)
                                                .background(
                                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = if (darkMode) .25f else .13f)
                                                    else Color(0xFFE8EEF3),
                                                    RoundedCornerShape(9.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                if (selected && isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                                contentDescription = null,
                                                tint = if (selected) playlistHighlight else panelMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(9.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            color = if (selected) MaterialTheme.colorScheme.primary else panelText,
                                            fontSize = AppTypography.secondary,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            listOf(track.artist.ifBlank { "未知艺术家" }, track.album.takeIf { it.isNotBlank() && it != "未知专辑" })
                                                .filterNotNull().joinToString("  ·  "),
                                            color = panelMuted,
                                            fontSize = AppTypography.micro,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onToggleFavorite(track.id) }, modifier = Modifier.size(27.dp)) {
                                        Icon(
                                            if (track.id in favoriteIds) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            "收藏",
                                            tint = if (track.id in favoriteIds) MaterialTheme.colorScheme.primary else panelMuted,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Box {
                                        IconButton(onClick = { actionTrack = track }, modifier = Modifier.size(27.dp)) {
                                            Icon(Icons.Default.MoreVert, "更多操作", tint = panelMuted, modifier = Modifier.size(15.dp))
                                        }

                                    }
                                    Text(formatClassic(track.duration), color = panelMuted, fontSize = AppTypography.micro)
                                }
                            }
                        }
                    }
                }
                if (manageMode && selectedIds.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().border(1.dp, borderTone, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selectedIds.size} 首", color = panelText, fontSize = AppTypography.caption, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            if (activePlaylist == "本地音乐") onRemoveFromLibrary(selectedIds.toList())
                            else onRemoveManyFromPlaylist(selectedIds.toList(), activePlaylist)
                            selectedIds = emptySet()
                        }) { Text(if (activePlaylist == "本地音乐") "从曲库移除" else "从歌单移除", color = panelText, fontSize = AppTypography.caption) }
                    }
                }
            }
        }

        if (actionTrack != null) {
            val selectedTrack = actionTrack!!
            GlassAlertDialog(
                modifier = Modifier.widthIn(max = 360.dp),
                onDismissRequest = { actionTrack = null },
                title = { Text("歌曲操作", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                text = {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(selectedTrack.title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (selectedTrack.source == "本地音乐") {
                            TextButton(onClick = { onEditMetadata(selectedTrack); actionTrack = null }, modifier = Modifier.fillMaxWidth()) {
                                Text("编辑歌曲标签", modifier = Modifier.fillMaxWidth())
                            }
                            TextButton(onClick = { onEditArtwork(selectedTrack); actionTrack = null }, modifier = Modifier.fillMaxWidth()) {
                                Text("更换专辑封面", modifier = Modifier.fillMaxWidth())
                            }
                        }
                        TextButton(
                            onClick = { favoritePlaylistTrack = selectedTrack; actionTrack = null },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("收藏到歌单", modifier = Modifier.fillMaxWidth())
                        }
                        TextButton(
                            onClick = { onRemoveFromPlaylist(selectedTrack.id, activePlaylist); actionTrack = null },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (activePlaylist == "本地音乐") "从本地音乐移除" else "从当前歌单移除", modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { actionTrack = null }) { Text("关闭") } }
            )
        }


        if (favoritePlaylistTrack != null) {
            val target = favoritePlaylistTrack!!
            GlassAlertDialog(
                modifier = Modifier.widthIn(max = 340.dp),
                onDismissRequest = { favoritePlaylistTrack = null },
                title = { Text("收藏到歌单") },
                text = {
                    Column(Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(target.title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = {
                            if (target.id !in favoriteIds) onToggleFavorite(target.id)
                            favoritePlaylistTrack = null
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("我喜欢的音乐", modifier = Modifier.fillMaxWidth())
                        }
                        localPlaylistNames.sorted().forEach { name ->
                            TextButton(onClick = { onAddToPlaylist(target.id, name); favoritePlaylistTrack = null }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(name, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (localPlaylistNames.isEmpty()) {
                            Text("还没有自建歌单，请先在播放列表中新建歌单。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.secondary)
                        }
                        if (onlinePlaylists.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("在线歌单", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.body, fontWeight = FontWeight.SemiBold)
                            onlinePlaylists.forEach { playlist ->
                                val canAdd = playlist.source == OnlineMusicRepository.PROVIDER_NETEASE && target.source == OnlineMusicRepository.PROVIDER_NETEASE && !target.sourceId.isNullOrBlank()
                                TextButton(enabled = canAdd, onClick = { onAddToOnlinePlaylist(target, playlist); favoritePlaylistTrack = null }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                        Text(playlist.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(if (canAdd) "网易云音乐 · " + playlist.trackCount + " 首" else "仅支持同平台网易云歌曲添加", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text("登录网易云音乐后，这里会显示你的在线歌单。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.secondary)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { favoritePlaylistTrack = null }) { Text("取消") } }
            )
        }

        if (createPlaylistOpen) {
            GlassAlertDialog(
                onDismissRequest = { createPlaylistOpen = false },
                title = { Text("新建歌单") },
                text = { OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, singleLine = true, label = { Text("歌单名称") }) },
                confirmButton = { TextButton(onClick = { onCreatePlaylist(newPlaylistName); newPlaylistName = ""; createPlaylistOpen = false }) { Text("创建") } },
                dismissButton = { TextButton(onClick = { createPlaylistOpen = false }) { Text("取消") } }
            )
        }
        if (renamePlaylistOpen) {
            GlassAlertDialog(
                onDismissRequest = { renamePlaylistOpen = false },
                title = { Text("重命名歌单") },
                text = { OutlinedTextField(value = renamePlaylistName, onValueChange = { renamePlaylistName = it }, singleLine = true, label = { Text("新名称") }) },
                confirmButton = { TextButton(onClick = { onRenamePlaylist(activePlaylist, renamePlaylistName); renamePlaylistOpen = false }) { Text("保存") } },
                dismissButton = { TextButton(onClick = { renamePlaylistOpen = false }) { Text("取消") } }
            )
        }
        if (lyricsVisible) {
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .background(panelSurface, RoundedCornerShape(18.dp))
                    .padding(horizontal = 7.dp, vertical = 6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        PanelCaption("歌词秀", if (activeLyricIndex < 0) "自动匹配中" else "${activeLyricIndex + 1} / ${lyricLines.size}")
                    }
                    IconButton(onClick = onFullScreenLyrics, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "全屏歌词", tint = panelMuted, modifier = Modifier.size(19.dp))
                    }
                }
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .background(panelInnerSurface, RoundedCornerShape(14.dp))
                        .clickable { onLyrics() }.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (lyricLines.isEmpty()) {
                        Text("正在自动匹配歌词…", modifier = Modifier.align(Alignment.Center), color = artworkAccent, fontSize = AppTypography.body)
                    } else {
                        LazyColumn(
                            state = lyricListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 5.dp, bottom = 96.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            itemsIndexed(lyricLines) { index, line ->
                                val active = index == activeLyricIndex
                                Text(
                                    text = line,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = (lyricLineSpacingDp / 2).dp),
                                    color = if (active) lyricGlassActive else lyricGlassInactive,
                                    fontSize = if (active) lyricFontSizeSp.sp else (lyricFontSizeSp - 4).coerceAtLeast(10).sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
private fun WindowToggle(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    Text(
        label,
        Modifier.padding(horizontal = 3.dp).height(30.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .14f)
                else MaterialTheme.colorScheme.surface.copy(alpha = .72f),
                shape
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .8f), shape)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = AppTypography.micro,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}


private fun extractArtworkAccent(bitmap: Bitmap): Color {
    val stepX = (bitmap.width / 36).coerceAtLeast(1)
    val stepY = (bitmap.height / 36).coerceAtLeast(1)
    var red = 0.0; var green = 0.0; var blue = 0.0; var total = 0.0
    for (y in 0 until bitmap.height step stepY) for (x in 0 until bitmap.width step stepX) {
        val pixel = bitmap.getPixel(x, y)
        val r = android.graphics.Color.red(pixel) / 255.0
        val g = android.graphics.Color.green(pixel) / 255.0
        val b = android.graphics.Color.blue(pixel) / 255.0
        val maximum = maxOf(r, g, b); val minimum = minOf(r, g, b)
        val saturation = if (maximum <= 0.001) 0.0 else (maximum - minimum) / maximum
        val brightnessWeight = (1.0 - kotlin.math.abs(maximum - 0.58) * 0.8).coerceIn(0.18, 1.0)
        val weight = (0.18 + saturation * 1.35) * brightnessWeight
        red += r * weight; green += g * weight; blue += b * weight; total += weight
    }
    if (total <= 0.0) return Color(0xFFE87518)
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((red / total * 255).toInt().coerceIn(0,255),
        (green / total * 255).toInt().coerceIn(0,255), (blue / total * 255).toInt().coerceIn(0,255), hsv)
    hsv[1] = hsv[1].coerceIn(0.42f, 0.82f)
    hsv[2] = hsv[2].coerceIn(0.58f, 0.88f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
private fun PanelCaption(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().height(28.dp)
        .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = AppTypography.body, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = AppTypography.micro)
    }
}

@Composable
private fun ClassicButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    large: Boolean = false,
    active: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val size = when {
        compact -> 32.dp
        large -> 50.dp
        else -> 46.dp
    }
    val buttonModifier = if (large) {
        Modifier.size(size)
    } else {
        Modifier.size(size)
            .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = .18f) else MaterialTheme.colorScheme.surface, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    }
    Box(
        modifier = buttonModifier.clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(when { compact -> 15.dp; large -> 28.dp; else -> 22.dp }))
    }
}

private fun formatClassic(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%02d:%02d".format(seconds / 60L, seconds % 60L)
}