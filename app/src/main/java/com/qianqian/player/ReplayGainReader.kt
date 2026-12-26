package com.qianqian.player

import android.content.Context
import android.net.Uri
import android.system.Os
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ReplayGain metadata read from common V7-era audio containers. */
data class ReplayGainTags(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null
) {
    fun gainDb(useAlbumGain: Boolean = false): Float? {
        val gain = (if (useAlbumGain) albumGainDb ?: trackGainDb else trackGainDb ?: albumGainDb)
            ?: return null
        val peak = (if (useAlbumGain) albumPeak ?: trackPeak else trackPeak ?: albumPeak)
            ?.takeIf { it > 0f }
        val peakLimitedGain = if (peak != null) {
            minOf(gain, (-20.0 * kotlin.math.log10(peak.toDouble())).toFloat())
        } else gain
        return peakLimitedGain.coerceIn(-20f, 12f)
    }
}

object ReplayGainReader {
    private const val MAX_HEAD = 2 * 1024 * 1024
    private const val MAX_TAIL = 256 * 1024

    fun read(context: Context, uri: Uri): ReplayGainTags? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val size = descriptor.statSize
            if (size <= 0L) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var remaining = MAX_HEAD
                    while (remaining > 0) {
                        val count = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (count <= 0) break
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                    parse(output.toByteArray())
                }
            } else {
                fun readAt(offset: Long, count: Int): ByteArray {
                    if (count <= 0) return ByteArray(0)
                    val buffer = ByteArray(count)
                    val read = Os.pread(descriptor.fileDescriptor, buffer, 0, count, offset)
                    return if (read <= 0) ByteArray(0) else buffer.copyOf(read)
                }
                val head = readAt(0L, minOf(size, MAX_HEAD.toLong()).toInt())
                parse(head) ?: if (size > MAX_HEAD) {
                    val tailSize = minOf(size, MAX_TAIL.toLong()).toInt()
                    parseApeV2(readAt((size - tailSize).coerceAtLeast(0L), tailSize))
                } else parseApeV2(head)
            }
        }
    }.getOrNull()

    fun parse(bytes: ByteArray): ReplayGainTags? {
        parseFlac(bytes)?.let { return it }
        parseId3(bytes)?.let { return it }
        parseOggComments(bytes)?.let { return it }
        return parseApeV2(bytes)
    }

    /** Reads Vorbis comments from Ogg pages, including packets split across page segments. */
    private fun parseOggComments(bytes: ByteArray): ReplayGainTags? {
        val packets = mutableListOf<ByteArray>()
        val packet = java.io.ByteArrayOutputStream()
        var offset = 0
        var parsedOggPage = false
        while (offset + 27 <= bytes.size) {
            if (bytes[offset] != 'O'.code.toByte() || bytes[offset + 1] != 'g'.code.toByte() ||
                bytes[offset + 2] != 'g'.code.toByte() || bytes[offset + 3] != 'S'.code.toByte()
            ) {
                offset++
                continue
            }
            val segmentCount = bytes[offset + 26].toInt() and 0xff
            val tableStart = offset + 27
            val bodyStart = tableStart + segmentCount
            if (bodyStart > bytes.size) break
            val bodyLength = (0 until segmentCount).sumOf { bytes[tableStart + it].toInt() and 0xff }
            if (bodyStart.toLong() + bodyLength > bytes.size) break
            parsedOggPage = true
            var bodyOffset = bodyStart
            for (segment in 0 until segmentCount) {
                val length = bytes[tableStart + segment].toInt() and 0xff
                packet.write(bytes, bodyOffset, length)
                bodyOffset += length
                if (length < 255) {
                    packets += packet.toByteArray()
                    packet.reset()
                }
            }
            offset = bodyStart + bodyLength
        }
        val vorbisMarker = byteArrayOf(3, 0x76, 0x6f, 0x72, 0x62, 0x69, 0x73)
        val opusMarker = "OpusTags".toByteArray(Charsets.US_ASCII)
        if (!parsedOggPage) {
            // Also accept raw codec comment packets (useful for embedded metadata readers/tests).
            return when {
                bytes.size >= vorbisMarker.size && bytes.copyOfRange(0, vorbisMarker.size).contentEquals(vorbisMarker) ->
                    parseVorbisCommentPacket(bytes, vorbisMarker.size)
                bytes.size >= opusMarker.size && bytes.copyOfRange(0, opusMarker.size).contentEquals(opusMarker) ->
                    parseVorbisCommentPacket(bytes, opusMarker.size)
                else -> parseVorbisCommentPacket(bytes)
            }
        }
        return packets.firstNotNullOfOrNull { candidate ->
            when {
                candidate.size >= vorbisMarker.size && candidate.copyOfRange(0, vorbisMarker.size).contentEquals(vorbisMarker) ->
                    parseVorbisCommentPacket(candidate, vorbisMarker.size)
                candidate.size >= opusMarker.size && candidate.copyOfRange(0, opusMarker.size).contentEquals(opusMarker) ->
                    parseVorbisCommentPacket(candidate, opusMarker.size)
                else -> null
            }
        }
    }

    private fun parseVorbisCommentPacket(packet: ByteArray, start: Int = 0): ReplayGainTags? {
        if (start < 0 || start + 8 > packet.size) return null
        return runCatching {
            val buffer = ByteBuffer.wrap(packet, start, packet.size - start)
                .slice().order(ByteOrder.LITTLE_ENDIAN)
            val vendorLength = buffer.int
            require(vendorLength >= 0 && vendorLength <= buffer.remaining())
            buffer.position(buffer.position() + vendorLength)
            require(buffer.remaining() >= 4)
            val count = buffer.int
            require(count in 0..10000)
            val values = linkedMapOf<String, String>()
            repeat(count) {
                require(buffer.remaining() >= 4)
                val length = buffer.int
                require(length >= 0 && length <= buffer.remaining())
                val entry = ByteArray(length)
                buffer.get(entry)
                val text = entry.toString(Charsets.UTF_8)
                val separator = text.indexOf('=')
                if (separator > 0) values[text.substring(0, separator).uppercase()] = text.substring(separator + 1)
            }
            toTags(values)
        }.getOrNull()
    }

    private fun parseFlac(bytes: ByteArray): ReplayGainTags? {
        if (bytes.size < 8 || !bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(0x66, 0x4c, 0x61, 0x43))) return null
        var offset = 4
        val values = linkedMapOf<String, String>()
        var last = false
        while (!last && offset + 4 <= bytes.size) {
            val header = bytes[offset].toInt() and 0xff
            last = header and 0x80 != 0
            val type = header and 0x7f
            val length = ((bytes[offset + 1].toInt() and 0xff) shl 16) or
                ((bytes[offset + 2].toInt() and 0xff) shl 8) or (bytes[offset + 3].toInt() and 0xff)
            offset += 4
            if (length < 0 || offset.toLong() + length > bytes.size) return null
            if (type == 4) parseVorbisComments(bytes.copyOfRange(offset, offset + length), values)
            offset += length
        }
        return toTags(values)
    }

    private fun parseVorbisComments(block: ByteArray, values: MutableMap<String, String>) {
        if (block.size < 8) return
        val buffer = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLength = buffer.int
        if (vendorLength < 0 || vendorLength > buffer.remaining()) return
        buffer.position(buffer.position() + vendorLength)
        if (buffer.remaining() < 4) return
        val count = buffer.int.coerceIn(0, 10000)
        repeat(count) {
            if (buffer.remaining() < 4) return
            val length = buffer.int
            if (length < 0 || length > buffer.remaining()) return
            val entry = ByteArray(length)
            buffer.get(entry)
            val text = entry.toString(Charsets.UTF_8)
            val separator = text.indexOf('=')
            if (separator > 0) values[text.substring(0, separator).uppercase()] = text.substring(separator + 1)
        }
    }

    private fun parseId3(bytes: ByteArray): ReplayGainTags? {
        if (bytes.size < 10 || bytes[0] != 0x49.toByte() || bytes[1] != 0x44.toByte() || bytes[2] != 0x33.toByte()) return null
        val version = bytes[3].toInt() and 0xff
        if (version !in 3..4) return null
        val tagSize = syncSafe(bytes, 6)
        val end = (10L + tagSize).coerceAtMost(bytes.size.toLong()).toInt()
        var offset = 10
        val values = linkedMapOf<String, String>()
        while (offset + 10 <= end) {
            val id = bytes.copyOfRange(offset, offset + 4).toString(Charsets.ISO_8859_1)
            if (id.all { it == '\u0000' }) break
            val frameSize = if (version == 4) syncSafe(bytes, offset + 4) else
                ((bytes[offset + 4].toInt() and 0xff) shl 24) or ((bytes[offset + 5].toInt() and 0xff) shl 16) or
                    ((bytes[offset + 6].toInt() and 0xff) shl 8) or (bytes[offset + 7].toInt() and 0xff)
            offset += 10
            if (frameSize <= 0 || offset.toLong() + frameSize > end) break
            if (id == "TXXX") parseTxxx(bytes.copyOfRange(offset, offset + frameSize), values)
            offset += frameSize
        }
        return toTags(values)
    }

    private fun parseTxxx(frame: ByteArray, values: MutableMap<String, String>) {
        if (frame.size < 2) return
        val encoding = frame[0].toInt() and 0xff
        val charset = when (encoding) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        val separator = if (encoding == 1 || encoding == 2) {
            var index = 1
            while (index + 1 < frame.size && !(frame[index] == 0.toByte() && frame[index + 1] == 0.toByte())) index += 2
            index
        } else findByte(frame, 0, 1).let { if (it < 0) frame.size else it }
        if (separator >= frame.size) return
        val description = frame.copyOfRange(1, separator).toString(charset).trim('\u0000', ' ', '\uFEFF')
        val valueStart = if (encoding == 1 || encoding == 2) (separator + 2).coerceAtMost(frame.size) else (separator + 1).coerceAtMost(frame.size)
        val value = frame.copyOfRange(valueStart, frame.size).toString(charset).trim('\u0000', ' ', '\uFEFF')
        if (description.isNotBlank() && value.isNotBlank()) values[description.uppercase()] = value
    }

    private fun parseApeV2(bytes: ByteArray): ReplayGainTags? {
        val signature = "APETAGEX".toByteArray(Charsets.US_ASCII)
        var footer = -1
        for (i in bytes.size - 32 downTo 0) {
            if (bytes.copyOfRange(i, i + 8).contentEquals(signature)) { footer = i; break }
        }
        if (footer < 0 || footer + 32 > bytes.size) return null
        fun little(offset: Int): Long =
            (bytes[offset].toLong() and 0xff) or ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                ((bytes[offset + 2].toLong() and 0xff) shl 16) or ((bytes[offset + 3].toLong() and 0xff) shl 24)
        val tagSize = little(footer + 12).toInt()
        val itemCount = little(footer + 16).toInt().coerceIn(0, 10000)
        var offset = (footer - (tagSize - 32)).coerceAtLeast(0)
        val values = linkedMapOf<String, String>()
        repeat(itemCount) {
            if (offset + 8 > footer) return@repeat
            val valueSize = little(offset).toInt()
            offset += 8
            val keyEnd = findByte(bytes, 0, offset).let { if (it < 0 || it > footer) footer else it }
            if (keyEnd == footer) return@repeat
            val key = bytes.copyOfRange(offset, keyEnd).toString(Charsets.US_ASCII).uppercase()
            offset = keyEnd + 1
            if (valueSize < 0 || offset.toLong() + valueSize > footer) return@repeat
            values[key] = bytes.copyOfRange(offset, offset + valueSize).toString(Charsets.UTF_8).trim()
            offset += valueSize
        }
        return toTags(values)
    }

    private fun toTags(values: Map<String, String>): ReplayGainTags? {
        fun number(key: String): Float? = values[key]?.trim()?.removeSuffix("dB")?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }
        val tags = ReplayGainTags(
            number("REPLAYGAIN_TRACK_GAIN"),
            number("REPLAYGAIN_ALBUM_GAIN"),
            number("REPLAYGAIN_TRACK_PEAK"),
            number("REPLAYGAIN_ALBUM_PEAK")
        )
        return tags.takeIf { it.trackGainDb != null || it.albumGainDb != null || it.trackPeak != null || it.albumPeak != null }
    }

    private fun findByte(bytes: ByteArray, value: Byte, start: Int): Int {
        for (index in start.coerceAtLeast(0) until bytes.size) {
            if (bytes[index] == value) return index
        }
        return -1
    }

    private fun syncSafe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7f) shl 21) or ((bytes[offset + 1].toInt() and 0x7f) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7f) shl 7) or (bytes[offset + 3].toInt() and 0x7f)
}
