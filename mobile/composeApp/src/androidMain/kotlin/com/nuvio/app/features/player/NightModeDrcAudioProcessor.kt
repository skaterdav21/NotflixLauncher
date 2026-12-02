package com.nuvio.app.features.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * Lightweight Night Mode / Clear Dialogue DRC processor for ExoPlayer (API 24+).
 * Boosts quiet speech (+4.3 dB makeup) while smoothly compressing loud peaks (explosions/effects).
 * Zero CPU overhead when disabled: short-circuits with a direct buffer copy when [enabled] is false.
 */
@UnstableApi
internal class NightModeDrcAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var envelope: Float = 0f

    fun isNightModeEnabled(): Boolean = enabled

    fun setNightModeEnabled(value: Boolean) {
        if (enabled != value) {
            enabled = value
            if (!value) envelope = 0f
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        if (!enabled) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        val attackCoeff = 1f - exp(-1f / (0.008f * sampleRate))
        val releaseCoeff = 1f - exp(-1f / (0.180f * sampleRate))
        val threshold = 0.22f
        val makeupGain = 1.65f // ~+4.3 dB clear dialogue boost
        val ratioInv = 1f / 4.0f
        var env = envelope

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                while (inputBuffer.remaining() >= 2) {
                    val sample = inputBuffer.short.toFloat() / 32768f
                    val level = abs(sample)
                    env += (if (level > env) attackCoeff else releaseCoeff) * (level - env)
                    val gain = if (env > threshold) {
                        val over = env / threshold
                        val compressed = over.toDouble().pow(ratioInv.toDouble()).toFloat()
                        (compressed / over) * makeupGain
                    } else {
                        makeupGain
                    }
                    val shaped = softLimit(sample * gain)
                    outputBuffer.putShort((shaped * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                while (inputBuffer.remaining() >= 4) {
                    val sample = inputBuffer.float
                    val level = abs(sample)
                    env += (if (level > env) attackCoeff else releaseCoeff) * (level - env)
                    val gain = if (env > threshold) {
                        val over = env / threshold
                        val compressed = over.toDouble().pow(ratioInv.toDouble()).toFloat()
                        (compressed / over) * makeupGain
                    } else {
                        makeupGain
                    }
                    outputBuffer.putFloat(softLimit(sample * gain))
                }
            }
            else -> outputBuffer.put(inputBuffer)
        }

        envelope = env
        outputBuffer.flip()
    }

    override fun onFlush() {
        envelope = 0f
    }

    override fun onReset() {
        envelope = 0f
    }

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= 0.85f) return x
        val excess = ax - 0.85f
        val limited = 0.85f + (0.14f * excess) / (excess + 0.14f)
        return if (x >= 0f) limited else -limited
    }
}
