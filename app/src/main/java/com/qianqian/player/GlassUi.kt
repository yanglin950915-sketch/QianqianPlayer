package com.qianqian.player

import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** Semantic type scale shared by the whole app. Compact labels never fall below 10sp. */
internal object AppTypography {
    // Shared type scale: all text-bearing surfaces use the same readable hierarchy.
    val micro = 10.sp
    val caption = 12.sp
    val secondary = 13.sp
    val body = 14.sp
    val cardTitle = 16.sp
    val sectionTitle = 18.sp
    val pageTitle = 23.sp
    val lyricActive = 26.sp
    val lyricSecondary = 19.sp
    private val sans = FontFamily.SansSerif
    val material = Typography(
        displayLarge = TextStyle(fontFamily = sans, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
        headlineLarge = TextStyle(fontFamily = sans, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold),
        headlineMedium = TextStyle(fontFamily = sans, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontFamily = sans, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontFamily = sans, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontFamily = sans, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontFamily = sans, fontSize = 14.sp, lineHeight = 21.sp),
        bodyMedium = TextStyle(fontFamily = sans, fontSize = 13.sp, lineHeight = 19.sp),
        bodySmall = TextStyle(fontFamily = sans, fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontFamily = sans, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontFamily = sans, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = sans, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    )
}

internal object AppMotion {
    const val quickMs = 140
    const val standardMs = 210
    const val dialogMs = 260
    const val navigationMs = 340
    const val menuMs = 190
    const val emphasizedMs = 300
    const val spectrumPulseMs = 560
}

internal object AppShape {
    val card = 18.dp
    val dialog = 26.dp
    val menu = 16.dp
    val control = 12.dp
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
        val amount = -0.28f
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

/** Ensures foreground text remains readable over translucent surfaces. */
internal fun contrastSafeForeground(
    foreground: Color,
    background: Color,
    fallback: Color,
    minimumRatio: Float = 4.5f
): Color {
    fun ratio(a: Color, b: Color): Float {
        val high = maxOf(a.luminance(), b.luminance())
        val low = minOf(a.luminance(), b.luminance())
        return (high + 0.05f) / (low + 0.05f)
    }
    return if (ratio(foreground, background) >= minimumRatio) foreground else fallback
}

/**
 * Search fields sit over arbitrary user photos, so their input surface is intentionally
 * opaque and theme-aware rather than inheriting colors from the image behind the page.
 */
@Composable
internal fun adaptiveSearchFieldColors(): androidx.compose.material3.TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val container = if (dark) Color(0xFF252C35) else Color(0xFFF8FAFC)
    val text = if (dark) Color(0xFFF4F7FA) else Color(0xFF202832)
    val hint = if (dark) Color(0xFFB8C3CE) else Color(0xFF596B7A)
    val border = if (dark) Color(0xFF718091) else Color(0xFF9AA8B5)
    return androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = text,
        unfocusedTextColor = text,
        disabledTextColor = hint,
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        disabledContainerColor = container,
        cursorColor = scheme.primary,
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = border,
        disabledBorderColor = border.copy(alpha = 0.55f),
        focusedLeadingIconColor = hint,
        unfocusedLeadingIconColor = hint,
        disabledLeadingIconColor = hint.copy(alpha = 0.55f),
        focusedTrailingIconColor = hint,
        unfocusedTrailingIconColor = hint,
        disabledTrailingIconColor = hint.copy(alpha = 0.55f),
        focusedPlaceholderColor = hint,
        unfocusedPlaceholderColor = hint,
        disabledPlaceholderColor = hint.copy(alpha = 0.55f),
        focusedLabelColor = scheme.primary,
        unfocusedLabelColor = hint,
        disabledLabelColor = hint.copy(alpha = 0.55f)
    )
}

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
    return GlassPalette(
        // Surface hue and frost remain fixed; only the rim/shadow and
        // surrounding app foregrounds respond to the active theme.
        textPrimary = if (dark) Color(0xFFF3F6FA) else Color(0xFF202832),
        textSecondary = if (dark) Color(0xFFE0E7EE) else Color(0xFF344454),
        icon = if (dark) Color(0xFFE8EEF4) else Color(0xFF304557),
        subtle = if (dark) Color(0xFFD0DAE4) else Color(0xFF3D5062),
        divider = if (dark) Color(0x887E91A5) else Color(0x8893A4B4),
        contentSurface = if (dark) Color(0xF52A323D) else Color(0xF5F1F5F8),
        dialogSurface = if (dark) Color(0xFC252D37) else Color(0xFCF3F7FA),
        glassTop = if (dark) Color(0xF2434F5D) else Color(0xF2FBFDFF),
        glassMid = if (dark) Color(0xF036414F) else Color(0xF0E7EEF4),
        glassBottom = if (dark) Color(0xF42B3541) else Color(0xF4F4F8FA),
        rimTop = if (dark) Color(0xA8DDE8F2) else Color(0xF7FFFFFF),
        rimBottom = if (dark) Color(0x887E91A5) else Color(0x6693A4B4),
        shadow = if (dark) Color(0x55000000) else Color(0x300D1B2A),
        isDark = dark
    )
}

@Composable
internal fun Modifier.softLightGlass(
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(AppShape.card),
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
            // Broad, low-intensity specular bloom: gives the frosted surface depth
            // without turning text-bearing panels into a highly transparent clear glass.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.07f), Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.04f),
                    radius = size.maxDimension * 1.05f
                )
            )
            drawRect(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.30f),
                        Color.White.copy(alpha = 0.07f),
                        Color.Transparent
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.88f, size.height * 0.72f)
                )
            )
            drawRect(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, palette.rimBottom.copy(alpha = if (palette.isDark) 0.34f else 0.22f)),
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

/** Dialogs use a thicker frosted surface with foreground colors matched to that surface. */
@Composable
internal fun glassDialogColorScheme(): ColorScheme {
    val palette = glassPalette()
    val accent = MaterialTheme.colorScheme.primary
    return lightColorScheme(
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
}

@Composable
internal fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(AppShape.dialog),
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
    val scheme = glassDialogColorScheme()
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier.animateContentSize(animationSpec = tween(AppMotion.dialogMs)).softLightGlass(shape, elevation = 18.dp),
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
internal fun GlassAdaptiveAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    landscapeHeight: Dp?,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(AppShape.dialog),
    properties: DialogProperties = DialogProperties()
) {
    if (landscapeHeight == null) {
        GlassAlertDialog(
            onDismissRequest = onDismissRequest,
            confirmButton = confirmButton,
            modifier = modifier,
            dismissButton = dismissButton,
            title = title,
            text = text,
            shape = shape,
            properties = properties
        )
    } else {
        val palette = glassPalette()
        val scheme = glassDialogColorScheme()
        MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography) {
            Dialog(onDismissRequest = onDismissRequest, properties = properties) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(landscapeHeight)
                        .softLightGlass(shape, elevation = 18.dp)
                        .padding(24.dp)
                ) {
                    if (title != null) {
                        CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
                            title()
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    if (text != null) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            CompositionLocalProvider(LocalContentColor provides palette.textSecondary) {
                                text()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        confirmButton()
                        if (dismissButton != null) {
                            Spacer(Modifier.weight(1f))
                            dismissButton()
                        }
                    }
                }
            }
        }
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
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(AppShape.card),
    padding: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = glassPalette()
    Box(modifier.animateContentSize(animationSpec = tween(AppMotion.standardMs)).softLightGlass(shape, elevation = 14.dp).padding(padding)) {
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
    val shape = RoundedCornerShape(AppShape.menu)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.animateContentSize(animationSpec = tween(AppMotion.menuMs)).softLightGlass(shape, elevation = 16.dp),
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


/** Shared search field used by playlist, catalog and settings pages. */
@Composable
internal fun AppSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.height(52.dp),
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        colors = adaptiveSearchFieldColors(),
        textStyle = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = AppTypography.body),
        placeholder = { Text(placeholder, fontSize = AppTypography.body) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(21.dp)) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "清除搜索")
                    }
                }
                trailingActions()
            }
        }
    )
}
