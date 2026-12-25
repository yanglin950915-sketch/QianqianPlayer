package com.qianqian.player

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Shared Soft Light Glass material tokens.
 *
 * The material tint is deliberately independent from light/dark app theme.
 * Theme changes only affect foreground content; this avoids the glass itself
 * jumping between unrelated white and blue surfaces.
 */
private val GlassTop = Color(0xEAFBFDFF)
private val GlassMid = Color(0xDDEBF1F6)
private val GlassBottom = Color(0xE8F5F8FA)
private val GlassRimTop = Color(0xF7FFFFFF)
private val GlassRimBottom = Color(0x6693A4B4)

internal fun Modifier.softLightGlass(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp),
    elevation: Dp = 8.dp
): Modifier = this
    .shadow(elevation, shape, clip = false, ambientColor = Color(0x260D1B2A), spotColor = Color(0x300D1B2A))
    .clip(shape)
    .background(
        Brush.linearGradient(
            colors = listOf(GlassTop, GlassMid, GlassBottom, Color(0xEAF9FBFD)),
            start = Offset.Zero,
            end = Offset(900f, 900f)
        ),
        shape
    )
    // Diffused top-left light is drawn behind content, never over text or controls.
    .drawBehind {
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f), Color.Transparent),
                start = Offset.Zero,
                end = Offset(size.width * 0.88f, size.height * 0.72f)
            )
        )
    }
    .border(
        BorderStroke(
            1.dp,
            Brush.verticalGradient(listOf(GlassRimTop, GlassRimBottom, Color(0x559AAAB8)))
        ),
        shape
    )

/**
 * Dialogs are a thicker regular-glass layer: the system blurs and dims the
 * window behind them, while the dialog face remains stable for readable text.
 */
@Composable
internal fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(28.dp),
    containerColor: Color = Color(0xF4F3F7FA),
    iconContentColor: Color = Color(0xFF435466),
    titleContentColor: Color = Color(0xFF202832),
    textContentColor: Color = Color(0xFF4F5C69),
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties()
) {
    val dialogTitle: @Composable () -> Unit = {
        GlassDialogWindowEffect()
        title?.invoke()
    }
    val dialogText: @Composable () -> Unit = {
        if (title == null) GlassDialogWindowEffect()
        text?.invoke()
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = if (title == null) null else dialogTitle,
        text = if (text == null) null else dialogText,
        shape = shape,
        // All shared glass dialogs use the same neutral frosted face in both themes.
        // Foreground contrast is kept dark because this material remains light.
        containerColor = Color(0xF4F3F7FA),
        iconContentColor = Color(0xFF435466),
        titleContentColor = Color(0xFF202832),
        textContentColor = Color(0xFF4F5C69),
        tonalElevation = tonalElevation,
        properties = properties
    )
}

@Composable
internal fun GlassDialogWindowEffect() {
    val view = LocalView.current
    SideEffect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val window = (view as? DialogWindowProvider)?.window
                ?: (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                runCatching {
                    window.addFlags(
                        WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                            WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    )
                    window.setDimAmount(0.20f)
                    window.attributes = window.attributes.apply { blurBehindRadius = 44 }
                }
            }
        }
    }
}

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp),
    padding: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier.softLightGlass(shape, elevation = 14.dp).padding(padding),
        content = content
    )
}

@Composable
internal fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.softLightGlass(shape, elevation = 16.dp),
        shape = shape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null,
        content = content
    )
}
