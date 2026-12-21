// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import java.util.Locale

/** Only added words are persisted. Evidence and correction vetoes stay in RAM. */
class Vocabulary(private val save: (Set<String>) -> Unit) {
    private val stored = linkedMapOf<String, String>()
    private val evidence = linkedMapOf<String, Int>()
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
        if (stored.put(key, spelling) != spelling) publish()
        evidence.remove(key)
        return true
    }

    fun remove(word: String) {
        val key = normal(word)
        evidence.remove(key)
        if (stored.remove(key) != null) publish()
    }

    fun reject(word: String) {
        if (!valid(word)) return
        vetoes += normal(word)
        if (vetoes.size > 256) vetoes.remove(vetoes.first())
    }

    fun observe(word: String) {
        if (word.length < 3 || !valid(word) || contains(word)) return
        val key = normal(word)
        val count = (evidence[key] ?: 0) + 1
        if (count >= 3) add(word) else evidence[key] = count
        if (evidence.size > 256) evidence.remove(evidence.keys.first())
    }

    fun forgetEvidence() {
        evidence.clear()
        vetoes.clear()
    }

    fun clear() {
        stored.clear()
        forgetEvidence()
        publish()
    }

    private fun publish() {
        version++
        save(stored.values.toSet())
    }

    private fun normal(word: String) = word.lowercase(Locale.ROOT).replace('’', '\'')

    companion object {
        const val MAX_WORDS = 2048
        private val english = Regex("[a-zA-Z]+(?:['-][a-zA-Z]+)*")
        fun valid(word: String) = word.length in 1..32 && english.matches(word)
    }
}
