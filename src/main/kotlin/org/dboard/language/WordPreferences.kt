// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Per-installation identifiers for context, unconfirmed spellings and removals.
 * Only a repeated or explicitly chosen successor needs its display spelling.
 * Accessed on the main thread after loading. Rows are immutable for snapshots.
 */
class WordPreferences(private val dirty: () -> Unit = {}) {
    data class Context(val last: Long, val prior: Long = 0)
    internal data class Choice(val id: Long, val spelling: String, val score: Int)
    enum class Signal(val weight: Int) { TYPED(1), CHOSEN(2), CORRECTED(5) }

    private val rows = linkedMapOf<Context, List<Choice>>()
    private val evidence = linkedMapOf<Long, Int>()
    private val hidden = mutableSetOf<Long>()
    private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private val digest = MessageDigest.getInstance("SHA-256")

    private fun id(word: String): Long {
        digest.update(salt)
        val bytes = digest.digest(word.lowercase().replace('’', '\'').toByteArray())
        return ByteBuffer.wrap(bytes).long
    }

    fun excludes(word: String) = hidden.isNotEmpty() && id(word) in hidden

    fun observedOften(word: String): Boolean {
        val key = id(word)
        val count = (evidence.remove(key) ?: 0) + 1
        if (count < 3) evidence[key] = count
        if (evidence.size > MAX_EVIDENCE) evidence.remove(evidence.keys.first())
        dirty()
        return count >= 3
    }

    fun forgetEvidence() = evidence.clear()

    fun allow(word: String) {
        val key = id(word)
        evidence.remove(key)
        hidden.remove(key)
    }

    fun hide(word: String) {
        val key = id(word)
        evidence.remove(key)
        hidden.add(key)
        rows.keys.removeAll { it.last == key || it.prior == key }
        for (entry in rows.entries) {
            if (entry.value.any { it.id == key }) entry.setValue(entry.value.filterNot { it.id == key })
        }
        rows.values.removeAll { it.isEmpty() }
    }

    fun clear() {
        evidence.clear()
        rows.clear()
        hidden.clear()
    }

    private fun String.unquote() = trim('"', '“', '”', '(', ')', '[', ']', ',')

    /** Ignore prose punctuation but never extract a fragment of an address. */
    fun context(before: String): Context? {
        val end = before.trimEnd(' ', '\t')
        if (end.isEmpty() || end.last() == '\n') return Context(0)
        val token = end.takeLastWhile { !it.isWhitespace() }
        val last = token.unquote()
        if (last.isNotEmpty() && last.last() in ".!?…") return Context(0)
        if (!Vocabulary.valid(last)) return null
        val key = id(last)
        if (key in hidden) return null
        val prior = end.dropLast(token.length).trimEnd(' ', '\t').takeLastWhile { !it.isWhitespace() }.unquote()
        val other = if (Vocabulary.valid(prior)) id(prior) else 0L
        return Context(key, if (other in hidden) 0 else other)
    }

    fun record(context: Context?, word: String, signal: Signal, rejected: String? = null) {
        if (context == null || !Vocabulary.valid(word) || context.last in hidden || context.prior in hidden) return
        val key = id(word)
        if (key in hidden) return
        val wrong = rejected?.let(::id)?.takeUnless { it == key }
        if (wrong != null) evidence.remove(wrong)
        fun update(index: Context) {
            val old = rows.remove(index).orEmpty()
            val score = ((old.firstOrNull { it.id == key }?.score ?: 0) + signal.weight).coerceAtMost(255)
            val next = Choice(key, if (score >= 2) word else "", score)
            val rest = old.mapNotNull {
                when {
                    it.id == key -> null
                    it.id != wrong -> it
                    it.score <= signal.weight -> null
                    else -> {
                        val remaining = it.score - signal.weight
                        it.copy(score = remaining, spelling = if (remaining == 1) "" else it.spelling)
                    }
                }
            }
            rows[index] = (listOf(next) + rest).sortedByDescending { it.score }.take(MAX_CHOICES)
            if (rows.size > MAX_CONTEXTS) rows.remove(rows.keys.first())
        }
        update(Context(context.last))
        if (context.prior != 0L) update(context)
        dirty()
    }

    /** An empty prefix predicts. A null prefix only reorders plausible swipes. */
    fun rank(context: Context?, candidates: List<String>, prefix: String? = null): List<String> {
        val visible = if (hidden.isEmpty()) candidates else candidates.filterNot(::excludes)
        if (context == null) return visible
        val exact = rows[context].orEmpty()
        val fallback = if (context.prior != 0L) rows[Context(context.last)].orEmpty() else emptyList()
        if (exact.isEmpty() && fallback.isEmpty()) return visible
        val start = prefix?.replace('’', '\'')
        val preferred = (exact + fallback).filter { choice ->
            choice.score >= 2 && if (start == null)
                visible.take(3).any { it.equals(choice.spelling, true) }
            else choice.spelling.replace('’', '\'').startsWith(start, true)
        }.map { it.spelling }
        return (preferred + visible).distinctBy { it.lowercase() }
    }

    fun snapshot() = Snapshot(salt, hidden.toSet(), evidence.toMap(), rows.toMap())

    class Snapshot internal constructor(
        private val salt: ByteArray, private val hidden: Set<Long>,
        private val evidence: Map<Long, Int>, private val rows: Map<Context, List<Choice>>,
    ) {
        fun encode(): String {
            if (hidden.isEmpty() && evidence.isEmpty() && rows.isEmpty()) return ""
            val buffer = ByteArrayOutputStream()
            DataOutputStream(buffer).use { output ->
                output.writeByte(VERSION)
                output.write(salt)
                output.writeInt(hidden.size)
                hidden.forEach(output::writeLong)
                output.writeShort(evidence.size)
                evidence.forEach { (key, count) -> output.writeLong(key); output.writeByte(count) }
                output.writeShort(rows.size)
                rows.forEach { (context, row) ->
                    output.writeLong(context.last)
                    output.writeLong(context.prior)
                    output.writeByte(row.size)
                    for (choice in row) {
                        output.writeByte(choice.score)
                        output.writeUTF(choice.spelling)
                        if (choice.spelling.isEmpty()) output.writeLong(choice.id)
                    }
                }
            }
            return Base64.getEncoder().encodeToString(buffer.toByteArray())
        }
    }

    private fun read(input: DataInputStream) {
        require(input.readUnsignedByte() == VERSION)
        input.readFully(salt)
        repeat(input.readInt().also { require(it in 0..input.available() / 8) }) { hidden.add(input.readLong()) }
        repeat(input.readUnsignedShort().also { require(it <= MAX_EVIDENCE) }) {
            evidence[input.readLong()] = input.readUnsignedByte().also { require(it in 1..2) }
        }
        repeat(input.readUnsignedShort().also { require(it <= MAX_CONTEXTS) }) {
            val context = Context(input.readLong(), input.readLong())
            val count = input.readUnsignedByte()
            require(count in 1..MAX_CHOICES)
            rows[context] = List(count) {
                val score = input.readUnsignedByte()
                val word = input.readUTF()
                require(score > 0 && (Vocabulary.valid(word) || (score == 1 && word.isEmpty())))
                val key = if (word.isEmpty()) input.readLong() else id(word)
                Choice(key, word, score)
            }
        }
        require(input.available() == 0)
    }

    companion object {
        private const val VERSION = 1
        private const val MAX_EVIDENCE = 256
        private const val MAX_CONTEXTS = 1024
        private const val MAX_CHOICES = 8

        fun load(data: String?, dirty: () -> Unit = {}): WordPreferences {
            val result = WordPreferences(dirty)
            if (!data.isNullOrEmpty()) {
                try {
                    DataInputStream(Base64.getDecoder().decode(data).inputStream()).use(result::read)
                } catch (_: java.io.IOException) {
                    result.clear()
                } catch (_: IllegalArgumentException) {
                    result.clear()
                }
            }
            return result
        }
    }
}
