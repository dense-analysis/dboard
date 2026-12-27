// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import kotlin.math.hypot

/** A short, time-clipped trail in screen pixels. This ring belongs only
 * to the view. Recognition keeps the complete gesture in its own Trace. */
internal class SwipeTrail {
    private val rawX = FloatArray(CAPACITY)
    private val rawY = FloatArray(CAPACITY)
    private val time = LongArray(CAPACITY)
    private var first = 0
    private var count = 0
    private var lifted = -1L
    val released get() = lifted >= 0

    // Reuse the centreline and perpendicular offsets for both paint passes.
    val x = FloatArray(CAPACITY)
    val y = FloatArray(CAPACITY)
    val dx = FloatArray(CAPACITY)
    val dy = FloatArray(CAPACITY)
    var size = 0
        private set
    var opacity = 0f
        private set
    var radius = 0f
        private set

    fun clear() {
        first = 0
        count = 0
        lifted = -1L
        size = 0
        opacity = 0f
        radius = 0f
    }

    private fun index(i: Int) = (first + i) % CAPACITY

    fun add(px: Float, py: Float, millis: Long) {
        if (released || !px.isFinite() || !py.isFinite()) return
        if (count > 0) {
            val last = index(count - 1)
            if (millis < time[last] || px == rawX[last] && py == rawY[last]) return
            if (count > 1 && millis == time[last]) count--
        }
        if (count == CAPACITY) {
            first = index(1)
            count--
        }
        val i = index(count++)
        rawX[i] = px
        rawY[i] = py
        time[i] = millis
    }

    fun release(millis: Long) {
        if (count > 0) lifted = maxOf(millis, time[index(count - 1)])
    }

    /** Return true only while a later frame can change the picture. */
    fun frame(now: Long, halfWidth: Float, animate: Boolean): Boolean {
        if (count == 0) return false
        val age = (now - lifted).coerceAtLeast(0)
        if (released && (!animate || age >= RELEASE_MS)) {
            clear()
            return false
        }
        val progress = if (released) age.toFloat() / RELEASE_MS else 0f
        opacity = 1f - progress * progress
        radius = halfWidth * (1f - .65f * progress * progress)
        val last = index(count - 1)
        val end = when {
            released -> lifted
            animate -> maxOf(time[last], now)
            else -> time[last]
        }
        val start = maxOf(time[first], end - WINDOW_MS)
        val cutoff = start + ((end - start) * progress).toLong()
        var from = 0
        while (from + 1 < count && time[index(from + 1)] <= cutoff) from++
        size = count - from
        for (i in 0 until size) {
            val source = index(from + i)
            x[i] = rawX[source]
            y[i] = rawY[source]
        }
        if (size == 1) return released

        // Clip within a sample interval so the tail slides rather than
        // jumping between input events on a high refresh rate screen.
        val a = time[index(from)]
        val b = time[index(from + 1)]
        if (cutoff > a && b > a) {
            val fraction = (cutoff - a).toFloat() / (b - a)
            x[0] += fraction * (x[1] - x[0])
            y[0] += fraction * (y[1] - y[0])
        }
        // Use distance along the curve, independent of touch sample rate.
        var length = 0f
        dx[0] = 0f
        dy[0] = 0f
        for (i in 1 until size) {
            length += hypot(x[i] - x[i - 1], y[i] - y[i - 1])
            dx[i] = length
        }
        for (i in 1 until size) {
            val t = dx[i] / length.coerceAtLeast(.01f)
            val next = minOf(i + 1, size - 1)
            var tx = x[next] - x[i - 1]
            var ty = y[next] - y[i - 1]
            if (tx == 0f && ty == 0f) {
                tx = x[i] - x[i - 1]
                ty = y[i] - y[i - 1]
            }
            val scale = radius * t * (2f - t) / hypot(tx, ty).coerceAtLeast(.01f)
            dx[i] = -ty * scale
            dy[i] = tx * scale
        }
        return animate
    }

    private companion object {
        const val CAPACITY = 128
        const val WINDOW_MS = 230L
        const val RELEASE_MS = 150L
    }
}
