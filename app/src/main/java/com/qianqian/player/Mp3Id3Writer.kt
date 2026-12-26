package com.qianqian.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Android-safe ID3v2.3/2.4 writer for MP3 files.
 *
 * It rewrites the tag in a temporary file first, then replaces the MediaStore document only
 * after the new tag has been generated. Unsupported formats are rejected instead of reporting
 * a misleading successful MediaStore database-only update.
 */
object Mp3Id3Writer {
    fun write(
        context: Context, uri: Uri, title: String, artist: String, album: String,
        albumArtist: String = "", composer: String = "", year: String = "",
        trackNumber: String = "", discNumber: String = ""
    ) {
        require(uri.scheme == "content") { "歌曲不是可写入的系统媒体文件" }
        val displayName = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }.orEmpty()
        val mime = context.contentResolver.getType(uri).orEmpty()
        require(displayName.endsWith(".mp3", true) || mime.equals("audio/mpeg", true)) {
            "当前格式暂不支持直接写入音频标签（本次先支持 MP3），未修改文件"
        }

        val source = File.createTempFile("qianqian-tag-source-", ".mp3", context.cacheDir)
        val rewritten = File.createTempFile("qianqian-tag-output-", ".mp3", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取原始音频文件" }
                FileOutputStream(source).use { output -> input.copyTo(output) }
            }
            val existingTag = readExistingTag(source)
            val tag = buildId3(
                existingTag, title, artist, album, albumArtist, composer, year, trackNumber, discNumber
            )
            BufferedOutputStream(FileOutputStream(rewritten)).use { output ->
                output.write(tag)
                BufferedInputStream(FileInputStream(source)).use { input ->
                    skipFully(input, existingTag.totalBytes.toLong())
                    input.copyTo(output)
                }
            }

            try {
                replaceDocument(context, uri, rewritten)
                val verified = readTag(context, uri)
                require(verified["TIT2"] == title && verified["TPE1"] == artist && verified["TALB"] == album &&
                    (albumArtist.isBlank() || verified["TPE2"] == albumArtist) &&
                    (composer.isBlank() || verified["TCOM"] == composer) &&
                    (year.isBlank() || verified["TYER"] == year) &&
                    (trackNumber.isBlank() || verified["TRCK"] == trackNumber) &&
                    (discNumber.isBlank() || verified["TPOS"] == discNumber)) {
                    "音频文件标签写入后校验不一致，已尝试恢复原文件"
                }
            } catch (failure: Exception) {
                // If the provider truncated the document but the write/verification failed,
                // restore the byte-for-byte original before reporting failure.
                runCatching { replaceDocument(context, uri, source) }
                throw failure
            }
        } finally {
            source.delete()
            rewritten.delete()
        }
    }

    private fun replaceDocument(context: Context, uri: Uri, source: File) {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
            ?: error("系统未提供音频文件写入通道")
        descriptor.use { pfd ->
            android.system.Os.ftruncate(pfd.fileDescriptor, 0L)
            android.system.Os.lseek(pfd.fileDescriptor, 0L, android.system.OsConstants.SEEK_SET)
            FileOutputStream(pfd.fileDescriptor).use { output ->
                FileInputStream(source).use { input -> input.copyTo(output) }
                output.fd.sync()
            }
        }
    }

    private data class ExistingTag(
        val majorVersion: Int,
        val totalBytes: Int,
        val preservedFrames: List<ByteArray>
    )

    private fun readExistingTag(file: File): ExistingTag {
        FileInputStream(file).use { input ->
            val header = ByteArray(10)
            var count = 0
            while (count < header.size) {
                val read = input.read(header, count, header.size - count)
                if (read < 0) break
                count += read
            }
            if (count < 10 || header[0] != 'I'.code.toByte() ||
                header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                return ExistingTag(3, 0, emptyList())
            }
            val major = header[3].toInt() and 0xff
            require(major == 3 || major == 4) {
                "原音频使用 ID3v2.2 或未知版本，为避免丢失旧标签，本次取消写入"
            }
            val flags = header[5].toInt() and 0xff
            require((flags and 0xE0) == 0 && (flags and 0x10) == 0) {
                "原音频标签启用了扩展头、全局同步或 Footer，为避免破坏原有标签，本次取消写入"
            }
            val bodySize = syncSafeInt(header, 6)
            require(bodySize in 0..(64 * 1024 * 1024)) { "原有 ID3 标签长度异常，已取消写入" }
            val body = ByteArray(bodySize)
            var readTotal = 0
            while (readTotal < body.size) {
                val read = input.read(body, readTotal, body.size - readTotal)
                if (read < 0) break
                readTotal += read
            }
            require(readTotal == body.size) { "原有 ID3 标签数据不完整" }

            val replacedIds = setOf("TIT2", "TPE1", "TALB", "TPE2", "TCOM", "TYER", "TRCK", "TPOS")
            val preserved = mutableListOf<ByteArray>()
            var cursor = 0
            while (cursor + 10 <= body.size) {
                val id = String(body, cursor, 4, Charsets.US_ASCII)
                if (id.all { it == '\u0000' }) break
                val frameSize = if (major == 4) syncSafeInt(body, cursor + 4)
                    else bigEndianInt(body, cursor + 4)
                if (frameSize < 0 || cursor + 10 + frameSize > body.size) break
                if (id !in replacedIds) {
                    preserved += body.copyOfRange(cursor, cursor + 10 + frameSize)
                }
                cursor += 10 + frameSize
            }
            return ExistingTag(major, 10 + bodySize, preserved)
        }
    }

    private fun buildId3(
        existing: ExistingTag, title: String, artist: String, album: String,
        albumArtist: String, composer: String, year: String, trackNumber: String, discNumber: String
    ): ByteArray {
        val major = existing.majorVersion
        val frames = ByteArrayOutputStream()
        existing.preservedFrames.forEach { frame -> frames.write(frame) }
        writeTextFrame(frames, major, "TIT2", title)
        writeTextFrame(frames, major, "TPE1", artist)
        writeTextFrame(frames, major, "TALB", album)
        if (albumArtist.isNotBlank()) writeTextFrame(frames, major, "TPE2", albumArtist)
        if (composer.isNotBlank()) writeTextFrame(frames, major, "TCOM", composer)
        if (year.isNotBlank()) writeTextFrame(frames, major, "TYER", year)
        if (trackNumber.isNotBlank()) writeTextFrame(frames, major, "TRCK", trackNumber)
        if (discNumber.isNotBlank()) writeTextFrame(frames, major, "TPOS", discNumber)
        val body = frames.toByteArray()
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), major.toByte(), 0, 0,
            ((body.size shr 21) and 0x7f).toByte(),
            ((body.size shr 14) and 0x7f).toByte(),
            ((body.size shr 7) and 0x7f).toByte(),
            (body.size and 0x7f).toByte()
        )
        return header + body
    }

    private fun writeTextFrame(output: ByteArrayOutputStream, major: Int, id: String, value: String) {
        val encoding = if (major == 4) 3 else 1
        val text = if (major == 4) value.toByteArray(Charsets.UTF_8) else value.toByteArray(Charsets.UTF_16)
        val payload = byteArrayOf(encoding.toByte()) + text
        val size = payload.size
        output.write(id.toByteArray(Charsets.US_ASCII))
        if (major == 4) {
            output.write(byteArrayOf(
                ((size shr 21) and 0x7f).toByte(), ((size shr 14) and 0x7f).toByte(),
                ((size shr 7) and 0x7f).toByte(), (size and 0x7f).toByte(), 0, 0
            ))
        } else {
            output.write(byteArrayOf(
                (size ushr 24).toByte(), (size ushr 16).toByte(),
                (size ushr 8).toByte(), size.toByte(), 0, 0
            ))
        }
        output.write(payload)
    }

    private fun syncSafeInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7f) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7f) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7f) shl 7) or
            (bytes[offset + 3].toInt() and 0x7f)

    private fun bigEndianInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 24) or
            ((bytes[offset + 1].toInt() and 0xff) shl 16) or
            ((bytes[offset + 2].toInt() and 0xff) shl 8) or
            (bytes[offset + 3].toInt() and 0xff)

    private fun skipFully(input: java.io.InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) error("原始音频文件标签区不完整")
                remaining--
            } else remaining -= skipped
        }
    }

    private fun readTag(context: Context, uri: Uri): Map<String, String> {
        val header = ByteArray(10)
        val input = context.contentResolver.openInputStream(uri) ?: error("无法校验写入结果")
        input.use { stream ->
            var headerBytes = 0
            while (headerBytes < header.size) {
                val count = stream.read(header, headerBytes, header.size - headerBytes)
                if (count < 0) break
                headerBytes += count
            }
            if (headerBytes != 10 || header[0] != 'I'.code.toByte() ||
                header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                error("写入后未读取到 ID3 标签")
            }
            val bodySize = ((header[6].toInt() and 0x7f) shl 21) or
                ((header[7].toInt() and 0x7f) shl 14) or
                ((header[8].toInt() and 0x7f) shl 7) or
                (header[9].toInt() and 0x7f)
            require(bodySize in 0..(64 * 1024 * 1024)) { "新标签长度异常" }
            val body = ByteArray(bodySize)
            var offset = 0
            while (offset < body.size) {
                val read = stream.read(body, offset, body.size - offset)
                if (read < 0) break
                offset += read
            }
            require(offset == body.size) { "新标签数据不完整" }
            val result = linkedMapOf<String, String>()
            var cursor = 0
            while (cursor + 10 <= body.size) {
                val id = String(body, cursor, 4, Charsets.US_ASCII)
                if (id.all { it == '\u0000' }) break
                val size = if ((header[3].toInt() and 0xff) == 4) syncSafeInt(body, cursor + 4)
                    else bigEndianInt(body, cursor + 4)
                if (size < 0 || cursor + 10 + size > body.size) break
                if (size == 0) {
                    cursor += 10
                    continue
                }
                if (id.startsWith("T")) {
                    val encoding = body[cursor + 10].toInt() and 0xff
                    val charset = when (encoding) {
                        1 -> Charsets.UTF_16
                        3 -> Charsets.UTF_8
                        else -> Charsets.ISO_8859_1
                    }
                    val value = String(body, cursor + 11, size - 1, charset)
                        .trim('\u0000', '\uFEFF', ' ', '\n', '\r')
                    result[id] = value
                }
                cursor += 10 + size
            }
            return result
        }
    }
}
