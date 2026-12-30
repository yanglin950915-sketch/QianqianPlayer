package com.qianqian.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.graphics.Bitmap
import androidx.media3.common.Player

internal fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

@Composable
internal fun LandscapePlayerScreen(
    title: String,
    artist: String,
    artwork: Bitmap?,
    isPlaying: Boolean,
    position: Long,
    duration: Long,
    spectrum: List<Float>,
    lyricLines: List<String>,
    activeLyricIndex: Int,
    shuffleEnabled: Boolean,
    repeatMode: Int,
    isFavorite: Boolean,
    onClose: () -> Unit,
    onControl: (String) -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onLyricsSync: () -> Unit,
    onEqualizer: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findHostActivity() }
    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(activeLyricIndex, lyricLines.size) {
        if (activeLyricIndex in lyricLines.indices) listState.animateScrollToItem(activeLyricIndex)
    }
    val maxPosition = duration.coerceAtLeast(1L)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF17151A))) {
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(34.dp)
            )
        }
        Box(Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                listOf(Color(0xC91B1518), Color(0x9E251A20), Color(0xB8141720))
            )
        ))
        Row(
            Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // The left control deck floats above the artwork-derived lyric background.
            Column(
                Modifier.weight(0.88f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.KeyboardArrowDown, "收起播放页", tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("千千静听", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("正在播放", color = Color.White.copy(alpha = .68f), fontSize = 11.sp)
                    }
                    IconButton(onClick = {
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }) {
                        Icon(Icons.Default.ScreenRotation, "退出横屏模式", tint = Color.White)
                    }
                }
                Box(Modifier.fillMaxWidth(0.92f).weight(1f), contentAlignment = Alignment.Center) {
                    // Vinyl disc peeks out from behind the floating album cover.
                    Box(
                        Modifier.fillMaxHeight(.82f).aspectRatio(1f).align(Alignment.CenterEnd)
                            .clip(CircleShape).background(
                                Brush.radialGradient(listOf(Color(0xFF555057), Color(0xFF111115), Color.Black))
                            ).border(5.dp, Color(0xFF0A0A0A), CircleShape)
                    )
                    if (artwork != null) {
                        Image(
                            artwork.asImageBitmap(),
                            contentDescription = "专辑封面",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxHeight(.92f).aspectRatio(1f)
                                .align(Alignment.CenterStart).shadow(18.dp, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp))
                        )
                    } else {
                        Box(
                            Modifier.fillMaxHeight(.92f).aspectRatio(1f).align(Alignment.CenterStart)
                                .clip(RoundedCornerShape(16.dp)).background(Color(0xFF39343A)),
                            contentAlignment = Alignment.Center
                        ) { Text("千千静听", color = Color.White, fontSize = 20.sp) }
                    }
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title.ifBlank { "千千静听" }, color = Color.White, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist.ifBlank { "未知艺术家" }, color = Color.White.copy(alpha = .72f), fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(formatLandscapeTime(position), color = Color.White.copy(alpha = .75f), fontSize = 10.sp)
                        Slider(
                            value = position.coerceIn(0L, maxPosition).toFloat(),
                            onValueChange = { onSeek(it.toLong()) },
                            valueRange = 0f..maxPosition.toFloat(),
                            modifier = Modifier.weight(1f).height(28.dp),
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = .30f))
                        )
                        Text(formatLandscapeTime(duration), color = Color.White.copy(alpha = .75f), fontSize = 10.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onShuffle) {
                        Icon(Icons.Default.Shuffle, "随机播放", tint = if (shuffleEnabled) Color(0xFFFFC16B) else Color.White)
                    }
                    IconButton(onClick = { onControl("prev") }) {
                        Icon(Icons.Default.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0xFFF3E8D8))
                        .clickable { onControl("play") }, contentAlignment = Alignment.Center) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            "播放/暂停", tint = Color(0xFF9B4E32), modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = { onControl("next") }) {
                        Icon(Icons.Default.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = onRepeat) {
                        Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            "循环模式", tint = if (repeatMode != Player.REPEAT_MODE_OFF) Color(0xFFFFC16B) else Color.White)
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            "喜欢", tint = if (isFavorite) Color(0xFFFF8B86) else Color.White)
                    }
                }
                Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.Bottom) {
                    val bars = if (spectrum.isEmpty()) List(48) { i -> .12f + ((i * 19) % 55) / 100f } else spectrum
                    bars.take(64).forEachIndexed { index, raw ->
                        Box(Modifier.weight(1f).fillMaxHeight(raw.coerceIn(.08f, 1f))
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(if (index % 3 == 0) Color(0xFFF3B16D) else Color(0xFFE8D6C4)))
                    }
                }
            }
            // Lyrics remain on the right, with the active line centered in the reading area.
            Column(Modifier.weight(1.12f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("歌词", color = Color.White.copy(alpha = .9f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(title, color = Color.White.copy(alpha = .62f), fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onLyricsSync) {
                        Icon(Icons.Default.Tune, "歌词同步设置", tint = Color.White)
                    }
                    IconButton(onClick = onEqualizer) {
                        Icon(Icons.Default.Tune, "均衡器", tint = Color.White)
                    }
                }
                if (lyricLines.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可显示的歌词", color = Color.White.copy(alpha = .75f), fontSize = 16.sp)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 28.dp, horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(15.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        itemsIndexed(lyricLines) { index, line ->
                            Text(
                                line,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                color = if (index == activeLyricIndex) Color(0xFFFFE6C6) else Color.White.copy(alpha = .58f),
                                fontSize = if (index == activeLyricIndex) 21.sp else 15.sp,
                                lineHeight = if (index == activeLyricIndex) 29.sp else 22.sp,
                                fontWeight = if (index == activeLyricIndex) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatLandscapeTime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) / 1000L)
    return "%d:%02d".format(seconds / 60L, seconds % 60L)
}
