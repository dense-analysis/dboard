// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import java.io.Closeable

data class Candidates(
    val known: Boolean = false,
    val replacement: String = "",
    val words: List<String> = emptyList(),
)

/** Confined to the language worker. The decoder borrows the tries until close. */
class Lexicon(dictionary: ByteArray, context: ByteArray) : Closeable {
    private var handle = create(dictionary, context)
    private var withWords = false

    fun personal(words: Collection<String>) {
        check(handle != 0L)
        update(handle, words.toTypedArray())
        withWords = words.isNotEmpty()
    }

    fun tries(usePersonal: Boolean): LongArray {
        check(handle != 0L)
        val base = trie(handle, false)
        return if (withWords && usePersonal) longArrayOf(base, trie(handle, true)) else longArrayOf(base)
    }

    fun suggest(
        word: String, history: List<String>, taps: FloatArray, usePersonal: Boolean,
        neural: Array<String>? = null,
    ): Candidates {
        check(handle != 0L)
        val prior = history.getOrNull(history.size - 2).orEmpty()
        val last = history.lastOrNull().orEmpty()
        val values = rank(handle, word, prior, last, taps, usePersonal, neural)
        return Candidates(values[0] == "1", values[1], values.drop(2))
    }

    override fun close() {
        destroy(handle)
        handle = 0
    }

    private external fun create(data: ByteArray, context: ByteArray): Long
    private external fun trie(handle: Long, personal: Boolean): Long
    private external fun update(handle: Long, personal: Array<String>)
    private external fun rank(
        handle: Long, word: String, prior: String, last: String, taps: FloatArray, personal: Boolean,
        neural: Array<String>?,
    ): Array<String>
    private external fun destroy(handle: Long)

    companion object {
        init { System.loadLibrary("dboard_language") }
    }
}
