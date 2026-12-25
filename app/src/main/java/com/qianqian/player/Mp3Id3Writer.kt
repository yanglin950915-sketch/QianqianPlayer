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
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal Android-safe ID3v2.3 writer for MP3 files.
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
            val oldTagBytes = readLeadingId3Length(source)
            val tag = buildId3v23(title, artist, album, albumArtist, composer, year, trackNumber, discNumber)
            BufferedOutputStream(FileOutputStream(rewritten)).use { output ->
                output.write(tag)
                BufferedInputStream(FileInputStream(source)).use { input ->
                    skipFully(input, oldTagBytes.toLong())
                    input.copyTo(output)
                }
            }

            val descriptor = context.contentResolver.openFileDescriptor(uri, "rwt")
                ?: error("系统未提供音频文件写入通道")
            descriptor.use { pfd ->
                FileOutputStream(pfd.fileDescriptor).use { output ->
                    FileInputStream(rewritten).use { input -> input.copyTo(output) }
                    output.fd.sync()
                }
            }

            val verified = readTag(context, uri)
            require(verified["TIT2"] == title && verified["TPE1"] == artist && verified["TALB"] == album &&
                (albumArtist.isBlank() || verified["TPE2"] == albumArtist) &&
                (composer.isBlank() || verified["TCOM"] == composer) &&
                (year.isBlank() || verified["TYER"] == year) &&
                (trackNumber.isBlank() || verified["TRCK"] == trackNumber) &&
                (discNumber.isBlank() || verified["TPOS"] == discNumber)) {
                "音频文件标签写入后校验不一致，请检查文件权限或文件本身"
            }
        } finally {
            source.delete()
            rewritten.delete()
        }
    }

    private fun buildId3v23(
        title: String, artist: String, album: String, albumArtist: String,
        composer: String, year: String, trackNumber: String, discNumber: String
    ): ByteArray {
        val frames = ByteArrayOutputStream()
        writeTextFrame(frames, "TIT2", title)
        writeTextFrame(frames, "TPE1", artist)
        writeTextFrame(frames, "TALB", album)
        if (albumArtist.isNotBlank()) writeTextFrame(frames, "TPE2", albumArtist)
        if (composer.isNotBlank()) writeTextFrame(frames, "TCOM", composer)
        if (year.isNotBlank()) writeTextFrame(frames, "TYER", year)
        if (trackNumber.isNotBlank()) writeTextFrame(frames, "TRCK", trackNumber)
        if (discNumber.isNotBlank()) writeTextFrame(frames, "TPOS", discNumber)
        val body = frames.toByteArray()
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0,
            ((body.size shr 21) and 0x7f).toByte(),
            ((body.size shr 14) and 0x7f).toByte(),
            ((body.size shr 7) and 0x7f).toByte(),
            (body.size and 0x7f).toByte()
        )
        return header + body
    }

    private fun writeTextFrame(output: ByteArrayOutputStream, id: String, value: String) {
        val text = value.toByteArray(Charsets.UTF_16)
        val payload = byteArrayOf(1) + text
        val size = payload.size
        output.write(id.toByteArray(Charsets.US_ASCII))
        output.write(byteArrayOf(
            (size ushr 24).toByte(), (size ushr 16).toByte(),
            (size ushr 8).toByte(), size.toByte(), 0, 0
        ))
        output.write(payload)
    }

    private fun readLeadingId3Length(file: File): Int {
        FileInputStream(file).use { input ->
            val header = ByteArray(10)
            val count = input.read(header)
            if (count < 10 || header[0] != 'I'.code.toByte() ||
                header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return 0
            val size = ((header[6].toInt() and 0x7f) shl 21) or
                ((header[7].toInt() and 0x7f) shl 14) or
                ((header[8].toInt() and 0x7f) shl 7) or
                (header[9].toInt() and 0x7f)
            require(size in 0..(64 * 1024 * 1024)) { "原有 ID3 标签长度异常，已取消写入" }
            return 10 + size + if ((header[5].toInt() and 0x10) != 0) 10 else 0
        }
    }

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
            if (stream.read(header) != 10 || header[0] != 'I'.code.toByte() ||
                header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                error("写入后未读取到 ID3 标签")
            }
            val bodySize = ((header[6].toInt() and 0x7f) shl 21) or
                ((header[7].toInt() and 0x7f) shl 14) or
                ((header[8].toInt() and 0x7f) shl 7) or
                (header[9].toInt() and 0x7f)
            require(bodySize in 0..(1024 * 1024)) { "新标签长度异常" }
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
                val size = ((body[cursor + 4].toInt() and 0xff) shl 24) or
                    ((body[cursor + 5].toInt() and 0xff) shl 16) or
                    ((body[cursor + 6].toInt() and 0xff) shl 8) or
                    (body[cursor + 7].toInt() and 0xff)
                if (size <= 0 || cursor + 10 + size > body.size) break
                val encoding = body[cursor + 10].toInt() and 0xff
                val charset = if (encoding == 1) Charsets.UTF_16 else Charsets.ISO_8859_1
                val value = String(body, cursor + 11, size - 1, charset).trim('\u0000', '\uFEFF', ' ', '\n', '\r')
                result[id] = value
                cursor += 10 + size
            }
            return result
        }
    }
}
