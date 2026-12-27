// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import kotlin.math.min

/** Operates on a single recording thread. A frame is 20 ms of mono 16 kHz PCM. */
internal class Segments(private val silenceSeconds: Int, windowSeconds: Int = 12) {
    init { require(windowSeconds in 12..30) }
    private val maximum = windowSeconds * 50
    // Let a pause spanning the window boundary finish before choosing a cut.
    private val samples = ShortArray((maximum + PAUSE) * FRAME)
    private val energy = LongArray(maximum + PAUSE)
    private var size = 0
    private var silentFrames = 0
    private var spokenFrames = 0
    private var frames = 0
    private var speaking = false
    private var previewed = 0
    var hasSpeech = false
        private set

    val atPause get() = silentFrames >= PAUSE

    val shouldStop: Boolean get() = silenceSeconds > 0 &&
        (if (hasSpeech) silentFrames >= silenceSeconds * 50 else frames >= 750)

    fun append(frame: ShortArray, speech: Boolean): FloatArray? {
        require(frame.size == FRAME)
        frames++
        silentFrames = if (speech) 0 else silentFrames + 1
        if (speech) spokenFrames++
        if (spokenFrames >= 5) {
            hasSpeech = true
            speaking = true
        }
        if (!speaking && size >= 20 && !speech) {
            // Retain enough pre-roll to keep the onset preceding the VAD decision.
            drop(size - 15)
            spokenFrames = 0
        }
        frame.copyInto(samples, size * FRAME)
        energy[size++] = frame.sumOf { it.toLong() * it }
        return when {
            speaking && atPause -> finish()
            size >= maximum && speech -> take(quietBoundary())
            else -> null
        }
    }

    /** Only the current unfinished segment can be previewed. */
    fun preview(fast: Boolean = false): FloatArray? {
        // Parakeet re-encodes this unfinished window. Start promptly, then
        // space requests further apart as the window grows. The caller also
        // requires an idle inference thread before copying samples.
        val interval = if (fast) (35 + size / 6).coerceAtMost(110) else 135
        if (!speaking || size > maximum || size - previewed < interval) return null
        previewed = size
        return floats(size)
    }

    fun clear() {
        samples.fill(0)
        energy.fill(0)
        size = 0
        speaking = false
    }

    fun finish(): FloatArray? {
        val result = if (speaking) floats(minOf(maximum, size, size - silentFrames + 12)) else null
        size = 0
        previewed = 0
        spokenFrames = 0
        speaking = false
        return result
    }

    private fun quietBoundary(): Int {
        var best = Long.MAX_VALUE
        var split = size - 1
        for (i in maximum - 175 until min(size - 2, maximum)) {
            val power = energy[i - 1] + energy[i] + energy[i + 1]
            if (power < best) {
                best = power
                split = i
            }
        }
        return split
    }

    private fun drop(frames: Int) {
        samples.copyInto(samples, 0, frames * FRAME, size * FRAME)
        energy.copyInto(energy, 0, frames, size)
        size -= frames
    }

    private fun take(count: Int): FloatArray {
        val data = floats(count)
        drop(count)
        previewed = (previewed - count).coerceAtLeast(0)
        return data
    }

    private fun floats(frames: Int) = FloatArray(frames * FRAME) { samples[it] / 32768f }

    companion object {
        const val FRAME = 320
        private const val PAUSE = 35
    }
}
