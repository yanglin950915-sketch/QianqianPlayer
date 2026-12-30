package com.qianqian.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Full-screen lyrics rendered in the Activity Compose window, not a separate Dialog window. */
@Composable
internal fun FullScreenLyricsDialog(
    title: String,
    artist: String,
    artwork: android.graphics.Bitmap?,
    lines: List<String>,
    activeIndex: Int,
    onLyricsSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val view = LocalView.current
    val activityWindow = remember(view) {
        var context: Context? = view.context
        while (context is ContextWrapper) {
            if (context is Activity) return@remember context.window
            context = context.baseContext
        }
        (context as? Activity)?.window
    }
    val density = LocalDensity.current
    val statusBarTopInset = with(density) {
        (ViewCompat.getRootWindowInsets(view)
            ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0).toDp()
    }

    // This is the same Window that draws the underlying player and system bars.
    // Drawing the overlay here avoids the white status-bar strip produced by Dialog windows.
    DisposableEffect(activityWindow) {
        val window = activityWindow
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN
            )
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
            bars.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.show(WindowInsetsCompat.Type.statusBars())
            bars.hide(WindowInsetsCompat.Type.navigationBars())
        }
        onDispose {
            if (window != null) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.show(
                    WindowInsetsCompat.Type.statusBars() or
                        WindowInsetsCompat.Type.navigationBars()
                )
                bars.isAppearanceLightStatusBars = true
                bars.isAppearanceLightNavigationBars = true
            }
        }
    }

    BackHandler(enabled = true, onBack = onDismiss)
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex, lines.size) {
        if (activeIndex in lines.indices) {
            listState.animateScrollToItem(activeIndex)
            val layout = listState.layoutInfo
            val activeItem = layout.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            if (activeItem != null) {
                val centeredOffset = (layout.viewportSize.height - activeItem.size) / 2
                listState.animateScrollBy(activeItem.offset - centeredOffset.toFloat())
            }
        }
    }
    val coverTint = remember(artwork) { artworkDominantColor(artwork) }
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val entranceScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.985f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
        label = "lyrics-overlay-entrance"
    )

    Box(
        Modifier.fillMaxSize()
            .background(Color.Transparent)
            .graphicsLayer {
                scaleX = entranceScale
                scaleY = entranceScale
                alpha = entranceScale
            }
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { scaleX = 1.18f; scaleY = 1.18f }
                    .blur(42.dp)
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        coverTint.copy(alpha = .84f),
                        coverTint.copy(alpha = .92f),
                        Color(0xE610141B)
                    )
                )
            )
        )
        Column(
            Modifier.fillMaxSize()
                .padding(horizontal = 20.dp)
                .padding(top = statusBarTopInset + 16.dp, bottom = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title.ifBlank { "千千静听" },
                        color = Color.White,
                        fontSize = AppTypography.sectionTitle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        artist.ifBlank { "全屏歌词" },
                        color = Color.White.copy(alpha = .78f),
                        fontSize = AppTypography.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onLyricsSync) {
                    Icon(Icons.Default.Tune, contentDescription = "歌词同步设置", tint = Color.White)
                }
            }
            if (lines.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无可显示的歌词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            vertical = (maxHeight / 2 - 22.dp).coerceAtLeast(40.dp),
                            horizontal = 12.dp
                        )
                    ) {
                        itemsIndexed(lines) { index, line ->
                            Text(
                                line,
                                modifier = Modifier.fillMaxWidth(),
                                color = if (index == activeIndex) MaterialTheme.colorScheme.primary
                                    else Color.White.copy(alpha = .76f),
                                fontSize = if (index == activeIndex) AppTypography.lyricActive
                                    else AppTypography.lyricSecondary,
                                lineHeight = if (index == activeIndex) 34.sp else 27.sp,
                                fontWeight = if (index == activeIndex) FontWeight.Bold
                                    else FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    // 只在歌词可视区域边缘做柔和渐隐；背景仍完整铺到系统状态栏下方。
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(64.dp)
                            .background(Brush.verticalGradient(listOf(coverTint.copy(alpha = .34f), Color.Transparent)))
                    )
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE610141B).copy(alpha = .42f))))
                    )
                }
            }
        }
    }
}
