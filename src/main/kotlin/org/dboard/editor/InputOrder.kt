// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

/** A tap normally runs inline. Only work following an unfinished swipe has to wait. */
class InputOrder(private val setTimeout: (Long, () -> Unit) -> Unit, private val stopTimer: () -> Unit) {
    private val pending = ArrayDeque<() -> Unit>()
    private var generation = 0L
    private var waiting = false
    private var expire: (() -> Unit)? = null
    private var waitingTap = false

    fun tap(edit: () -> Unit) {
        if (!waiting) {
            edit()
            return
        }
        pending.addLast(edit)
        if (!waitingTap) {
            waitingTap = true
            expire?.let { setTimeout(350, it) }
        }
    }

    fun swipe(start: (done: () -> Unit) -> Unit, timedOut: () -> Unit) {
        if (waiting) {
            pending.addLast { swipe(start, timedOut) }
            return
        }
        waiting = true
        val token = ++generation
        val abort = {
            if (waiting && token == generation) {
                timedOut()
                finish(token)
            }
        }
        expire = abort
        setTimeout(if (waitingTap) 350 else 8000, abort)
        start { finish(token) }
    }

    private fun finish(token: Long) {
        if (!waiting || generation != token) return
        stopTimer()
        waiting = false
        expire = null
        while (pending.isNotEmpty() && !waiting) pending.removeFirst().invoke()
        if (pending.isEmpty()) waitingTap = false
    }

    fun clear() {
        generation++
        pending.clear()
        waiting = false
        waitingTap = false
        expire = null
        stopTimer()
    }
}
