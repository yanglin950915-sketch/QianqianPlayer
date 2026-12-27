package com.qianqian.player

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Transactional audio tag writer. Jaudiotagger's Android-compatible fork handles
 * ID3, Vorbis comments, MP4 atoms, ASF and WAV/AIFF metadata without re-encoding audio.
 */
object Mp3Id3Writer {
    private val supportedExtensions = setOf(
        "mp3", "flac", "ogg", "oga", "opus", "m4a", "mp4", "wav", "aiff", "aif", "wma", "asf", "dsf"
    )

    fun write(
        context: Context, uri: Uri, title: String, artist: String, album: String,
        albumArtist: String = "", composer: String = "", year: String = "",
        trackNumber: String = "", discNumber: String = ""
    ) {
        require(uri.scheme == "content") { "歌曲不是可写入的系统媒体文件" }
        val displayName = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }.orEmpty()
        val extension = displayName.substringAfterLast('.', "").lowercase()
        require(extension in supportedExtensions) {
            "暂不支持写入 .$extension 格式标签；目前支持 MP3、FLAC、OGG、OPUS、M4A、WAV、AIFF、WMA、DSF。原文件未修改。"
        }

        val source = File.createTempFile("qianqian-tag-source-", ".$extension", context.cacheDir)
        val rewritten = File.createTempFile("qianqian-tag-output-", ".$extension", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取原始音频文件" }
                FileOutputStream(source).use { output -> input.copyTo(output) }
            }
            source.copyTo(rewritten, overwrite = true)

            val audio = AudioFileIO.read(rewritten)
            val tag = audio.tag ?: audio.createDefaultTag().also { audio.tag = it }
            setOrDelete(tag, FieldKey.TITLE, title)
            setOrDelete(tag, FieldKey.ARTIST, artist)
            setOrDelete(tag, FieldKey.ALBUM, album)
            setOrDelete(tag, FieldKey.ALBUM_ARTIST, albumArtist)
            setOrDelete(tag, FieldKey.COMPOSER, composer)
            setOrDelete(tag, FieldKey.YEAR, year)
            setOrDelete(tag, FieldKey.TRACK, trackNumber)
            setOrDelete(tag, FieldKey.DISC_NO, discNumber)
            audio.commit()

            verify(rewritten, title, artist, album, albumArtist, composer, year, trackNumber, discNumber)

            try {
                replaceDocument(context, uri, rewritten)
                val check = File.createTempFile("qianqian-tag-check-", ".$extension", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "无法校验写入结果" }
                        FileOutputStream(check).use { output -> input.copyTo(output) }
                    }
                    verify(check, title, artist, album, albumArtist, composer, year, trackNumber, discNumber)
                } finally { check.delete() }
            } catch (failure: Exception) {
                runCatching { replaceDocument(context, uri, source) }
                throw IllegalStateException(
                    "音频标签写入或校验失败，已尝试恢复原文件：" + (failure.message ?: "未知错误"), failure
                )
            }
        } catch (failure: Exception) {
            throw IllegalStateException(
                failure.message?.takeIf { it.isNotBlank() } ?: "当前音频格式暂不支持安全写入标签，原文件未修改。",
                failure
            )
        } finally {
            source.delete()
            rewritten.delete()
        }
    }

    private fun setOrDelete(tag: org.jaudiotagger.tag.Tag, key: FieldKey, value: String) {
        if (value.isBlank()) tag.deleteField(key) else tag.setField(key, value)
    }

    private fun verify(
        file: File, title: String, artist: String, album: String,
        albumArtist: String, composer: String, year: String, track: String, disc: String
    ) {
        val tag = AudioFileIO.read(file).tag ?: error("写入后未读取到音频标签")
        fun matches(key: FieldKey, expected: String) {
            if (expected.isNotBlank()) {
                val actual = runCatching { tag.getFirst(key) }.getOrDefault("")
                require(actual == expected) { "标签校验失败：${key.name}（期望“${expected}”，实际“${actual}”）" }
            }
        }
        matches(FieldKey.TITLE, title)
        matches(FieldKey.ARTIST, artist)
        matches(FieldKey.ALBUM, album)
        matches(FieldKey.ALBUM_ARTIST, albumArtist)
        matches(FieldKey.COMPOSER, composer)
        matches(FieldKey.YEAR, year)
        matches(FieldKey.TRACK, track)
        matches(FieldKey.DISC_NO, disc)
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
}
