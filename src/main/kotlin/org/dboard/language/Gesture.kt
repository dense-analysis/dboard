// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import kotlin.math.hypot

data class Gesture(val x: FloatArray, val y: FloatArray, val time: FloatArray) {
    init {
        require(x.size >= 2 && x.size == y.size && x.size == time.size)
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
