// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.editor.Field
import org.dboard.editor.Kind
import org.dboard.keyboard.RecentEmoji
import org.dboard.keyboard.readEmoji
import org.dboard.keyboard.searchEmoji
import org.dboard.settings.Options
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EmojiTest {
    companion object {
        private val groups = readEmoji(File("src/main/assets/emoji-test.txt").inputStream()) { true }
    }

    @Test fun searchUsesNamesAndAliasesWithoutSplittingVariants() {
        fun matches(term: String) = searchEmoji(groups, term).map { it.first().text }
        assertEquals("🐈", matches(" CAT ").first())
        assertEquals("❤️", matches("red heart").first())
        assertTrue("❤️" in matches("hea  re"))
        assertTrue("😂" in matches("lol"))
        assertTrue("👍" in matches("like"))
        assertTrue("🇬🇧" in matches("uk"))
        assertTrue("🪅" in matches("pinata"))
        assertTrue("🔥" !in matches("ire"))
        assertTrue(matches("xxxxx").isEmpty())
        assertTrue(matches(" ").isEmpty())
        assertEquals(6, searchEmoji(groups, "waving hand").first().size)
    }

    @Test fun recentsPreserveOrderToneAndJoinedSequencesOnRestore() {
        var saved: String? = null
        val recent = RecentEmoji { saved = it }
        for (text in listOf("👋🏽", "🐈", "👩‍💻", "👋🏽")) recent.record(text)
        val restored = RecentEmoji { saved = it }
        restored.restore(saved)
        val cells = restored.cells(groups)
        assertEquals(listOf("👋🏽", "👩‍💻", "🐈"), cells.map { it.first().text })
        assertEquals(6, cells.first().distinct().size)
        assertTrue(cells.first().any { it.text == "👋" })
        restored.clear()
        assertNull(saved)
        assertTrue(restored.cells(groups).isEmpty())
    }

    @Test fun recentsAreBoundedAndSkipUnsupportedGlyphs() {
        var saved: String? = null
        val recent = RecentEmoji { saved = it }
        val selections = groups.first().items.take(30).map { it.first().text }
        selections.forEach(recent::record)
        assertEquals(selections.takeLast(24).reversed(), saved!!.lines())
        recent.restore("unsupported\n🐈\n🐈")
        assertEquals("🐈", recent.cells(groups).single().first().text)
    }

    @Test fun preferenceIsIndependentAndPrivateFieldsNeverGetHistory() {
        val options = Options.read(emptyMap<String, Any>())
        val recent = RecentEmoji { fail("Private writes must not reach disk") }
        assertTrue(options.recentEmoji)
        assertFalse(options.learn || options.history)
        assertSame(recent, recent.forField(Field(), options))
        val off = Options.read(options.copy(recentEmoji = false).values())
        assertNull(recent.forField(Field(), off))
        for (field in listOf(Field(privateMode = true), Field(sensitive = true),
            Field(Kind.PASSWORD), Field(Kind.LITERAL), Field(Kind.URL))) {
            assertNull(recent.forField(field, options.copy(learn = true, history = true)))
        }
    }
}
