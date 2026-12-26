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
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** Semantic type scale shared by the whole app. Compact labels never fall below 10sp. */
internal object AppTypography {
    val micro = 10.sp
    val caption = 11.sp
    val secondary = 12.sp
    val body = 14.sp
    val cardTitle = 15.sp
    val sectionTitle = 18.sp
    val pageTitle = 22.sp
    val lyricActive = 25.sp
    val lyricSecondary = 18.sp
    val material = Typography(
        displayLarge = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
        headlineLarge = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
        headlineMedium = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    )
}

/** Colors are resolved from the active Material theme, not hard-coded at call sites. */
internal data class GlassPalette(
    val textPrimary: Color,
    val textSecondary: Color,
    val icon: Color,
    val subtle: Color,
    val divider: Color,
    val contentSurface: Color,
    val dialogSurface: Color,
    val glassTop: Color,
    val glassMid: Color,
    val glassBottom: Color,
    val rimTop: Color,
    val rimBottom: Color,
    val shadow: Color,
    val isDark: Boolean
) {
    fun accentText(color: Color): Color {
        val amount = if (isDark) 0.42f else -0.28f
        return if (amount > 0f) Color(
            red = color.red + (1f - color.red) * amount,
            green = color.green + (1f - color.green) * amount,
            blue = color.blue + (1f - color.blue) * amount,
            alpha = color.alpha
        ) else Color(
            red = (color.red * (1f + amount)).coerceIn(0f, 1f),
            green = (color.green * (1f + amount)).coerceIn(0f, 1f),
            blue = (color.blue * (1f + amount)).coerceIn(0f, 1f),
            alpha = color.alpha
        )
    }
}

internal fun adaptiveAccent(color: Color, dark: Boolean): Color = if (!dark) color else Color(
    red = color.red + (1f - color.red) * 0.30f,
    green = color.green + (1f - color.green) * 0.30f,
    blue = color.blue + (1f - color.blue) * 0.30f,
    alpha = color.alpha
)

internal fun readableOn(color: Color): Color {
    fun contrast(a: Color, b: Color): Float {
        val high = maxOf(a.luminance(), b.luminance())
        val low = minOf(a.luminance(), b.luminance())
        return (high + 0.05f) / (low + 0.05f)
    }
    val white = Color.White
    val dark = Color(0xFF111318)
    return if (contrast(color, white) >= contrast(color, dark)) white else dark
}

@Composable
internal fun glassPalette(): GlassPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (dark) GlassPalette(
        textPrimary = Color(0xFFF3F6FA),
        textSecondary = Color(0xFFD0D8E1),
        icon = Color(0xFFE0E7EF),
        subtle = Color(0xFFB8C3CE),
        divider = Color(0x88FFFFFF),
        contentSurface = Color(0xE02A3038),
        dialogSurface = Color(0xF5262C34),
        glassTop = Color(0xD9323943),
        glassMid = Color(0xC92A3039),
        glassBottom = Color(0xD42B323B),
        rimTop = Color(0xCFFFFFFF),
        rimBottom = Color(0x668D9BAA),
        shadow = Color(0x66000000),
        isDark = true
    ) else GlassPalette(
        textPrimary = Color(0xFF202832),
        textSecondary = Color(0xFF465565),
        icon = Color(0xFF435466),
        subtle = Color(0xFF596B7C),
        divider = Color(0x6693A4B4),
        contentSurface = Color(0xDDF1F5F8),
        dialogSurface = Color(0xF4F3F7FA),
        glassTop = Color(0xDDFBFDFF),
        glassMid = Color(0xC9E7EEF4),
        glassBottom = Color(0xD4F4F8FA),
        rimTop = Color(0xF7FFFFFF),
        rimBottom = Color(0x6693A4B4),
        shadow = Color(0x300D1B2A),
        isDark = false
    )
}

@Composable
internal fun Modifier.softLightGlass(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp),
    elevation: Dp = 8.dp
): Modifier {
    val palette = glassPalette()
    return this
        .shadow(elevation, shape, clip = false, ambientColor = palette.shadow, spotColor = palette.shadow)
        .clip(shape)
        .background(
            Brush.linearGradient(
                colors = listOf(palette.glassTop, palette.glassMid, palette.glassBottom),
                start = Offset.Zero,
                end = Offset(900f, 900f)
            ),
            shape
        )
        .drawBehind {
            drawRect(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (palette.isDark) 0.17f else 0.30f),
                        Color.White.copy(alpha = if (palette.isDark) 0.06f else 0.07f),
                        Color.Transparent
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.88f, size.height * 0.72f)
                )
            )
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, palette.rimBottom.copy(alpha = if (palette.isDark) 0.30f else 0.22f)),
                    startY = size.height * 0.62f,
                    endY = size.height
                )
            )
        }
        .border(
            BorderStroke(1.dp, Brush.verticalGradient(listOf(palette.rimTop, palette.rimBottom))),
            shape
        )
}

/** Dialogs use a thicker regular-glass surface with mode-matched text, fields and actions. */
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
    containerColor: Color = Color.Unspecified,
    iconContentColor: Color = Color.Unspecified,
    titleContentColor: Color = Color.Unspecified,
    textContentColor: Color = Color.Unspecified,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties()
) {
    val palette = glassPalette()
    val dialogTitle: @Composable () -> Unit = {
        GlassDialogWindowEffect()
        title?.invoke()
    }
    val dialogText: @Composable () -> Unit = {
        if (title == null) GlassDialogWindowEffect()
        text?.invoke()
    }
    val accent = MaterialTheme.colorScheme.primary
    val scheme = if (palette.isDark) darkColorScheme(
        primary = palette.accentText(accent),
        onPrimary = Color(0xFF17130F),
        secondary = palette.accentText(accent),
        onSecondary = Color(0xFF17130F),
        background = palette.dialogSurface,
        onBackground = palette.textPrimary,
        surface = palette.dialogSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.contentSurface,
        onSurfaceVariant = palette.textSecondary,
        outline = if (palette.isDark) Color(0xFFB0BBC7) else Color(0xFF65717D),
        outlineVariant = if (palette.isDark) Color(0xFF84919F) else Color(0xFF8996A4)
    ) else lightColorScheme(
        primary = palette.accentText(accent),
        onPrimary = Color.White,
        secondary = palette.accentText(accent),
        onSecondary = Color.White,
        background = palette.dialogSurface,
        onBackground = palette.textPrimary,
        surface = palette.dialogSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.contentSurface,
        onSurfaceVariant = palette.textSecondary,
        outline = Color(0xFF65717D),
        outlineVariant = Color(0xFF8996A4)
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier.softLightGlass(shape, elevation = 18.dp),
            dismissButton = dismissButton,
            icon = icon,
            title = if (title == null) null else dialogTitle,
            text = if (text == null) null else dialogText,
            shape = shape,
            containerColor = Color.Transparent,
            iconContentColor = iconContentColor.takeUnless { it == Color.Unspecified } ?: palette.icon,
            titleContentColor = titleContentColor.takeUnless { it == Color.Unspecified } ?: palette.textPrimary,
            textContentColor = textContentColor.takeUnless { it == Color.Unspecified } ?: palette.textSecondary,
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
    val palette = glassPalette()
    Box(modifier.softLightGlass(shape, elevation = 14.dp).padding(padding)) {
        CompositionLocalProvider(
            LocalContentColor provides palette.textPrimary,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary)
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
    val palette = glassPalette()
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
                LocalContentColor provides palette.textPrimary,
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary)
            ) {
                content()
            }
        }
    )
}
