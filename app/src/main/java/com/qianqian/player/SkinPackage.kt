package com.qianqian.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.Config
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class SkinRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class SkinControlLayout(
    val name: String,
    val position: SkinRect?,
    val attributes: Map<String, String>
) {
    val image: String? get() = attributes["image"]?.takeIf { it.isNotBlank() }
}

data class SkinWindowLayout(
    val name: String,
    val position: SkinRect?,
    val backgroundImage: String?,
    val attributes: Map<String, String>,
    val controls: List<SkinControlLayout>
)

data class SkinTheme(
    val player: Map<String, String> = emptyMap(),
    val visual: Map<String, String> = emptyMap(),
    val lyric: Map<String, String> = emptyMap(),
    val playlist: Map<String, String> = emptyMap()
)

data class SkinPackageInfo(
    val file: File,
    val name: String,
    val author: String,
    val resourceCount: Int,
    val preview: Bitmap?,
    val previewEntry: String?,
    val playerWindowWidth: Int = 0,
    val playerWindowHeight: Int = 0,
    val imageResources: List<String> = emptyList(),
    val windowNames: List<String> = emptyList(),
    val windowLayouts: List<SkinWindowLayout> = emptyList(),
    val transparentColor: Int? = null,
    val theme: SkinTheme = SkinTheme(),
    val settingsFile: File? = null
)

/**
 * Reads the original TTPlayer skin container. A .skn file is a ZIP package;
 * Skin.xml describes the windows and points to the original BMP/PNG atlases.
 */
object SkinPackageReader {
    private const val MAX_ENTRY_BYTES = 24 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 96 * 1024 * 1024

    fun inspect(file: File, settingsFile: File? = null): SkinPackageInfo {
        require(file.isFile && file.length() > 0L) { "皮肤文件为空" }
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(FileInputStream(file)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val safeName = entry.name.replace('\\', '/')
                    require(!safeName.startsWith("/") && safeName.split('/').none { it == ".." }) { "皮肤包包含非法路径" }
                    val bytes = zip.readBytesLimited(MAX_ENTRY_BYTES)
                    total += bytes.size
                    require(total <= MAX_TOTAL_BYTES) { "皮肤包体积超出限制" }
                    entries[safeName] = bytes
                }
                zip.closeEntry()
            }
        }
        require(entries.isNotEmpty()) { "文件不是有效的 ZIP 皮肤包" }
        val skinXmlEntry = entries.entries.firstOrNull { it.key.substringAfterLast('/').equals("Skin.xml", true) }
            ?: throw IllegalArgumentException("皮肤包缺少 Skin.xml")
        val xml = decodeXml(skinXmlEntry.value)
        // Skip XML declarations/comments and read the first actual element.
        val documentBody = xml.replace(Regex("<\\?.*?\\?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val rootTag = Regex("<([A-Za-z_][A-Za-z0-9_.:-]*)(?=\\s|/?>)([^>]*)>", RegexOption.IGNORE_CASE)
            .find(documentBody)?.groupValues?.get(2).orEmpty()
        val version = attribute(rootTag, "version").toIntOrNull() ?: 0
        require(version in 0..2) { "不支持的千千静听皮肤格式版本：$version（支持旧版与 V7 version=2 皮肤）" }
        val name = attribute(rootTag, "name").ifBlank { file.nameWithoutExtension }
        val author = attribute(rootTag, "author").ifBlank { "未知作者" }
        val transparentColor = attribute(rootTag, "transparent_color").takeIf { it.isNotBlank() }
            ?.let(::parseHexColor)
        val playerTag = Regex("<player_window\\b([^>]*)>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1).orEmpty()
        val preferredImage = attribute(playerTag, "image")
        val imageResources = entries.keys.filter {
            it.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("bmp", "png", "jpg", "jpeg")
        }.sorted()
        val imageEntry = imageResources.firstOrNull { it.equals(preferredImage, true) || it.endsWith("/$preferredImage", true) }
            ?: imageResources.firstOrNull()
        val preview = imageEntry?.let { key ->
            entries[key]?.let { decodeImageBytes(it, transparentColor) }
        }
        val previewSize = preview
        val width = previewSize?.width ?: 0
        val height = previewSize?.height ?: 0
        val windowLayouts = parseWindowLayouts(xml)
        val windowNames = windowLayouts.map { it.name }
        val externalSettings = settingsFile?.takeIf { it.isFile }?.let { decodeXml(it.readBytes()) }.orEmpty()
        val embeddedVisual = entries.entries.firstOrNull { it.key.substringAfterLast('/').equals("Visual.xml", true) }
            ?.value?.let(::decodeXml).orEmpty()
        val embeddedLyric = entries.entries.firstOrNull { it.key.substringAfterLast('/').equals("Lyric.xml", true) }
            ?.value?.let(::decodeXml).orEmpty()
        val embeddedPlaylist = entries.entries.firstOrNull {
            it.key.substringAfterLast('/').equals("Playlist.xml", true)
        }?.value?.let(::decodeXml).orEmpty()
        val theme = SkinTheme(
            player = sectionAttributes(externalSettings, "Player"),
            visual = sectionAttributes(embeddedVisual, "Visual") + sectionAttributes(externalSettings, "Visual"),
            lyric = sectionAttributes(embeddedLyric, "Lyric") + sectionAttributes(externalSettings, "Lyric"),
            playlist = sectionAttributes(embeddedPlaylist, "PlayList") + sectionAttributes(externalSettings, "PlayList")
        )
        return SkinPackageInfo(
            file = file, name = name, author = author, resourceCount = entries.size,
            preview = preview, previewEntry = imageEntry, playerWindowWidth = width,
            playerWindowHeight = height, imageResources = imageResources, windowNames = windowNames,
            windowLayouts = windowLayouts, transparentColor = transparentColor,
            theme = theme, settingsFile = settingsFile?.takeIf { it.isFile }
        )
    }


    private fun sectionAttributes(xml: String, sectionName: String): Map<String, String> {
        if (xml.isBlank()) return emptyMap()
        val pattern = Regex(
            "<" + Regex.escape(sectionName) + "\\b([^>]*)>",
            RegexOption.IGNORE_CASE
        )
        val attributes = pattern.find(xml)?.groupValues?.get(1).orEmpty()
        return parseAttributes(attributes)
    }

    private fun parseWindowLayouts(xml: String): List<SkinWindowLayout> {
        // V7 skins use both paired windows and self-closing window declarations.
        val windowPattern = Regex(
            "<([A-Za-z_][A-Za-z0-9_.:-]*_window)\\b([^>]*?)(?:/\\s*>|>([\\s\\S]*?)</\\1\\s*>)",
            RegexOption.IGNORE_CASE
        )
        val controlPattern = Regex(
            "<([A-Za-z_][A-Za-z0-9_.:-]*)\\b([^<>]*?)(?:/\\s*>|>([\\s\\S]*?)</\\1\\s*>)",
            RegexOption.IGNORE_CASE
        )
        return windowPattern.findAll(xml).map { window ->
            val windowName = window.groupValues[1]
            val windowAttributes = parseAttributes(window.groupValues[2])
            val controls = controlPattern.findAll(window.groupValues.getOrElse(3) { "" }).map { match ->
                val attrs = parseAttributes(match.groupValues[2])
                val semanticName = attrs["action"] ?: attrs["command"] ?: attrs["name"] ?: match.groupValues[1]
                SkinControlLayout(
                    name = semanticName,
                    position = parseRect(attrs),
                    attributes = attrs
                )
            }.toList()
            SkinWindowLayout(
                name = windowName,
                position = parseRect(windowAttributes),
                backgroundImage = windowAttributes["image"]?.takeIf { it.isNotBlank() },
                attributes = windowAttributes,
                controls = controls
            )
        }.toList()
    }

    private fun parseAttributes(source: String): Map<String, String> {
        val pattern = Regex("""([A-Za-z_][A-Za-z0-9_.:-]*)\s*=\s*["']([^"']*)["']""")
        return pattern.findAll(source).associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2] }
    }

    private fun parseRect(value: String?): SkinRect? {
        val raw = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val parts = raw.split(Regex("[,;\\s]+")).map { it.trim().toIntOrNull() ?: return null }
        if (parts.size != 4) return null
        // Skin.xml uses left,top,right,bottom. Width/height forms are normalized below
        // when supplied as separate x/y/width/height attributes.
        return SkinRect(parts[0], parts[1], parts[2], parts[3])
    }

    private fun parseRect(attributes: Map<String, String>): SkinRect? {
        val packed = attributes["position"] ?: attributes["rect"] ?: attributes["pos"] ?: attributes["bounds"]
        parseRect(packed)?.let { return it }
        val left = attributes["left"]?.toIntOrNull() ?: attributes["x"]?.toIntOrNull() ?: return null
        val top = attributes["top"]?.toIntOrNull() ?: attributes["y"]?.toIntOrNull() ?: return null
        val right = attributes["right"]?.toIntOrNull()
            ?: attributes["width"]?.toIntOrNull()?.let { left + it } ?: return null
        val bottom = attributes["bottom"]?.toIntOrNull()
            ?: attributes["height"]?.toIntOrNull()?.let { top + it } ?: return null
        return SkinRect(left, top, right, bottom)
    }

    internal fun decodeImageBytes(bytes: ByteArray, transparentColor: Int? = null): Bitmap? {
        if (bytes.size >= 54 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
            fun intAt(offset: Int): Int = (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                ((bytes[offset + 2].toInt() and 0xff) shl 16) or
                ((bytes[offset + 3].toInt() and 0xff) shl 24)
            fun shortAt(offset: Int): Int = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
            val pixelOffset = intAt(10)
            val width = intAt(18)
            val rawHeight = intAt(22)
            val bits = shortAt(28)
            val compression = intAt(30)
            val height = kotlin.math.abs(rawHeight)
            if (width in 1..8192 && height in 1..8192 && width.toLong() * height <= 20_000_000L &&
                bits in setOf(1, 4, 8, 16, 24, 32) && compression == 0) {
                val stride = ((width * bits + 31) / 32) * 4
                if (pixelOffset >= 0 && pixelOffset.toLong() + stride.toLong() * height <= bytes.size) {
                    val palette = if (bits <= 8) {
                        val dibSize = intAt(14).coerceAtLeast(40)
                        val paletteStart = 14 + dibSize
                        val declaredColors = intAt(46)
                        val count = (if (declaredColors > 0) declaredColors else (1 shl bits)).coerceIn(1, 256)
                        if (paletteStart.toLong() + count * 4L > pixelOffset || paletteStart.toLong() + count * 4L > bytes.size) {
                            return null
                        }
                        IntArray(count) { index ->
                            val p = paletteStart + index * 4
                            val blue = bytes[p].toInt() and 0xff
                            val green = bytes[p + 1].toInt() and 0xff
                            val red = bytes[p + 2].toInt() and 0xff
                            (0xff shl 24) or (red shl 16) or (green shl 8) or blue
                        }
                    } else null
                    val pixels = IntArray(width * height)
                    var hasAlpha = false
                    val transparentRgb = transparentColor?.and(0x00ffffff)
                    for (y in 0 until height) {
                        val sourceY = if (rawHeight > 0) height - 1 - y else y
                        var p = pixelOffset + sourceY * stride
                        for (x in 0 until width) {
                            val color = when (bits) {
                                1 -> {
                                    val packed = bytes[p + x / 8].toInt() and 0xff
                                    val index = (packed shr (7 - (x % 8))) and 0x01
                                    palette?.getOrNull(index) ?: return null
                                }
                                4 -> {
                                    val packed = bytes[p + x / 2].toInt() and 0xff
                                    val index = if (x % 2 == 0) packed shr 4 else packed and 0x0f
                                    palette?.getOrNull(index) ?: return null
                                }
                                8 -> {
                                    val index = bytes[p++].toInt() and 0xff
                                    palette?.getOrNull(index) ?: return null
                                }
                                16 -> {
                                    val value = shortAt(p)
                                    p += 2
                                    val red = ((value shr 10) and 0x1f) * 255 / 31
                                    val green = ((value shr 5) and 0x1f) * 255 / 31
                                    val blue = (value and 0x1f) * 255 / 31
                                    (0xff shl 24) or (red shl 16) or (green shl 8) or blue
                                }
                                else -> {
                                    val blue = bytes[p++].toInt() and 0xff
                                    val green = bytes[p++].toInt() and 0xff
                                    val red = bytes[p++].toInt() and 0xff
                                    val alpha = if (bits == 32) bytes[p++].toInt() and 0xff else 255
                                    if (alpha != 0 && alpha != 255) hasAlpha = true
                                    (alpha shl 24) or (red shl 16) or (green shl 8) or blue
                                }
                            }
                            if (transparentRgb != null && (color and 0x00ffffff) == transparentRgb) {
                                hasAlpha = true
                                pixels[y * width + x] = 0
                            } else {
                                pixels[y * width + x] = color
                            }
                        }
                    }
                    if (bits == 32 && !hasAlpha) {
                        for (i in pixels.indices) pixels[i] = pixels[i] or (0xff shl 24)
                    }
                    return Bitmap.createBitmap(pixels, width, height, Config.ARGB_8888)
                }
            }
            return null
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                bounds.outWidth.toLong() * bounds.outHeight > 20_000_000L) {
                null
            } else {
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
                val key = transparentColor?.and(0x00ffffff) ?: return@runCatching decoded
                val mutable = decoded.copy(Config.ARGB_8888, true) ?: return@runCatching decoded
                val pixels = IntArray(mutable.width * mutable.height)
                mutable.getPixels(pixels, 0, mutable.width, 0, 0, mutable.width, mutable.height)
                for (index in pixels.indices) {
                    if ((pixels[index] and 0x00ffffff) == key) pixels[index] = 0
                }
                mutable.setPixels(pixels, 0, mutable.width, 0, 0, mutable.width, mutable.height)
                if (decoded !== mutable) decoded.recycle()
                mutable
            }
        }.getOrNull()
    }

    private fun parseHexColor(value: String): Int? {
        val hex = value.trim().removePrefix("#")
        return runCatching {
            when (hex.length) {
                6 -> (0xff000000L or hex.toLong(16)).toInt()
                8 -> hex.toLong(16).toInt()
                else -> null
            }
        }.getOrNull()
    }

    private fun attribute(source: String, name: String): String =
        Regex("(?:^|\\s)$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
            .find(source)?.groupValues?.get(1).orEmpty()

    private fun decodeXml(bytes: ByteArray): String {
        val content = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        val header = content.toString(Charsets.ISO_8859_1).take(256)
        val encoding = Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)
        // Legacy TTPlayer V7 Skin.xml defaults to CP936/GBK; UTF-8 is
        // honored only when the XML declaration or BOM explicitly says so.
        val charset = runCatching {
            if (encoding.isNullOrBlank()) java.nio.charset.Charset.forName("GBK")
            else java.nio.charset.Charset.forName(encoding)
        }.getOrDefault(java.nio.charset.Charset.forName("GBK"))
        return runCatching { content.toString(charset) }.getOrElse { content.toString(Charsets.UTF_8) }
    }

    private fun java.util.zip.ZipInputStream.readBytesLimited(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var count = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            count += read
            require(count <= limit) { "皮肤包单个资源过大" }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
