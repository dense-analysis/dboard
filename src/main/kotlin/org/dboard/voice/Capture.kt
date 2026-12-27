// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Keep 16 kHz capture on the fast path. A device may reject the voice
 * preset or a particular rate. Security exceptions always propagate. */
internal fun openCapture(start: (voice: Boolean, rate: Int) -> AudioStream): AudioStream {
    for (rate in intArrayOf(16_000, 48_000, 44_100)) {
        for (voice in booleanArrayOf(true, false)) {
            val stream = try {
                start(voice, rate)
            } catch (error: RuntimeException) {
                if (error !is IllegalStateException && error !is IllegalArgumentException &&
                    error !is UnsupportedOperationException) throw error
                continue
            }
            if (rate == 16_000) return stream
            return try {
                Downsample(stream, rate)
            } catch (error: Throwable) {
                stream.close()
                throw error
            }
        }
    }
    error("No available microphone format")
}

/** The recorder and VAD both use 20 ms frames, an exact number of samples
 * at each rate. Keep a short history for the low-pass filter across reads. */
private class Downsample(private val input: AudioStream, rate: Int) : AudioStream {
    private val raw = ShortArray(rate / 50)
    private val pcm = ShortArray(TAPS + raw.size)
    private val starts = IntArray(Segments.FRAME) { it * rate / 16_000 }
    // 48 kHz needs one phase. 44.1 kHz repeats after 160 output samples.
    private val kernels = Array(if (rate == 48_000) 1 else 160) { i ->
        val fraction = i * rate % 16_000 / 16_000.0
        val cutoff = 7200.0 / rate
        val coefficients = FloatArray(TAPS) { k ->
            val t = k - TAPS / 2 - fraction
            val sinc = if (t == 0.0) 2 * cutoff else sin(2 * PI * cutoff * t) / (PI * t)
            val window = .5 - .5 * cos(2 * PI * k / (TAPS - 1))
            (sinc * window).toFloat()
        }
        val sum = coefficients.sum()
        for (k in coefficients.indices) coefficients[k] /= sum
        coefficients
    }

    override fun read(frame: ShortArray): Boolean {
        require(frame.size == Segments.FRAME)
        if (!input.read(raw)) return false
        raw.copyInto(pcm, TAPS)
        for (i in frame.indices) {
            val kernel = kernels[i % kernels.size]
            val start = starts[i]
            var value = 0f
            for (k in kernel.indices) value += kernel[k] * pcm[start + k]
            frame[i] = value.roundToInt().coerceIn(-32768, 32767).toShort()
        }
        pcm.copyInto(pcm, 0, raw.size)
        return true
    }

    override fun stop() = input.stop()

    override fun close() {
        raw.fill(0)
        pcm.fill(0)
        input.close()
    }

    private companion object { const val TAPS = 48 }
}
