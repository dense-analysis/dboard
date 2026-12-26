// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Lexicon
import org.dboard.language.Membership
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

class LexiconTest {
    @Test fun fastLookupDistinguishesMissingAndExcludedWords() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        fun gzip(text: String) = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(text.toByteArray()) }
        }.toByteArray()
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
            val fused = it.suggest("", listOf("thank"), none, false, arrayOf("404", "the", "you", "YOU"))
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
