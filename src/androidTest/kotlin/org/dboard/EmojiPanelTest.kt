// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.keyboard.*
import org.dboard.settings.Feedback
import org.dboard.settings.Theme
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.FutureTask

class EmojiPanelTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    private fun descendants(view: View): List<View> = buildList {
        if (view.visibility != View.VISIBLE) return@buildList
        add(view)
        if (view is ViewGroup) repeat(view.childCount) { addAll(descendants(view.getChildAt(it))) }
    }

    @Test fun queryAndVariantNavigationStayInsideThePanel() {
        val task = FutureTask {
            val context = runner.targetContext
            val groups = listOf(EmojiGroup("Hands", listOf(
                listOf(Emoji("👋", "waving hand"), Emoji("👋🏽", "waving hand: medium skin tone")),
                listOf(Emoji("🐈", "cat")),
            )))
            val sent = mutableListOf<String>()
            val panel = EmojiPanel(context, Colours.of(context, Theme.DARK), Feedback.OFF, null,
                { sent += it }, { sent += "back" }, { sent += "delete" })
            fun arrange(width: Int, height: Int) {
                fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(panel.dp(dp), View.MeasureSpec.EXACTLY)
                panel.measure(exact(width), exact(height))
                panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
            }
            fun tap(name: String) {
                val button = descendants(panel).single { it.contentDescription == name }
                assertTrue(button.performClick())
            }
            panel.load(groups)
            arrange(320, 220)
            assertFalse(descendants(panel).any { it.contentDescription == "Recent emoji" })
            tap("Search emoji")
            val grid = descendants(panel).filterIsInstance<GridView>().single()
            for ((w, h) in listOf(640 to 176, 320 to 220, 360 to 243, 412 to 280)) {
                arrange(w, h)
                assertTrue(grid.height >= panel.dp(44))
                assertEquals(0, grid.height % panel.dp(46))
                if (h == 243) assertEquals(2 * panel.dp(46), grid.height)
                val letters = descendants(panel).filterIsInstance<Tile>().filter { it.key.letter }
                assertEquals(26, letters.size)
                assertTrue(letters.all { it.height >= panel.dp(24) && it.width > 0 })
            }
            tap("x")
            assertEquals(0, grid.count)
            tap("Clear search")
            tap("w")
            assertEquals(1, grid.count)
            arrange(320, 220)
            val first = grid.getChildAt(0)
            assertTrue(grid.onItemLongClickListener!!.onItemLongClick(grid, first, 0, 0L))
            assertEquals(2, grid.count)
            tap("Back")
            assertEquals(1, grid.count)
            tap("Delete search character")
            assertEquals(2, grid.count)
            tap("Back")
            assertTrue(sent.isEmpty())
            tap("Backspace")
            tap("Back")
            assertEquals(listOf("delete", "back"), sent)
        }
        runner.runOnMainSync(task)
        task.get()
    }
}
