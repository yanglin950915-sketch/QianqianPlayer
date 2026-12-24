package com.qianqian.player

import android.graphics.Bitmap

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

private val SkinEdge = Color(0xFFB7C6D2)
private val SkinBlue = Color(0xFF356F99)
private val ScreenBlack = Color(0xFF101820)
private val ScreenText = Color(0xFF263B4D)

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
    val shellBrush = if (darkMode) listOf(Color(0xFF0C131A), Color(0xFF111C26), Color(0xFF0D1720)) else listOf(Color(0xFFE9EEF2), Color(0xFFE2E9EF), Color(0xFFF1F4F7))
    val topBarBrush = if (darkMode) listOf(Color(0xFF263746), Color(0xFF1D2B38), Color(0xFF17232E)) else listOf(Color(0xFFFFFFFF), Color(0xFFF7F9FB), Color(0xFFE8EEF3))
    val panelBrush = if (darkMode) listOf(Color(0xFF1B2935), Color(0xFF172430), Color(0xFF14202A)) else listOf(Color(0xFFFCFDFE), Color(0xFFF6F9FB), Color(0xFFEAF0F4))
    val panelSurface = if (darkMode) Color(0xFF172430) else Color(0xFFF9FBFC)
    val panelText = if (darkMode) Color(0xFFE7EEF4) else Color(0xFF24394B)
    val panelMuted = if (darkMode) Color(0xFFA7B6C2) else Color(0xFF718291)
    val sidebarSurface = if (darkMode) Color(0xFF1B2B38) else Color(0xFFE7EDF2)
    val rowHeaderSurface = if (darkMode) Color(0xFF243746) else Color(0xFFE2EAF0)
    val rowSurfaceA = if (darkMode) Color(0xFF15212B) else Color(0xFFFBFCFD)
    val rowSurfaceB = if (darkMode) Color(0xFF192733) else Color(0xFFF1F5F8)
    val selectedSurface = if (darkMode) Color(0xFF29485F) else Color(0xFFDCEAF4)
    val borderTone = if (darkMode) Color(0xFF344B5D) else Color(0xFFBCCAD5)
    val lyricInactive = if (darkMode) Color(0xFFA0AFBB) else Color(0xFF8795A1)

    val displaySurface = if (darkMode) Color(0xFF101820) else Color(0xFFF2F5F7)
    Column(
        modifier.fillMaxSize()
            .background(Brush.verticalGradient(shellBrush))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(34.dp)
                .background(Brush.verticalGradient(topBarBrush), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Headphones, contentDescription = "千千静听经典耳机图标", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(4.dp))
            Text("千千静听·复刻版", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            WindowToggle("列表", playlistVisible) { playlistVisible = !playlistVisible }
            WindowToggle("歌词", lyricsVisible) { lyricsVisible = !lyricsVisible }
            WindowToggle("均衡器") { onEqualizer() }
        }

        Column(
            Modifier.fillMaxWidth().border(1.dp, borderTone, RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(panelBrush), RoundedCornerShape(22.dp))
                .padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(23.dp)
                    .background(if (darkMode) Color(0xFF263541) else Color(0xFFE8EEF2), RoundedCornerShape(10.dp))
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
                Box(Modifier.weight(1f).fillMaxHeight().background(displaySurface, RoundedCornerShape(12.dp)).padding(5.dp)) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                        val values = if (spectrum.isEmpty()) List(36) { i -> .12f + ((i * 29 + 13) % 65) / 100f } else List(36) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                        values.forEach { raw ->
                            Box(Modifier.weight(1f).fillMaxHeight((raw * if (isPlaying) pulse else .45f).coerceIn(.04f, 1f))
                                .background(Brush.verticalGradient(if (darkMode) listOf(Color(0xFF8BA9C1), Color(0xFF557C9D), Color(0xFF304B63)) else listOf(Color(0xFFB8D0E3), Color(0xFF7FA7C7), Color(0xFF557C9D)))))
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
                    colors = SliderDefaults.colors(thumbColor = SkinBlue, activeTrackColor = SkinBlue, inactiveTrackColor = if (darkMode) Color(0xFF405463) else Color(0xFFCBD6DE))
                )
                Text(formatClassic(duration), color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp, modifier = Modifier.width(37.dp))
            }
            Row(
                Modifier.fillMaxWidth().height(42.dp)
                    .background(if (darkMode) Color(0xFF243440) else Color(0xFFE7EDF1), RoundedCornerShape(16.dp)),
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
            Row(Modifier.fillMaxWidth().height(25.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp))
                Text("音量", color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp)
                Slider(
                    value = volumeValue, onValueChange = { volumeValue = it; onControl("volume:" + it) },
                    modifier = Modifier.width(115.dp).height(19.dp),
                    colors = SliderDefaults.colors(thumbColor = SkinBlue, activeTrackColor = SkinBlue, inactiveTrackColor = if (darkMode) Color(0xFF405463) else Color(0xFFCBD6DE))
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDownload, modifier = Modifier.size(25.dp)) { Icon(Icons.Default.Download, "下载当前在线歌曲", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(17.dp)) }
            }
        }

        if (playlistVisible) {
            Column(
                Modifier.weight(if (lyricsVisible) 1.12f else 1.55f).fillMaxWidth()
                    .border(1.dp, borderTone, RoundedCornerShape(20.dp)).background(panelSurface, RoundedCornerShape(20.dp)).padding(7.dp)
            ) {
                PanelCaption(activePlaylist, "共 ${tracks.size} 首")
                Row(
                    Modifier.fillMaxWidth().height(36.dp)
                        .background(if (darkMode) Color(0xFF243440) else Color(0xFFE7EDF1), RoundedCornerShape(12.dp))
                        .padding(horizontal = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { query = ""; onSelectPlaylist("本地音乐"); selectedIds = emptySet(); manageMode = false }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) { Text("本地音乐", fontSize = 10.sp) }
                    TextButton(onClick = { query = "" }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) { Text("清除搜索", fontSize = 10.sp) }
                    TextButton(onClick = { createPlaylistOpen = true }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) { Text("新建歌单", fontSize = 9.sp) }
                    if (activePlaylist !in listOf("本地音乐", "我喜欢的音乐")) {
                        TextButton(onClick = { renamePlaylistName = activePlaylist; renamePlaylistOpen = true }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) { Text("重命名", fontSize = 9.sp) }
                        TextButton(onClick = { onDeletePlaylist(activePlaylist); onSelectPlaylist("本地音乐") }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) { Text("删除歌单", fontSize = 9.sp, color = Color(0xFFB33A32)) }
                    }
                    TextButton(onClick = { manageMode = !manageMode; selectedIds = emptySet() }, contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) { Text(if (manageMode) "完成" else "管理", fontSize = 9.sp) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { query = if (query.isBlank()) " " else "" }, modifier = Modifier.size(25.dp)) {
                        Icon(Icons.Default.Search, "搜索", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                    }
                }
                if (query.isNotEmpty()) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth().height(47.dp), singleLine = true, placeholder = { Text("查找歌曲、歌手或专辑", fontSize = 11.sp) })
                }
                Row(Modifier.weight(1f).fillMaxWidth().background(displaySurface, RoundedCornerShape(14.dp))) {
                    LazyColumn(Modifier.width(92.dp).fillMaxHeight().background(sidebarSurface)) {
                        items(playlistNames) { name ->
                            val selected = activePlaylist == name
                            val count = when (name) {
                                "本地音乐" -> localTrackCount
                                "我喜欢的音乐" -> favoriteIds.size
                                else -> playlistCounts[name] ?: 0
                            }
                            Column(
                                Modifier.fillMaxWidth().background(if (selected) selectedSurface else Color.Transparent)
                                    .clickable { onSelectPlaylist(name); selectedIds = emptySet(); manageMode = false }
                                    .padding(horizontal = 8.dp, vertical = 10.dp)
                            ) {
                                Text(name, color = if (selected && darkMode) Color.White else panelText, fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (name == "本地音乐" || name == "我喜欢的音乐") "$count 首" else "$count 首歌曲", color = panelMuted, fontSize = 9.sp)
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(Modifier.fillMaxWidth().height(30.dp).background(rowHeaderSurface, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("#", Modifier.width(25.dp), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("歌曲信息", Modifier.weight(1f), color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text("时长", color = panelMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 3.dp)
                        ) {
                            itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                                val selected = track.id == currentTrackId
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(if (selected) selectedSurface else panelSurface)
                                        .clickable {
                                            if (manageMode) selectedIds = if (track.id in selectedIds) selectedIds - track.id else selectedIds + track.id
                                            else onPlay(track, shown)
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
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
                                                    else if (darkMode) Color(0xFF243746) else Color(0xFFEAF0F4),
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
                                if (index < shown.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = if (manageMode) 43.dp else 52.dp, end = 9.dp),
                                        thickness = .6.dp,
                                        color = borderTone.copy(alpha = if (darkMode) .42f else .58f)
                                    )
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
            Row(Modifier.fillMaxWidth().background(if (darkMode) Color(0xFF263744) else Color(0xFFE5ECF1), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    Modifier.fillMaxSize() .background(displaySurface, RoundedCornerShape(14.dp))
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
