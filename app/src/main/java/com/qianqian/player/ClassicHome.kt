package com.qianqian.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val V7Blue = Color(0xFF2F67A7)
private val V7Ink = Color(0xFF294F79)

@Composable
internal fun ClassicHomeScreen(
    modifier: Modifier = Modifier,
    tracks: List<Track>,
    currentTitle: String,
    currentArtist: String,
    currentTrackId: Long,
    position: Long,
    duration: Long,
    isPlaying: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    spectrum: List<Float>,
    activeLyric: String?,
    onPlay: (Track, List<Track>) -> Unit,
    onControl: (String) -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLyrics: () -> Unit,
    onFullPlayer: () -> Unit,
    onQueue: () -> Unit,
    onEqualizer: () -> Unit,
    onSettings: () -> Unit,
    onLyricsAdjust: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val shown = remember(tracks, query) {
        tracks.filter { query.isBlank() || it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    }
    val anim = rememberInfiniteTransition(label = "v7")
    val pulse by anim.animateFloat(.65f, 1f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "bars")

    Column(
        modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFB5D2F0), Color(0xFFEAF5FF), Color(0xFF8EAFD3)))).padding(3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(34.dp)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFF9DBDE0), Color(0xFFEAF5FF))), RoundedCornerShape(8.dp))
                .border(1.dp, Color(0xFF6D9CCB), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.GraphicEq, null, tint = V7Blue)
            Text("千千静听·复活版", color = V7Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text("歌词校准", Modifier.clickable { onLyricsAdjust() }.padding(5.dp), color = V7Ink, fontSize = 10.sp)
            Text("列表", Modifier.clickable { onQueue() }.padding(5.dp), color = V7Ink, fontSize = 10.sp)
            IconButton(onClick = onSettings, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Settings, "设置", tint = V7Blue, modifier = Modifier.size(19.dp))
            }
        }

        Column(Modifier.fillMaxWidth().border(2.dp, Color(0xFF6F9BC8), RoundedCornerShape(5.dp)).background(Color(0xFFE7F2FF)).padding(4.dp)) {
            Box(Modifier.fillMaxWidth().background(V7Blue).padding(6.dp)) {
                Text("$currentTitle - $currentArtist", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().height(94.dp).padding(top = 3.dp)) {
                Row(
                    Modifier.weight(1f).fillMaxHeight().background(Color.Black).border(2.dp, Color(0xFF7EA6D0)).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom
                ) {
                    val bars = if (spectrum.isEmpty()) List(24) { i -> .15f + ((i * 37) % 70) / 100f } else spectrum.take(24)
                    bars.forEach { value ->
                        Box(Modifier.weight(1f).fillMaxHeight((value * (if (isPlaying) pulse else 1f)).coerceIn(.08f, 1f))
                            .background(Brush.verticalGradient(listOf(Color(0xFFB9D7F7), Color(0xFF477EB9)))))
                    }
                }
                Column(
                    Modifier.width(112.dp).fillMaxHeight().background(Color.Black).border(2.dp, Color(0xFF7EA6D0)).padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(classicFormatDuration(position), color = Color(0xFF8DB6E8), fontSize = 22.sp)
                    Text(if (repeatMode == 2) "单曲循环" else if (repeatMode == 1) "列表循环" else "顺序播放", color = Color.LightGray, fontSize = 10.sp)
                    Text(if (isPlaying) "播放中" else "已暂停", color = Color.LightGray, fontSize = 10.sp)
                }
            }
            Slider(
                value = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { if (duration > 0) onSeek((it * duration).toLong()) },
                enabled = duration > 0, modifier = Modifier.fillMaxWidth().height(22.dp),
                colors = SliderDefaults.colors(thumbColor = V7Blue, activeTrackColor = V7Blue, inactiveTrackColor = Color(0xFF9CB8D5))
            )
            Row(
                Modifier.fillMaxWidth().height(48.dp).background(Brush.verticalGradient(listOf(Color.White, Color(0xFF8EB5E2), Color(0xFFEAF5FF)))),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
            ) {
                V7Button(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停") { onControl("play") }
                V7Button(Icons.Default.Stop, "停止") { onControl("stop") }
                V7Button(Icons.Default.SkipPrevious, "上一首") { onControl("prev") }
                V7Button(Icons.Default.SkipNext, "下一首") { onControl("next") }
                V7Button(Icons.Default.VolumeUp, "音量调节") { onControl("volume") }
                V7Button(if (shuffleEnabled) Icons.Default.ShuffleOn else Icons.Default.Repeat, "播放模式") { onRepeat() }
            }
        }

        Column(Modifier.weight(1.05f).fillMaxWidth().border(2.dp, Color(0xFF6F9BC8), RoundedCornerShape(6.dp)).background(Color(0xFFEAF4FF)).padding(3.dp)) {
            Row(Modifier.fillMaxWidth().height(30.dp).background(Brush.verticalGradient(listOf(Color.White, Color(0xFFB5D0EC)))).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("播放列表", color = V7Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("共 ${tracks.size} 首", color = V7Ink, fontSize = 10.sp)
                IconButton(onClick = { searching = !searching }, modifier = Modifier.size(26.dp)) { Icon(Icons.Default.Search, "搜索", tint = V7Blue) }
            }
            if (searching) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().height(48.dp), singleLine = true, placeholder = { Text("搜索歌曲 / 歌手") })
            Row(Modifier.fillMaxSize().background(Color.Black)) {
                val cats = remember(tracks) { listOf("全部" to tracks.size) + tracks.groupBy { it.folder.ifBlank { "音乐" } }.map { it.key to it.value.size }.take(10) }
                LazyColumn(Modifier.width(104.dp).fillMaxHeight().background(Color(0xFF080B10))) {
                    itemsIndexed(cats) { index, category ->
                        Column(Modifier.fillMaxWidth().background(if (index == 0) Color(0xFF254E7D) else Color.Transparent).padding(7.dp)) {
                            Text(category.first, color = Color(0xFFD5E0EC), fontSize = 10.sp, maxLines = 1)
                            Text(category.second.toString(), color = Color.Gray, fontSize = 9.sp)
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF05070A))) {
                    itemsIndexed(shown, key = { _, track -> track.id }) { index, track ->
                        val selected = track.id == currentTrackId
                        Row(
                            Modifier.fillMaxWidth().background(if (selected) Color(0xFF28578A) else Color.Transparent)
                                .clickable { onPlay(track, shown) }.padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text((index + 1).toString(), Modifier.width(22.dp), color = Color.Gray, fontSize = 10.sp)
                            Text(track.title + " - " + track.artist, Modifier.weight(1f), color = if (selected) Color.White else Color(0xFFBBC7D4), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(classicFormatDuration(track.duration), color = Color.Gray, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        Column(Modifier.weight(.52f).fillMaxWidth().border(2.dp, Color(0xFF6F9BC8), RoundedCornerShape(6.dp)).background(Color(0xFFEAF4FF)).padding(3.dp)) {
            Row(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.White, Color(0xFFB5D0EC)))).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("歌词秀", color = V7Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("校准", Modifier.clickable { onLyricsAdjust() }.padding(4.dp), color = V7Blue, fontSize = 11.sp)
            }
            Box(Modifier.fillMaxSize().background(Color.Black).border(2.dp, Color(0xFF7EA6D0)), contentAlignment = Alignment.Center) {
                Text(if (activeLyric == null) "同步歌词未匹配 / 未启用" else "同步歌词运行中", color = Color(0xFFD9E9FA), fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun V7Button(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp).shadow(3.dp, CircleShape)
        .background(Brush.verticalGradient(listOf(Color.White, Color(0xFF9ABCE0), Color.White)), CircleShape)
        .border(1.dp, Color(0xFF7FA6D0), CircleShape)
    ) { Icon(icon, label, tint = V7Ink, modifier = Modifier.size(23.dp)) }
}

private fun classicFormatDuration(ms: Long): String {
    val seconds = ms / 1000L
    return "%02d:%02d".format(seconds / 60L, seconds % 60L)
}
