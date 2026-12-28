// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

private const val TAP_WAIT_MS = 350L

/** Keep edits in order across swipes and the last words of a recording. */
class InputOrder(
    private val setTimeout: (Long, () -> Unit) -> Unit,
    private val stopTimer: () -> Unit,
    private val millis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val pending = ArrayDeque<() -> Unit>()
    private var generation = 0L
    private var waiting = false
    private var expire: (() -> Unit)? = null
    private var stopRecording: (() -> Unit)? = null
    private val tapDeadlines = ArrayDeque<Long>()

    /** The first manual edit requests Stop. Give captured audio the same
     * chance to finish as an explicit Stop, including during model load. */
    fun speech(stop: () -> Unit) {
        check(!waiting)
        generation++
        waiting = true
        stopRecording = stop
        if (pending.isNotEmpty()) stop()
    }

    fun finishSpeech() {
        if (stopRecording == null) return
        // Swipes could not start until now. Give them one shared
        // budget before yielding to any taps queued behind them.
        tapDeadlines.fill(millis() + TAP_WAIT_MS)
        finish(generation)
    }

    fun tap(edit: () -> Unit) {
        if (!waiting) {
            edit()
            return
        }
        tapDeadlines.addLast(millis() + TAP_WAIT_MS)
        pending.addLast {
            tapDeadlines.removeFirst()
            edit()
        }
        if (tapDeadlines.size == 1) expire?.let { setTimeout(TAP_WAIT_MS, it) }
        if (pending.size == 1) stopRecording?.invoke()
    }

    fun swipe(
        start: (done: () -> Unit) -> Unit,
        timedOut: (modelDeadline: Boolean) -> Unit,
        loading: () -> Boolean = { false },
    ) {
        if (waiting) {
            pending.addLast { swipe(start, timedOut, loading) }
            if (pending.size == 1) stopRecording?.invoke()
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
        stopRecording = null
        while (pending.isNotEmpty() && !waiting) pending.removeFirst().invoke()
    }

    fun clear() {
        generation++
        pending.clear()
        waiting = false
        tapDeadlines.clear()
        expire = null
        stopRecording = null
        stopTimer()
    }
}
