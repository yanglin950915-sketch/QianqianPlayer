package com.qianqian.player

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.media.audiofx.Visualizer

/**
 * Owns Android audio effects for the active ExoPlayer audio session.
 * The caller must invoke close() when the playback session changes or the screen is disposed.
 */
class AudioEffects(sessionId: Int) : AutoCloseable {
    private val equalizer: Equalizer? = runCatching { Equalizer(0, sessionId).apply { enabled = true } }.getOrNull()
    private val bass: BassBoost? = runCatching { BassBoost(0, sessionId).apply { enabled = true } }.getOrNull()
    private val virtualizer: Virtualizer? = runCatching { Virtualizer(0, sessionId).apply { enabled = true } }.getOrNull()
    private val loudness: LoudnessEnhancer? = runCatching { LoudnessEnhancer(sessionId).apply { enabled = true } }.getOrNull()
    private val visualizer: Visualizer? = runCatching {
        Visualizer(sessionId).apply {
            captureSize = Visualizer.getCaptureSizeRange()[1]
            setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, samplingRate: Int) {
                    latestWaveform = waveform.map { (it.toInt() - 128) / 128f }
                }
                override fun onFftDataCapture(v: Visualizer, fft: ByteArray, samplingRate: Int) {
                    latestSpectrum = fft.drop(2).chunked(2).map { pair ->
                        val re = pair.getOrElse(0) { 0 }.toInt()
                        val im = pair.getOrElse(1) { 0 }.toInt()
                        (kotlin.math.sqrt((re * re + im * im).toDouble()) / 128.0).toFloat().coerceIn(0f, 1f)
                    }
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, true)
            enabled = true
        }
    }.getOrNull()

    @Volatile var latestWaveform: List<Float> = emptyList()
        private set
    @Volatile var latestSpectrum: List<Float> = emptyList()
        private set

    val bandCount: Int get() = equalizer?.numberOfBands?.toInt() ?: 0
    val presetCount: Int get() = equalizer?.numberOfPresets?.toInt() ?: 0
    val currentPreset: Int get() = equalizer?.currentPreset?.toInt() ?: -1
    fun presetName(index: Int): String = equalizer?.getPresetName(index.toShort()).orEmpty()
    fun usePreset(index: Int) {
        if (index in 0 until presetCount) equalizer?.usePreset(index.toShort())
    }
    val bassStrength: Int get() = bass?.roundedStrength?.toInt() ?: 0
    val virtualizerStrength: Int get() = virtualizer?.roundedStrength?.toInt() ?: 0
    @Volatile var preampGain: Int = 0
        private set
    @Volatile private var replayGainMillibels: Int = 0
    fun bandLabel(index: Int): String = equalizer?.getCenterFreq(index.toShort())?.div(1000)?.let { "${it} Hz" } ?: ""
    fun bandLevel(index: Int): Int = equalizer?.getBandLevel(index.toShort())?.toInt() ?: 0
    fun bandRange(): IntRange {
        val range = equalizer?.bandLevelRange ?: return 0..0
        return range[0].toInt()..range[1].toInt()
    }
    fun setBandLevel(index: Int, level: Int) {
        val range = bandRange()
        equalizer?.setBandLevel(index.toShort(), level.coerceIn(range).toShort())
    }
    fun setBassStrength(value: Int) { bass?.setStrength(value.coerceIn(0, 1000).toShort()) }
    fun setVirtualizerStrength(value: Int) { virtualizer?.setStrength(value.coerceIn(0, 1000).toShort()) }
    /** V7 preamp control, expressed in millibels (0 dB .. +12 dB). */
    fun setPreampGain(millibels: Int) {
        preampGain = millibels.coerceIn(0, 1200)
        updateLoudnessGain()
    }
    fun setReplayGainGain(decibels: Float?) {
        replayGainMillibels = ((decibels ?: 0f) * 100f).toInt().coerceIn(-1200, 1200)
        updateLoudnessGain()
    }
    private fun updateLoudnessGain() {
        runCatching { loudness?.setTargetGain((preampGain + replayGainMillibels).coerceIn(-1200, 1200)) }
    }
    fun setEnabled(enabled: Boolean) {
        // The V7 EQ master switch must not disable ReplayGain normalization.
        equalizer?.enabled = enabled
        bass?.enabled = enabled
        virtualizer?.enabled = enabled
    }
    fun setLoudnessEnabled(enabled: Boolean) {
        loudness?.enabled = enabled
    }
    override fun close() {
        runCatching { visualizer?.enabled = false; visualizer?.release() }
        runCatching { equalizer?.release() }
        runCatching { bass?.release() }
        runCatching { virtualizer?.release() }
        runCatching { loudness?.release() }
    }
}


internal fun persistEqualizerSettings(context: Context, effects: AudioEffects) {
    val bands = org.json.JSONArray()
    for (index in 0 until effects.bandCount) bands.put(effects.bandLevel(index))
    context.getSharedPreferences("qianqian_player", Context.MODE_PRIVATE).edit()
        .putString("eq_band_levels", bands.toString())
        .putInt("bass_strength", effects.bassStrength)
        .putInt("virtualizer_strength", effects.virtualizerStrength)
        .apply()
}

/** Snapshot passed into the V7 skin renderer; refresh invalidates cached band indicators. */
data class EqualizerSkinState(val effects: AudioEffects?, val refresh: Int = 0)
