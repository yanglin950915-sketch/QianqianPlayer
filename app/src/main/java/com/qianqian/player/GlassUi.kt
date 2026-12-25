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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * One visual language for every frosted surface.
 * Glass tint is intentionally stable across light/dark mode; content placed on
 * this light, translucent material always uses the same high-contrast ink.
 */
internal object GlassPalette {
    val textPrimary = Color(0xFF202832)
    val textSecondary = Color(0xFF465565)
    val icon = Color(0xFF435466)
    val subtle = Color(0xFF65717D)
    val divider = Color(0x2693A4B4)
    val contentSurface = Color(0xDDF1F5F8)
    val dialogSurface = Color(0xF4F3F7FA)

    /** Darker semantic accent for small text on pale glass; icon accents remain unchanged. */
    fun accentText(color: Color): Color = Color(
        red = (color.red * 0.72f).coerceIn(0f, 1f),
        green = (color.green * 0.72f).coerceIn(0f, 1f),
        blue = (color.blue * 0.72f).coerceIn(0f, 1f),
        alpha = color.alpha
    )
}

private val GlassTop = Color(0xDDFBFDFF)
private val GlassMid = Color(0xC9E7EEF4)
private val GlassBottom = Color(0xD4F4F8FA)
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
    .drawBehind {
        // A broad soft reflection and a restrained lower-edge shade create depth
        // without drawing over labels, artwork, progress indicators, or controls.
        drawRect(
            Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.07f), Color.Transparent),
                start = Offset.Zero,
                end = Offset(size.width * 0.88f, size.height * 0.72f)
            )
        )
        drawRect(
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0x1493A4B4)),
                startY = size.height * 0.62f,
                endY = size.height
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
 * Dialogs are a thicker regular-glass layer. The window behind is dimmed and
 * blurred where Android supports it; the dialog face and its text stay stable.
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
    containerColor: Color = GlassPalette.dialogSurface,
    iconContentColor: Color = GlassPalette.icon,
    titleContentColor: Color = GlassPalette.textPrimary,
    textContentColor: Color = GlassPalette.textSecondary,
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
    val accent = MaterialTheme.colorScheme.primary
    val glassDialogColors = lightColorScheme(
        primary = GlassPalette.accentText(accent),
        onPrimary = Color.White,
        secondary = GlassPalette.accentText(accent),
        onSecondary = Color.White,
        background = GlassPalette.dialogSurface,
        onBackground = GlassPalette.textPrimary,
        surface = GlassPalette.dialogSurface,
        onSurface = GlassPalette.textPrimary,
        surfaceVariant = GlassPalette.contentSurface,
        onSurfaceVariant = GlassPalette.textSecondary,
        outline = Color(0xFF8796A5),
        outlineVariant = Color(0xFFD3DCE4)
    )
    MaterialTheme(colorScheme = glassDialogColors) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            icon = icon,
            title = if (title == null) null else dialogTitle,
            text = if (text == null) null else dialogText,
            shape = shape,
            containerColor = GlassPalette.dialogSurface,
            iconContentColor = GlassPalette.icon,
            titleContentColor = GlassPalette.textPrimary,
            textContentColor = GlassPalette.textSecondary,
            tonalElevation = tonalElevation,
            properties = properties
        )
    }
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
        modifier.softLightGlass(shape, elevation = 14.dp).padding(padding)
    ) {
        CompositionLocalProvider(
            LocalContentColor provides GlassPalette.textPrimary,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(color = GlassPalette.textPrimary)
        ) {
            content()
        }
    }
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
        content = {
            CompositionLocalProvider(
                LocalContentColor provides GlassPalette.textPrimary,
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(color = GlassPalette.textPrimary)
            ) {
                content()
            }
        }
    )
}
