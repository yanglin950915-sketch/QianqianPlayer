package com.qianqian.player

import android.graphics.Bitmap

import androidx.compose.animation.core.*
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
    onDownload: () -> Unit
) {
    var playlistVisible by remember { mutableStateOf(true) }
    var lyricsVisible by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var createPlaylistOpen by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var renamePlaylistOpen by remember { mutableStateOf(false) }
    var renamePlaylistName by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var manageMode by remember { mutableStateOf(false) }
    var actionTrack by remember { mutableStateOf<Track?>(null) }
    var playlistMenuName by remember { mutableStateOf<String?>(null) }
    var volumeValue by remember { mutableFloatStateOf(1f) }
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
            Modifier.fillMaxWidth().border(1.dp, borderTone, RoundedCornerShape(22.dp))
                .background(panelSurface.copy(alpha = if (darkMode) .88f else .92f), RoundedCornerShape(22.dp))
                .padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(23.dp)
                    .border(1.dp, borderTone.copy(alpha = .72f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (currentTitle.isBlank()) "千千静听" else "$currentTitle  -  $currentArtist", color = panelText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text(if (isPlaying) "正在播放" else "已停止", color = panelMuted, fontSize = 9.sp)
            }
            Row(Modifier.fillMaxWidth().height(76.dp).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (currentArtwork != null) {
                    androidx.compose.foundation.Image(
                        bitmap = currentArtwork.asImageBitmap(),
                        contentDescription = "当前歌曲专辑封面",
                        modifier = Modifier.width(76.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(Modifier.width(76.dp).fillMaxHeight().background(displaySurface, RoundedCornerShape(12.dp)),  contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Album, null, tint = SkinBlue, modifier = Modifier.size(34.dp))
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).border(1.dp, borderTone.copy(alpha = .72f), RoundedCornerShape(12.dp)).background(displaySurface.copy(alpha = .52f), RoundedCornerShape(12.dp)).padding(5.dp)) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                        val values = if (spectrum.isEmpty()) List(36) { i -> .12f + ((i * 29 + 13) % 65) / 100f } else List(36) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                        values.forEach { raw ->
                            Box(Modifier.weight(1f).fillMaxHeight((raw * if (isPlaying) pulse else .45f).coerceIn(.04f, 1f))
                                .background(Brush.verticalGradient(if (darkMode) listOf(Color(0xFFFFC078), Color(0xFFE87518), Color(0xFF9D4D12)) else listOf(Color(0xFFFFD6A8), Color(0xFFFFA94D), Color(0xFFE87518)))))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(21.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(formatClassic(position), color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp, modifier = Modifier.width(37.dp))
                Slider(
                    value = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    onValueChange = { if (duration > 0L) onSeek((it * duration).toLong()) },
                    enabled = duration > 0L, modifier = Modifier.weight(1f).height(20.dp),
                    colors = SliderDefaults.colors(thumbColor = SkinBlue, activeTrackColor = SkinBlue, inactiveTrackColor = if (darkMode) Color(0xFF67442B) else Color(0xFFE8C9A8))
                )
                Text(formatClassic(duration), color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp, modifier = Modifier.width(37.dp))
            }
            Row(
                Modifier.fillMaxWidth().height(42.dp)
                    .border(1.dp, borderTone.copy(alpha = .78f), RoundedCornerShape(16.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ClassicButton(Icons.Default.SkipPrevious, "上一首") { onControl("prev") }
                ClassicButton(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", true) { onControl("play") }
                ClassicButton(Icons.Default.Stop, "停止") { onControl("stop") }
                ClassicButton(Icons.Default.SkipNext, "下一首") { onControl("next") }
                ClassicButton(if (shuffleEnabled) Icons.Default.ShuffleOn else Icons.Default.Shuffle, "随机播放", active = shuffleEnabled) { onShuffle() }
                ClassicButton(if (repeatMode == 1) Icons.Default.RepeatOne else Icons.Default.Repeat, "循环模式", active = repeatMode != 0) { onRepeat() }
            }
            Row(Modifier.fillMaxWidth().height(29.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VolumeUp, null, tint = panelText, modifier = Modifier.size(16.dp))
                Text("音量", color = panelText, fontSize = 9.sp)
                Slider(
                    value = volumeValue, onValueChange = { volumeValue = it; onControl("volume:" + it) },
                    modifier = Modifier.weight(1f).widthIn(min = 54.dp, max = 105.dp).height(19.dp),
                    colors = SliderDefaults.colors(thumbColor = SkinBlue, activeTrackColor = SkinBlue, inactiveTrackColor = if (darkMode) Color(0xFF67442B) else Color(0xFFE8C9A8))
                )
                Spacer(Modifier.width(3.dp))
                WindowToggle("列表", playlistVisible) { playlistVisible = !playlistVisible }
                WindowToggle("歌词", lyricsVisible) { lyricsVisible = !lyricsVisible }
                WindowToggle("均衡器") { onEqualizer() }
                IconButton(onClick = onDownload, modifier = Modifier.size(25.dp)) {
                    Icon(Icons.Default.Download, "下载当前在线歌曲", tint = panelText, modifier = Modifier.size(17.dp))
                }
            }
        }

        if (playlistVisible) {
            Column(
                Modifier.weight(if (lyricsVisible) 1.12f else 1.55f).fillMaxWidth()
                    .border(1.dp, borderTone, RoundedCornerShape(20.dp)).background(panelSurface, RoundedCornerShape(20.dp)).padding(7.dp)
            ) {
                PanelCaption(if (activePlaylist == "本地音乐") "音乐列表" else activePlaylist, "共 ${tracks.size} 首")
                Row(
                    Modifier.fillMaxWidth().height(36.dp)
                        .border(1.dp, borderTone.copy(alpha = .72f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("歌单", color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    if (query.isNotEmpty()) {
                        Text(query, color = panelMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (query.isNotEmpty()) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().height(47.dp), singleLine = true, placeholder = { Text("查找歌曲、歌手或专辑", fontSize = 11.sp) })
                }
                Row(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, borderTone.copy(alpha = .82f), RoundedCornerShape(14.dp)).background(displaySurface.copy(alpha = .42f), RoundedCornerShape(14.dp))) {
                    LazyColumn(Modifier.width(78.dp).fillMaxHeight().background(sidebarSurface.copy(alpha = .42f)).border(1.dp, borderTone.copy(alpha = .48f), RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp))) {
                        items(playlistNames) { name ->
                            val selected = activePlaylist == name
                            val count = when (name) {
                                "本地音乐" -> localTrackCount
                                "我喜欢的音乐" -> favoriteIds.size
                                else -> playlistCounts[name] ?: 0
                            }
                            Column {
                                Column(
                                    Modifier.fillMaxWidth().background(if (selected) selectedSurface else Color.Transparent)
                                        .combinedClickable(
                                            onClick = { onSelectPlaylist(name); selectedIds = emptySet(); manageMode = false },
                                            onLongClick = {
                                                onSelectPlaylist(name)
                                                if (name !in listOf("本地音乐", "我喜欢的音乐")) playlistMenuName = name
                                                else { manageMode = true; selectedIds = emptySet() }
                                            }
                                        )
                                        .padding(horizontal = 5.dp, vertical = 9.dp)
                                ) {
                                    Text(name, color = if (selected && darkMode) Color.White else panelText, fontSize = 10.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("$count 首", color = panelMuted, fontSize = 8.sp)
                                    DropdownMenu(expanded = playlistMenuName == name, onDismissRequest = { playlistMenuName = null }) {
                                        DropdownMenuItem(text = { Text("重命名歌单") }, onClick = {
                                            renamePlaylistName = name; renamePlaylistOpen = true; playlistMenuName = null
                                        })
                                        DropdownMenuItem(text = { Text("删除歌单") }, onClick = {
                                            onDeletePlaylist(name); onSelectPlaylist("本地音乐"); playlistMenuName = null
                                        })
                                    }
                                }
                                if (name == "我喜欢的音乐") {
                                    Row(
                                        Modifier.fillMaxWidth().combinedClickable(
                                            onClick = { createPlaylistOpen = true },
                                            onLongClick = { createPlaylistOpen = true }
                                        ).padding(horizontal = 5.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.AddCircleOutline, null, tint = SkinBlue, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text("新建", color = panelText, fontSize = 9.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(Modifier.fillMaxWidth().height(30.dp).border(1.dp, borderTone.copy(alpha = .62f), RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("#", Modifier.width(25.dp), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("歌曲信息", Modifier.weight(1f), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = { query = if (query.isBlank()) " " else "" }, modifier = Modifier.size(25.dp)) { Icon(Icons.Default.Search, "搜索歌曲", tint = panelMuted, modifier = Modifier.size(15.dp)) }
                        }
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 3.dp)
                        ) {
                            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                                val selected = track.id == currentTrackId
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 3.dp, vertical = 2.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) selectedSurface.copy(alpha = if (darkMode) .34f else .72f) else panelSurface)
                                        .border(
                                            1.dp,
                                            if (selected) SkinBlue.copy(alpha = .88f) else borderTone.copy(alpha = .78f),
                                            RoundedCornerShape(9.dp)
                                        )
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
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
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
                Modifier.weight(if (playlistVisible) .48f else 1f).fillMaxWidth()
                    .border(1.dp, borderTone, RoundedCornerShape(20.dp)).background(panelSurface, RoundedCornerShape(20.dp)).padding(7.dp)
            ) {
                PanelCaption("歌词秀", if (activeLyricIndex < 0) "自动匹配中" else "${activeLyricIndex + 1} / ${lyricLines.size}")
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .border(1.dp, borderTone.copy(alpha = .78f), RoundedCornerShape(14.dp))
                        .background(displaySurface.copy(alpha = .42f), RoundedCornerShape(14.dp))
                        .clickable { onLyrics() }.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (lyricLines.isEmpty()) {
                        Text("正在自动匹配歌词…", modifier = Modifier.align(Alignment.Center), color = SkinBlue, fontSize = 12.sp)
                    } else {
                        LazyColumn(
                            state = lyricListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            itemsIndexed(lyricLines) { index, line ->
                                val active = index == activeLyricIndex
                                Text(
                                    text = (if (active) "▶  " else "") + line,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = if (active) 4.dp else 2.dp),
                                    color = if (active) SkinBlue else lyricInactive,
                                    fontSize = if (active) 15.sp else 12.sp,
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

@Composable
private fun WindowToggle(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(label, Modifier.padding(horizontal = 2.dp)
        .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .14f) else Color.Transparent, RoundedCornerShape(8.dp))
        .clickable { onClick() }.padding(horizontal = 5.dp, vertical = 3.dp),
        color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp)
}

@Composable
private fun PanelCaption(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().height(25.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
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
    onClick: () -> Unit
) {
    val size = if (large) 21.dp else 19.dp
    Box(
        modifier = Modifier.size(size)
            .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = .18f) else MaterialTheme.colorScheme.surface, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(if (large) 13.dp else 12.dp))
    }
}

private fun formatClassic(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%02d:%02d".format(seconds / 60L, seconds % 60L)
}
