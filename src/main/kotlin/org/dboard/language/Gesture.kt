// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import kotlin.math.abs
import kotlin.math.hypot

data class SwipeCandidate(
    val word: String, val score: Float,
    val ctcScore: Float = Float.NaN, val lmScore: Float = Float.NaN,
    val ranking: Float = score,
    val lmWeight: Float = 0f,
)

data class Gesture(val x: FloatArray, val y: FloatArray, val time: FloatArray) {
    init {
        require(x.size >= 2 && x.size == y.size && x.size == time.size)
    }

    /** Run on the recognition worker. Preserve the raw path and timing for ordinary strokes. */
    internal fun forRecognition(): Gesture {
        if (x.size < 8) return this
        var rough = 0
        for (i in 1 until x.lastIndex) {
            val span = time[i + 1] - time[i - 1]
            if (span <= 0f || span > 48f) continue
            val fraction = (time[i] - time[i - 1]) / span
            fun residual(axis: FloatArray) =
                axis[i] - (axis[i - 1] + fraction * (axis[i + 1] - axis[i - 1]))
            val dx = 10f * residual(x)
            val dy = 3f * residual(y)
            if (dx * dx + dy * dy > .105f * .105f) rough++
        }
        // A few sharp corners carry useful letter information. Require sustained jitter.
        if (rough < 6 || rough * 10 < 7 * (x.size - 2)) return this
        val filtered = Gesture(x.copyOf(), y.copyOf(), time)
        val window = 27f
        var start = 0
        for (i in 1 until x.lastIndex) {
            while (time[i] - time[start] >= window) start++
            var weight = 1f
            for (j in start..x.lastIndex) {
                if (time[j] - time[i] >= window) break
                if (i == j) continue
                val w = 1f - abs(time[j] - time[i]) / window
                weight += w
                filtered.x[i] += w * x[j]
                filtered.y[i] += w * y[j]
            }
            filtered.x[i] /= weight
            filtered.y[i] /= weight
        }
        return filtered
    }
}

/** Coordinates exclude the suggestion strip, number row and bottom controls. */
class Trace(private val width: Float, private val top: Float, private val row: Float) {
    private val x = FloatArray(512)
    private val y = FloatArray(512)
    private val time = FloatArray(512)
    private var down = 0L
    var count = 0
        private set
    var swipe = false
        private set

    fun add(px: Float, py: Float, millis: Long) {
        if (count == 0) down = millis
        val t = (millis - down).coerceIn(0, 10_000).toFloat()
        if (count > 0 && t < time[count - 1]) return
        val a = (px / width).coerceIn(-.15f, 1.15f)
        val b = ((py - top) / (3f * row)).coerceIn(-.4f, 1.4f)
        if (count > 0 && !swipe && hypot(10f * (a - x[0]), 3f * (b - y[0])) >= .65f) swipe = true
        // Collapse coalesced timestamps. Decimate evenly before a very long trace fills the buffer.
        if (count == x.size) {
            for (i in 1 until count / 2) {
                x[i] = x[2 * i]
                y[i] = y[2 * i]
                time[i] = time[2 * i]
            }
            count /= 2
        }
        if (count > 1 && t == time[count - 1]) count--
        x[count] = a
        y[count] = b
        time[count] = t
        count++
    }

    fun finish(): Gesture? {
        if (!swipe || count < 2 || time[count - 1] <= 0) return null
        return Gesture(x.copyOf(count), y.copyOf(count), time.copyOf(count))
    }

    fun clear() {
        count = 0
        swipe = false
    }
}
