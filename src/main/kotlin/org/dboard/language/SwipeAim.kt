// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import kotlin.math.abs
import kotlin.math.sqrt

/** Vertical error in row pitches. Keep only three running totals on
 * the language worker. Every sample requires a confirmed alternative. */
internal class SwipeAim {
    private var count = 0
    private var sum = 0f
    private var squares = 0f

    fun clear() {
        count = 0
        sum = 0f
        squares = 0f
    }

    fun add(error: Float) {
        if (!error.isFinite() || abs(error) > .6f) return
        if (count == 32) {
            count--
            sum *= 31f / 32f
            squares *= 31f / 32f
        }
        count++
        sum += error
        squares += error * error
    }

    fun adjust(path: Gesture): Gesture {
        // Opposite errors and weak trends should leave the trace alone.
        // Use a noise floor of a fifth of a row and six neutral samples.
        if (count < 3 || abs(sum) < 1.5f * sqrt(maxOf(.04f * count, squares))) return path
        val rows = (sum / (count + 6)).coerceIn(-.16f, .16f)
        if (abs(rows) <= .03f) return path
        val delta = rows / 3
        return path.copy(y = FloatArray(path.y.size) { path.y[it] - delta })
    }
}
