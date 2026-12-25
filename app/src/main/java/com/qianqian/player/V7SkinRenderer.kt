package com.qianqian.player

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Native Android rendering pass for the V7 Skin.xml layout.
 * V7 image resources are decoded from the original ZIP; no Windows DLL or GDI code is used.
 */
@Composable
internal fun V7SkinWindowPreview(
    skin: SkinPackageInfo,
    windowName: String = "player_window",
    modifier: Modifier = Modifier
) {
    val window = skin.windowLayouts.firstOrNull { it.name.equals(windowName, true) }
        ?: skin.windowLayouts.firstOrNull()
    var images by remember(skin.file.absolutePath, window?.name) {
        mutableStateOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap())
    }
    LaunchedEffect(skin.file.absolutePath, window?.name) {
        images = withContext(Dispatchers.IO) {
            val names = buildSet {
                window?.backgroundImage?.let(::add)
                window?.controls?.mapNotNullTo(this) { it.image }
            }
            runCatching {
                ZipFile(skin.file).use { zip ->
                    names.mapNotNull { requested ->
                        val entry = zip.entries().asSequence().firstOrNull {
                            it.name.equals(requested, true) || it.name.endsWith("/$requested", true)
                        } ?: return@mapNotNull null
                        val bitmap = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }
                            ?: return@mapNotNull null
                        requested.lowercase() to bitmap.asImageBitmap()
                    }.toMap()
                }
            }.getOrDefault(emptyMap())
        }
    }

    val width = window?.position?.width?.takeIf { it > 0 } ?: skin.playerWindowWidth.takeIf { it > 0 } ?: 600
    val height = window?.position?.height?.takeIf { it > 0 } ?: skin.playerWindowHeight.takeIf { it > 0 } ?: 180
    val textMeasurer = rememberTextMeasurer()
    Box(
        modifier.fillMaxWidth().heightIn(max = 260.dp)
            .aspectRatio(width.toFloat() / height.coerceAtLeast(1))
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF211A16))
    ) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(width.toFloat() / height.coerceAtLeast(1))) {
            val sx = size.width / width.toFloat()
            val sy = size.height / height.toFloat()
            scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                val background = window?.backgroundImage?.let { images[it.lowercase()] }
                if (background != null) {
                    drawImage(background, dstSize = androidx.compose.ui.unit.IntSize(width, height))
                } else {
                    drawRect(Color(0xFF34261D), size = androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat()))
                }
                window?.controls.orEmpty().forEach { control ->
                    val rect = control.position ?: return@forEach
                    val left = rect.left.toFloat()
                    val top = rect.top.toFloat()
                    val w = rect.width.toFloat().coerceAtLeast(1f)
                    val h = rect.height.toFloat().coerceAtLeast(1f)
                    val bitmap = control.image?.let { images[it.lowercase()] }
                    if (bitmap != null) {
                        drawImage(bitmap, dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()),
                            dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()))
                    } else {
                        drawRect(Color(0xAA7C563B), androidx.compose.ui.geometry.Offset(left, top),
                            androidx.compose.ui.geometry.Size(w, h))
                        drawContext.canvas.nativeCanvas.drawText(
                            control.name, left + 3f, top + (h / 2f) + 4f,
                            android.graphics.Paint().apply { color = android.graphics.Color.WHITE; textSize = 10f }
                        )
                    }
                }
            }
        }
    }
}

private val DrawScope.unused: Unit get() = Unit
