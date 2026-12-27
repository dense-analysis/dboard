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
    @Test fun versionTwoKeepsItsOriginalChoiceAndNeverInfersManualSpellingPicks() {
        // Two corrections after "please send", plus a hidden word,
        // written by the version two implementation.
        val data = "AqzQELdCnMZmCaR4qy5SHgoAAAABPXDWqbPhE20AAAAC8q6DMu/sA/UAAAAAAAAAAAEK" +
            "AARsb2dzAADyroMy7+wD9c7hk+HPhhKwAQoABGxvZ3MCAgfDgG3yni58Bw=="
        val migrated = WordPreferences.load(data)
        for (memory in listOf(migrated, WordPreferences.load(migrated.snapshot().encode()))) {
            val where = memory.context("please send")!!
            assertTrue(memory.excludes("deleted"))
            assertEquals("logs", memory.swipeHint(where))
            assertEquals("logs", memory.rank(where, listOf("more", "news", "cash")).first())
            assertNull(memory.correction(where, "legs", listOf("logs")))
        }
    }

    @Test fun longerPhrasesAndTheirShorterFallbacksHaveDifferentStrengths() {
        val memory = WordPreferences()
        val left = "coffee in the"
        val right = "stars in the"
        repeat(2) {
            memory.record(memory.context(left), "morning", Signal.CHOSEN)
            memory.record(memory.context(right), "sky", Signal.CHOSEN)
        }
        val restored = WordPreferences.load(memory.snapshot().encode())
        restored.apply {
            val common = listOf("same", "world", "past")
            assertEquals("morning", rank(context(left), common).first())
            assertEquals("sky", rank(context(right), common).first())
            assertEquals(common, rank(context("swim in the"), common))
            assertNull(swipeHint(context("in the")!!))
            assertEquals(setOf("morning", "sky"), rank(context("in the"), emptyList()).toSet())
            assertEquals(context("in the"), context("coffee. in the"))
            assertEquals(context("in the"), context("coffee\nin the"))
            assertEquals(context("in the"), context("https://coffee in the"))
            hide("coffee")
            allow("coffee")
            assertEquals(common, rank(context(left), common))
            assertEquals("sky", rank(context(right), common).first())
        }
        val saved = java.util.Base64.getDecoder().decode(memory.snapshot().encode()).decodeToString()
        assertFalse(saved.contains("coffee"))
        assertFalse(saved.contains("stars"))
    }

    @Test fun recentPicksCanOvertakeAnOldHabitWithoutTimestamps() {
        val memory = WordPreferences()
        val where = memory.context("go to the")
        repeat(300) { memory.record(where, "office", Signal.CHOSEN) }
        val old = listOf("office", "park", "shop")
        assertEquals("office", memory.rank(where, old).first())
        repeat(12) { memory.record(where, "park", Signal.CHOSEN) }
        assertEquals("park", memory.rank(where, old).first())
    }

    @Test fun onlyRepeatedExplicitCorrectionsOfTheSameTypoCanRedirectAnExistingFix() {
        val memory = WordPreferences()
        val here = memory.context("take the")
        val candidates = listOf("road", "read")
        repeat(2) { memory.record(here, "read", Signal.CORRECTED, "raed") }
        memory.record(here, "read", Signal.CORRECTED, "rad", spelling = true)
        memory.record(here, "read", Signal.CORRECTED, "raed", spelling = true)
        assertNull(memory.correction(here, "raed", candidates))
        memory.record(here, "read", Signal.CORRECTED, "raed", spelling = true)
        val restored = WordPreferences.load(memory.snapshot().encode())
        assertEquals("read", restored.correction(here, "raed", candidates))
        assertNull(restored.correction(here, "raed", listOf("road")))
        assertNull(restored.correction(memory.context("on the"), "raed", candidates))
        assertNull(restored.correction(here, "rad", candidates))
        restored.hide("read")
        assertNull(restored.correction(here, "raed", candidates))
    }

    @Test fun legacyMemoryKeepsRemovalsButDoesNotPromoteGuessesOrUnconfirmedSpellings() {
        // Version 1 snapshot from bb6a245 with "hidden" removed, one
        // unknown spelling and two successors of "test".
        val data = "ASAeO9pY4vebCVoyF2AN69sAAAABUpjn0rqpCoEAAVCMO7B8lhYWAQAB" +
            "ATpBev73MQ8AAAAAAAAAAAICAAdtaXN0YWtlAQAAYrbs9A2vPKY="
        val memory = WordPreferences.load(data)
        assertTrue(memory.excludes("Hidden"))
        assertTrue(memory.rank(memory.context("test"), emptyList()).isEmpty())
        val updated = memory.snapshot().encode()
        assertFalse("mistake" in java.util.Base64.getDecoder().decode(updated).decodeToString())
        val words = Vocabulary(WordPreferences.load(updated)) {}
        assertTrue(words.preferences.excludes("HIDDEN"))
        assertNull(words.observe("Unconfirmed", words.preferences.context("test")!!, deliberate = true))
        words.preferences.apply {
            record(context("test"), "choice", Signal.TYPED)
            assertEquals(listOf("choice"), rank(context("test"), emptyList()))
        }
    }

    @Test fun deliberateCapitalisationSurvivesRestartWithoutSavingAReadableFirstSpelling() {
        val first = Vocabulary {}
        first.observe("DevTools", first.preferences.context("open")!!, deliberate = true)
        val data = first.preferences.snapshot().encode()
        assertFalse("DevTools" in java.util.Base64.getDecoder().decode(data).decodeToString())
        val second = Vocabulary(WordPreferences.load(data)) {}
        assertEquals("DevTools", second.observe("devtools", second.preferences.context("test")!!))
        assertEquals(listOf("DevTools"), second.words)
    }

    @Test fun doNotAutomaticallySaveKeyboardRunsBurstsOrRepeatedWeakEvidence() {
        val words = Vocabulary {}
        for (before in listOf("one", "two", "three", "four")) {
            val here = words.preferences.context(before)!!
            for (bad in listOf("ASDF", "rewq", "zxcvbnm", "aaaa", "ggggot", "q", "ab", "one2", "x--y")) {
                assertNull(words.observe(bad, here, deliberate = true))
            }
            assertNull(words.observe("fgwb", here))
            assertNull(words.observe("unverified", words.preferences.context("same")!!))
        }
        assertTrue(words.words.isEmpty())
        assertTrue(words.add("ASDF"))
    }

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
        assertEquals(listOf(Pack.SMALL, Pack.PARAKEET), Options(speech = Pack.SMALL).voiceModels(several))
        assertEquals(listOf(Pack.PARAKEET, Pack.SMALL), Options(speech = Pack.BASE).voiceModels(several))
        assertTrue(Options().voiceModels(setOf(Pack.SWIPE)).isEmpty())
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
        repeat(2) { words.observe("GitHub", words.preferences.context("visit")!!) }
        assertTrue(disk.isEmpty())
        words.observe("GitHub", words.preferences.context("see")!!)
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
        repeat(2) { first.observe("Zelda", first.preferences.context("visit")!!) }
        first.preferences.apply {
            record(context("visit"), "Zelda", Signal.CHOSEN)
            record(context("zelda"), "today", Signal.CHOSEN)
            record(context("zelda visits"), "often", Signal.CHOSEN)
        }
        val second = Vocabulary(WordPreferences.load(first.preferences.snapshot().encode())) {}
        second.observe("Zelda", second.preferences.context("see")!!)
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
            assertEquals(listOf("soup", "song"), rank(context("favourite"), listOf("soup", "song")))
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
        repeat(2) { words.observe("Swanlnd", words.preferences.context("visit")!!) }
        words.preferences.apply {
            record(context("visit"), "Swanland", Signal.CORRECTED, "Swanlnd")
            record(context("visit"), "O’Neill", Signal.CHOSEN)
            assertEquals(listOf("O’Neill"), rank(context("visit"), emptyList(), "o'n"))
        }
        val restored = Vocabulary(WordPreferences.load(words.preferences.snapshot().encode())) {}
        restored.observe("Swanlnd", restored.preferences.context("see")!!)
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
