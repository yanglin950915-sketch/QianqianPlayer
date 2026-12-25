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
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Shared Android-native glass treatment for dialogs and imported V7 skin panels.
 * Android 12+ gets system blur-behind when the device compositor supports it;
 * older devices retain the translucent layered-glass fallback.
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
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
    iconContentColor: Color = MaterialTheme.colorScheme.secondary,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        containerColor = containerColor.copy(alpha = containerColor.alpha.coerceAtMost(0.84f)),
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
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
                    window.setDimAmount(0.14f)
                    window.attributes = window.attributes.apply { blurBehindRadius = 30 }
                }
            }
        }
    }
}

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    padding: Dp = 12.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = MaterialTheme.colorScheme.surface.luminanceEstimate() < 0.42f
    // Keep enough transparency for the platform's blur-behind to remain visible.
    // The layered tint is also the fallback on devices that do not support blur.
    val top = if (dark) Color(0xB832271F) else Color(0xBDFEFDFC)
    val bottom = if (dark) Color(0x98211A15) else Color(0x98E9DCCF)
    Box(
        modifier
            .shadow(14.dp, shape, clip = false)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.34f else 0.76f),
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                    )
                ),
                shape
            )
            .padding(padding),
        content = content
    )
}

private fun Color.luminanceEstimate(): Float =
    (red * 0.2126f + green * 0.7152f + blue * 0.0722f)

@Composable
internal fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)
                    )
                )
            )
            .border(
                BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.52f), MaterialTheme.colorScheme.outline.copy(alpha = 0.24f))
                    )
                ),
                RoundedCornerShape(18.dp)
            ),
        shape = RoundedCornerShape(18.dp),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 14.dp,
        border = null,
        content = content
    )
}
