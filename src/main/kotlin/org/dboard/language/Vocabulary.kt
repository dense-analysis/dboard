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

    fun observe(word: String) {
        if (word.length < 3 || !valid(word) || contains(word) || preferences.excludes(word)) return
        if (preferences.observedOften(word)) add(word)
    }

    fun forgetEvidence() {
        preferences.forgetEvidence()
        vetoes.clear()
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
        private val english = Regex("[a-zA-Z]+(?:['’-][a-zA-Z]+)*")
        fun valid(word: String) = word.length in 1..32 && english.matches(word)
    }
}
