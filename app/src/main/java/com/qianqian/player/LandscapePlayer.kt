package com.qianqian.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.ui.graphics.graphicsLayer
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
    val accent = colors.primary
    val visualizerPrefs = remember(context) { context.getSharedPreferences("qianqian_player", Context.MODE_PRIVATE) }
    var visualizerMode by remember(context) { mutableStateOf(visualizerPrefs.getString("visualizer_mode", "spectrum") ?: "spectrum") }
    val spectrumAnimation = androidx.compose.animation.core.rememberInfiniteTransition(label = "landscape-spectrum")
    val pulse by spectrumAnimation.animateFloat(initialValue = .7f, targetValue = 1f, animationSpec = androidx.compose.animation.core.infiniteRepeatable<Float>(animation = androidx.compose.animation.core.tween<Float>(520), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "landscape-spectrum-pulse")
    val vinylRotation by spectrumAnimation.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 9000,
                easing = androidx.compose.animation.core.LinearEasing
            )
        ),
        label = "landscape-vinyl-rotation"
    )
    BackHandler { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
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
            Modifier.fillMaxSize().padding(start = 36.dp, end = 22.dp, top = 30.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // The left control deck floats above the artwork-derived lyric background.
            Column(
                Modifier.weight(0.88f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth(0.96f).weight(1f), contentAlignment = Alignment.Center) {
                    // Treat the sleeve and vinyl as one centered composition. The record is
                    // positioned relative to the sleeve, not independently against the parent.
                    val coverSize = minOf(maxHeight * .90f, maxWidth * .62f)
                    Box(
                        Modifier.width(coverSize * 1.38f).height(coverSize),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier.size(coverSize * .92f).graphicsLayer { rotationZ = vinylRotation }.align(Alignment.CenterEnd)
                                .offset(x = -(coverSize * .06f))
                                .shadow(12.dp, CircleShape)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(Color(0xFF66616A), Color(0xFF29262D), Color(0xFF09090C))
                                    )
                                )
                                .border(5.dp, Color(0xFF08080A), CircleShape)
                        ) {
                            Box(
                                Modifier.size(coverSize * .20f).align(Alignment.Center)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(colors.primary.copy(alpha = .95f), colors.primary.copy(alpha = .48f))
                                        )
                                    )
                                    .border(2.dp, Color.White.copy(alpha = .24f), CircleShape)
                            )
                        }
                        if (artwork != null) {
                            Image(
                                artwork.asImageBitmap(),
                                contentDescription = "专辑封面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(coverSize).align(Alignment.CenterStart)
                                    .shadow(20.dp, RoundedCornerShape(16.dp))
                                    .clip(RoundedCornerShape(16.dp))
                            )
                        } else {
                            Box(
                                Modifier.size(coverSize).align(Alignment.CenterStart)
                                    .shadow(20.dp, RoundedCornerShape(16.dp))
                                    .clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) { Text("千千静听", color = colors.onSurfaceVariant, fontSize = 20.sp) }
                        }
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
                            modifier = Modifier.weight(1f).height(20.dp),
                            track = { sliderState -> SliderDefaults.Track(sliderState = sliderState, modifier = Modifier.height(2.dp)) },
                            thumb = {},
                            colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = .30f))
                        )
                        Text(formatLandscapeTime(duration), color = Color.White.copy(alpha = .75f), fontSize = 10.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onShuffle) {
                        Icon(Icons.Default.Shuffle, "随机播放", tint = if (shuffleEnabled) accent else Color.White)
                    }
                    IconButton(onClick = { onControl("prev") }) {
                        Icon(Icons.Default.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Box(Modifier.size(58.dp).clip(CircleShape).background(accent)
                        .clickable { onControl("play") }, contentAlignment = Alignment.Center) {
                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            "播放/暂停", tint = colors.onPrimary, modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = { onControl("next") }) {
                        Icon(Icons.Default.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = onRepeat) {
                        Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            "循环模式", tint = if (repeatMode != Player.REPEAT_MODE_OFF) accent else Color.White)
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            "喜欢", tint = if (isFavorite) accent else Color.White)
                    }
                }
                Box(Modifier.fillMaxWidth().height(38.dp).clickable {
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
                                "scope" -> Brush.verticalGradient(listOf(accent.copy(alpha = .72f), accent.copy(alpha = .42f)))
                                "dream" -> Brush.verticalGradient(listOf(accent, colors.secondary, accent.copy(alpha = .48f)))
                                else -> Brush.verticalGradient(listOf(accent.copy(alpha = .95f), colors.secondary.copy(alpha = .72f)))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight(height).background(brush, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)))
                        }
                    }
                }
            }
            // Lyrics remain on the right, with the active line centered in the reading area.
            Column(Modifier.weight(1.12f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                if (lyricLines.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可显示的歌词", color = Color.White.copy(alpha = .75f), fontSize = 16.sp)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 28.dp, horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        itemsIndexed(lyricLines) { index, line ->
                            Text(
                                line,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                                color = if (index == activeLyricIndex) accent else Color.White.copy(alpha = .58f),
                                fontSize = if (index == activeLyricIndex) 25.sp else 18.sp,
                                lineHeight = if (index == activeLyricIndex) 35.sp else 27.sp,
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
