// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import java.io.Closeable

enum class Membership { MISSING, INDEXED, EXCLUDED }

/** One neural pass for the current preceding words, in model order. */
class NextWords(
    val words: Array<String>, val logits: FloatArray? = null,
    private val completions: Array<String> = words,
) {
    init { require(logits == null || logits.size == words.size) }

    /** Filter the cached distribution on the worker. Only send a few
     * matching words back through JNI, even for a one-letter prefix. */
    internal fun matching(prefix: String): Array<String>? {
        if (prefix.isEmpty()) return null
        val matches = ArrayList<String>(6)
        for (word in completions) {
            if (word.length > prefix.length && word.startsWith(prefix, ignoreCase = true)) {
                matches += word
                if (matches.size == 6) break
            }
        }
        return if (matches.isEmpty()) null else matches.toTypedArray()
    }
}

data class Candidates(
    val known: Boolean = false,
    val replacement: String = "",
    val words: List<String> = emptyList(),
    val excluded: Boolean = false,
) {
    val membership get() = when {
        excluded -> Membership.EXCLUDED
        known -> Membership.INDEXED
        else -> Membership.MISSING
    }
}

/** Confined to the language worker. The decoder borrows the tries until close. */
class Lexicon(dictionary: ByteArray, context: ByteArray) : Closeable {
    private var handle = create(dictionary, context)
    private var withWords = false
    internal val swipeAim = SwipeAim()

    fun personal(words: Collection<String>) {
        check(handle != 0L)
        swipeAim.clear()
        update(handle, words.toTypedArray())
        withWords = words.isNotEmpty()
    }

    fun tries(usePersonal: Boolean): LongArray {
        check(handle != 0L)
        val base = trie(handle, false)
        return if (withWords && usePersonal) longArrayOf(base, trie(handle, true)) else longArrayOf(base)
    }

    /** FUTO borrows stable handles. Clear the temporary trie even if
     * changing decoder mode or running the model fails. */
    internal fun <T> withTries(personal: Boolean, hint: String?, decode: (LongArray) -> T): T {
        val base = tries(personal)
        if (!personal || hint == null) return decode(base)
        val extra = prefer(handle, hint.replace('’', '\''))
        if (extra == 0L) return decode(base)
        return try {
            decode(base + extra)
        } finally {
            prefer(handle, null)
        }
    }

    fun suggest(
        word: String, history: List<String>, taps: FloatArray, usePersonal: Boolean,
        neural: NextWords? = null,
    ): Candidates {
        check(handle != 0L)
        val prior = history.getOrNull(history.size - 2).orEmpty()
        val last = history.lastOrNull().orEmpty()
        val typed = word.replace('’', '\'')
        val values = rank(handle, typed, prior, last, taps, usePersonal, neural?.words,
            if (typed.isEmpty()) neural?.logits else null, neural?.matching(typed))
        return Candidates(values[0] != "0", values[1], values.drop(2), values[0] == "2")
    }

    internal fun acceptTaps(typed: String, chosen: String, taps: FloatArray): Boolean {
        check(handle != 0L)
        return feedback(handle, typed, chosen, taps)
    }

    fun membership(word: String): Membership {
        check(handle != 0L)
        return Membership.entries[lookup(handle, word.replace('’', '\''))]
    }

    internal fun swipePriors(history: List<String>, candidates: List<SwipeCandidate>): FloatArray {
        check(handle != 0L)
        return priors(handle, history.getOrNull(history.size - 2).orEmpty(), history.lastOrNull().orEmpty(),
            Array(candidates.size) { candidates[it].word })
    }

    override fun close() {
        destroy(handle)
        handle = 0
    }

    private external fun create(data: ByteArray, context: ByteArray): Long
    private external fun trie(handle: Long, personal: Boolean): Long
    private external fun update(handle: Long, personal: Array<String>)
    private external fun feedback(handle: Long, typed: String, chosen: String, taps: FloatArray): Boolean
    private external fun lookup(handle: Long, word: String): Int
    private external fun prefer(handle: Long, word: String?): Long
    private external fun priors(handle: Long, prior: String, last: String, words: Array<String>): FloatArray
    private external fun rank(
        handle: Long, word: String, prior: String, last: String, taps: FloatArray, personal: Boolean,
        neural: Array<String>?, logits: FloatArray?, completions: Array<String>?,
    ): Array<String>
    private external fun destroy(handle: Long)

    companion object {
        init { System.loadLibrary("dboard_language") }
    }
}
