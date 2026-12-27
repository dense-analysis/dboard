// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import java.util.Locale

/** Personal spellings and in-memory vetoes of automatic corrections. */
class Vocabulary(val preferences: WordPreferences = WordPreferences(), private val save: (Set<String>) -> Unit) {
    private val stored = linkedMapOf<String, String>()
    private val vetoes = linkedSetOf<String>()
    val words get() = stored.values.toList()
    var version = 0L
        private set

    fun restore(words: Set<String>) {
        stored.clear()
        words.filter(::valid).take(MAX_WORDS).forEach { stored[normal(it)] = it }
        version++
    }

    fun contains(word: String) = normal(word) in stored
    fun protected(word: String) = contains(word) || normal(word) in vetoes

    fun add(word: String): Boolean {
        val spelling = word.trim().replace('’', '\'')
        if (!valid(spelling) || (stored.size >= MAX_WORDS && !contains(spelling))) return false
        val key = normal(spelling)
        preferences.allow(spelling)
        if (stored.put(key, spelling) != spelling) publish()
        return true
    }

    fun remove(word: String) {
        preferences.hide(word)
        val key = normal(word)
        vetoes.remove(key)
        stored.remove(key)
        publish()
    }

    fun reject(word: String) {
        if (!valid(word)) return
        vetoes += normal(word)
        if (vetoes.size > 256) vetoes.remove(vetoes.first())
    }

    /** Only called for a completed, dictionary-checked literal. The same
     * admission decision gates the personal trie and readable successors. */
    fun observe(word: String, context: WordPreferences.Context, deliberate: Boolean = false): String? {
        val key = normal(word)
        stored[key]?.let { return it }
        if (!valid(word) || preferences.excludes(word) || stored.size >= MAX_WORDS) return null
        val letters = key.filter(Char::isLetter)
        if (letters.length < 3 || letters.windowed(3).any { it[0] == it[1] && it[1] == it[2] }) return null
        if (letters.length >= 4 && rows.any { letters in it || letters.reversed() in it }) return null
        val spelling = preferences.confirm(word, context, deliberate) ?: return null
        return spelling.takeIf(::add)
    }

    fun forgetEvidence() {
        preferences.forgetEvidence()
        vetoes.clear()
        // Invalidate pending picks and tap bias even if learning is switched
        // off and back on while the input view is hidden.
        version++
    }

    fun clear() {
        preferences.clear()
        stored.clear()
        vetoes.clear()
        publish()
    }

    private fun publish() {
        version++
        save(stored.values.toSet())
    }

    private fun normal(word: String) = word.lowercase(Locale.ROOT).replace('’', '\'')

    companion object {
        const val MAX_WORDS = 2048
        private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val english = Regex("[a-zA-Z]+(?:['’-][a-zA-Z]+)*")
        fun valid(word: String) = word.length in 1..32 && english.matches(word)
    }
}
