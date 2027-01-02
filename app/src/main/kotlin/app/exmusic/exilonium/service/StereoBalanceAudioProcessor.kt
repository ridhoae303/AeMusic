package app.exmusic.exilonium.service

import androidx.media3.common.C
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Applies left/right balance and optional mono downmix to PCM output. The processor deliberately
 * supports both PCM16 and PCM float so the effect does not silently disappear on float-capable
 * audio paths.
 */
internal class StereoBalanceAudioProcessor : BaseAudioProcessor() {
    @Volatile
    private var balance = 0f

    @Volatile
    private var mono = false

    fun update(balance: Float, mono: Boolean) {
        this.balance = balance.coerceIn(-1f, 1f)
        this.mono = mono
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.channelCount < 2) return AudioProcessor.AudioFormat.NOT_SET
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channelCount = inputAudioFormat.channelCount
        val isMono = mono
        val currentBalance = balance
        // Negative values favor the left channel; positive values favor the right.
        val leftGain = if (currentBalance > 0f) 1f - currentBalance else 1f
        val rightGain = if (currentBalance < 0f) 1f + currentBalance else 1f
        val bytesPerSample = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frameSize = channelCount * bytesPerSample
        val frameCount = inputBuffer.remaining() / frameSize
        val output = replaceOutputBuffer(frameCount * frameSize).order(ByteOrder.LITTLE_ENDIAN)
        val input = inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        repeat(frameCount) {
            if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
                val frameStart = input.position()
                val left = input.getFloat()
                val right = input.getFloat()
                val monoSample = (left + right) * 0.5f
                output.putFloat(if (isMono) monoSample else left * leftGain)
                output.putFloat(if (isMono) monoSample else right * rightGain)
                for (channel in 2 until channelCount) {
                    output.putFloat(input.getFloat())
                }
                // Keep the input cursor aligned even if a future PCM layout adds padding.
                input.position(frameStart + frameSize)
            } else {
                val frameStart = input.position()
                val left = input.short.toInt()
                val right = input.short.toInt()
                val monoSample = (left + right) / 2
                val outLeft = if (isMono) monoSample else (left * leftGain).toInt()
                val outRight = if (isMono) monoSample else (right * rightGain).toInt()
                output.putShort(outLeft.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                output.putShort(outRight.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                for (channel in 2 until channelCount) output.putShort(input.short)
                input.position(frameStart + frameSize)
            }
        }
        output.flip()
    }
}
