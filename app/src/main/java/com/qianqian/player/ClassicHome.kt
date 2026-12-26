package com.qianqian.player

import android.graphics.Bitmap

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
    val pulse by anim.animateFloat(.7f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "pulse")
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
    val shellBrush = if (darkMode) listOf(Color(0xFF111318), Color(0xFF171A20), Color(0xFF111318)) else listOf(Color.White, Color(0xFFFCFCFD), Color.White)
    val topBarBrush = listOf(appColors.primary.copy(alpha = if (darkMode) .28f else .14f), appColors.surface.copy(alpha = .92f), appColors.surface.copy(alpha = .84f))
    val panelBrush = listOf(appColors.surface.copy(alpha = .78f), appColors.surface.copy(alpha = .68f), appColors.surface.copy(alpha = .78f))
    val playlistTextSurface = glassPalette().contentSurface
    val panelText = contrastSafeForeground(
        if (darkMode) Color(0xFFF3F6FA) else glassPalette().textPrimary,
        playlistTextSurface, Color(0xFF202832), 4.5f
    )
    val panelMuted = contrastSafeForeground(
        if (darkMode) Color(0xFFCBD4DE) else glassPalette().textSecondary,
        playlistTextSurface, Color(0xFF465565), 3.0f
    )
    val glassText = glassPalette().textPrimary
    val glassMuted = glassPalette().textSecondary
    val glassAccent = glassPalette().accentText(appColors.primary)
    val playlistHighlight = appColors.primary
    val borderTone = appColors.outlineVariant
    val lyricGlassInactive = glassPalette().textSecondary
    val lyricGlassActive = glassPalette().accentText(MaterialTheme.colorScheme.primary)
    val displaySurface = appColors.surfaceVariant
    // Measure against the real space granted by the parent, not screenConfiguration:
    // the latter can include space unavailable to this page (system bars, split-screen,
    // navigation mode). The player card + top inset + panel gap together use 20%.
    // Keep the root Column bounded so its weighted playlist/lyrics panels share the rest.
    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
            .background(Brush.verticalGradient(if (hasCustomBackground) listOf(Color.Transparent, Color.Transparent, Color.Transparent) else shellBrush))
    ) {
        val compactWindow = maxWidth < 420.dp || maxHeight < 560.dp
        val availableWindowWidth = maxWidth
        val availableWindowHeight = maxHeight
        val headerGap = if (compactWindow) 5.dp else 9.dp
        // Give the player card a little more visual weight while keeping the
        // playlist/lyrics panels in the remaining weighted space below it.
        // The brand strip remains included in the overall player-area budget.
        val brandHeaderHeight = 30.dp
        val playerHeaderHeight = (maxHeight * (if (compactWindow) 0.40f else 0.32f) - 6.dp - headerGap - brandHeaderHeight).coerceAtLeast(36.dp)
        val playerContentScale = if (compactWindow) minOf(1f, availableWindowWidth.value / 390f, availableWindowHeight.value / 620f).coerceIn(0.72f, 1f) else 1f
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (compactWindow) 6.dp else 10.dp, vertical = if (compactWindow) 3.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(headerGap)
        ) {

            Row(
                Modifier.fillMaxWidth().height(brandHeaderHeight)
                    .softLightGlass(RoundedCornerShape(12.dp), elevation = 8.dp)
                    .padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Headphones, contentDescription = "千千静听经典耳机图标",
                    tint = glassPalette().icon, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("千千静听", color = glassPalette().textPrimary, fontSize = AppTypography.cardTitle * playerContentScale, fontWeight = FontWeight.Bold)
            }
        


            // The default player adapts its composition to the actual header budget.
            // In landscape the compact-height header can be ~23dp; three fixed rows cannot fit.
            Box(
                Modifier.fillMaxWidth().height(playerHeaderHeight).clipToBounds()
                    .softLightGlass(RoundedCornerShape(14.dp), elevation = 7.dp)
            ) {
                if (playerHeaderHeight <= 130.dp) {
                    Row(
                        Modifier.fillMaxSize().padding(start = 5.dp, end = 5.dp, top = 1.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                            if (currentArtwork != null) {
                                Image(bitmap = currentArtwork.asImageBitmap(), contentDescription = "当前歌曲专辑封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            } else {
                                Icon(Icons.Default.Album, null, tint = glassAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(
                            listOf(currentTitle.ifBlank { "千千静听" }, currentArtist.ifBlank { "未知艺术家" }).joinToString(" · "),
                            color = glassText, fontSize = AppTypography.micro, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        @Composable
                        fun CompactControl(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = glassText, action: () -> Unit) {
                            Box(Modifier.size(15.dp).clickable(onClick = action), contentAlignment = Alignment.Center) {
                                Icon(icon, label, tint = tint, modifier = Modifier.size(10.dp))
                            }
                        }
                        CompactControl(if (shuffleEnabled) Icons.Default.ShuffleOn else Icons.Default.Repeat, "随机/循环模式",
                            if (shuffleEnabled || repeatMode != 0) glassAccent else glassText) {
                            if (shuffleEnabled) { onShuffle(); onRepeat() }
                            else if (repeatMode != 0) onRepeat() else onShuffle()
                        }
                        CompactControl(Icons.Default.SkipPrevious, "上一首") { onControl("prev") }
                        CompactControl(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停") { onControl("play") }
                        CompactControl(Icons.Default.SkipNext, "下一首") { onControl("next") }
                        CompactControl(Icons.Default.Download, "下载当前在线歌曲") { onDownload() }
                        CompactControl(Icons.Default.QueueMusic, "列表", if (playlistVisible) glassAccent else glassText) { setPlaylistVisible(!playlistVisible) }
                        CompactControl(Icons.Default.Lyrics, "歌词", if (lyricsVisible) glassAccent else glassText) { setLyricsVisible(!lyricsVisible) }
                        CompactControl(Icons.Default.Equalizer, "均衡器") { onEqualizer() }
                    }
                    // A thin seek-progress indicator remains visible without consuming a row.
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(
                        if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    ).height(2.dp).background(glassAccent))
                } else {
                    // The card owns the larger height budget; its typography, artwork,
                    // spectrum, seek row and transport controls keep their original dp/sp sizes.
                    // Extra card space is distributed around the fixed-size content instead
                    // of scaling every control up with the container.
                    val contentScale = playerContentScale
                    Column(
                        Modifier.fillMaxSize().padding(start = 8.dp * playerContentScale, end = 8.dp * playerContentScale, top = 12.dp * playerContentScale, bottom = 8.dp * playerContentScale),
                        verticalArrangement = Arrangement.spacedBy(6.dp * playerContentScale, Alignment.Top)
                    ) {
                        val artworkSize = (when { availableWindowHeight < 380.dp -> 64.dp; availableWindowHeight < 480.dp -> 88.dp; availableWindowWidth < 360.dp -> 92.dp; else -> 108.dp }) * contentScale
                        // Keep the spectrum compact on phone widths so the artwork and
                        // song metadata retain enough horizontal room to breathe.
                        val visualizerWidth = (when { availableWindowWidth < 360.dp -> 104.dp; availableWindowWidth < 420.dp -> 126.dp; else -> 176.dp }) * contentScale
                        Row(
                            Modifier.fillMaxWidth().height(artworkSize),
                            horizontalArrangement = Arrangement.spacedBy((if (compactWindow) 8.dp else 12.dp) * contentScale),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(artworkSize).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                if (currentArtwork != null) {
                                    Image(bitmap = currentArtwork.asImageBitmap(), contentDescription = "当前歌曲专辑封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Box(Modifier.fillMaxSize().background(displaySurface), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Album, null, tint = glassAccent, modifier = Modifier.size(artworkSize * 0.62f))
                                    }
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                Text(if (currentTitle.isBlank()) "千千静听" else currentTitle, color = glassText, fontSize = AppTypography.cardTitle * contentScale, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(currentArtist.ifBlank { "未知艺术家" }, color = glassMuted, fontSize = AppTypography.caption * contentScale, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                Modifier.width(visualizerWidth).height(artworkSize)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(displaySurface.copy(alpha = .18f))
                                    .clickable {
                                        visualizerMode = when (visualizerMode) {
                                            "spectrum" -> "scope"
                                            "scope" -> "dream"
                                            else -> "spectrum"
                                        }
                                        playerPreferences.edit().putString("visualizer_mode", visualizerMode).apply()
                                    }
                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                            ) {
                                val isScope = visualizerMode == "scope"
                                val values = when (visualizerMode) {
                                    "scope" -> if (waveform.isEmpty()) List(48) { .08f } else
                                        List(48) { index -> kotlin.math.abs(waveform[(index * waveform.size / 48).coerceIn(0, waveform.lastIndex)]) }
                                    "dream" -> if (spectrum.isEmpty()) List(48) { i -> .12f + ((i * 17 + 9) % 50) / 100f } else
                                        List(48) { i -> (spectrum[i % spectrum.size] * (0.72f + (i % 5) * 0.07f)).coerceIn(0f, 1f) }
                                    else -> if (spectrum.isEmpty()) List(48) { i -> .10f + ((i * 29 + 13) % 48) / 100f } else
                                        List(48) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                                }
                                Row(
                                    Modifier.fillMaxSize(),
                                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                                    verticalAlignment = if (isScope) Alignment.CenterVertically else Alignment.Bottom
                                ) {
                                    values.forEachIndexed { index, raw ->
                                        val height = if (isScope) (raw * if (isPlaying) pulse else .45f).coerceIn(.04f, .92f)
                                            else (raw * if (isPlaying) pulse else .48f).coerceIn(.04f, .96f)
                                        val colors = when (visualizerMode) {
                                            "scope" -> listOf(Color(0xAA6FD6D1), Color(0xAA3E9FAE))
                                            "dream" -> listOf(Color(0xBCEB9C45), Color(0xBCEB5E73), Color(0xBC8666D8))
                                            else -> listOf(appColors.primary.copy(alpha = .92f), appColors.secondary.copy(alpha = .72f))
                                        }
                                        Box(
                                            Modifier.weight(1f).fillMaxHeight(height)
                                                .background(Brush.verticalGradient(colors), RoundedCornerShape(2.dp))
                                        )
                                    }
                                }
                                Text(
                                    when (visualizerMode) { "scope" -> "SCOPE"; "dream" -> "DREAM"; else -> "SPECTRUM" },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp),
                                    color = glassMuted.copy(alpha = .72f),
                                    fontSize = AppTypography.micro
                                )
                            }
                        }
                        // Anchor the seek bar and transport controls toward the lower
                        // edge of the card instead of vertically centering all three rows.
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.fillMaxWidth().height(22.dp * contentScale),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                formatClassic(position),
                                color = glassMuted,
                                fontSize = AppTypography.micro * contentScale,
                                modifier = Modifier.width(36.dp * contentScale),
                                maxLines = 1,
                                softWrap = false
                            )
                            val seekProgress = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                            // Reserve space for both time labels before measuring the seek track; keep them readable on phones.
                            // A minimum width prevents the slider from collapsing under controls
                            // on narrow devices or split-screen layouts.
                            Box(
                                Modifier.weight(1f).widthIn(min = 72.dp)
                                    .height(20.dp * contentScale)
                                    .pointerInput(duration) {
                                        detectTapGestures { point ->
                                            if (duration > 0L && size.width > 0) {
                                                onSeek(((point.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                                            }
                                        }
                                    }
                                    .pointerInput(duration) {
                                        detectDragGestures { change, _ ->
                                            if (duration > 0L && size.width > 0) {
                                                onSeek(((change.position.x / size.width).coerceIn(0f, 1f) * duration).toLong())
                                            }
                                            change.consume()
                                        }
                                    },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(3.dp)).background(borderTone.copy(alpha = .45f)))
                                Box(Modifier.fillMaxWidth(seekProgress).height(3.dp).clip(RoundedCornerShape(3.dp)).background(glassAccent))
                            }
                            Text(
                                formatClassic(duration),
                                color = glassMuted,
                                fontSize = AppTypography.micro * contentScale,
                                modifier = Modifier.width(36.dp * contentScale),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Spacer(Modifier.height(5.dp * contentScale))
                        Row(
                            Modifier.fillMaxWidth().height(38.dp * contentScale),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.weight(1f).fillMaxHeight().clickable {
                                if (shuffleEnabled) { onShuffle(); onRepeat() }
                                else if (repeatMode != 0) onRepeat() else onShuffle()
                            }, contentAlignment = Alignment.Center) {
                                Icon(when { shuffleEnabled -> Icons.Default.ShuffleOn; repeatMode == 1 -> Icons.Default.RepeatOne; else -> Icons.Default.Repeat }, "随机/循环模式", tint = if (shuffleEnabled || repeatMode != 0) glassAccent else glassText, modifier = Modifier.size(15.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { onControl("prev") }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.SkipPrevious, "上一首", tint = glassText, modifier = Modifier.size(17.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { onControl("play") }, contentAlignment = Alignment.Center) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = glassText, modifier = Modifier.size(20.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { onControl("next") }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.SkipNext, "下一首", tint = glassText, modifier = Modifier.size(17.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { onDownload() }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Download, "下载当前在线歌曲", tint = glassText, modifier = Modifier.size(15.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { setPlaylistVisible(!playlistVisible) }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.QueueMusic, "列表", tint = if (playlistVisible) glassAccent else glassText, modifier = Modifier.size(15.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { setLyricsVisible(!lyricsVisible) }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Lyrics, "歌词", tint = if (lyricsVisible) glassAccent else glassText, modifier = Modifier.size(15.dp * contentScale))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { onEqualizer() }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Equalizer, "均衡器", tint = glassText, modifier = Modifier.size(15.dp * contentScale))
                            }
                        }
                    }
                }
                Text(
                    if (isPlaying) "播放中" else "已停止",
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 5.dp * playerContentScale, end = 9.dp * playerContentScale)
                        .background(glassMuted.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp * playerContentScale, vertical = 2.dp * playerContentScale),
                    color = glassMuted,
                    fontSize = AppTypography.micro * playerContentScale,
                    maxLines = 1
                )
            }
        
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (playlistVisible) {
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .softLightGlass(RoundedCornerShape(20.dp), elevation = 6.dp)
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
                    .softLightGlass(RoundedCornerShape(18.dp), elevation = 6.dp)
                    .padding(horizontal = 7.dp, vertical = 6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        PanelCaption("歌词秀", if (activeLyricIndex < 0) "自动匹配中" else "${activeLyricIndex + 1} / ${lyricLines.size}")
                    }
                    IconButton(onClick = onFullScreenLyrics, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "全屏歌词", tint = glassPalette().icon, modifier = Modifier.size(19.dp))
                    }
                }
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .background(glassPalette().contentSurface, RoundedCornerShape(14.dp))
                        .clickable { onLyrics() }.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (lyricLines.isEmpty()) {
                        Text("正在自动匹配歌词…", modifier = Modifier.align(Alignment.Center), color = glassPalette().accentText(MaterialTheme.colorScheme.primary), fontSize = AppTypography.body)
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

@Composable
private fun PanelCaption(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().height(28.dp)
        .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = glassPalette().textPrimary, fontSize = AppTypography.body, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(detail, color = glassPalette().textSecondary, fontSize = AppTypography.micro)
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
