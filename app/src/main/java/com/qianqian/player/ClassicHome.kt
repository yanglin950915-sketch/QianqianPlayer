package com.qianqian.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val V7Frame = Color(0xFF183B5C)
private val V7Panel = Color(0xFFDCE4EC)
private val V7Orange = Color(0xFFE8752B)
private val V7Ink = Color(0xFF24384B)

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
    onEqualizer: () -> Unit
) {
    Column(modifier.fillMaxSize().background(V7Panel)) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF426987), V7Frame))).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.GraphicEq, null, tint = Color.White, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("千千静听", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("TTPLAYER  V7", color = Color(0xFFD2DFEA), fontSize = 9.sp, letterSpacing = 2.sp)
            }
            IconButton(onClick = onLyrics) { Icon(Icons.Default.Subtitles, "歌词秀", tint = Color.White) }
            IconButton(onClick = onEqualizer) { Icon(Icons.Default.Equalizer, "均衡器", tint = Color.White) }
            IconButton(onClick = onQueue) { Icon(Icons.Default.QueueMusic, "播放列表", tint = Color.White) }
        }
        Row(
            Modifier.fillMaxWidth().background(Color(0xFFEDF1F5)).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("播放控制台", color = V7Frame, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("本地音乐  ·  \${tracks.size} 首", color = Color(0xFF65788A), fontSize = 11.sp)
        }
        Row(
            Modifier.fillMaxWidth().padding(12.dp).background(Color(0xFFF5F7F9), RoundedCornerShape(5.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(112.dp).clickable { onFullPlayer() }.background(Brush.linearGradient(listOf(Color(0xFF7899B5), Color(0xFF294F72))), RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Album, null, tint = Color(0xFFE5EDF4), modifier = Modifier.size(70.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("正在播放", color = V7Orange, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(currentTitle, color = V7Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(currentArtist, color = Color(0xFF65788A), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(activeLyric?.takeIf { it.isNotBlank() } ?: "千千静听 · 高品质音乐播放器", color = Color(0xFF526A7F), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth().background(Color(0xFFC8D3DE)).padding(horizontal = 12.dp, vertical = 7.dp)) {
            Slider(
                value = if (duration > 0L) (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 0f,
                onValueChange = { if (duration > 0L) onSeek((it * duration).toLong()) },
                enabled = duration > 0L,
                modifier = Modifier.fillMaxWidth().height(24.dp),
                colors = SliderDefaults.colors(thumbColor = V7Orange, activeTrackColor = V7Orange, inactiveTrackColor = Color(0xFF91A4B6))
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(classicFormatDuration(position), color = V7Ink, fontSize = 10.sp)
                Text(classicFormatDuration(duration), color = V7Ink, fontSize = 10.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFFE9EEF3), Color(0xFFC8D3DE)))).padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "随机播放", tint = if (shuffleEnabled) V7Orange else V7Frame) }
            IconButton(onClick = { onControl("prev") }) { Icon(Icons.Default.SkipPrevious, "上一首", tint = V7Frame, modifier = Modifier.size(31.dp)) }
            IconButton(onClick = { onControl("play") }, modifier = Modifier.size(52.dp).background(Brush.verticalGradient(listOf(Color(0xFF507B9D), V7Frame)), RoundedCornerShape(7.dp))) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            IconButton(onClick = { onControl("next") }) { Icon(Icons.Default.SkipNext, "下一首", tint = V7Frame, modifier = Modifier.size(31.dp)) }
            IconButton(onClick = onRepeat) { Icon(Icons.Default.Repeat, "循环模式", tint = if (repeatMode == 0) V7Frame else V7Orange) }
        }
        Row(Modifier.fillMaxWidth().height(28.dp).background(V7Frame).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放列表", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("\${tracks.size} 首歌曲", color = Color(0xFFD4E1EC), fontSize = 10.sp)
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFE9EEF3)).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("序号", Modifier.width(34.dp), color = Color(0xFF607487), fontSize = 10.sp)
            Text("歌曲 / 艺术家", Modifier.weight(1f), color = Color(0xFF607487), fontSize = 10.sp)
            Text("时长", color = Color(0xFF607487), fontSize = 10.sp)
        }
        if (tracks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.LibraryMusic, null, tint = Color(0xFF8EA1B3), modifier = Modifier.size(44.dp))
                    Text("尚未发现本地音乐", color = Color(0xFF536A7E), fontWeight = FontWeight.Medium)
                    Text("允许音乐访问权限后即可扫描歌曲", color = Color.Gray, fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFF7F9FB))) {
                items(tracks, key = { it.id }) { track ->
                    val selected = track.id == currentTrackId
                    Row(
                        Modifier.fillMaxWidth().background(if (selected) Color(0xFFFFE9D8) else Color.Transparent)
                            .clickable { onPlay(track, tracks) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text((tracks.indexOf(track) + 1).toString().padStart(2, '0'), Modifier.width(34.dp), color = if (selected) V7Orange else Color(0xFF8A9AAA), fontSize = 10.sp)
                        Icon(Icons.Default.MusicNote, null, tint = if (selected) V7Orange else Color(0xFF66839C), modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = if (selected) V7Orange else V7Ink, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Color(0xFF7B8C9B), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(classicFormatDuration(track.duration), color = Color(0xFF7B8C9B), fontSize = 10.sp)
                    }
                    HorizontalDivider(color = Color(0xFFE5EAF0), thickness = 0.6.dp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFDFE6ED)).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (spectrum.isNotEmpty()) {
                Row(Modifier.weight(1f).height(20.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    spectrum.take(22).forEach { level -> Box(Modifier.weight(1f).height((3f + level * 16f).dp).background(V7Orange, RoundedCornerShape(1.dp))) }
                }
            } else {
                Text("千千静听 V7", color = Color(0xFF65798C), fontSize = 10.sp, modifier = Modifier.weight(1f))
            }
            Text(if (isPlaying) "正在播放" else "已暂停", color = Color(0xFF65798C), fontSize = 10.sp)
        }
    }
}

private fun classicFormatDuration(ms: Long): String { val seconds = ms / 1000L; return "%d:%02d".format(seconds / 60L, seconds % 60L) }
