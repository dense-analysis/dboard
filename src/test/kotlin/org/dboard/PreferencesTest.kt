// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Vocabulary
import org.dboard.models.Pack
import org.dboard.settings.*
import org.junit.Assert.*
import org.junit.Test

class PreferencesTest {
    @Test fun defaultsAndRecovery() {
        val options = Options.read(emptyMap<String, Any>())
        assertEquals(Options(), options)
        assertEquals(English.GB, options.language)
        assertEquals(Theme.DARK, options.theme)
        assertEquals(Theme.DARK, Options.read(mapOf("theme" to "unknown")).theme)
        for (theme in Theme.entries) assertEquals(theme, Options.read(options.copy(theme = theme).values()).theme)
        assertTrue(options.clean)
        assertTrue(options.imagePreviews)
        assertFalse(options.history || options.learn)
        assertEquals(options, Options.read(mapOf(
            "language" to "bad", "clean" to 1, "keep" to -1, "speech" to "SWIPE", "height" to 0,
        )))
        val changed = Options(English.US, Theme.LIGHT, 120, true, Feedback.OFF,
            capitalise = false, correct = false, fullStop = false, swipe = false, predict = false,
            learn = true, clean = false, history = true, expiryMinutes = 5, imagePreviews = false,
            speech = Pack.BASE, silenceSeconds = 0, keepSeconds = 300)
        assertEquals(changed, Options.read(changed.values()))
    }

    @Test fun preferInstalledParakeetUnlessSelected() {
        val several = setOf(Pack.SWIPE, Pack.SMALL, Pack.PARAKEET)
        assertEquals(Pack.PARAKEET, Options().engine(several))
        assertNull(Options().engine(setOf(Pack.SWIPE)))
        assertEquals(Pack.SMALL, Options(speech = Pack.SMALL).engine(several))
        assertEquals(Pack.PARAKEET, Options(speech = Pack.TINY).engine(several))
        assertEquals(Pack.ULTRA, Options().engine(Pack.entries.toSet()))
        assertEquals(Pack.SMALL, Options().engine(setOf(Pack.BASE, Pack.SMALL, Pack.TINY)))
        assertEquals(Pack.SMALL, Options(speech = Pack.SMALL).engine(Pack.entries.toSet()))
    }

    @Test fun wordsAndVetoesHaveDifferentLifetimes() {
        var disk = emptySet<String>()
        val words = Vocabulary { disk = it }
        words.reject("teh")
        assertTrue(words.protected("TeH"))
        assertTrue(disk.isEmpty())
        assertFalse(words.add("one two"))
        assertFalse(words.add("0123"))
        assertFalse(words.add("two--two"))
        assertFalse(words.add("end-"))
        assertFalse(words.add("q".repeat(33)))
        repeat(2) { words.observe("GitHub") }
        assertTrue(disk.isEmpty())
        words.observe("GitHub")
        assertEquals(setOf("GitHub"), disk)
        words.add("O’Neill")
        words.add("Ankh-Morpork")
        val restored = Vocabulary { disk = it }
        restored.restore(disk)
        assertFalse(restored.protected("teh"))
        assertTrue(restored.contains("github") && restored.contains("o'neill"))
        assertTrue(restored.contains("ankh-morpork"))
        restored.remove("GITHUB")
        assertFalse(restored.protected("github"))
        restored.clear()
        assertTrue(disk.isEmpty())
    }
}
