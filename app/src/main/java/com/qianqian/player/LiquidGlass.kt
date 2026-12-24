package com.qianqian.player

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Root-coordinate-aware scene source used by the floating navigation lens.
 * The recorded page scene and capsule are siblings, so their origins must be
 * reconciled before sampling the scene into the capsule's local render target.
 */
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var originInRoot by mutableStateOf(Offset.Zero)
}

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

@Composable
fun Modifier.liquidGlassBackdropSurface(darkMode: Boolean): Modifier {
    val backdrop = LocalLiquidGlassBackdrop.current
    val density = LocalDensity.current
    val blurRadius = with(density) { 19.dp.toPx() }
    val highlightWidth = with(density) { 1.15.dp.toPx() }
    val capsuleShape = remember { RoundedCornerShape(32.dp) }
    val position = remember { mutableStateOf(Offset.Zero) }
    val lensShader = remember {
        if (Build.VERSION.SDK_INT >= 33) LiquidGlassLensShader() else null
    }

    return this
        .onGloballyPositioned { coordinates -> position.value = coordinates.positionInRoot() }
        .clip(capsuleShape)
        .drawWithContent {
            val source = backdrop
            if (source != null) {
                val sceneOffset = position.value - source.originInRoot
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    val effect = if (Build.VERSION.SDK_INT >= 33 && lensShader != null) {
                        lensShader.createEffect(size.width, size.height, blurRadius)
                    } else {
                        RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP)
                    }
                    paint.setRenderEffect(effect)
                    drawIntoCanvas { canvas ->
                        val saveCount = canvas.nativeCanvas.saveLayer(
                            0f, 0f, size.width, size.height, paint
                        )
                        try {
                            translate(-sceneOffset.x, -sceneOffset.y) {
                                drawLayer(source.layer)
                            }
                        } finally {
                            canvas.nativeCanvas.restoreToCount(saveCount)
                        }
                    }
                } else {
                    translate(-sceneOffset.x, -sceneOffset.y) {
                        drawLayer(source.layer)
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
                size = androidx.compose.ui.geometry.Size(
                    size.width - 2 * highlightWidth,
                    size.height * 0.43f
                ),
                style = Stroke(width = highlightWidth * 0.55f)
            )
            drawContent()
        }
}

/**
 * API 33+ runtime shader: the blurred live scene is displaced along the rounded
 * capsule's edge normal to create a restrained lens/refraction rim.
 */
private class LiquidGlassLensShader {
    private val shader = RuntimeShader(SOURCE)
    private var cachedBlurRadius = Float.NaN
    private var cachedBlur: RenderEffect? = null

    fun createEffect(width: Float, height: Float, blurRadius: Float): RenderEffect {
        shader.setFloatUniform("surfaceSize", width, height)
        shader.setFloatUniform("cornerRadius", height * 0.5f)
        shader.setFloatUniform("refractionPx", 3.2f)
        shader.setFloatUniform("edgeWidthPx", 18f)
        shader.setFloatUniform("rimStrength", 0.12f)

        val blur = if (cachedBlur == null || cachedBlurRadius != blurRadius) {
            RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP).also {
                cachedBlur = it
                cachedBlurRadius = blurRadius
            }
        } else cachedBlur!!
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "child")
        return RenderEffect.createChainEffect(lens, blur)
    }

    private companion object {
        const val SOURCE = """
            uniform shader child;
            uniform float2 surfaceSize;
            uniform float cornerRadius;
            uniform float refractionPx;
            uniform float edgeWidthPx;
            uniform float rimStrength;

            float roundedBoxDistance(float2 p) {
                float2 halfSize = max(surfaceSize * 0.5, float2(1.0));
                float radius = clamp(cornerRadius, 0.0, min(halfSize.x, halfSize.y));
                float2 q = abs(p - halfSize) - halfSize + radius;
                return length(max(q, float2(0.0))) +
                    min(max(q.x, q.y), 0.0) - radius;
            }

            half4 main(float2 position) {
                float distance = roundedBoxDistance(position);
                float edgeDepth = clamp(-distance / max(edgeWidthPx, 1.0), 0.0, 1.0);
                float edgeWeight = (1.0 - edgeDepth) * (1.0 - edgeDepth);
                float2 gradient = float2(
                    roundedBoxDistance(position + float2(1.0, 0.0)) -
                        roundedBoxDistance(position - float2(1.0, 0.0)),
                    roundedBoxDistance(position + float2(0.0, 1.0)) -
                        roundedBoxDistance(position - float2(0.0, 1.0))
                );
                float2 normal = gradient / max(length(gradient), 0.0001);
                float2 samplePosition = clamp(
                    position - normal * refractionPx * edgeWeight,
                    float2(0.0),
                    surfaceSize
                );
                half4 color = child.eval(samplePosition);
                float rim = exp(-abs(distance) / max(edgeWidthPx * 0.28, 1.0));
                float highlight = 0.4 + 0.6 * clamp(
                    dot(normal, float2(-0.45, -0.9)) * 0.5 + 0.5,
                    0.0, 1.0
                );
                color.rgb += half3(rim * rimStrength * highlight) * color.a;
                return color;
            }
        """
    }
}
