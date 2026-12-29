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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Records the content scene behind floating controls. The source is deliberately
 * separate from the navigation capsule so the glass never samples itself.
 */
class LiquidGlassBackdropState(val layer: GraphicsLayer) {
    var originInRoot by mutableStateOf(Offset.Zero)
}

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

@Composable
fun Modifier.liquidGlassBackdropSurface(
    darkMode: Boolean,
    shape: Shape = RoundedCornerShape(32.dp)
): Modifier {
    val backdrop = LocalLiquidGlassBackdrop.current
    val density = LocalDensity.current
    // A moderate physical blur preserves recognizable artwork and text movement beneath the lens.
    val blurRadius = with(density) { 26.dp.toPx() }
    val glassShape = remember(shape) { shape }
    val position = remember { mutableStateOf(Offset.Zero) }
    val glassLayer = rememberGraphicsLayer()
    val lensShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) LiquidGlassLensShader() else null
    }

    return this
        .onGloballyPositioned { coordinates -> position.value = coordinates.positionInRoot() }
        .clip(glassShape)
        .drawWithContent {
            val source = backdrop
            if (source != null) {
                val sceneOffset = position.value - source.originInRoot
                val effect = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && lensShader != null ->
                        lensShader.createEffect(size.width, size.height, blurRadius)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                        RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP)
                    else -> null
                }
                glassLayer.renderEffect = effect?.asComposeRenderEffect()
                glassLayer.record {
                    translate(-sceneOffset.x, -sceneOffset.y) {
                        drawLayer(source.layer)
                    }
                }
                drawLayer(glassLayer)
            }

            // Theme-aware neutral frost: dark mode uses a graphite tint instead of a white wash.
            drawRect(
                Brush.verticalGradient(
                    if (darkMode) listOf(Color(0xC51A1A1A), Color(0xB8141414), Color(0xD20A0A0A))
                    else listOf(Color(0xA6FFFFFF), Color(0x90F1F5F8), Color(0x98DCE5EC))
                )
            )
            // Restrained specular bloom keeps the glass readable over both photos and dark surfaces.
            drawRect(
                Brush.radialGradient(
                    colors = if (darkMode)
                        listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.025f), Color.Transparent)
                    else listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.045f), Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.08f),
                    radius = size.height * 1.35f
                )
            )
            drawRect(
                Brush.linearGradient(
                    colors = if (darkMode)
                        listOf(Color.White.copy(alpha = 0.075f), Color.Transparent, Color.White.copy(alpha = 0.02f))
                    else listOf(Color.White.copy(alpha = 0.10f), Color.Transparent, Color.White.copy(alpha = 0.025f)),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(if (darkMode) Color(0xB8DDE8F2) else Color.White.copy(alpha = 0.82f), Color.White.copy(alpha = 0.20f), if (darkMode) Color(0x8893A4B4) else Color(0x6693A4B4))
                ),
                cornerRadius = CornerRadius(size.height * 0.5f),
                style = Stroke(width = 1.15.dp.toPx())
            )
            drawContent()
        }
}

/**
 * API 33+ lens pass. It samples the blurred scene, subtly offsets pixels near
 * the edge and adds a restrained specular rim. The effect is only used on the
 * small floating navigation surface, not on large scrolling content.
 */
private class LiquidGlassLensShader {
    private val shader = RuntimeShader(SOURCE)
    private var cachedBlurRadius = Float.NaN
    private var cachedWidth = Float.NaN
    private var cachedHeight = Float.NaN
    private var cachedBlur: RenderEffect? = null
    private var cachedEffect: RenderEffect? = null

    fun createEffect(width: Float, height: Float, blurRadius: Float): RenderEffect {
        val geometryChanged = cachedWidth != width || cachedHeight != height
        val blurChanged = cachedBlurRadius != blurRadius
        if (cachedEffect != null && !geometryChanged && !blurChanged) return cachedEffect!!

        shader.setFloatUniform("surfaceSize", width, height)
        shader.setFloatUniform("cornerRadius", height * 0.5f)
        shader.setFloatUniform("refractionPx", 4.8f)
        shader.setFloatUniform("edgeWidthPx", 24f)
        shader.setFloatUniform("rimStrength", 0.19f)

        val blur = if (cachedBlur == null || blurChanged) {
            RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP).also {
                cachedBlur = it
                cachedBlurRadius = blurRadius
            }
        } else cachedBlur!!
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "child")
        return RenderEffect.createChainEffect(lens, blur).also {
            cachedWidth = width
            cachedHeight = height
            cachedEffect = it
        }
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
                float rim = exp(-abs(distance) / max(edgeWidthPx * 0.30, 1.0));
                float highlight = 0.35 + 0.65 * clamp(
                    dot(normal, float2(-0.45, -0.9)) * 0.5 + 0.5,
                    0.0, 1.0
                );
                color.rgb += half3(rim * rimStrength * highlight) * color.a;
                return color;
            }
        """
    }
}
