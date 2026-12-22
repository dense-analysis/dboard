// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

/** A tap normally runs inline. Only work following an unfinished swipe has to wait. */
class InputOrder(
    private val setTimeout: (Long, () -> Unit) -> Unit,
    private val stopTimer: () -> Unit,
    private val millis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val pending = ArrayDeque<() -> Unit>()
    private var generation = 0L
    private var waiting = false
    private var expire: (() -> Unit)? = null
    private val tapDeadlines = ArrayDeque<Long>()

    fun tap(edit: () -> Unit) {
        if (!waiting) {
            edit()
            return
        }
        tapDeadlines.addLast(millis() + 350)
        pending.addLast {
            tapDeadlines.removeFirst()
            edit()
        }
        if (tapDeadlines.size == 1) expire?.let { setTimeout(350, it) }
    }

    fun swipe(
        start: (done: () -> Unit) -> Unit,
        timedOut: (modelDeadline: Boolean) -> Unit,
        loading: () -> Boolean = { false },
    ) {
        if (waiting) {
            pending.addLast { swipe(start, timedOut, loading) }
            return
        }
        waiting = true
        val token = ++generation
        val abort = {
            if (waiting && token == generation) {
                // Yielding to a queued tap after 350 ms says nothing about
                // whether the native decoder is healthy.
                timedOut(tapDeadlines.isEmpty())
                finish(token)
            }
        }
        expire = abort
        // Multiple outstanding swipes must share the first delayed tap's budget.
        val delay = tapDeadlines.firstOrNull()?.let { (it - millis()).coerceAtLeast(0) }
            ?: if (loading()) 30_000L else 8_000L
        setTimeout(delay, abort)
        start { finish(token) }
    }

    private fun finish(token: Long) {
        if (!waiting || generation != token) return
        stopTimer()
        waiting = false
        expire = null
        while (pending.isNotEmpty() && !waiting) pending.removeFirst().invoke()
    }

    fun clear() {
        generation++
        pending.clear()
        waiting = false
        tapDeadlines.clear()
        expire = null
        stopTimer()
    }
}
