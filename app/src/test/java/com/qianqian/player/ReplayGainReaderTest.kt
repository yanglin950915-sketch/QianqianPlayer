package com.qianqian.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ReplayGainReaderTest {
    @Test fun parsesFlacVorbisComments() {
        val vendor = "test".toByteArray()
        val comments = listOf("REPLAYGAIN_TRACK_GAIN=-7.25 dB", "REPLAYGAIN_TRACK_PEAK=0.98")
        val block = ByteArrayOutputStream().apply {
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
            write(vendor)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comments.size).array())
            comments.forEach { value ->
                val bytes = value.toByteArray()
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array())
                write(bytes)
            }
        }.toByteArray()
        val flac = byteArrayOf(0x66, 0x4c, 0x61, 0x43) + byteArrayOf(0x84.toByte(),
            ((block.size shr 16) and 0xff).toByte(), ((block.size shr 8) and 0xff).toByte(), (block.size and 0xff).toByte()) + block
        val tags = ReplayGainReader.parse(flac)
        assertNotNull(tags)
        assertEquals(-7.25f, tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.98f, tags.trackPeak!!, 0.001f)
    }

    @Test fun parsesId3UserTextFrames() {
        val description = "REPLAYGAIN_TRACK_GAIN".toByteArray()
        val value = "-5.50 dB".toByteArray()
        val frameBody = byteArrayOf(3) + description + byteArrayOf(0) + value
        val frame = "TXXX".toByteArray() + byteArrayOf(
            0, 0, 0, frameBody.size.toByte(), 0, 0
        ) + frameBody
        val tag = byteArrayOf(0x49, 0x44, 0x33, 3, 0, 0, 0, 0, 0, (frame.size).toByte()) + frame
        val tags = ReplayGainReader.parse(tag)
        assertNotNull(tags)
        assertEquals(-5.5f, tags!!.trackGainDb!!, 0.001f)
    }

    @Test fun parsesApeV2ReplayGainItems() {
        fun little(value: Int) = byteArrayOf(
            value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte()
        )
        val key = "REPLAYGAIN_TRACK_GAIN".toByteArray()
        val value = "-8.00 dB".toByteArray()
        val item = little(value.size) + little(0) + key + byteArrayOf(0) + value
        val tagSize = item.size + 32
        val footer = "APETAGEX".toByteArray() + little(2000) + little(tagSize) + little(1) +
            little(0) + ByteArray(8)
        val tags = ReplayGainReader.parse(item + footer)
        assertNotNull(tags)
        assertEquals(-8f, tags!!.trackGainDb!!, 0.001f)
    }

    private fun vorbisCommentPacket(marker: ByteArray, comments: List<String>): ByteArray {
        val vendor = "QianqianTest".toByteArray()
        return ByteArrayOutputStream().apply {
            write(marker)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
            write(vendor)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comments.size).array())
            comments.forEach { value ->
                val bytes = value.toByteArray()
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array())
                write(bytes)
            }
        }.toByteArray()
    }

    @Test fun parsesOggVorbisReplayGainComments() {
        val packet = vorbisCommentPacket(
            byteArrayOf(3, 0x76, 0x6f, 0x72, 0x62, 0x69, 0x73),
            listOf("REPLAYGAIN_TRACK_GAIN=-6.25 dB", "REPLAYGAIN_TRACK_PEAK=0.95")
        )
        val tags = ReplayGainReader.parse(packet)
        assertNotNull(tags)
        assertEquals(-6.25f, tags!!.trackGainDb!!, 0.001f)
        assertEquals(0.95f, tags.trackPeak!!, 0.001f)
    }

    @Test fun parsesOpusTagsReplayGainComments() {
        val packet = vorbisCommentPacket(
            "OpusTags".toByteArray(Charsets.US_ASCII),
            listOf("REPLAYGAIN_ALBUM_GAIN=-3.00 dB")
        )
        val tags = ReplayGainReader.parse(packet)
        assertNotNull(tags)
        assertEquals(-3f, tags!!.albumGainDb!!, 0.001f)
    }

    private fun oggPage(body: ByteArray, lacing: IntArray, sequence: Int): ByteArray {
        val header = ByteArray(27 + lacing.size)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(header)
        header[4] = 0
        header[5] = if (sequence > 0) 1 else 2
        header[18] = sequence.toByte()
        header[26] = lacing.size.toByte()
        lacing.forEachIndexed { index, value -> header[27 + index] = value.toByte() }
        return header + body
    }

    @Test fun parsesOpusTagsAcrossOggPageSegments() {
        val vendor = ByteArray(300) { 'v'.code.toByte() }
        val comment = "REPLAYGAIN_TRACK_GAIN=-4.75 dB".toByteArray()
        val packet = ByteArrayOutputStream().apply {
            write("OpusTags".toByteArray(Charsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
            write(vendor)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array())
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comment.size).array())
            write(comment)
        }.toByteArray()
        val first = packet.copyOfRange(0, 255)
        val second = packet.copyOfRange(255, packet.size)
        val ogg = oggPage(first, intArrayOf(255), 0) + oggPage(second, intArrayOf(second.size), 1)
        val tags = ReplayGainReader.parse(ogg)
        assertNotNull(tags)
        assertEquals(-4.75f, tags!!.trackGainDb!!, 0.001f)
    }

    @Test fun gainSelectionPrefersRequestedAlbumModeClampsAndPreventsClipping() {
        val tags = ReplayGainTags(trackGainDb = 4f, albumGainDb = -4f, trackPeak = 0.5f)
        assertEquals(4f, tags.gainDb()!!, 0.001f)
        assertEquals(-4f, tags.gainDb(useAlbumGain = true)!!, 0.001f)
        val clipping = ReplayGainTags(trackGainDb = 6f, trackPeak = 0.8f)
        assertEquals((-20.0 * kotlin.math.log10(0.8)).toFloat(), clipping.gainDb()!!, 0.001f)
        assertNull(ReplayGainReader.parse(byteArrayOf(1, 2, 3)))
    }
}
