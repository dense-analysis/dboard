// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

/** Keep the previous labels still while typing. Only matching slots can be pressed. */
internal class SuggestionUpdates(
    private val post: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val render: (visible: List<String>, latest: List<String>) -> Unit,
) {
    var visible = emptyList<String>()
        private set
    private var latest = visible
    private var pending: Runnable? = null

    fun offer(words: List<String>, immediate: Boolean = false) {
        if (words == latest && !(immediate && pending != null)) return
        pending?.let(cancel)
        pending = null
        latest = words
        if (immediate || words == visible) {
            publish()
            return
        }
        render(visible, latest)
        val task = object : Runnable {
            override fun run() {
                if (pending === this) publish()
            }
        }
        pending = task
        post(task, 65L)
    }

    private fun publish() {
        pending = null
        visible = latest
        render(visible, latest)
    }

    fun clear() = offer(emptyList(), immediate = true)
}
