// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Lexicon
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class LexiconTest {
    @Test fun jniLexiconLifetime() {
        assumeTrue(File("build/host/libdboard_language.so").isFile)
        val assets = File("src/main/assets/dictionaries")
        val context = assets.resolve("context.tsv.gzip").readBytes()
        assertThrows(IllegalStateException::class.java) { Lexicon(byteArrayOf(), context) }
        val engine = Lexicon(assets.resolve("en_GB_wordlist.combined.gzip").readBytes(), context)
        engine.use {
            assertEquals(1, it.tries(true).size)
            val none = floatArrayOf()
            assertEquals("the", it.suggest("teh", emptyList(), none, true).replacement)
            assertEquals("you", it.suggest("", listOf("thank"), none, false).words.first())
            val fused = it.suggest("", listOf("thank"), none, false, arrayOf("404", "the", "you", "YOU"))
            assertEquals("you", fused.words.first())
            assertEquals(1, fused.words.count { word -> word == "you" })
            assertFalse("404" in fused.words)
            it.personal(listOf("Teh", "GitHub"))
            assertEquals(2, it.tries(true).size)
            assertEquals(1, it.tries(false).size)
            assertTrue(it.suggest("teh", emptyList(), none, true).known)
            assertFalse(it.suggest("teh", emptyList(), none, false).known)
            it.personal(emptyList())
            assertEquals(1, it.tries(true).size)
        }
        engine.close()
        assertThrows(IllegalStateException::class.java) { engine.tries(false) }
    }
}
