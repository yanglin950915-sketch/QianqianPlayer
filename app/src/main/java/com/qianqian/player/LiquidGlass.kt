package com.qianqian.player

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asFrameworkPaint
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * A live, region-sampled glass surface for the floating navigation capsule.
 *
 * The scene is recorded by the host GraphicsLayer and sampled at this surface's
 * root position. Blur is applied only to the sampled scene, not to the capsule's
 * icons or labels. This is an independent implementation; no GPL source is copied.
 */
val LocalLiquidGlassBackdrop = staticCompositionLocalOf<GraphicsLayer?> { null }

@Composable
fun Modifier.liquidGlassBackdropSurface(darkMode: Boolean): Modifier {
    val backdrop = LocalLiquidGlassBackdrop.current
    val density = LocalDensity.current
    val blurRadius = with(density) { 19.dp.toPx() }
    val highlightWidth = with(density) { 1.15.dp.toPx() }
    val capsuleShape = remember { RoundedCornerShape(32.dp) }
    val position = remember { mutableStateOf(Offset.Zero) }

    return this
        .onGloballyPositioned { coordinates -> position.value = coordinates.positionInRoot() }
        .clip(capsuleShape)
        .drawWithContent {
            val scene = backdrop
            if (scene != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val paint = Paint()
                    paint.asFrameworkPaint().apply {
                        isAntiAlias = true
                        renderEffect = RenderEffect.createBlurEffect(
                            blurRadius,
                            blurRadius,
                            Shader.TileMode.CLAMP
                        )
                    }
                    drawIntoCanvas { canvas ->
                        canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
                        translate(-position.value.x, -position.value.y) {
                            drawLayer(scene)
                        }
                        canvas.restore()
                    }
                } else {
                    translate(-position.value.x, -position.value.y) {
                        drawLayer(scene)
                    }
                }
            }

            val tintTop = if (darkMode) Color(0x66343B48) else Color(0x99FFFFFF)
            val tintBottom = if (darkMode) Color(0x44303947) else Color(0x66DCE8F3)
            drawRect(Brush.verticalGradient(listOf(tintTop, tintBottom)))
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (darkMode) 0.48f else 0.88f),
                        Color.White.copy(alpha = if (darkMode) 0.08f else 0.22f),
                        Color.White.copy(alpha = if (darkMode) 0.20f else 0.42f)
                    )
                ),
                style = Stroke(width = highlightWidth)
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (darkMode) 0.30f else 0.62f), Color.Transparent)
                ),
                topLeft = Offset(highlightWidth, highlightWidth),
                size = androidx.compose.ui.geometry.Size(size.width - 2 * highlightWidth, size.height * 0.43f),
                style = Stroke(width = highlightWidth * 0.55f)
            )
            drawContent()
        }
}
