// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.editor.*
import org.dboard.keyboard.*
import org.dboard.settings.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LayoutTest {
    @Test fun keyCentresAndPageWidths() {
        val fields = Kind.entries.map { Field(kind = it, sensitive = it == Kind.PASSWORD) }
        for (field in fields) for (english in English.entries) for (numbers in listOf(true, false)) {
            for (page in Page.entries) {
                val rows = Keys.rows(page, field, Options(language = english, numbers = numbers))
                for (row in rows) {
                    val units = row.keys.sumOf { it.width.toDouble() } + 2 * row.inset
                    assertEquals("$page in $field", 10.0, units, .001)
                    assertTrue(row.keys.all { it.width >= 1f })
                    assertTrue(row.keys.all { it.alternatives.length <= 10 })
                }
                assertEquals(1, rows.flatMap { it.keys }.count { it.action == Action.DELETE })
                if (page != Page.ABC) continue
                assertEquals(if (numbers) 5 else 4, rows.size)
                val letters = rows.flatMap { it.keys }.filter { it.letter }
                assertEquals("qwertyuiopasdfghjklzxcvbnm", letters.joinToString("") { it.label })
                assertTrue(letters.first { it.label == "e" }.alternatives.contains('é'))
                assertEquals(if (english == English.GB) "£" else "$", letters.first { it.label == "d" }.hint)
                if (field.sensitive) assertTrue(rows.last().keys.none { it.action == Action.EMOJI })
            }
        }
    }

    @Test fun emojiGroupsVariantsAndMissingGlyphs() {
        val data = File("src/main/assets/emoji-test.txt")
        val all = readEmoji(data.inputStream()) { true }
        assertEquals(9, all.size)
        assertTrue(all.flatMap { it.items }.sumOf { it.size } > 3700)
        val hands = all.flatMap { it.items }.first { it.first().text == "👋" }
        assertEquals(6, hands.size)
        assertEquals("waving hand", hands.first().name)
        assertTrue(readEmoji(data.inputStream()) { false }.isEmpty())
    }

    @Test fun preserveGestureOrderAndInvalidateTimeouts() {
        var expire: (() -> Unit)? = null
        val actions = mutableListOf<Int>()
        val order = InputOrder({ _, run -> expire = run }, { expire = null })
        var complete: (() -> Unit)? = null
        order.tap { actions += 0 }
        order.swipe({ actions += 1; complete = it }, { fail("Premature timeout") })
        order.swipe({ actions += 2; complete = it }, { actions += 3 })
        order.tap { actions += 4 }
        assertEquals(listOf(0, 1), actions)
        val stale = complete!!
        stale()
        stale()
        assertEquals(listOf(0, 1, 2), actions)
        expire!!()
        assertEquals(listOf(0, 1, 2, 3, 4), actions)
        order.swipe({ complete = it }, {})
        order.tap { actions += 5 }
        order.clear()
        complete!!()
        assertFalse(actions.contains(5))
    }
}
