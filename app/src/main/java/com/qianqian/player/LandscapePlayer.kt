package com.qianqian.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.graphics.Bitmap
import androidx.media3.common.Player


internal fun watchLandscapeRotationPolicy(activity: Activity): () -> Unit {
    fun applyPolicy() {
        // USER follows the device sensor only when the system's auto-rotate
        // preference allows it. Unlike SENSOR, it respects the user's rotation lock.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
    }
    applyPolicy()
    val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            applyPolicy()
        }
    }
    activity.contentResolver.registerContentObserver(
        android.provider.Settings.System.getUriFor(android.provider.Settings.System.ACCELEROMETER_ROTATION),
        false,
        observer
    )
    return { activity.contentResolver.unregisterContentObserver(observer) }
}

internal fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LandscapePlayerScreen(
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
    val colors = MaterialTheme.colorScheme
    val visualizerPrefs = remember(context) { context.getSharedPreferences("qianqian_player", Context.MODE_PRIVATE) }
    var visualizerMode by remember(context) { mutableStateOf(visualizerPrefs.getString("visualizer_mode", "spectrum") ?: "spectrum") }
    val spectrumAnimation = androidx.compose.animation.core.rememberInfiniteTransition(label = "landscape-spectrum")
    val pulse by spectrumAnimation.animateFloat(initialValue = .7f, targetValue = 1f, animationSpec = androidx.compose.animation.core.infiniteRepeatable<Float>(animation = androidx.compose.animation.core.tween<Float>(520), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "landscape-spectrum-pulse")
    // Returning from the landscape presentation restores the system's own
    // rotation policy; never force sensor rotation when the user has locked it.
    BackHandler { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER }
    val listState = rememberLazyListState()
    LaunchedEffect(activeLyricIndex, lyricLines.size) {
        if (activeLyricIndex in lyricLines.indices) {
            listState.animateScrollToItem(activeLyricIndex)
            val layout = listState.layoutInfo
            val activeItem = layout.visibleItemsInfo.firstOrNull { it.index == activeLyricIndex }
            if (activeItem != null) {
                val centeredOffset = (layout.viewportSize.height - activeItem.size) / 2
                listState.animateScrollBy(activeItem.offset - centeredOffset.toFloat())
            }
        }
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
        val paneGap = 18.dp
        val horizontalInset = 20.dp
        // The elapsed-time label occupies a fixed 30dp before the seek track.
        // Match that exact inset on the far right of the lyric pane so the
        // seek-track start and lyric-pane end are mirror edges.
        val seekEdgeInset = 30.dp
        val paneWidth = (maxWidth - horizontalInset * 2 - paneGap) / 2
        Row(
            Modifier.fillMaxSize().padding(horizontal = horizontalInset, vertical = 12.dp).offset(x = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(paneGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧播放区：以整栏高度统一分配封面、进度、控件和频谱的垂直间距。
            // 不再让封面占满剩余权重空间，避免歌曲信息和控制区紧贴封面。
            BoxWithConstraints(
                Modifier.width(paneWidth).fillMaxHeight()
            ) {
                val coverSize = minOf(maxHeight * .50f, maxWidth * .98f)
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 上半区只放封面和歌曲信息，避免播放控件紧贴封面。
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (artwork != null) {
                            Image(
                                artwork.asImageBitmap(),
                                contentDescription = "专辑封面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(coverSize)
                                    .shadow(20.dp, RoundedCornerShape(18.dp))
                                    .clip(RoundedCornerShape(18.dp))
                            )
                        } else {
                            Box(
                                Modifier.size(coverSize)
                                    .shadow(20.dp, RoundedCornerShape(18.dp))
                                    .clip(RoundedCornerShape(18.dp)).background(colors.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) { Text("千千静听", color = colors.onSurfaceVariant, fontSize = 20.sp) }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                title.ifBlank { "千千静听" },
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                artist.ifBlank { "未知艺术家" },
                                color = Color.White.copy(alpha = .72f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 在歌曲信息与进度条之间保留独立呼吸区，不再平均挤压所有控件。
                    Spacer(Modifier.weight(1f))

                    // 进度轨道起点距左边缘 30dp；歌词区右边缘使用同样的 30dp 对称留白。
                    Row(Modifier.fillMaxWidth(.78f).align(Alignment.CenterHorizontally).offset(y = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            formatLandscapeTime(position),
                            color = Color.White.copy(alpha = .75f),
                            fontSize = 10.sp,
                            modifier = Modifier.width(seekEdgeInset),
                            textAlign = TextAlign.Start,
                            maxLines = 1
                        )
                        Slider(
                            value = position.coerceIn(0L, maxPosition).toFloat(),
                            onValueChange = { onSeek(it.toLong()) },
                            valueRange = 0f..maxPosition.toFloat(),
                            modifier = Modifier.weight(1f).height(14.dp),
                            track = { sliderState -> SliderDefaults.Track(sliderState = sliderState, modifier = Modifier.height(2.dp)) },
                            thumb = {},
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = .32f))
                        )
                        Text(
                            formatLandscapeTime(duration),
                            color = Color.White.copy(alpha = .75f),
                            fontSize = 10.sp,
                            modifier = Modifier.width(seekEdgeInset),
                            textAlign = TextAlign.End,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(11.dp))

                    // 六个操作位等宽分布在播放栏内，统一触控中心线；主播放键仅略大，
                    // 不再按窄栏宽度压缩所有按钮，也不让按钮彼此挤成一团。
                    Row(
                        Modifier.fillMaxWidth(.78f).align(Alignment.CenterHorizontally).offset(y = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f).height(34.dp).clickable(onClick = onShuffle), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Shuffle, "随机播放", tint = if (shuffleEnabled) Color(0xFFFFC36A) else Color.White.copy(alpha = .82f), modifier = Modifier.size(15.dp))
                        }
                        Box(Modifier.weight(1f).height(34.dp).clickable { onControl("prev") }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.weight(1f).height(34.dp).clickable { onControl("play") }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    "播放/暂停", tint = Color.White, modifier = Modifier.size(17.dp))
                            }
                        }
                        Box(Modifier.weight(1f).height(34.dp).clickable { onControl("next") }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.weight(1f).height(34.dp).clickable(onClick = onRepeat), contentAlignment = Alignment.Center) {
                            Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                "循环模式", tint = if (repeatMode != Player.REPEAT_MODE_OFF) Color(0xFFFFC36A) else Color.White.copy(alpha = .82f),
                                modifier = Modifier.size(15.dp))
                        }
                        Box(Modifier.weight(1f).height(34.dp).clickable(onClick = onToggleFavorite), contentAlignment = Alignment.Center) {
                            Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                "喜欢", tint = if (isFavorite) Color(0xFFFF6B81) else Color.White,
                                modifier = Modifier.size(15.dp))
                        }
                    }
                    Spacer(Modifier.height(9.dp))

                    // 频谱扩大到播放区的 96%，保留 68dp 高度，避免视觉上退化成细装饰条。
                    Box(Modifier.fillMaxWidth(.88f).align(Alignment.CenterHorizontally).height(68.dp).clickable {
                        val modes = listOf("spectrum", "scope", "dream")
                        val next = modes[(modes.indexOf(visualizerMode).coerceAtLeast(0) + 1) % modes.size]
                        visualizerMode = next
                        visualizerPrefs.edit().putString("visualizer_mode", next).apply()
                    }.padding(horizontal = 2.dp, vertical = 1.dp)) {
                        val isScope = visualizerMode == "scope"
                        val values = when (visualizerMode) {
                            "scope" -> if (waveform.isEmpty()) List(64) { .08f } else List(64) { i -> kotlin.math.abs(waveform[(i * waveform.size / 64).coerceIn(0, waveform.lastIndex)]) }
                            "dream" -> if (spectrum.isEmpty()) List(64) { i -> .12f + ((i * 17 + 9) % 50) / 100f } else List(64) { i -> (spectrum[i % spectrum.size] * (0.72f + (i % 5) * .07f)).coerceIn(0f, 1f) }
                            else -> if (spectrum.isEmpty()) List(64) { i -> .10f + ((i * 29 + 13) % 48) / 100f } else List(64) { i -> spectrum.getOrElse(i % spectrum.size) { .15f } }
                        }
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = if (isScope) Alignment.CenterVertically else Alignment.Bottom) {
                            values.forEach { raw ->
                                val height = (raw * if (isPlaying) pulse else .48f).coerceIn(.06f, .96f)
                                val brush = when (visualizerMode) {
                                    "scope" -> Brush.verticalGradient(listOf(Color(0xAA6FD6D1), Color(0xAA3E9FAE)))
                                    "dream" -> Brush.verticalGradient(listOf(Color(0xBCEB9C45), Color(0xBCEB5E73), Color(0xBC8666D8)))
                                    else -> Brush.verticalGradient(listOf(colors.primary.copy(alpha = .92f), colors.secondary.copy(alpha = .72f)))
                                }
                                Box(Modifier.weight(1f).fillMaxHeight(height).background(brush, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)))
                            }
                        }
                    }
                }
            }

            // 歌词区右边缘向内收 seekEdgeInset，与进度条轨道左边缘形成镜像留白。
            Column(Modifier.width(paneWidth - seekEdgeInset).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                if (lyricLines.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可显示的歌词", color = Color.White.copy(alpha = .75f), fontSize = 16.sp)
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                vertical = (maxHeight / 2 - 24.dp).coerceAtLeast(40.dp),
                                horizontal = 12.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            itemsIndexed(lyricLines) { index, line ->
                                Text(
                                    line,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                    color = if (index == activeLyricIndex) colors.primary else Color.White.copy(alpha = .58f),
                                    fontSize = if (index == activeLyricIndex) 29.sp else 20.sp,
                                    lineHeight = if (index == activeLyricIndex) 40.sp else 30.sp,
                                    fontWeight = if (index == activeLyricIndex) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                        // 让歌词从画面上下缘自然淡出，不再像被硬边裁掉。
                        Box(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(58.dp)
                                .background(Brush.verticalGradient(listOf(Color(0xFF17151A).copy(alpha = .38f), Color.Transparent)))
                        )
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(58.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF17151A).copy(alpha = .48f))))
                        )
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
