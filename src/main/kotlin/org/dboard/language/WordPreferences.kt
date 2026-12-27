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
 * One successor table for taps, predictions and swipes. Only the exact
 * context can authorise changing a swipe. Never store a trace or a sentence.
 * Accessed on the main thread after loading. Rows are immutable for snapshots.
 */
class WordPreferences(private val dirty: () -> Unit = {}) {
    data class Context(val last: Long, val prior: Long = 0, val earlier: Long = 0) {
        internal fun shorter() = when {
            earlier != 0L -> Context(last, prior)
            prior != 0L -> Context(last)
            else -> null
        }

        internal fun contains(id: Long) = id == last || id == prior || id == earlier
    }
    internal data class Choice(
        val id: Long, val spelling: String, val score: Int, val uses: Int,
        val correction: Correction? = null, val selections: Int = 0,
        val typo: Typo? = null,
    )

    /** Correcting a spelling and a swipe can confirm the same successor
     * while rejecting different words. Keep these two votes independent. */
    internal data class Typo(val rejected: Long, val count: Int)

    /** The model's ranking can vary even for similar strokes. A correction
     * records a bounded allowance for this pair, never the raw scores. */
    internal data class Correction(
        val rejected: Long, val count: Int, val allowance: Int,
    ) {
        fun limit(context: Context, winner: Long): Float {
            if (context.last == 0L) return 1.25f * count
            val first = if (context.prior == 0L) 1.25f else 4f
            if (count == 1) return if (winner == rejected) first else 1.25f
            if (winner != rejected || allowance == 0) return first + 4f * (count - 1)
            return allowance.toFloat().coerceIn(first, if (context.prior == 0L) 10f else MAX_ALLOWANCE.toFloat())
        }
    }

    internal data class Evidence(
        val first: Long, val count: Int, val varied: Boolean, val deliberate: Boolean, val capitals: Int,
    )
    enum class Signal(val weight: Int) { TYPED(1), CHOSEN(2), CORRECTED(5) }

    private val rows = linkedMapOf<Context, List<Choice>>()
    private val evidence = linkedMapOf<Long, Evidence>()
    private val hidden = mutableSetOf<Long>()
    private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private val digest = MessageDigest.getInstance("SHA-256")

    internal fun id(word: String): Long {
        digest.update(salt)
        val bytes = digest.digest(normal(word).toByteArray())
        return ByteBuffer.wrap(bytes).long
    }

    fun excludes(word: String) = hidden.isNotEmpty() && id(word) in hidden

    /** Retain the deliberate capitalisation, without retaining the provisional word. */
    internal fun confirm(word: String, context: Context, deliberate: Boolean): String? {
        val key = id(word)
        val old = evidence.remove(key)
        val count = minOf(3, (old?.count ?: 0) + 1)
        val first = old?.first ?: context.last
        val varied = old?.varied == true || first != context.last
        val kept = deliberate || old?.deliberate == true
        var capitals = 0
        word.forEachIndexed { i, c -> if (c.isUpperCase()) capitals = capitals or (1 shl i) }
        if (capitals == 0 && old != null) capitals = old.capitals
        if ((kept && count >= 2) || (count >= 3 && varied && word.any { it.lowercaseChar() in "aeiouy" })) {
            return buildString {
                word.forEachIndexed { i, c -> append(if (capitals and (1 shl i) != 0) c.uppercaseChar() else c) }
            }
        }
        evidence[key] = Evidence(first, count, varied, kept, capitals)
        if (evidence.size > MAX_EVIDENCE) evidence.remove(evidence.keys.first())
        dirty()
        return null
    }

    fun forgetEvidence() = evidence.clear()

    internal fun discard(word: String) {
        if (evidence.remove(id(word)) != null) dirty()
    }

    fun allow(word: String) {
        val key = id(word)
        evidence.remove(key)
        hidden.remove(key)
    }

    fun hide(word: String) {
        val key = id(word)
        evidence.entries.removeAll { it.key == key || it.value.first == key }
        hidden.add(key)
        rows.keys.removeAll { it.contains(key) }
        for (entry in rows.entries) {
            entry.setValue(entry.value.mapNotNull {
                when {
                    key == it.id -> null
                    key == it.correction?.rejected || key == it.typo?.rejected -> it.copy(
                        correction = it.correction?.takeUnless { change -> change.rejected == key },
                        typo = it.typo?.takeUnless { change -> change.rejected == key },
                    )
                    else -> it
                }
            })
        }
        rows.values.removeAll { it.isEmpty() }
        dirty()
    }

    fun clear() {
        evidence.clear()
        rows.clear()
        hidden.clear()
    }

    private fun String.unquote() = trim('"', '“', '”', '(', ')', '[', ']', ',')

    /** Ignore prose punctuation but never extract a fragment of an address. */
    fun context(before: String): Context? {
        var end = before.length
        fun previous(): String {
            while (end > 0 && (before[end - 1] == ' ' || before[end - 1] == '\t')) end--
            val stop = end
            while (end > 0 && !before[end - 1].isWhitespace()) end--
            return before.substring(end, stop).unquote()
        }
        fun predecessor(): Long {
            val word = previous()
            if (!Vocabulary.valid(word)) return 0
            return id(word).takeUnless { it in hidden } ?: 0
        }
        val last = previous()
        if (last.isEmpty() && (end == 0 || before[end - 1] == '\n')) return Context(0)
        if (last.isNotEmpty() && last.last() in ".!?…") return Context(0)
        if (!Vocabulary.valid(last)) return null
        val key = id(last)
        if (key in hidden) return null
        val prior = predecessor()
        return Context(key, prior, if (prior == 0L) 0 else predecessor())
    }

    private fun hiddenContext(context: Context) =
        context.last in hidden || context.prior in hidden || context.earlier in hidden

    /** The displayed word can differ from FUTO's original winner after promotion. */
    fun record(
        context: Context?, word: String, signal: Signal, rejected: String? = null,
        base: String? = rejected, gap: Float? = null, spelling: Boolean = false,
    ) {
        if (context == null || !Vocabulary.valid(word) || hiddenContext(context)) return
        val key = id(word)
        if (key in hidden) return
        val wrong = rejected?.let(::id)?.takeUnless { it == key || it in hidden }
        if (wrong != null) evidence.remove(wrong)
        val winner = base?.takeIf { signal == Signal.CORRECTED && Vocabulary.valid(it) }
            ?.let(::id)?.takeUnless { it in hidden }
        fun update(index: Context) {
            val row = rows.remove(index).orEmpty()
            val old = row.firstOrNull { it.id == key }
            val exact = index == context
            // Age a busy context as a unit. A long-standing preference
            // must be able to yield to a more recently chosen word.
            val age = row.sumOf { it.score } >= DECAY_AT
            fun weight(score: Int) = if (age) score / 2 else score
            val score = weight(old?.score ?: 0) + signal.weight
            val uses = minOf(2, (old?.uses ?: 0) + if (exact) 1 else 0)
            val picked = if (exact && signal == Signal.CHOSEN) 1 else 0
            val selections = minOf(2, (old?.selections ?: 0) + picked)
            val typo = when {
                !exact || !spelling || winner == null -> old?.typo
                winner == key -> null
                else -> Typo(winner, if (old?.typo?.rejected == winner) 2 else 1)
            }
            val previous = old?.correction
            val correction = when {
                !exact || spelling || winner == null -> previous
                winner == key -> null
                else -> {
                    val same = previous?.rejected == winner
                    val repeats = if (same || context.prior != 0L) previous?.count ?: 0 else 0
                    // Round up and allow one extra score unit on the next
                    // stroke. A different rejected winner has its own margin.
                    val measured = gap?.takeIf { it.isFinite() && it >= 0f }
                        ?.let { kotlin.math.ceil(it + 1f).toInt().coerceAtMost(MAX_ALLOWANCE) }
                    // Keep the range of the first pair of observations.
                    // A third and later closer tie can reduce the allowance.
                    val last = if (same) previous?.allowance ?: 0 else 0
                    val decay = if (repeats >= 2) 1 else 0
                    val allowance = if (measured == null) last else maxOf(last - decay, measured)
                    Correction(winner, minOf(3, repeats + 1), allowance)
                }
            }
            val next = Choice(key, if (score >= 2) word else "", score, uses, correction, selections, typo)
            val rest = row.mapNotNull {
                if (it.id == key) return@mapNotNull null
                val remaining = weight(it.score) - if (it.id == wrong) signal.weight else 0
                if (remaining <= 0) return@mapNotNull null
                val cancel = remaining == 1 || exact && it.id == wrong
                // Redirect only the kind of mistake the user just fixed.
                val swipe = it.correction?.takeUnless { change ->
                    cancel || exact && !spelling && change.rejected == winner
                }
                val spellingFix = it.typo?.takeUnless { change ->
                    cancel || exact && spelling && change.rejected == winner
                }
                it.copy(
                    score = remaining, spelling = if (remaining == 1) "" else it.spelling,
                    uses = if (cancel) 0 else it.uses,
                    correction = swipe, typo = spellingFix,
                    selections = if (cancel) 0 else it.selections,
                )
            }
            rows[index] = (listOf(next) + rest).sortedByDescending { it.score }.take(MAX_CHOICES)
            if (rows.size > MAX_CONTEXTS) rows.remove(rows.keys.first())
        }
        // Update the shorter rows first so the most specific one is
        // always the last to be evicted.
        if (context.prior != 0L) update(Context(context.last))
        if (context.earlier != 0L) update(Context(context.last, context.prior))
        update(context)
        dirty()
    }

    private fun choices(context: Context): List<Choice> {
        val exact = rows[context].orEmpty()
        val shorter = context.shorter() ?: return exact
        return exact + choices(shorter)
    }

    /** Fill a blank strip from memory. Otherwise change at most one slot. */
    fun rank(context: Context?, candidates: List<String>, prefix: String = ""): List<String> {
        val visible = if (hidden.isEmpty()) candidates else candidates.filterNot(::excludes)
        if (context == null) return visible
        val available = choices(context)
        if (available.isEmpty()) return visible
        val start = normal(prefix)
        if (visible.isEmpty()) return available.map { it.spelling }
            .filter { it.isNotEmpty() && normal(it).startsWith(start) }.distinctBy(::normal)
        val slot = if (start.isEmpty()) 2 else 1
        val exactSize = rows[context].orEmpty().size
        val literal = if (start.isEmpty()) null else id(start)
        for ((index, choice) in available.withIndex()) {
            if (choice.spelling.isEmpty()) continue
            val word = normal(choice.spelling)
            val position = visible.indexOfFirst { normal(it) == word }
            val exact = index < exactSize && choice.uses > 0
            val corrected = exact && literal != null && position >= 0 &&
                (choice.typo?.rejected == literal || choice.correction?.rejected == literal)
            if (!corrected && !word.startsWith(start)) continue
            val strong = exact && choice.uses >= 2
            if (position < 0 && !strong && (!exact || visible.size > slot)) continue
            val to = if (strong || corrected) 0 else minOf(slot, visible.size)
            if (position in 0..to) return visible
            return visible.toMutableList().apply {
                if (position >= 0) removeAt(position)
                add(to, choice.spelling)
            }
        }
        return visible
    }

    /** Give the strongest specific choice its own chance in FUTO's beam.
     * A sentence start is shared by many unrelated phrases. */
    fun swipeHint(context: Context): String? {
        if (context.last == 0L) return null
        return rows[context]?.firstOrNull {
            it.spelling.isNotEmpty() && (it.correction != null || it.typo != null || it.uses >= 2 ||
                context.prior != 0L && it.selections > 0)
        }?.spelling
    }

    /** FUTO's scores are comparable only within this stroke. Keep the decoder
     * winner reachable even after applying a previous explicit correction. */
    fun rankSwipe(
        context: Context?, candidates: List<SwipeCandidate>, erased: List<String> = emptyList(),
    ): List<String> {
        val visible = if (hidden.isEmpty()) candidates else candidates.filterNot { excludes(it.word) }
        val best = visible.firstOrNull() ?: return emptyList()
        val words = visible.take(4).map { it.word }
        val ranked = preferSwipe(context, visible, words)
        if (erased.isEmpty()) return ranked
        // A retry rejects a particular answer at this cursor. Let the new
        // stroke decide between alternatives. Never learn from this move.
        fun rejected(word: String) = erased.any { it.equals(word, ignoreCase = true) }
        if (!rejected(ranked.first())) return ranked
        val alternative = visible.take(4).firstOrNull {
            !rejected(it.word) && best.ranking - it.ranking in 0f..3f
        } ?: return ranked
        return (listOf(alternative.word) + ranked).distinct().take(4)
    }

    private fun preferSwipe(
        context: Context?, visible: List<SwipeCandidate>, words: List<String>,
    ): List<String> {
        if (context == null || words.size < 2) return words
        val exact = rows[context].orEmpty()
        val available = choices(context)
        if (available.isEmpty()) return words
        val best = visible.first()
        val winner = id(best.word)
        fun match(choice: Choice): SwipeCandidate? {
            val spelling = choice.spelling.replace('’', '\'')
            return visible.firstOrNull { it.word.equals(spelling, ignoreCase = true) }
        }
        // Only a phrase of two or more words can rescue a correction when
        // a slightly different stroke produces a different mistake.
        // Choosing a spelling fix confirms the successor. Its rejected
        // typo carries no information about a different gesture.
        val corrected = exact.firstOrNull { it.correction?.rejected == winner && match(it) != null }
            ?: exact.firstOrNull { context.prior != 0L && it.correction != null && match(it) != null }
        val preferred = corrected ?: available.firstOrNull { it.id != winner && match(it) != null } ?: return words
        val correction = corrected?.correction
        val candidate = match(preferred) ?: return words
        if (candidate == best) return words
        val difference = best.ranking - candidate.ranking
        if (!difference.isFinite() || difference < 0f) return words
        // A tie-break from generic phrase counts or the lift position
        // should not increase the hurdle for an individual correction.
        val gap = if (correction != null) {
            minOf(difference, (best.score - candidate.score).coerceAtLeast(0f))
        } else difference
        val specific = context.last != 0L && exact.any { it === preferred }
        val repeated = specific && preferred.uses >= 2
        val selections = preferred.selections + (preferred.typo?.count ?: 0)
        val picked = specific && context.prior != 0L && selections > 0
        if (candidate.word !in words && correction == null && !repeated && !picked) return words
        // Measured in final-score units for the pinned English model.
        // Repeated choices while tapping can break a close tie in the
        // same phrase. Only an actual correction can carry more weight.
        val motion = candidate.ctcScore - best.ctcScore
        val agrees = motion.isFinite() && motion > 0f
        val language = best.languagePenalty(candidate)
        val promote = when {
            correction != null -> gap <= correction.budget(context, winner, best, candidate)
            exact.any { it.id == winner && it.score >= preferred.score } -> false
            // Two deliberate picks are specific evidence about what
            // follows this phrase. For a near-identical motion, allow
            // them to offset at most the active model's LM contribution.
            picked && selections >= 2 && motion.isFinite() && motion >= -1f -> {
                val offset = minOf(5.5f, language)
                gap <= maxOf(if (agrees) 2.5f else 1.25f, 1.25f + offset)
            }
            repeated && preferred.correction == null && preferred.score >= 4 ->
                gap <= if (context.prior != 0L) 1.25f else .5f
            picked && agrees -> gap <= .75f
            else -> false
        }
        val head = if (promote) listOf(candidate.word, best.word) else listOf(best.word, candidate.word)
        return (head + words).distinct().take(4)
    }

    private fun SwipeCandidate.languagePenalty(other: SwipeCandidate): Float {
        if (!lmWeight.isFinite() || lmWeight <= 0f || other.lmWeight != lmWeight) return 0f
        val difference = lmWeight * (lmScore - other.lmScore)
        return if (difference.isFinite()) maxOf(0f, difference) else 0f
    }

    private fun Correction.budget(
        context: Context, winner: Long, best: SwipeCandidate, candidate: SwipeCandidate,
    ): Float {
        val base = limit(context, winner)
        val languageGap = best.lmScore - candidate.lmScore
        val motionGap = best.ctcScore - candidate.ctcScore
        if (!languageGap.isFinite() || !motionGap.isFinite() || context.last == 0L) return base
        if (context.prior == 0L) {
            // A single preceding word is a weak clue. Only discount
            // the actual language penalty for a repeated, measured pair.
            if (rejected != winner || count < 2 || allowance == 0 || motionGap > 2 * base) return base
            return minOf(10f, base + minOf(1.25f, best.languagePenalty(candidate)))
        }
        // An uncommon name can fit the gesture yet lose heavily on
        // general language statistics. Discount only that disagreement
        // for the same mistake. For a different one, require the raw
        // motion to favour the correction and keep the tie close.
        if (rejected != winner) return if (motionGap < 0f) maxOf(base, 2.5f) else base
        val extra = when {
            motionGap <= 2f && languageGap > 0f -> minOf(.5f * languageGap, 4f)
            languageGap < 0f && allowance >= base -> 1.5f
            context.earlier != 0L && count >= 2 && allowance >= base -> 1f
            else -> 0f
        }
        return minOf(MAX_ALLOWANCE.toFloat(), base + extra)
    }

    /** A repeated manual replacement may choose between existing
     * spelling candidates. It cannot create an automatic fix. */
    internal fun correction(context: Context?, typed: String, candidates: List<String>): String? {
        if (context == null || context.last == 0L || candidates.isEmpty()) return null
        val rejected = id(typed)
        val previous = rows[context]?.firstOrNull {
            val change = it.typo
            change != null && change.rejected == rejected && change.count >= 2
        } ?: return null
        return candidates.firstOrNull { it.equals(previous.spelling, ignoreCase = true) }
    }

    fun snapshot() = Snapshot(salt, hidden.toSet(), evidence.toMap(), rows.toMap())

    class Snapshot internal constructor(
        private val salt: ByteArray, private val hidden: Set<Long>,
        private val evidence: Map<Long, Evidence>, private val rows: Map<Context, List<Choice>>,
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
                for ((key, value) in evidence) {
                    output.writeLong(key)
                    output.writeLong(value.first)
                    output.writeByte(value.count)
                    output.writeBoolean(value.varied)
                    output.writeBoolean(value.deliberate)
                    output.writeInt(value.capitals)
                }
                output.writeShort(rows.size)
                for ((context, row) in rows) {
                    output.writeLong(context.last)
                    output.writeLong(context.prior)
                    output.writeLong(context.earlier)
                    output.writeByte(row.size)
                    for (choice in row) {
                        output.writeByte(choice.score)
                        output.writeUTF(choice.spelling)
                        if (choice.spelling.isEmpty()) output.writeLong(choice.id)
                        output.writeByte(choice.uses)
                        output.writeByte(choice.selections)
                        output.writeByte(choice.correction?.count ?: 0)
                        choice.correction?.let {
                            output.writeLong(it.rejected)
                            output.writeByte(it.allowance)
                        }
                        output.writeByte(choice.typo?.count ?: 0)
                        choice.typo?.let { output.writeLong(it.rejected) }
                    }
                }
            }
            return Base64.getEncoder().encodeToString(buffer.toByteArray())
        }
    }

    private fun read(input: DataInputStream) {
        val version = input.readUnsignedByte()
        require(version in 1..VERSION)
        input.readFully(salt)
        repeat(input.readInt().also { require(it in 0..input.available() / 8) }) { hidden.add(input.readLong()) }
        repeat(input.readUnsignedShort().also { require(it <= MAX_EVIDENCE) }) {
            val key = input.readLong()
            if (version == 1) {
                require(input.readUnsignedByte() in 1..2)
            } else {
                val item = Evidence(input.readLong(), input.readUnsignedByte(), input.readBoolean(),
                    input.readBoolean(), input.readInt())
                require(item.count in 1..3)
                if (key !in hidden && item.first !in hidden) evidence[key] = item
            }
        }
        repeat(input.readUnsignedShort().also { require(it <= MAX_CONTEXTS) }) {
            val context = Context(input.readLong(), input.readLong(), if (version >= 3) input.readLong() else 0L)
            require(context.earlier == 0L || context.prior != 0L)
            val count = input.readUnsignedByte()
            require(count in 1..MAX_CHOICES)
            val row = List(count) {
                val score = input.readUnsignedByte()
                val word = input.readUTF()
                require(score > 0 && (Vocabulary.valid(word) || (score == 1 && word.isEmpty())))
                val key = if (word.isEmpty()) input.readLong() else id(word)
                // Version 1 counted guesses and could contain unverified spellings.
                // Keep at most an anonymous first use until the user confirms it.
                if (version == 1) return@List Choice(key, "", 1, 0)
                val uses = input.readUnsignedByte().also { require(it <= 2) }
                val selections = if (version >= 3) input.readUnsignedByte().also { require(it <= uses) } else 0
                val corrections = input.readUnsignedByte().also { require(it <= 3) }
                val correction = if (corrections == 0) null else {
                    val rejected = input.readLong()
                    val allowance = input.readUnsignedByte()
                    require(rejected != key && uses > 0 && allowance <= MAX_ALLOWANCE)
                    Correction(rejected, corrections, allowance)
                }
                val typoCount = if (version >= 3) input.readUnsignedByte() else 0
                val typo = if (typoCount == 0) null else {
                    val rejected = input.readLong()
                    require(typoCount <= 2 && rejected != key && uses > 0)
                    Typo(rejected, typoCount)
                }
                Choice(key, word, score, uses, correction, selections, typo)
            }.filterNot { it.id in hidden || it.correction?.rejected in hidden || it.typo?.rejected in hidden }
            if (row.isNotEmpty() && !hiddenContext(context)) rows[context] = row
        }
        require(input.available() == 0)
    }

    companion object {
        private const val VERSION = 3
        private const val DECAY_AT = 32
        private const val MAX_ALLOWANCE = 18
        private const val MAX_EVIDENCE = 256
        private const val MAX_CONTEXTS = 1024
        private const val MAX_CHOICES = 8
        private fun normal(word: String) = word.lowercase().replace('’', '\'')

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
