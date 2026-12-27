// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Gesture
import org.dboard.language.Lexicon
import org.dboard.language.Membership
import org.dboard.language.NextWords
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class LexiconTest {
    private fun gzip(text: String) = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(text.toByteArray()) }
    }.toByteArray()

    @Test fun laterNeuralWordsHelpPrefixesWithoutAffectingNextWordsOrSpellings() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val dictionary = gzip(" word=car,f=140\n word=cat,f=110\n word=cap,f=0\n")
        val extra = arrayOf("camp", "cap", "CAT", "cat", "car", "card", "cart")
        val neural = NextWords(arrayOf("car"), floatArrayOf(1f), extra)
        assertNull(neural.matching(""))
        assertNull(neural.matching("teh"))
        assertEquals(extra.take(6), neural.matching("Ca")!!.toList())
        Lexicon(dictionary, gzip("my\tcar\t4\n")).use { engine ->
            fun rank(input: String, model: NextWords?) = engine.suggest(
                input, listOf("my"), floatArrayOf(), false, model,
            )
            assertEquals("car", rank("ca", null).words.first())
            assertEquals(listOf("cat", "car"), rank("ca", neural).words)
            assertEquals(listOf("car"), rank("", neural).words)
            assertEquals(rank("ca", null).replacement, rank("ca", neural).replacement)
            assertTrue(rank("cap", neural).excluded)
        }
    }

    @Test fun logitsStayAlignedWhenJniFiltersDuplicatesAndExcludedWords() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val dictionary = gzip(" word=car,f=140\n word=cat,f=110\n word=cap,f=0\n")
        val entries = arrayOf("cap", "car", "CAR", "cat")
        assertThrows(IllegalArgumentException::class.java) { NextWords(entries, FloatArray(2)) }
        Lexicon(dictionary, gzip("my\tcat\t50\nfeed my\tcat\t21\n")).use { engine ->
            fun best(previous: String, scores: FloatArray?) = engine.suggest(
                "", listOf(previous, "my"), floatArrayOf(), false, NextWords(entries, scores)
            ).words
            val scores = floatArrayOf(100f, 8f, 7f, 4f)
            assertEquals(listOf("cat", "car"), best("near", null))
            assertEquals(listOf("car", "cat"), best("near", scores))
            assertEquals(listOf("cat", "car"), best("feed", scores))
            assertEquals(best("near", scores), best("near", FloatArray(4) { scores[it] - 1000 }))
            assertEquals(best("near", null), best("near", floatArrayOf(100f, Float.NaN, 7f, 4f)))
        }
    }

    @Test fun changingPersonalWordsClearsTheSwipeAdjustment() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val path = Gesture(floatArrayOf(.1f, .7f), floatArrayOf(.3f, .3f), floatArrayOf(0f, 70f))
        Lexicon(gzip(" word=car,f=130\n"), gzip("my\tcar\t10\n")).use { engine ->
            repeat(4) { engine.swipeAim.add(.4f) }
            assertNotSame(path, engine.swipeAim.adjust(path))
            engine.personal(emptyList())
            assertSame(path, engine.swipeAim.adjust(path))
        }
    }

    @Test fun tapFeedbackChangesOnlyPersonalSuggestionsAndClearsWithTheDictionary() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val dictionary = gzip(" word=car,f=130\n word=cat,f=130\n word=cay,f=130\n")
        val hits = floatArrayOf(.03f, .16f, .03f, .16f, .03f, .16f)
        Lexicon(dictionary, gzip("my\tcat\t10\n")).use { engine ->
            fun answer(personal: Boolean) = engine.suggest("cat", emptyList(), hits, personal)
            val original = answer(true)
            assertEquals("cay", original.words.first())
            assertFalse(engine.acceptTaps("cat", "dog", hits))
            assertFalse(engine.acceptTaps("cat", "car", FloatArray(6)))
            repeat(10) { assertTrue(engine.acceptTaps("cat", "Car", hits)) }
            assertEquals("car", answer(true).words.first())
            assertEquals("", answer(true).replacement)
            assertEquals(original, answer(false))
            engine.personal(listOf("Veloria"))
            assertEquals(original, answer(true))
        }
    }

    @Test fun fastLookupDistinguishesMissingAndExcludedWords() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val dictionary = gzip(" word=word,f=140\n word=hidden,f=0\n")
        Lexicon(dictionary, gzip("word\tword\t5\n")).use { engine ->
            for ((word, status) in mapOf(
                "Word" to Membership.INDEXED, "vexloria" to Membership.MISSING, "HIDDEN" to Membership.EXCLUDED,
            )) {
                assertEquals(status, engine.membership(word))
                assertEquals(status, engine.suggest(word, emptyList(), floatArrayOf(), true).membership)
            }
        }
    }

    @Test fun jniLexiconLifetime() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val assets = File("src/main/assets/dictionaries")
        val context = assets.resolve("context.tsv.gzip").readBytes()
        assertThrows(IllegalStateException::class.java) { Lexicon(byteArrayOf(), context) }
        val engine = Lexicon(assets.resolve("en_GB_wordlist.combined.gzip").readBytes(), context)
        engine.use {
            assertEquals(1, it.tries(true).size)
            val none = floatArrayOf()
            assertEquals(2, it.withTries(true, "Kotlin") { tries -> tries.size })
            assertEquals(1, it.withTries(false, "Kotlin") { tries -> tries.size })
            assertEquals(1, it.withTries(true, "Vexloria") { tries -> tries.size })
            assertEquals("the", it.suggest("teh", emptyList(), none, true).replacement)
            assertEquals("you", it.suggest("", listOf("thank"), none, false).words.first())
            val fused = it.suggest("", listOf("thank"), none, false,
                NextWords(arrayOf("404", "the", "you", "YOU")))
            assertEquals("you", fused.words.first())
            assertEquals(1, fused.words.count { word -> word == "you" })
            assertFalse("404" in fused.words)
            it.personal(listOf("Teh", "GitHub", "Vexloria"))
            assertEquals(2, it.tries(true).size)
            assertEquals(3, it.withTries(true, "Vexloria") { tries -> tries.size })
            assertThrows(IllegalStateException::class.java) {
                it.withTries(true, "Kotlin") { error("Decoder unavailable") }
            }
            assertEquals(2, it.withTries(true, null) { tries -> tries.size })
            assertEquals(1, it.tries(false).size)
            assertTrue(it.suggest("teh", emptyList(), none, true).known)
            assertFalse(it.suggest("teh", emptyList(), none, false).known)
            it.personal(emptyList())
            assertEquals(1, it.tries(true).size)
        }
        engine.close()
        assertThrows(IllegalStateException::class.java) { engine.tries(false) }
        assertThrows(IllegalStateException::class.java) { engine.membership("the") }
    }
}
