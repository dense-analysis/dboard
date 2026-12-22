// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Vocabulary
import org.dboard.language.WordPreferences
import org.dboard.language.WordPreferences.Signal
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
        assertTrue(options.learn && !options.history)
        assertEquals(options, Options.read(mapOf(
            "language" to "bad", "clean" to 1, "keep" to -1, "speech" to "SWIPE", "height" to 0,
        )))
        val changed = Options(English.US, Theme.LIGHT, 120, true, Feedback.OFF,
            capitalise = false, correct = false, fullStop = false, swipe = false, predict = false,
            learn = false, clean = false, history = true, expiryMinutes = 5, imagePreviews = false,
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

    @Test fun learningSurvivesRestartAndRemovalPurgesBothSides() {
        val first = Vocabulary {}
        repeat(2) { first.observe("Zelda") }
        first.preferences.apply {
            record(context("visit"), "Zelda", Signal.CHOSEN)
            record(context("zelda"), "today", Signal.CHOSEN)
            record(context("zelda visits"), "often", Signal.CHOSEN)
        }
        val second = Vocabulary(WordPreferences.load(first.preferences.snapshot().encode())) {}
        second.observe("Zelda")
        assertTrue(second.contains("zelda"))
        second.preferences.apply {
            assertEquals(listOf("Zelda"), rank(context("visit"), emptyList(), "ze"))
        }
        second.remove("Zelda")
        val restored = Vocabulary(WordPreferences.load(second.preferences.snapshot().encode())) {}
        restored.preferences.apply {
            assertTrue(rank(context("visit"), listOf("ZELDA"), "").isEmpty())
            assertTrue(rank(context("zelda"), emptyList(), "").isEmpty())
        }
        restored.add("Zelda")
        restored.preferences.apply {
            assertFalse(excludes("zelda"))
            assertTrue(rank(context("visit"), emptyList(), "").isEmpty())
            assertTrue(rank(context("zelda"), emptyList(), "").isEmpty())
        }
        restored.clear()
        assertEquals("", restored.preferences.snapshot().encode())
    }

    @Test fun contextUsesTwoWordsThenBacksOffAndRequiresEvidence() {
        val memory = WordPreferences()
        memory.apply {
            record(context("my favourite"), "author", Signal.TYPED)
            assertTrue(rank(context("my favourite"), emptyList(), "").isEmpty())
            record(context("my favourite"), "author", Signal.TYPED)
            record(context("your favourite"), "song", Signal.CORRECTED)
            record(context(""), "Hello", Signal.CHOSEN)
            assertEquals(context("my favourite"), context("“my favourite,” "))
            assertEquals(context("Hi"), context("Hi, "))
            assertEquals(context(""), context("She said “Done!” "))
            assertNull(context("a b@example.com "))
            assertNull(context("a b@example.com, "))
            assertNull(context("https://example.org"))
        }
        val saved = memory.snapshot()
        memory.clear()
        WordPreferences.load(saved.encode()).apply {
            assertEquals(listOf("author", "song"), rank(context("my favourite"), emptyList(), ""))
            assertEquals(listOf("song", "author"), rank(context("favourite"), emptyList(), ""))
            assertEquals(listOf("Hello"), rank(context("Done. "), emptyList(), ""))
            assertEquals(listOf("author"), rank(context("favourite"), emptyList(), "au"))
            assertEquals(listOf("soup"), rank(context("favourite"), listOf("soup")))
            assertEquals(listOf("song", "soup"), rank(context("favourite"), listOf("soup", "song")))
        }
    }

    @Test fun correctionDiscountsRejectedChoiceAndCorruptionRecovers() {
        val memory = WordPreferences()
        val here = memory.context("good")
        repeat(3) { memory.record(here, "morning", Signal.CHOSEN) }
        memory.record(here, "night", Signal.CORRECTED, "morning")
        assertEquals(listOf("night"), memory.rank(here, emptyList(), ""))
        val saved = memory.snapshot().encode()
        for (bad in listOf("invalid!!", saved.dropLast(8), "Bw==")) {
            assertEquals("", WordPreferences.load(bad).snapshot().encode())
        }
    }

    @Test fun correctingAProvisionalNameClearsTheRejectedEvidence() {
        val words = Vocabulary {}
        repeat(2) { words.observe("Swanlnd") }
        words.preferences.apply {
            record(context("visit"), "Swanland", Signal.CORRECTED, "Swanlnd")
            record(context("visit"), "O’Neill", Signal.CHOSEN)
            assertEquals(listOf("O’Neill"), rank(context("visit"), emptyList(), "o'n"))
        }
        val restored = Vocabulary(WordPreferences.load(words.preferences.snapshot().encode())) {}
        restored.observe("Swanlnd")
        assertFalse(restored.contains("Swanlnd"))
    }

    @Test fun boundedLearningKeepsNoReadableFirstObservationOrDeletedWord() {
        val memory = WordPreferences()
        fun decoded() = java.util.Base64.getDecoder().decode(memory.snapshot().encode()).decodeToString()
        val where = memory.context("Somewhere")
        memory.record(where, "Someone", Signal.TYPED)
        assertFalse("Someone" in decoded())
        memory.record(where, "Someone", Signal.TYPED)
        assertTrue("Someone" in decoded())
        assertFalse("Somewhere" in decoded())
        memory.hide("SOMEONE")
        assertFalse("Someone" in decoded())
        fun word(i: Int) = "example" + ('a' + i % 26) + ('a' + (i / 26) % 26) + ('a' + i / 676)
        repeat(1100) { i -> memory.record(memory.context(word(i)), "thing", Signal.CHOSEN) }
        repeat(10) { i -> memory.record(memory.context("example"), word(i), Signal.CHOSEN) }
        val restored = WordPreferences.load(memory.snapshot().encode())
        restored.apply {
            assertTrue(excludes("Someone"))
            assertTrue(rank(context(word(0)), emptyList(), "").isEmpty())
            assertEquals(listOf("thing"), rank(context(word(1099)), emptyList(), ""))
            assertEquals((9 downTo 2).map(::word), rank(context("example"), emptyList(), ""))
        }
    }
}
