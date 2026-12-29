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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.blur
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
    artwork: android.graphics.Bitmap?,
    lines: List<String>,
    activeIndex: Int,
    onLyricsSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val listState = rememberLazyListState()
    val dialogView = LocalView.current
    val context = LocalContext.current
    val activityWindow = remember(context) {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return@remember current.window
            current = current.baseContext
        }
        (current as? Activity)?.window
    }
    val density = LocalDensity.current
    val statusBarTopInset = with(density) {
        (ViewCompat.getRootWindowInsets(dialogView)
            ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0).toDp()
    }
    val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
    DisposableEffect(dialogWindow) {
        val window = dialogWindow
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                    android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
            )
            // Keep the status bar visible, but draw the lyric artwork/background
            // edge-to-edge behind it. Only the navigation bar remains hidden.
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = false
            bars.isAppearanceLightNavigationBars = false
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // A transparent status bar lets the page background continue behind
            // the system icons; do not fullscreen-hide it or Android adds a gap.
            bars.show(WindowInsetsCompat.Type.statusBars())
            bars.hide(WindowInsetsCompat.Type.navigationBars())
        }
        onDispose {
            if (window != null) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.show(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            }
        }
    }
    BackHandler(enabled = true) { onDismiss() }
    LaunchedEffect(activeIndex, lines.size) {
        if (activeIndex in lines.indices) listState.animateScrollToItem(activeIndex)
    }
    val coverTint = remember(artwork) { artworkDominantColor(artwork) }
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val entranceScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.965f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "lyrics-dialog-entrance"
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true, decorFitsSystemWindows = false)
    ) {
        // A Compose Dialog is a separate Window. Match the Activity's actual
        // window attributes (especially its edge-to-edge flags) and size the
        // dialog's parent to the Activity decor; setting transparent bar colors
        // alone leaves the platform's status-bar scrim visible on some devices.
        val dialogParentView = dialogView.parent as? View
        SideEffect {
            val activity = activityWindow
            val dialog = dialogWindow
            val parent = dialogParentView
            if (activity != null && dialog != null && parent != null) {
                val attributes = WindowManager.LayoutParams()
                attributes.copyFrom(activity.attributes)
                attributes.type = dialog.attributes.type
                attributes.dimAmount = dialog.attributes.dimAmount
                attributes.flags = dialog.attributes.flags
                dialog.attributes = attributes
                parent.layoutParams = ViewGroup.LayoutParams(
                    activity.decorView.width,
                    activity.decorView.height
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Transparent).graphicsLayer { scaleX = entranceScale; scaleY = entranceScale; alpha = entranceScale }) {
            if (artwork != null) {
                androidx.compose.foundation.Image(
                    bitmap = artwork.asImageBitmap(),
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.18f; scaleY = 1.18f }.blur(42.dp)
                )
            }
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(coverTint.copy(alpha = .84f), coverTint.copy(alpha = .92f), Color(0xE610141B)))
            ))
            Box(
                Modifier.fillMaxSize()
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 20.dp)
                    .padding(
                        top = statusBarTopInset + 16.dp,
                        bottom = 16.dp
                    )
            ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).clickable { }) {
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
                                    else Color.White.copy(alpha = .76f),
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
}
