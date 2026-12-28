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
                val bottom = rows.last().keys
                if (field.sensitive) assertTrue(bottom.none { it.opensEmoji })
                if (field.kind == Kind.TEXT && page != Page.KEYPAD) {
                    val comma = bottom.single { it.opensEmoji }
                    assertEquals(",", comma.label)
                    assertEquals(Action.TYPE, comma.action)
                    if (page == Page.ABC) {
                        assertEquals(5, bottom.size)
                        assertEquals(5f, bottom.single { it.action == Action.SPACE }.width)
                    }
                }
                if (page != Page.ABC) continue
                assertEquals(if (numbers) 5 else 4, rows.size)
                val letters = rows.flatMap { it.keys }.filter { it.letter }
                assertEquals("qwertyuiopasdfghjklzxcvbnm", letters.joinToString("") { it.label })
                assertTrue(letters.first { it.label == "e" }.alternatives.contains('é'))
                assertEquals(if (english == English.GB) "£" else "$", letters.first { it.label == "d" }.hint)
            }
        }
    }

    @Test fun punctuationAndCurrencyMenus() {
        fun menu(page: Page, label: String, language: English) =
            Keys.rows(page, Field(), Options(language = language)).flatMap { it.keys }.single { it.label == label }

        for (language in English.entries) {
            for (page in listOf(Page.ABC, Page.SYMBOLS, Page.MORE)) {
                val stop = menu(page, ".", language)
                assertTrue(stop.twoRows)
                assertEquals(",?!:;…@#/>".toSet(), stop.alternatives.toSet())
                assertEquals(if (page == Page.ABC) ",?" else ">?", stop.alternatives.takeLast(2))
            }
            val pound = menu(if (language == English.GB) Page.SYMBOLS else Page.MORE, "£", language)
            assertTrue(pound.twoRows)
            assertEquals("€¥₹₩¢$".toSet(), pound.alternatives.toSet())
            assertTrue(pound.alternatives.endsWith("€$"))
        }
        val pad = Keys.rows(Page.KEYPAD, Field(Kind.NUMBER, decimal = true), Options())
        val decimal = pad.flatMap { it.keys }.single { it.label == "." }
        assertFalse(decimal.twoRows)
        assertEquals(",", decimal.alternatives)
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

    @Test fun coldModelDoesNotMultiplyTapDelay() {
        var now = 0L
        var delay = 0L
        var release = {}
        var expire = {}
        val order = InputOrder({ ms, action -> delay = ms; expire = action }, {}, { now })
        val actions = mutableListOf<String>()
        order.swipe({ release = it }, { fail() }, loading = { true })
        assertEquals(30_000L, delay)
        order.swipe({ release = it }, { assertFalse(it); actions += "timeout" })
        order.tap { actions += "a" }
        assertEquals(350L, delay)
        now += 280
        order.tap { actions += "b" }
        release()
        assertEquals(70L, delay)
        expire()
        release()
        assertEquals(listOf("timeout", "a", "b"), actions)
        order.swipe({ release = it }, { assertTrue(it); actions += "reopen" })
        assertEquals(8000L, delay)
        expire()
        assertEquals("reopen", actions.last())
        order.clear()
    }

    @Test fun queuedSwipeGetsTimeToReopenAfterPrecedingTimeout() {
        var opening = false
        var delay = 0L
        var expire = {}
        val order = InputOrder({ ms, action -> delay = ms; expire = action }, {})
        order.swipe({}, { opening = it }, { opening })
        order.swipe({}, { fail() }, { opening })
        assertEquals(8_000L, delay)
        expire()
        assertTrue(opening)
        assertEquals(30_000L, delay)
    }

    @Test fun typingWhileListeningStopsOnceAndFollowsTheFinalWords() {
        val events = mutableListOf<String>()
        val order = InputOrder({ _, _ -> fail("Speech must not use a swipe timeout") }, {})
        order.speech { events += "stop" }
        assertTrue(events.isEmpty())
        order.tap { events += "a" }
        order.tap { events += "b" }
        assertEquals(listOf("stop"), events)
        events += "final"
        order.finishSpeech()
        order.finishSpeech()
        assertEquals(listOf("stop", "final", "a", "b"), events)
    }

    @Test fun timeWaitingForSpeechDoesNotExpireASwipeBeforeItStarts() {
        var now = 0L
        var delay = -1L
        val order = InputOrder({ ms, _ -> delay = ms }, {}, { now })
        val events = mutableListOf<String>()
        var release = {}
        order.speech { events += "stop" }
        order.swipe({ events += "one"; release = it }, { fail() })
        order.swipe({ events += "two"; release = it }, { fail() })
        order.tap { events += "!" }
        now = 1_200
        assertEquals(-1L, delay)
        order.finishSpeech()
        assertEquals(350L, delay)
        now += 200
        release()
        assertEquals(150L, delay)
        release()
        assertEquals(listOf("stop", "one", "two", "!"), events)
    }

    @Test fun speechAndSwipesRespectFocusChangesAndLateCallbacks() {
        val events = mutableListOf<String>()
        val order = InputOrder({ _, _ -> }, {})
        var prior = {}
        order.swipe({ prior = it }, { fail() })
        order.tap { order.speech { events += "stop" } }
        order.tap { events += "tap" }
        prior()
        prior()
        assertEquals(listOf("stop"), events)
        order.clear()
        order.finishSpeech()
        order.speech { events += "stop again" }
        var finish = {}
        order.swipe({ events += "swipe"; finish = it }, { fail() })
        order.tap { events += "after swipe" }
        assertEquals(listOf("stop", "stop again"), events)
        order.finishSpeech()
        order.finishSpeech()
        assertEquals("swipe", events.last())
        finish()
        assertEquals(listOf("stop", "stop again", "swipe", "after swipe"), events)
    }
}
