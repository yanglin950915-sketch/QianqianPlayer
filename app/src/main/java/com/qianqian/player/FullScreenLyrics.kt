package com.qianqian.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Full-screen, touch-first lyric view replacing the old desktop lyric window. */
@Composable
internal fun FullScreenLyricsDialog(
    title: String,
    artist: String,
    lines: List<String>,
    activeIndex: Int,
    onLyricsSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val listState = rememberLazyListState()
    val dialogView = LocalView.current
    val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
    DisposableEffect(dialogWindow) {
        val window = dialogWindow
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (window != null) WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(enabled = true) { onDismiss() }
    LaunchedEffect(activeIndex, lines.size) {
        if (activeIndex in lines.indices) listState.animateScrollToItem(activeIndex)
    }
    val dark = MaterialTheme.colorScheme.surface.red < 0.35f
    val background = if (dark) {
        listOf(Color(0xF5161B22), Color(0xF51D242D), Color(0xF510141A))
    } else {
        listOf(Color(0xF8F7F9FC), Color(0xF1EDF2F6), Color(0xF8FAFBFD))
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        GlassDialogWindowEffect()
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(background))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).clickable { }) {
                        Text(
                            title.ifBlank { "千千静听" },
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = AppTypography.sectionTitle,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            artist.ifBlank { "全屏歌词" },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = AppTypography.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onLyricsSync) {
                        Icon(Icons.Default.Tune, contentDescription = "歌词同步设置", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (lines.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无可显示的歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            vertical = 36.dp,
                            horizontal = 12.dp
                        )
                    ) {
                        itemsIndexed(lines) { index, line ->
                            Text(
                                line,
                                modifier = Modifier.fillMaxWidth().clickable { },
                                color = if (index == activeIndex) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = if (index == activeIndex) AppTypography.lyricActive else AppTypography.lyricSecondary,
                                lineHeight = if (index == activeIndex) 34.sp else 27.sp,
                                fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}
