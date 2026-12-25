package com.qianqian.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class ReplayGainScanResult(
    val gainDb: Float,
    val peak: Float,
    val rmsDb: Float,
    val sampleCount: Long
)

/**
 * Offline Android decoder scan. This is an app-local RMS/peak estimate, not a
 * bit-for-bit implementation of the Windows ReplayGain/R128 filter bank and it
 * does not rewrite embedded file tags.
 */
object ReplayGainScanner {
    private class Accumulator {
        var sumSquares = 0.0
        var peak = 0.0
        var samples = 0L

        fun add(value: Float) {
            val sample = value.toDouble()
            sumSquares += sample * sample
            peak = max(peak, kotlin.math.abs(sample))
            samples++
        }
    }

    suspend fun scan(context: Context, uri: Uri): ReplayGainScanResult = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val audioIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("文件中没有可解码的音轨")
            extractor.selectTrack(audioIndex)
            val inputFormat = extractor.getTrackFormat(audioIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("无法识别音频格式")
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val outputInfo = MediaCodec.BufferInfo()
            val accumulator = Accumulator()
            var inputEnded = false
            var outputEnded = false
            var outputEncoding = AudioFormat.ENCODING_PCM_16BIT
            var idleLoops = 0

            while (!outputEnded) {
                jobContext.ensureActive()
                var queuedInput = false
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: error("解码器未提供输入缓冲区")
                        inputBuffer.clear()
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0
                            )
                            extractor.advance()
                        }
                        queuedInput = true
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(outputInfo, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outputFormat = codec.outputFormat
                        if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outputEncoding = outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        idleLoops = 0
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        idleLoops = if (queuedInput) 0 else idleLoops + 1
                    }
                    else -> if (outputIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && outputInfo.size > 0) {
                            accumulate(outputBuffer, outputInfo.offset, outputInfo.size, outputEncoding, accumulator)
                        }
                        outputEnded = outputInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                        idleLoops = 0
                    }
                }
                check(idleLoops < 30_000) { "音频解码超时或解码器没有输出 PCM" }
            }

            require(accumulator.samples > 0L && accumulator.peak > 0.0) { "没有获得有效 PCM 音频数据" }
            val rms = sqrt(accumulator.sumSquares / accumulator.samples).coerceIn(1.0e-9, 1.0)
            val rmsDb = (20.0 * log10(rms)).toFloat()
            val peak = accumulator.peak.coerceIn(1.0e-9, 1.0).toFloat()
            val targetGain = -18.0f - rmsDb
            val peakLimit = (-20.0 * log10(peak.toDouble())).toFloat()
            ReplayGainScanResult(
                gainDb = minOf(targetGain, peakLimit).coerceIn(-20f, 12f),
                peak = peak,
                rmsDb = rmsDb,
                sampleCount = accumulator.samples
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun accumulate(
        source: ByteBuffer,
        offset: Int,
        size: Int,
        encoding: Int,
        accumulator: Accumulator
    ) {
        val buffer = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val start = offset.coerceAtLeast(0)
        val end = (offset + size).coerceAtMost(buffer.capacity())
        when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                var index = start
                while (index + 4 <= end) {
                    accumulator.add(buffer.getFloat(index).coerceIn(-1f, 1f))
                    index += 4
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                for (index in start until end) {
                    accumulator.add(((buffer.get(index).toInt() and 0xff) - 128) / 128f)
                }
            }
            else -> {
                var index = start
                while (index + 2 <= end) {
                    accumulator.add(buffer.getShort(index) / 32768f)
                    index += 2
                }
            }
        }
    }
}
