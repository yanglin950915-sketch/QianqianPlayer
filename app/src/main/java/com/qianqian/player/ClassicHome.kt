package com.qianqian.player

import android.graphics.Bitmap

import androidx.compose.animation.core.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SkinEdge = Color(0xFFE2B88D)
private val SkinBlue = Color(0xFFE87518)
private val ScreenBlack = Color(0xFF1B120B)
private val ScreenText = Color(0xFF4A2C19)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClassicHomeScreen(
    modifier: Modifier = Modifier,
    darkMode: Boolean = false,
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
    onQueue: () -> Unit,
    onEqualizer: () -> Unit,
    onSettings: () -> Unit,
    onLyricsAdjust: () -> Unit,
    onSkins: () -> Unit,
    activePlaylist: String,
    remotePlaylistLoading: Boolean = false,
    playlistNames: List<String>,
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
    activeSkin: SkinPackageInfo? = null,
    audioEffects: AudioEffects? = null,
    onEqualizerBandsChanged: () -> Unit = {},
    onBassVirtualizerChanged: (Int, Int) -> Unit = { _, _ -> }
) {
    var playlistVisible by remember { mutableStateOf(true) }
    var lyricsVisible by remember { mutableStateOf(true) }
    var miniWindowOpen by remember { mutableStateOf(false) }
    var lyricSkinWindowOpen by remember { mutableStateOf(false) }
    var playlistSkinWindowOpen by remember { mutableStateOf(false) }
    var equalizerSkinWindowOpen by remember { mutableStateOf(false) }
    var equalizerRefresh by remember { mutableIntStateOf(0) }
    var eqPresetMenuExpanded by remember { mutableStateOf(false) }
    var eqPresetIndex by remember { mutableIntStateOf(-1) }
    var bassBoostLevel by remember { mutableFloatStateOf(350f) }
    var surroundLevel by remember { mutableFloatStateOf(250f) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    var query by remember { mutableStateOf("") }
    var createPlaylistOpen by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var renamePlaylistOpen by remember { mutableStateOf(false) }
    var renamePlaylistName by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var manageMode by remember { mutableStateOf(false) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    var playlistMenuName by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = manageMode) {
        manageMode = false
        selectedIds = emptySet()
    }
    val shown = remember(tracks, query) {
        tracks.filter { track ->
            query.isBlank() || track.title.contains(query, true) || track.artist.contains(query, true) || track.album.contains(query, true)
        }
    }
    val lyricListState = rememberLazyListState()
    LaunchedEffect(activeLyricIndex, lyricsVisible, playlistVisible) {
        if (activeLyricIndex >= 0 && activeLyricIndex < lyricLines.size) {
            lyricListState.animateScrollToItem(activeLyricIndex)
        }
    }
    val anim = rememberInfiniteTransition(label = "tt-spectrum")
    val pulse by anim.animateFloat(.7f, 1f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "pulse")
    val shellBrush = if (darkMode) listOf(Color(0xFF15100C), Color(0xFF19130E), Color(0xFF15100C)) else listOf(Color(0xFFFFF8F0), Color(0xFFFFFBF6), Color(0xFFFFF8F0))
    val topBarBrush = if (darkMode) listOf(Color(0xFF3A2415), Color(0xFF2A1B10), Color(0xFF21160E)) else listOf(Color(0xFFFFFCF7), Color(0xFFFFF5EA), Color(0xFFF5E4D1))
    val panelBrush = if (darkMode) listOf(Color(0xFF211810), Color(0xFF1E160F), Color(0xFF211810)) else listOf(Color(0xFFFFFCF8), Color(0xFFFFFAF4), Color(0xFFFFFCF8))
    val panelSurface = if (darkMode) Color(0xFF1B140E) else Color(0xFFFFFBF6)
    val panelText = if (darkMode) Color(0xFFF6E9DC) else Color(0xFF392719)
    val panelMuted = if (darkMode) Color(0xFFC7B5A4) else Color(0xFF806B58)
    val sidebarSurface = if (darkMode) Color(0xFF281B12) else Color(0xFFF4E3D0)
    val rowHeaderSurface = if (darkMode) Color(0xFF3A281A) else Color(0xFFF1DDC8)
    val rowSurfaceA = if (darkMode) Color(0xFF1B130D) else Color(0xFFFFFEFB)
    val rowSurfaceB = if (darkMode) Color(0xFF211810) else Color(0xFFF8EBDD)
    val selectedSurface = if (darkMode) Color(0xFF5B3218) else Color(0xFFFFE1C2)
    val borderTone = if (darkMode) Color(0xFF65442C) else Color(0xFFD8B99B)
    val lyricInactive = if (darkMode) Color(0xFFBDA58E) else Color(0xFF8F725B)

    val displaySurface = if (darkMode) Color(0xFF17110C) else Color(0xFFFFF1E2)
    Column(
        modifier.fillMaxSize()
            .background(Brush.verticalGradient(shellBrush))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        if (activeSkin != null) {
            V7SkinWindowPreview(
                skin = activeSkin,
                windowName = "player_window",
                modifier = Modifier.fillMaxWidth(),
                position = position,
                duration = duration,
                onControl = { action -> if (action == "mini") miniWindowOpen = true else onControl(action) },
                onSeek = onSeek,
                onLyrics = {
                    if (activeSkin?.windowNames?.any { it.equals("lyric_window", true) } == true) lyricSkinWindowOpen = true
                    else onLyrics()
                },
                onQueue = {
                    if (activeSkin?.windowNames?.any { it.equals("playlist_window", true) } == true) playlistSkinWindowOpen = true
                    else onQueue()
                },
                onEqualizer = {
                    if (activeSkin?.windowNames?.any { it.equals("equalizer_window", true) } == true) equalizerSkinWindowOpen = true
                    else onEqualizer()
                },
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                onSettings = onSettings,
                onDownload = onDownload,
                textValues = mapOf(
                    "title" to currentTitle,
                    "song_title" to currentTitle,
                    "artist" to currentArtist,
                    "song_artist" to currentArtist,
                    "time" to formatClassic(position),
                    "position" to formatClassic(position),
                    "duration" to formatClassic(duration),
                    "status" to if (isPlaying) "Playing" else "Stopped",
                    "is_playing" to isPlaying.toString(),
                    "shuffle_enabled" to shuffleEnabled.toString(),
                    "repeat_mode" to repeatMode.toString()
                )
            )
        }
        if (activeSkin == null) {
        Row(
            Modifier.fillMaxWidth().height(30.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Headphones, contentDescription = "千千静听经典耳机图标", tint = SkinBlue, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(5.dp))
            Text("千千静听·复刻版", color = panelText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            Modifier.weight(1.12f).fillMaxWidth()
                .shadow(5.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = .08f), spotColor = Color.Black.copy(alpha = .08f))
                .clip(RoundedCornerShape(20.dp))
                .background(panelSurface.copy(alpha = if (darkMode) .94f else .98f))
                .border(1.dp, borderTone.copy(alpha = .72f), RoundedCornerShape(20.dp))
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Text(if (isPlaying) "正在播放" else "已停止", color = panelMuted.copy(alpha = .72f), fontSize = 9.sp)
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(96.dp).fillMaxHeight(.88f).clip(RoundedCornerShape(19.dp)), contentAlignment = Alignment.Center) {
                    if (currentArtwork != null) {
                        Image(bitmap = currentArtwork.asImageBitmap(), contentDescription = "当前歌曲专辑封面", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Box(Modifier.fillMaxSize().background(displaySurface), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Album, null, tint = SkinBlue, modifier = Modifier.size(42.dp))
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    Text(if (currentTitle.isBlank()) "千千静听" else currentTitle, color = panelText, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(currentArtist.ifBlank { "未知艺术家" }, color = panelMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(.82f).height(36.dp).clip(RoundedCornerShape(8.dp)).background(displaySurface.copy(alpha = .18f)).padding(horizontal = 4.dp, vertical = 3.dp)) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                            val values = if (spectrum.isEmpty()) List(28) { i -> .10f + ((i * 29 + 13) % 48) / 100f } else List(28) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                            values.forEach { raw ->
                                Box(Modifier.weight(1f).fillMaxHeight((raw * if (isPlaying) pulse else .38f).coerceIn(.04f, .78f))
                                    .background(Brush.verticalGradient(if (darkMode) listOf(Color(0x99FFFFC0), Color(0x99E87518)) else listOf(Color(0x99FFC078), Color(0x99E87518)))))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(25.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formatClassic(position), color = panelMuted, fontSize = 10.sp, modifier = Modifier.width(40.dp))
                Slider(value = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { if (duration > 0L) onSeek((it * duration).toLong()) }, enabled = duration > 0L,
                    modifier = Modifier.weight(1f).height(18.dp),
                    colors = SliderDefaults.colors(thumbColor = SkinBlue, activeTrackColor = SkinBlue, inactiveTrackColor = borderTone.copy(alpha = .45f)))
                Text(formatClassic(duration), color = panelMuted, fontSize = 10.sp, modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        if (shuffleEnabled) {
                            onShuffle()
                            onRepeat()
                        } else if (repeatMode != 0) {
                            onRepeat()
                        } else {
                            onShuffle()
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    Icon(
                        when {
                            shuffleEnabled -> Icons.Default.ShuffleOn
                            repeatMode == 1 -> Icons.Default.RepeatOne
                            else -> Icons.Default.Repeat
                        },
                        "随机/循环模式",
                        tint = if (shuffleEnabled || repeatMode != 0) SkinBlue else panelText,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(onClick = { onControl("prev") }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Default.SkipPrevious, "上一首", tint = panelText, modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = { onControl("play") }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = panelText, modifier = Modifier.size(35.dp))
                }
                IconButton(onClick = { onControl("next") }, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Default.SkipNext, "下一首", tint = panelText, modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onDownload, modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Icon(Icons.Default.Download, "下载当前在线歌曲", tint = panelText, modifier = Modifier.size(21.dp))
                }
            }
            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                WindowToggle("列表", playlistVisible) { playlistVisible = !playlistVisible }
                WindowToggle("歌词", lyricsVisible) { lyricsVisible = !lyricsVisible }
                WindowToggle("均衡器") {
                    if (activeSkin?.windowNames?.any { it.equals("equalizer_window", true) } == true) equalizerSkinWindowOpen = true
                    else onEqualizer()
                }
                if (activeSkin?.windowNames?.any { it.equals("mini_window", true) } == true) {
                    WindowToggle("迷你") { miniWindowOpen = true }
                }
            }
        }
        }

        if (playlistVisible) {
            Column(
                Modifier.weight(if (lyricsVisible) .95f else 1.5f).fillMaxWidth()
                    .shadow(5.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black.copy(alpha = .07f), spotColor = Color.Black.copy(alpha = .07f))
                    .clip(RoundedCornerShape(20.dp))
                    .background(panelSurface.copy(alpha = if (darkMode) .96f else .98f), RoundedCornerShape(20.dp))
                    .border(1.dp, borderTone.copy(alpha = if (darkMode) .82f else .72f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                PanelCaption(if (activePlaylist == "本地音乐") "音乐列表" else activePlaylist, if (remotePlaylistLoading) "正在加载" else "共 ${tracks.size} 首")
                if (query.isNotEmpty()) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().height(47.dp), singleLine = true, placeholder = { Text("查找歌曲、歌手或专辑", fontSize = 11.sp) })
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.width(68.dp).fillMaxHeight()) {
                        items(playlistNames) { name ->
                            if (name.startsWith("##")) {
                                Text(
                                    name.removePrefix("##"),
                                    color = panelMuted,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.fillMaxWidth().padding(start = 7.dp, top = 10.dp, bottom = 4.dp)
                                )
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
                                            if (selected) Box(Modifier.width(3.dp).height(25.dp).background(SkinBlue, RoundedCornerShape(3.dp)))
                                            Spacer(Modifier.width(if (selected) 4.dp else 7.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(name, color = if (selected) SkinBlue else panelText, fontSize = 9.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text("$count 首", color = panelMuted, fontSize = 8.sp)
                                            }
                                        }
                                        if (!isRemote) {
                                            DropdownMenu(expanded = playlistMenuName == name, onDismissRequest = { playlistMenuName = null }) {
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
                                            Text("新建歌单", color = panelText, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
                            Text("#", Modifier.width(25.dp), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("歌曲信息", Modifier.weight(1f), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { query = if (query.isBlank()) " " else "" }, modifier = Modifier.size(25.dp)) { Icon(Icons.Default.Search, "搜索歌曲", tint = panelMuted, modifier = Modifier.size(15.dp)) }
                        }
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 3.dp, bottom = 96.dp)
                        ) {
                            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                                val selected = track.id == currentTrackId
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 3.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) selectedSurface.copy(alpha = if (darkMode) .22f else .34f) else Color.Transparent)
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
                                                .background(if (selected) SkinBlue else Color.Transparent, RoundedCornerShape(3.dp))
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            Modifier.size(34.dp)
                                                .background(
                                                    if (selected) SkinBlue.copy(alpha = if (darkMode) .25f else .13f)
                                                    else if (darkMode) Color(0xFF4A2C19) else Color(0xFFF6E8DA),
                                                    RoundedCornerShape(9.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                if (selected && isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                                contentDescription = null,
                                                tint = if (selected) SkinBlue else panelMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(9.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            track.title,
                                            color = if (selected) SkinBlue else panelText,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            listOf(track.artist.ifBlank { "未知艺术家" }, track.album.takeIf { it.isNotBlank() && it != "未知专辑" })
                                                .filterNotNull().joinToString("  ·  "),
                                            color = panelMuted,
                                            fontSize = 9.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onToggleFavorite(track.id) }, modifier = Modifier.size(27.dp)) {
                                        Icon(
                                            if (track.id in favoriteIds) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            "收藏",
                                            tint = if (track.id in favoriteIds) SkinBlue else panelMuted,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Box {
                                        IconButton(onClick = { actionTrack = track }, modifier = Modifier.size(27.dp)) {
                                            Icon(Icons.Default.MoreVert, "更多操作", tint = panelMuted, modifier = Modifier.size(15.dp))
                                        }
                                        DropdownMenu(expanded = actionTrack?.id == track.id, onDismissRequest = { actionTrack = null }) {
                                            playlistNames.filter { it !in listOf("本地音乐", "我喜欢的音乐") }.forEach { name ->
                                                DropdownMenuItem(text = { Text("添加到：$name") }, onClick = { onAddToPlaylist(track.id, name); actionTrack = null })
                                            }
                                            DropdownMenuItem(text = { Text(if (activePlaylist == "本地音乐") "从本地音乐移除" else "从当前歌单移除") }, onClick = {
                                                onRemoveFromPlaylist(track.id, activePlaylist); actionTrack = null
                                            })
                                        }
                                    }
                                    Text(formatClassic(track.duration), color = panelMuted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // The hidden playlist yields its share to the visible lyrics panel.
            Spacer(Modifier.height(0.dp).fillMaxWidth())
        }

        if (createPlaylistOpen) {
            AlertDialog(
                onDismissRequest = { createPlaylistOpen = false },
                title = { Text("新建歌单") },
                text = { OutlinedTextField(value = newPlaylistName, onValueChange = { newPlaylistName = it }, singleLine = true, label = { Text("歌单名称") }) },
                confirmButton = { TextButton(onClick = { onCreatePlaylist(newPlaylistName); newPlaylistName = ""; createPlaylistOpen = false }) { Text("创建") } },
                dismissButton = { TextButton(onClick = { createPlaylistOpen = false }) { Text("取消") } }
            )
        }
        if (renamePlaylistOpen) {
            AlertDialog(
                onDismissRequest = { renamePlaylistOpen = false },
                title = { Text("重命名歌单") },
                text = { OutlinedTextField(value = renamePlaylistName, onValueChange = { renamePlaylistName = it }, singleLine = true, label = { Text("新名称") }) },
                confirmButton = { TextButton(onClick = { onRenamePlaylist(activePlaylist, renamePlaylistName); renamePlaylistOpen = false }) { Text("保存") } },
                dismissButton = { TextButton(onClick = { renamePlaylistOpen = false }) { Text("取消") } }
            )
        }
        if (manageMode && selectedIds.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().border(1.dp, borderTone, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("已选 ${selectedIds.size} 首", color = panelText, fontSize = 10.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (activePlaylist == "本地音乐") onRemoveFromLibrary(selectedIds.toList())
                    else onRemoveManyFromPlaylist(selectedIds.toList(), activePlaylist)
                    selectedIds = emptySet()
                }) { Text(if (activePlaylist == "本地音乐") "从曲库移除" else "从歌单移除", color = panelText, fontSize = 10.sp) }
            }
        }

        if (lyricsVisible) {
            Column(
                Modifier.weight(if (playlistVisible) .55f else 1.5f).fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(panelSurface.copy(alpha = if (darkMode) .96f else .98f), RoundedCornerShape(18.dp))
                    .border(1.4.dp, borderTone.copy(alpha = if (darkMode) .95f else .9f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 7.dp, vertical = 6.dp)
            ) {
                PanelCaption("歌词秀", if (activeLyricIndex < 0) "自动匹配中" else "${activeLyricIndex + 1} / ${lyricLines.size}")
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .background(displaySurface.copy(alpha = .28f), RoundedCornerShape(14.dp))
                        .clickable { onLyrics() }.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (lyricLines.isEmpty()) {
                        Text("正在自动匹配歌词…", modifier = Modifier.align(Alignment.Center), color = SkinBlue, fontSize = 12.sp)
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
                                    color = if (active) SkinBlue else lyricInactive,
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
        } else {
            // If both panels are hidden, this spacer preserves the lower slot; otherwise it collapses.
            Spacer(Modifier.weight(if (!playlistVisible) 1.5f else 0.0001f).fillMaxWidth())
        }
    }
    if (miniWindowOpen && activeSkin?.windowNames?.any { it.equals("mini_window", true) } == true) {
        AlertDialog(
            onDismissRequest = { miniWindowOpen = false },
            title = { Text("千千静听 V7 迷你窗口") },
            text = {
                V7SkinWindowPreview(
                    skin = activeSkin,
                    windowName = "mini_window",
                    modifier = Modifier.fillMaxWidth(),
                    position = position,
                    duration = duration,
                    onControl = { action -> if (action == "mini" || action == "close") miniWindowOpen = false else onControl(action) },
                    onSeek = onSeek,
                    onLyrics = {
                        if (activeSkin?.windowNames?.any { it.equals("lyric_window", true) } == true) lyricSkinWindowOpen = true
                        else onLyrics()
                    },
                    onQueue = {
                        if (activeSkin?.windowNames?.any { it.equals("playlist_window", true) } == true) playlistSkinWindowOpen = true
                        else onQueue()
                    },
                    onEqualizer = {
                        if (activeSkin?.windowNames?.any { it.equals("equalizer_window", true) } == true) equalizerSkinWindowOpen = true
                        else onEqualizer()
                    },
                    onShuffle = onShuffle,
                    onRepeat = onRepeat,
                    onSettings = onSettings,
                    onDownload = onDownload,
                    textValues = mapOf(
                        "title" to currentTitle, "artist" to currentArtist,
                        "time" to formatClassic(position), "duration" to formatClassic(duration),
                        "is_playing" to isPlaying.toString(),
                        "shuffle_enabled" to shuffleEnabled.toString(),
                        "repeat_mode" to repeatMode.toString()
                    )
                )
            },
            confirmButton = { TextButton(onClick = { miniWindowOpen = false }) { Text("返回主窗口") } }
        )
    }
    if (lyricSkinWindowOpen && activeSkin?.windowNames?.any { it.equals("lyric_window", true) } == true) {
        AlertDialog(
            onDismissRequest = { lyricSkinWindowOpen = false },
            title = { Text("千千静听 V7 歌词窗口") },
            text = {
                V7SkinWindowPreview(
                    skin = activeSkin, windowName = "lyric_window", modifier = Modifier.fillMaxWidth(),
                    onControl = { action -> if (action == "close" || action == "mini") lyricSkinWindowOpen = false else onControl(action) },
                    onLyrics = { lyricSkinWindowOpen = false },
                    textValues = mapOf(
                        "title" to currentTitle, "artist" to currentArtist,
                        "lyric" to lyricLines.getOrNull(activeLyricIndex).orEmpty(),
                        "current_lyric" to lyricLines.getOrNull(activeLyricIndex).orEmpty()
                    )
                )
            },
            confirmButton = { TextButton(onClick = { lyricSkinWindowOpen = false }) { Text("关闭") } }
        )
    }
    if (playlistSkinWindowOpen && activeSkin?.windowNames?.any { it.equals("playlist_window", true) } == true) {
        AlertDialog(
            onDismissRequest = { playlistSkinWindowOpen = false },
            title = { Text("千千静听 V7 播放列表") },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    V7SkinWindowPreview(
                        skin = activeSkin, windowName = "playlist_window", modifier = Modifier.fillMaxWidth(),
                        onControl = { action -> if (action == "close" || action == "mini") playlistSkinWindowOpen = false else onControl(action) },
                        onQueue = { playlistSkinWindowOpen = false },
                        textValues = mapOf("title" to "播放列表", "track_count" to tracks.size.toString())
                    )
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(tracks.take(80)) { track ->
                            Text(
                                "${track.title}  —  ${track.artist}",
                                Modifier.fillMaxWidth().clickable { onPlay(track, tracks); playlistSkinWindowOpen = false }.padding(vertical = 8.dp, horizontal = 6.dp),
                                color = panelText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { playlistSkinWindowOpen = false }) { Text("关闭") } }
        )
    }
    if (equalizerSkinWindowOpen && activeSkin?.windowNames?.any { it.equals("equalizer_window", true) } == true) {
        AlertDialog(
            onDismissRequest = { equalizerSkinWindowOpen = false },
            title = { Text("千千静听 V7 均衡器") },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    V7SkinWindowPreview(
                        skin = activeSkin, windowName = "equalizer_window", modifier = Modifier.fillMaxWidth(),
                        onControl = { action ->
                            if (action == "close" || action == "mini") equalizerSkinWindowOpen = false
                            else if (action == "eq_reset") audioEffects?.let { fx ->
                                for (index in 0 until fx.bandCount) fx.setBandLevel(index, 0)
                                equalizerRefresh++
                                onEqualizerBandsChanged()
                            }
                        }
                    )
                    val fx = audioEffects
                    if (fx == null || fx.bandCount <= 0) {
                        Text("当前音频会话暂时无法提供系统均衡器。", color = panelMuted, fontSize = 12.sp)
                    } else {
                        if (fx.presetCount > 0) {
                            val selectedPreset = eqPresetIndex.takeIf { it in 0 until fx.presetCount } ?: fx.currentPreset
                            Box {
                                TextButton(onClick = { eqPresetMenuExpanded = true }) {
                                    Text("预设：${fx.presetName(selectedPreset.coerceIn(0, fx.presetCount - 1))}")
                                }
                                DropdownMenu(expanded = eqPresetMenuExpanded, onDismissRequest = { eqPresetMenuExpanded = false }) {
                                    (0 until fx.presetCount).forEach { preset ->
                                        DropdownMenuItem(
                                            text = { Text(fx.presetName(preset)) },
                                            onClick = {
                                                fx.usePreset(preset)
                                                eqPresetIndex = preset
                                                equalizerRefresh++
                                                onEqualizerBandsChanged()
                                                eqPresetMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        val range = fx.bandRange()
                        Text("频段调节", color = panelText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        for (index in 0 until fx.bandCount) {
                            val minLevel = range.first
                            val maxLevel = range.last
                            val level = fx.bandLevel(index)
                            val normalized = if (maxLevel > minLevel) ((level - minLevel).toFloat() / (maxLevel - minLevel)).coerceIn(0f, 1f) else .5f
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(fx.bandLabel(index), modifier = Modifier.width(54.dp), color = panelText, fontSize = 10.sp)
                                Slider(value = normalized, onValueChange = { value ->
                                    fx.setBandLevel(index, (minLevel + value * (maxLevel - minLevel)).toInt())
                                    equalizerRefresh++
                                    onEqualizerBandsChanged()
                                }, modifier = Modifier.weight(1f))
                                Text("${level / 100} dB", modifier = Modifier.width(42.dp), color = panelMuted, fontSize = 9.sp)
                            }
                        }
                        Text("低音增强", color = panelText, fontSize = 11.sp)
                        Slider(
                            value = bassBoostLevel.coerceIn(0f, 1000f),
                            onValueChange = { value ->
                                bassBoostLevel = value
                                fx.setBassStrength(value.toInt())
                                appContext.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit()
                                    .putInt("bass_strength", value.toInt())
                                    .putInt("virtualizer_strength", surroundLevel.toInt())
                                    .apply()
                            }
                        )
                        Text("环绕声", color = panelText, fontSize = 11.sp)
                        Slider(
                            value = surroundLevel.coerceIn(0f, 1000f),
                            onValueChange = { value ->
                                surroundLevel = value
                                fx.setVirtualizerStrength(value.toInt())
                                appContext.getSharedPreferences("qianqian_player", android.content.Context.MODE_PRIVATE).edit()
                                    .putInt("bass_strength", bassBoostLevel.toInt())
                                    .putInt("virtualizer_strength", value.toInt())
                                    .apply()
                            }
                        )
                    }
                    Text("刷新：$equalizerRefresh", color = panelMuted, fontSize = 1.sp)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        audioEffects?.let { fx ->
                            for (index in 0 until fx.bandCount) fx.setBandLevel(index, 0)
                            equalizerRefresh++
                            onEqualizerBandsChanged()
                        }
                    }) { Text("重置") }
                    TextButton(onClick = { equalizerSkinWindowOpen = false }) { Text("完成") }
                }
            },
            dismissButton = { TextButton(onClick = { equalizerSkinWindowOpen = false; onEqualizer() }) { Text("完整设置") } }
        )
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
        fontSize = 8.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

@Composable
private fun PanelCaption(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().height(28.dp)
        .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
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
