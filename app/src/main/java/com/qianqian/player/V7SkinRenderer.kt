package com.qianqian.player

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * Native Android rendering pass for the V7 Skin.xml layout.
 * V7 image resources are decoded from the original ZIP; no Windows DLL or GDI code is used.
 */
private fun v7SkinColor(value: String?, fallback: Color): Color {
    if (value.isNullOrBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrDefault(fallback)
}

private fun normalizeSkinResourceName(value: String): String =
    value.replace('\\', '/').trim().removePrefix("./").trimStart('/').lowercase()

private fun v7SliderFraction(rect: SkinRect, attrs: Map<String, String>, px: Float, py: Float): Float {
    val vertical = attrs["vertical"].equals("true", true) || rect.height > rect.width
    return if (vertical) {
        if (rect.height > 0) ((rect.bottom - py) / rect.height).coerceIn(0f, 1f) else 0f
    } else {
        if (rect.width > 0) ((px - rect.left) / rect.width).coerceIn(0f, 1f) else 0f
    }
}

private fun v7EqualizerBandIndex(window: SkinWindowLayout?, control: SkinControlLayout): Int =
    window?.controls.orEmpty().filter {
        it.name.contains("eqfactor", true) || it.name.contains("equalizerband", true)
    }.indexOf(control)

@Composable
internal fun V7SkinWindowPreview(
    skin: SkinPackageInfo,
    windowName: String = "player_window",
    modifier: Modifier = Modifier,
    compactHeight: androidx.compose.ui.unit.Dp? = null,
    position: Long = 0L,
    duration: Long = 0L,
    onControl: (String) -> Unit = {},
    onSeek: (Long) -> Unit = {},
    onLyrics: () -> Unit = {},
    onQueue: () -> Unit = {},
    onEqualizer: () -> Unit = {},
    onShuffle: () -> Unit = {},
    onRepeat: () -> Unit = {},
    onSettings: () -> Unit = {},
    onDownload: () -> Unit = {},
    spectrumValues: List<Float> = emptyList(),
    overlayControlName: String? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {},
    textValues: Map<String, String> = emptyMap()
) {
    val window = skin.windowLayouts.firstOrNull { it.name.equals(windowName, true) }
        ?: skin.windowLayouts.firstOrNull()
    val visualTheme = skin.theme.visual
    val spectrumTopColor = v7SkinColor(visualTheme["spectrumtopcolor"], Color(0xFFE87518))
    val spectrumMidColor = v7SkinColor(visualTheme["spectrummidcolor"], spectrumTopColor)
    val spectrumBottomColor = v7SkinColor(visualTheme["spectrumbtmcolor"], spectrumMidColor)
    val spectrumPeakColor = v7SkinColor(visualTheme["spectrumpeakcolor"], spectrumTopColor)
    var pressedControlName by remember(skin.file.absolutePath, window?.name) { mutableStateOf<String?>(null) }
    var images by remember(skin.file.absolutePath, window?.name) {
        mutableStateOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap())
    }
    LaunchedEffect(skin.file.absolutePath, window?.name) {
        images = withContext(Dispatchers.IO) {
            val names = buildSet {
                window?.backgroundImage?.let(::add)
                window?.controls?.forEach { control ->
                    control.attributes.filterKeys { it.startsWith("image") || it.endsWith("_image") }
                        .values.filter { it.isNotBlank() }.forEach(::add)
                }
            }
            runCatching {
                ZipFile(skin.file).use { zip ->
                    names.mapNotNull { requested ->
                        val requestedKey = normalizeSkinResourceName(requested)
                        val entry = zip.entries().asSequence().firstOrNull {
                            val entryKey = normalizeSkinResourceName(it.name)
                            entryKey == requestedKey || entryKey.endsWith("/$requestedKey")
                        } ?: return@mapNotNull null
                        val bitmap = zip.getInputStream(entry).use { SkinPackageReader.decodeImageBytes(it.readBytes(), skin.transparentColor) }
                            ?: return@mapNotNull null
                        requestedKey to bitmap.asImageBitmap()
                    }.toMap()
                }
            }.getOrDefault(emptyMap())
        }
    }

    val backgroundBitmap = window?.backgroundImage?.let { images[normalizeSkinResourceName(it)] }
    val touchTargetPx = with(LocalDensity.current) { 12.dp.toPx() }
    val width = window?.position?.width?.takeIf { it > 0 } ?: backgroundBitmap?.width ?: skin.playerWindowWidth.takeIf { it > 0 } ?: 600
    val height = window?.position?.height?.takeIf { it > 0 } ?: backgroundBitmap?.height ?: skin.playerWindowHeight.takeIf { it > 0 } ?: 180
    BoxWithConstraints(
        modifier.fillMaxWidth()
            .then(
                if (compactHeight != null) Modifier.height(compactHeight)
                else Modifier.aspectRatio(width.toFloat() / height.coerceAtLeast(1))
            )
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xCCFFFFFF), Color(0x332D2119))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.34f), RoundedCornerShape(18.dp))
    ) {
        // Preserve the skin's original coordinate system. Fit the complete window
        // uniformly inside the compact header instead of stretching X and Y apart.
        val fitScale = minOf(
            maxWidth.value / width.toFloat(),
            maxHeight.value / height.toFloat()
        ).coerceAtLeast(0f)
        val fittedWidth = (width * fitScale).dp
        val fittedHeight = (height * fitScale).dp
        Canvas(
            Modifier.size(fittedWidth, fittedHeight)
                .align(Alignment.Center)
                .pointerInput(window, duration, onControl, onSeek, onLyrics, onQueue, onEqualizer, onShuffle, onRepeat, onSettings, onDownload) {
                    detectTapGestures(onPress = { tap ->
                        val px = tap.x * width / size.width
                        val py = tap.y * height / size.height
                        val hit = window?.controls.orEmpty().lastOrNull { control ->
                            val rect = control.position ?: return@lastOrNull false
                            val hitPadding = touchTargetPx * width / size.width
                            px >= rect.left - hitPadding && px <= rect.right + hitPadding &&
                                py >= rect.top - hitPadding && py <= rect.bottom + hitPadding
                        }
                        pressedControlName = hit?.name
                        val released = tryAwaitRelease()
                        pressedControlName = null
                        if (!released || hit == null) return@detectTapGestures
                        val name = hit.name.lowercase()
                        when {
                            name.contains("progress") || name.contains("seek") || name.contains("position") -> {
                                val rect = hit.position ?: return@detectTapGestures
                                if (duration > 0L) {
                                    onSeek((v7SliderFraction(rect, hit.attributes, px, py) * duration).toLong())
                                }
                            }
                            name.contains("close") || name.contains("exit") -> onControl("close")
                            name == "minimode" || name == "mini" -> onControl("mini")
                            name.contains("minimize") -> onControl("minimize")
                            name.contains("lyric") && hit.attributes["image"]?.contains("ontop", true) == true -> onControl("ontop")
                            name.contains("lyric") -> onLyrics()
                            name.contains("balance") || name.contains("surround") || name.contains("preamp") -> {
                                val rect = hit.position ?: return@detectTapGestures
                                onControl("eqaux:" + hit.name + ":" + v7SliderFraction(rect, hit.attributes, px, py))
                            }
                            name.contains("eqfactor") || name.contains("equalizerband") -> {
                                val rect = hit.position ?: return@detectTapGestures
                                val bandIndex = v7EqualizerBandIndex(window, hit)
                                if (bandIndex >= 0) onControl("eqslider:$bandIndex:${v7SliderFraction(rect, hit.attributes, px, py)}")
                            }
                            name.contains("preset") -> {
                                val explicitIndex = hit.attributes["preset_index"]?.toIntOrNull()
                                    ?: hit.attributes["index"]?.toIntOrNull()
                                val digits = hit.name.filter(Char::isDigit).toIntOrNull()
                                val index = explicitIndex ?: digits?.minus(1)
                                if (index != null) onControl("eqpreset:$index")
                            }
                            name.contains("equalizer") || name == "eq" || name.endsWith("eq") -> onEqualizer()
                            name.contains("shuffle") || name.contains("random") || name.contains("rand") -> onShuffle()
                            name.contains("repeat") || name.contains("loop") -> onRepeat()
                            name.contains("setting") || name.contains("option") -> onSettings()
                            name.contains("reset") -> onControl("eqreset")
                            name.contains("download") -> onDownload()
                            name.contains("playlist") || name.contains("queue") -> onQueue()
                            name.contains("play") || name.contains("pause") -> onControl("play")
                            name.contains("stop") -> onControl("stop")
                            name.contains("next") -> onControl("next")
                            name.contains("prev") -> onControl("prev")
                            name.contains("mute") -> onControl("volume:0")
                            name.contains("volume") -> {
                                val rect = hit.position ?: return@detectTapGestures
                                onControl("volume:${v7SliderFraction(rect, hit.attributes, px, py)}")
                            }
                            name.contains("open") || name.contains("add") -> onQueue()
                        }
                    })
                }
                .pointerInput(window, duration, onControl, onSeek) {
                    var dragging: SkinControlLayout? = null
                    detectDragGestures(
                        onDragStart = { start ->
                            val px = start.x * width / size.width
                            val py = start.y * height / size.height
                            dragging = window?.controls.orEmpty().lastOrNull { control ->
                                val rect = control.position ?: return@lastOrNull false
                                val slider = control.name.contains("progress", true) ||
                                    control.name.contains("seek", true) ||
                                    control.name.contains("position", true) ||
                                    control.name.contains("volume", true) ||
                                    control.name.contains("eqfactor", true) ||
                                    control.name.contains("equalizerband", true) ||
                                    control.name.contains("balance", true) ||
                                    control.name.contains("surround", true) ||
                                    control.name.contains("preamp", true)
                                val hitPadding = touchTargetPx * width / size.width
                                slider && px >= rect.left - hitPadding && px <= rect.right + hitPadding &&
                                    py >= rect.top - hitPadding && py <= rect.bottom + hitPadding
                            }
                        },
                        onDrag = { change, _ ->
                            val control = dragging ?: return@detectDragGestures
                            val rect = control.position ?: return@detectDragGestures
                            val px = change.position.x * width / size.width
                            val py = change.position.y * height / size.height
                            val fraction = v7SliderFraction(rect, control.attributes, px, py)
                            if (control.name.contains("volume", true)) {
                                onControl("volume:$fraction")
                            } else if (control.name.contains("balance", true) || control.name.contains("surround", true) || control.name.contains("preamp", true)) {
                                onControl("eqaux:" + control.name + ":" + fraction)
                            } else if (control.name.contains("eqfactor", true) || control.name.contains("equalizerband", true)) {
                                val bandIndex = v7EqualizerBandIndex(window, control)
                                if (bandIndex >= 0) onControl("eqslider:$bandIndex:$fraction")
                            } else if (duration > 0L) {
                                onSeek((fraction * duration).toLong())
                            }
                            change.consume()
                        },
                        onDragEnd = { dragging = null },
                        onDragCancel = { dragging = null }
                    )
                }
        ) {
            val sx = size.width / width.toFloat()
            val sy = size.height / height.toFloat()
            scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                val background = window?.backgroundImage?.let { images[normalizeSkinResourceName(it)] }
                if (background != null) {
                    drawImage(background, dstSize = androidx.compose.ui.unit.IntSize(width, height))
                } else {
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color(0xCCFFFFFF), Color(0x443C3028), Color(0xAA211A15))
                        ),
                        size = androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat())
                    )
                }
                // A restrained glass veil modernizes imported bitmap skins without
                // blurring their original artwork or softening text/control hit areas.
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.13f),
                            Color.White.copy(alpha = 0.035f),
                            Color.Black.copy(alpha = 0.075f)
                        )
                    ),
                    size = androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.30f),
                    topLeft = androidx.compose.ui.geometry.Offset(1f, 1f),
                    size = androidx.compose.ui.geometry.Size((width - 2).coerceAtLeast(1).toFloat(), (height - 2).coerceAtLeast(1).toFloat()),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f, 12f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.1f)
                )
                window?.controls.orEmpty().forEach { control ->
                    val rect = control.position ?: return@forEach
                    val left = rect.left.toFloat()
                    val top = rect.top.toFloat()
                    val w = rect.width.toFloat().coerceAtLeast(1f)
                    val h = rect.height.toFloat().coerceAtLeast(1f)
                    val attrs = control.attributes
                    val isPlaying = textValues["is_playing"]?.toBooleanStrictOrNull() ?: false
                    if (control.name.equals("play", true) && isPlaying) return@forEach
                    if (control.name.equals("pause", true) && !isPlaying) return@forEach
                    val isShuffle = textValues["shuffle_enabled"]?.toBooleanStrictOrNull() ?: false
                    val repeatMode = textValues["repeat_mode"]?.toIntOrNull() ?: 0
                    val stateImage = when {
                        control.name.contains("shuffle", true) || control.name.contains("random", true) ->
                            if (isShuffle) attrs["image_on"] ?: attrs["image_selected"] else attrs["image_off"] ?: attrs["image_normal"]
                        control.name.contains("repeat", true) || control.name.contains("loop", true) ->
                            if (repeatMode != 0) attrs["image_on"] ?: attrs["image_selected"] else attrs["image_off"] ?: attrs["image_normal"]
                        control.name.contains("play", true) || control.name.contains("pause", true) ->
                            if (isPlaying) attrs["image_pause"] ?: attrs["image_on"] else attrs["image_play"] ?: attrs["image_off"]
                        else -> attrs["image_normal"]
                    }
                    val pressedImage = attrs["image_down"] ?: attrs["down_image"] ?: attrs["pressed_image"]
                    val normalImage = stateImage ?: control.image
                    val imageName = if (pressedControlName == control.name) pressedImage ?: normalImage else normalImage
                    val bitmap = if (control.name.contains("led", true)) null else imageName?.let { images[normalizeSkinResourceName(it)] }
                    if (bitmap != null) {
                        val sourceRectValue = if (pressedControlName == control.name) {
                            attrs["image_down_rect"] ?: attrs["down_image_rect"] ?: attrs["image_rect"] ?: attrs["src_rect"]
                        } else {
                            attrs["image_rect"] ?: attrs["src_rect"] ?: attrs["source_rect"]
                        }
                        val sourceParts = sourceRectValue?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
                        val sourceLeft = if (sourceParts.size == 4) sourceParts[0].coerceIn(0, bitmap.width - 1) else 0
                        val sourceTop = if (sourceParts.size == 4) sourceParts[1].coerceIn(0, bitmap.height - 1) else 0
                        val sourceRight = if (sourceParts.size == 4) sourceParts[2].coerceIn(sourceLeft + 1, bitmap.width) else bitmap.width
                        val sourceBottom = if (sourceParts.size == 4) sourceParts[3].coerceIn(sourceTop + 1, bitmap.height) else bitmap.height
                        val sourceOffset = androidx.compose.ui.unit.IntOffset(sourceLeft, sourceTop)
                        val sourceSize = androidx.compose.ui.unit.IntSize(
                            sourceRight - sourceLeft,
                            sourceBottom - sourceTop
                        )
                        drawImage(
                            bitmap,
                            srcOffset = sourceOffset,
                            srcSize = sourceSize,
                            dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()),
                            dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt())
                        )
                    } else {
                        val isButton = w <= 100f && h <= 60f &&
                            listOf("play", "pause", "stop", "prev", "next", "mute", "open", "lyric", "equalizer", "playlist", "queue", "shuffle", "repeat", "close", "exit", "minimize", "minimode", "download", "setting")
                                .any { control.name.contains(it, true) }
                        if (isButton) {
                            val buttonShape = androidx.compose.ui.geometry.CornerRadius(
                                minOf(h * 0.24f, 12f), minOf(h * 0.24f, 12f)
                            )
                            drawRoundRect(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.08f))
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(w, h),
                                cornerRadius = buttonShape
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.38f),
                                topLeft = androidx.compose.ui.geometry.Offset(left, top),
                                size = androidx.compose.ui.geometry.Size(w, h),
                                cornerRadius = buttonShape,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1f)
                            )
                        }
                    }
                    val isProgress = control.name.contains("progress", true) || control.name.contains("seek", true) || control.name.contains("position", true)
                    val isVolume = control.name.contains("volume", true)
                    val isEqualizerBand = control.name.contains("eqfactor", true) || control.name.contains("equalizerband", true)
                    val isPreamp = control.name.contains("preamp", true)
                    val isSurround = control.name.contains("surround", true)
                    val equalizerBandIndex = if (isEqualizerBand) v7EqualizerBandIndex(window, control) else -1
                    val isSlider = isProgress || isVolume || control.name.contains("balance", true) ||
                        isSurround || isPreamp || isEqualizerBand
                    if (isSlider) {
                        val vertical = attrs["vertical"].equals("true", true) || h > w
                        val fraction = when {
                            isProgress && duration > 0L -> (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                            isVolume -> textValues["volume"]?.toFloatOrNull()?.coerceIn(0f, 1f)
                            isPreamp -> textValues["eq_preamp"]?.toFloatOrNull()?.coerceIn(0f, 1f)
                            isSurround -> textValues["eq_surround"]?.toFloatOrNull()?.coerceIn(0f, 1f)
                            isEqualizerBand && equalizerBandIndex >= 0 -> textValues["eq_band_$equalizerBandIndex"]?.toFloatOrNull()?.coerceIn(0f, 1f)
                            else -> 0.5f
                        } ?: 0.5f
                        val barBitmap = attrs["bar_image"]?.takeIf { it.isNotBlank() }?.let { images[normalizeSkinResourceName(it)] }
                        if (barBitmap != null) {
                            drawImage(
                                barBitmap,
                                dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()),
                                dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt())
                            )
                        }
                        val fillBitmap = attrs["fill_image"]?.takeIf { it.isNotBlank() }?.let { images[normalizeSkinResourceName(it)] }
                        if (fillBitmap != null) {
                            if (vertical) {
                                val srcHeight = (fillBitmap.height * fraction).toInt().coerceIn(1, fillBitmap.height)
                                val dstHeight = (h * fraction).toInt().coerceIn(1, h.toInt().coerceAtLeast(1))
                                drawImage(
                                    fillBitmap,
                                    srcOffset = androidx.compose.ui.unit.IntOffset(0, fillBitmap.height - srcHeight),
                                    srcSize = androidx.compose.ui.unit.IntSize(fillBitmap.width, srcHeight),
                                    dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), (top + h - dstHeight).toInt()),
                                    dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), dstHeight)
                                )
                            } else {
                                val srcWidth = (fillBitmap.width * fraction).toInt().coerceIn(1, fillBitmap.width)
                                val dstWidth = (w * fraction).toInt().coerceIn(1, w.toInt().coerceAtLeast(1))
                                drawImage(
                                    fillBitmap,
                                    srcOffset = androidx.compose.ui.unit.IntOffset.Zero,
                                    srcSize = androidx.compose.ui.unit.IntSize(srcWidth, fillBitmap.height),
                                    dstOffset = androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()),
                                    dstSize = androidx.compose.ui.unit.IntSize(dstWidth, h.toInt())
                                )
                            }
                        } else if (isProgress || isVolume) {
                            if (vertical) {
                                drawRect(
                                    Color(0xDFFF8A30),
                                    androidx.compose.ui.geometry.Offset(left, top + h * (1f - fraction)),
                                    androidx.compose.ui.geometry.Size(w, h * fraction)
                                )
                            } else {
                                drawRect(
                                    Color(0xDFFF8A30),
                                    androidx.compose.ui.geometry.Offset(left, top + h - 3f),
                                    androidx.compose.ui.geometry.Size(w * fraction, 3f)
                                )
                            }
                        }
                        val thumbBitmap = attrs["thumb_image"]?.takeIf { it.isNotBlank() }?.let { images[normalizeSkinResourceName(it)] }
                        if (thumbBitmap != null) {
                            val thumbX = if (vertical) left + (w - thumbBitmap.width) / 2f else left + (w - thumbBitmap.width) * fraction
                            val thumbY = if (vertical) top + (h - thumbBitmap.height) * (1f - fraction) else top + (h - thumbBitmap.height) / 2f
                            drawImage(
                                thumbBitmap,
                                dstOffset = androidx.compose.ui.unit.IntOffset(thumbX.toInt(), thumbY.toInt()),
                                dstSize = androidx.compose.ui.unit.IntSize(thumbBitmap.width, thumbBitmap.height)
                            )
                        }
                    }
                    if (control.name.contains("visual", true) || control.name.contains("spectrum", true)) {
                        val values = spectrumValues.ifEmpty { List(24) { 0.12f } }
                        val barGap = (w * 0.025f).coerceAtLeast(1f)
                        val barWidth = ((w - barGap * (values.size - 1)) / values.size).coerceAtLeast(1f)
                        values.forEachIndexed { index, raw ->
                            val barHeight = (h * raw.coerceIn(0.03f, 1f)).coerceAtLeast(1f)
                            val barLeft = left + index * (barWidth + barGap)
                            val barTop = top + h - barHeight
                            drawRect(
                                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                    colors = listOf(spectrumTopColor, spectrumMidColor, spectrumBottomColor),
                                    startY = top,
                                    endY = top + h
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(barLeft, barTop),
                                size = androidx.compose.ui.geometry.Size(barWidth, barHeight)
                            )
                            drawRect(
                                color = spectrumPeakColor,
                                topLeft = androidx.compose.ui.geometry.Offset(barLeft, barTop),
                                size = androidx.compose.ui.geometry.Size(barWidth, 1.2f)
                            )
                        }
                    }
                    val controlName = control.name.lowercase()
                    val valueKey = when {
                        "artist" in controlName -> "artist"
                        "title" in controlName || "track" in controlName && "count" !in controlName -> "title"
                        "duration" in controlName || "length" in controlName -> "duration"
                        "time" in controlName || "position" in controlName -> "time"
                        "lyric" in controlName -> "lyric"
                        "count" in controlName -> "track_count"
                        "status" in controlName -> "status"
                        "led" in controlName -> "time"
                        "info" in controlName -> "info"
                        else -> controlName
                    }
                    val label = textValues[controlName] ?: textValues[valueKey] ?: control.attributes["text"]
                    if (!label.isNullOrBlank()) {
                        val colorText = control.attributes["text_color"] ?: control.attributes["color"]
                            ?: visualTheme["textcolor"] ?: "#FFFFFFFF"
                        val textColor = runCatching { android.graphics.Color.parseColor(colorText) }
                            .getOrDefault(android.graphics.Color.WHITE)
                        val fontStyle = if (control.attributes["bold"].equals("true", true)) {
                            android.graphics.Typeface.BOLD
                        } else android.graphics.Typeface.NORMAL
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = textColor
                            textSize = control.attributes["font_size"]?.toFloatOrNull()?.coerceIn(6f, 96f)
                                ?: if (control.name.contains("lyric", true)) (h * .30f).coerceIn(10f, 20f)
                                else (h * .58f).coerceIn(8f, 48f)
                            typeface = android.graphics.Typeface.create(control.attributes["font"] ?: "sans-serif", fontStyle)
                            textAlign = when (control.attributes["align"]?.lowercase()) {
                                "center" -> Paint.Align.CENTER
                                "right" -> Paint.Align.RIGHT
                                else -> Paint.Align.LEFT
                            }
                        }
                        val textX = when (paint.textAlign) {
                            Paint.Align.CENTER -> left + w / 2f
                            Paint.Align.RIGHT -> left + w
                            else -> left
                        }
                        drawContext.canvas.nativeCanvas.drawText(label, textX, top + h * .78f, paint)
                    }
                }
            }
        }
        val overlayRect = overlayControlName?.let { target ->
            window?.controls?.firstOrNull { it.name.equals(target, true) }?.position
        }
        if (overlayRect != null && overlayRect.width > 0 && overlayRect.height > 0) {
            val scaleX = maxWidth / width.toFloat()
            val scaleY = maxHeight / height.toFloat()
            Box(
                Modifier.offset(
                    x = scaleX * overlayRect.left.toFloat(),
                    y = scaleY * overlayRect.top.toFloat()
                ).size(
                    width = scaleX * overlayRect.width.toFloat(),
                    height = scaleY * overlayRect.height.toFloat()
                )
            ) {
                Box(Modifier.fillMaxSize()) {
                    overlayContent()
                }
            }
        }
    }
}
