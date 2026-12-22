// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.keyboard.SuggestionUpdates
import org.junit.Assert.*
import org.junit.Test

class SuggestionUpdatesTest {
    private var now = 0L
    private var due = 0L
    private var timer: Runnable? = null
    private val displayed = mutableListOf<List<String>>()
    private var latest = emptyList<String>()
    private val updates = SuggestionUpdates(
        { task, delay ->
            assertNull(timer)
            timer = task
            due = now + delay
        },
        { task ->
            assertSame(timer, task)
            timer = null
        },
        { visible, next ->
            if (visible != displayed.lastOrNull().orEmpty()) displayed.add(visible)
            latest = next
        },
    )

    private fun advance(ms: Long) {
        now += ms
        if (now >= due) timer?.also { timer = null }?.run()
    }

    @Test fun burstPublishesOnlyLatestAndRedundantRendersDoNotPostponeIt() {
        updates.offer(listOf("c"))
        val stale = timer!!
        advance(40)
        updates.offer(listOf("ca"))
        advance(30)
        updates.offer(listOf("cat"))
        advance(10)
        updates.offer(listOf("cat", "cats"))
        stale.run()
        advance(64)
        updates.offer(listOf("cat", "cats"))
        assertTrue(displayed.isEmpty())
        advance(1)
        assertEquals(listOf(listOf("cat", "cats")), displayed)
        assertNull(timer)
    }

    @Test fun temporaryGapKeepsLabelsButInvalidatesActions() {
        val current = listOf("hello", "help")
        updates.offer(current)
        advance(65)
        updates.offer(emptyList())
        assertTrue(latest.isEmpty())
        advance(40)
        updates.offer(listOf("world"))
        assertEquals(listOf(current), displayed)
        advance(65)
        assertEquals(listOf(current, listOf("world")), displayed)
        updates.offer(emptyList())
        advance(65)
        assertTrue(displayed.last().isEmpty())
    }

    @Test fun clearingAnEditorCancelsEvenAPendingEmptyResult() {
        updates.offer(listOf("previous"), immediate = true)
        updates.offer(emptyList())
        updates.clear()
        assertTrue(updates.visible.isEmpty())
        updates.offer(listOf("secret"))
        val stale = timer!!
        updates.clear()
        updates.offer(listOf("new"))
        stale.run()
        assertTrue(updates.visible.isEmpty())
        advance(65)
        assertEquals(listOf("new"), updates.visible)
    }

    @Test fun returningToDisplayedWordsAndExplicitChoicesCancelTheTimer() {
        val current = listOf("cat")
        val alternatives = listOf("car", "can")
        updates.offer(current, immediate = true)
        updates.offer(alternatives)
        updates.offer(current)
        assertEquals(current, latest)
        assertNull(timer)
        updates.offer(alternatives)
        updates.offer(alternatives, immediate = true)
        assertEquals(alternatives, updates.visible)
        assertNull(timer)
    }
}
