// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import kotlin.math.abs
import kotlin.math.sqrt

/** Compare the trace to each spelling at equal fractions of the
 * distance travelled. Reuse the same scratch space across the beam. */
internal class SwipeShape(path: Gesture, longest: Int) {
    private val drawn = FloatArray(2 * SAMPLES)
    private val ideal = FloatArray(2 * SAMPLES)
    private val keysX = FloatArray(longest)
    private val keysY = FloatArray(longest)
    private val travelled = sample(path.x, path.y, path.x.size, drawn)

    private fun distance(x: Float, y: Float) = sqrt(x * x + y * y)

    private fun sample(x: FloatArray, y: FloatArray, size: Int, out: FloatArray): Float {
        var length = 0f
        for (i in 1 until size) length += distance((x[i] - x[i - 1]) * 10, (y[i] - y[i - 1]) * 3)
        var offset = 0f
        var k = 0
        for (i in 1 until size) {
            val dx = (x[i] - x[i - 1]) * 10
            val dy = (y[i] - y[i - 1]) * 3
            val span = distance(dx, dy)
            if (span == 0f) continue
            while (k < SAMPLES - 1) {
                val along = length * k / (SAMPLES - 1) - offset
                if (along > span) break
                out[k] = x[i - 1] * 10 + dx * (along / span)
                out[k + SAMPLES] = y[i - 1] * 3 + dy * (along / span)
                k++
            }
            offset += span
        }
        // Keep the lift point exact, including for a repeated key.
        while (k < SAMPLES) {
            out[k] = x[size - 1] * 10
            out[k + SAMPLES] = y[size - 1] * 3
            k++
        }
        return length
    }

    fun score(word: String, cx: FloatArray, cy: FloatArray, hasHistory: Boolean): Float {
        var count = 0
        for (letter in word) {
            val key = letter.lowercaseChar() - 'a'
            if (key !in cx.indices) continue
            keysX[count] = cx[key]
            keysY[count++] = cy[key]
        }
        if (count == 0) return 0f
        val route = sample(keysX, keysY, count, ideal)
        // Endpoints already account for absolute position. Centre the
        // samples before comparing the shape, preserving size and turns.
        var x = 0f
        var y = 0f
        for (i in 0 until SAMPLES) {
            x += drawn[i] - ideal[i]
            y += drawn[i + SAMPLES] - ideal[i + SAMPLES]
        }
        x /= SAMPLES
        y /= SAMPLES
        var miss = 0f
        var direction = 0f
        for (i in 0 until SAMPLES) {
            val j = i + SAMPLES
            miss += distance(drawn[i] - ideal[i] - x, drawn[j] - ideal[j] - y)
            if (i == 0 || i == SAMPLES - 1) continue
            // Cosine between the local directions through this sample.
            val ax = drawn[i + 1] - drawn[i - 1]
            val ay = drawn[j + 1] - drawn[j - 1]
            val bx = ideal[i + 1] - ideal[i - 1]
            val by = ideal[j + 1] - ideal[j - 1]
            val scale = distance(ax, ay) * distance(bx, by)
            if (scale > 1e-5f) direction += (ax * bx + ay * by) / scale
        }
        // FUTO's standalone scoring already favours a matching length.
        val extra = if (hasHistory) .2f * abs(travelled - route).coerceAtMost(6f) else 0f
        return direction / (SAMPLES - 2) - miss / SAMPLES - extra
    }

    private companion object { const val SAMPLES = 13 }
}
