package com.qianqian.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class SkinPackageInfo(
    val file: File,
    val name: String,
    val author: String,
    val resourceCount: Int,
    val preview: Bitmap?,
    val previewEntry: String?
)

/**
 * Reads the original TTPlayer skin container. A .skn file is a ZIP package;
 * Skin.xml describes the windows and points to the original BMP/PNG atlases.
 */
object SkinPackageReader {
    private const val MAX_ENTRY_BYTES = 24 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 96 * 1024 * 1024

    fun inspect(file: File): SkinPackageInfo {
        require(file.isFile && file.length() > 0L) { "皮肤文件为空" }
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(FileInputStream(file)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val safeName = entry.name.replace('\\\\', '/')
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
        val skinTag = Regex("<skin\\b([^>]*)>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1).orEmpty()
        val name = attribute(skinTag, "name").ifBlank { file.nameWithoutExtension }
        val author = attribute(skinTag, "author").ifBlank { "未知作者" }
        val playerTag = Regex("<player_window\\b([^>]*)>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1).orEmpty()
        val preferredImage = attribute(playerTag, "image")
        val imageEntry = entries.keys.firstOrNull { it.equals(preferredImage, true) || it.endsWith("/$preferredImage", true) }
            ?: entries.keys.firstOrNull { it.substringAfterLast('/').substringAfterLast('.').lowercase(Locale.ROOT) in setOf("bmp", "png", "jpg", "jpeg") }
        val preview = imageEntry?.let { key ->
            entries.entries.firstOrNull { it.key == key }?.value?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
        return SkinPackageInfo(file, name, author, entries.size, preview, imageEntry)
    }

    private fun attribute(source: String, name: String): String =
        Regex("(?:^|\\\\s)$name\\\\s*=\\\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
            .find(source)?.groupValues?.get(1).orEmpty()

    private fun decodeXml(bytes: ByteArray): String {
        val content = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        val header = content.toString(Charsets.ISO_8859_1).take(256)
        val encoding = Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)
        val charset = runCatching { if (encoding.isNullOrBlank()) Charsets.UTF_8 else java.nio.charset.Charset.forName(encoding) }
            .getOrDefault(Charsets.UTF_8)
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
