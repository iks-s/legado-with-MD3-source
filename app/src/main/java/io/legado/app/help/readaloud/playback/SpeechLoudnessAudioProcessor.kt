package io.legado.app.help.readaloud.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Window RMS automatic gain for decoded speech, not perceptual/LUFS normalization.
 * Buffers at most 20 ms; stereo channels share gain to preserve their balance.
 * The peak ceiling applies here, before Sonic and platform session effects.
 */
@UnstableApi
internal class SpeechLoudnessAudioProcessor : BaseAudioProcessor() {
    private var window = ByteArray(0)
    private var bufferedBytes = 0
    private var gainDb = 0.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (hasPendingOutput()) return
        val count = min(inputBuffer.remaining(), window.size - bufferedBytes)
        inputBuffer.get(window, bufferedBytes, count)
        bufferedBytes += count
        if (bufferedBytes == window.size) emitWindow()
    }

    override fun onQueueEndOfStream() {
        if (bufferedBytes > 0) emitWindow()
    }

    override fun onFlush() {
        val frames = (inputAudioFormat.sampleRate / 50).coerceAtLeast(1)
        window = if (inputAudioFormat == AudioFormat.NOT_SET) ByteArray(0)
        else ByteArray(frames * inputAudioFormat.channelCount * 2)
        bufferedBytes = 0
        gainDb = 0.0
    }

    override fun onReset() {
        window = ByteArray(0)
        bufferedBytes = 0
        gainDb = 0.0
    }

    private fun emitWindow() {
        val channels = inputAudioFormat.channelCount
        check(bufferedBytes % (channels * 2) == 0) { "Incomplete PCM frame at end of speech" }
        val input = ByteBuffer.wrap(window, 0, bufferedBytes).order(ByteOrder.nativeOrder())
        val sampleCount = bufferedBytes / 2
        var energy = 0.0
        var peak = 0.0
        repeat(sampleCount) {
            val sample = input.short / 32768.0
            energy += sample * sample
            peak = maxOf(peak, abs(sample))
        }
        val rms = sqrt(energy / sampleCount)
        // Do not lift silence/noise, including immediately after a quiet voice was boosted.
        val gated = rms < NOISE_GATE
        val targetDb = if (gated) 0.0 else
            (20 * log10(TARGET_RMS / rms)).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        val frames = sampleCount / channels
        val durationSeconds = frames.toDouble() / inputAudioFormat.sampleRate
        val timeConstant = if (targetDb < gainDb) 0.04 else 0.4
        val smoothedDb = gainDb + (targetDb - gainDb) * (1 - exp(-durationSeconds / timeConstant))
        val peakLimit = if (peak > 0) PEAK_CEILING / peak else 1.0
        val gateLimit = if (gated) 1.0 else Double.POSITIVE_INFINITY
        val startGain = minOf(10.0.pow(gainDb / 20), peakLimit, gateLimit)
        val endGain = minOf(10.0.pow(smoothedDb / 20), peakLimit, gateLimit)
        input.rewind()
        val output = replaceOutputBuffer(bufferedBytes)
        repeat(frames) { frame ->
            val gain = startGain + (endGain - startGain) * (frame + 1) / frames
            repeat(channels) {
                output.putShort((input.short * gain).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        output.flip()
        gainDb = 20 * log10(endGain)
        bufferedBytes = 0
    }

    private companion object {
        const val TARGET_RMS = 0.1 // -20 dBFS, conservative starting point; still needs listening tests.
        const val NOISE_GATE = 0.0031622776601683794 // -50 dBFS
        const val MAX_GAIN_DB = 12.0
        const val MIN_GAIN_DB = -18.0
        const val PEAK_CEILING = 0.8912509381337456 // -1 dBFS (sample peak, not true peak)
    }
}
