// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import org.futo.ml.inference.SwipeDecoder
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

internal class Swipe(folder: File) : AutoCloseable {
    private val decoder = SwipeDecoder(
        encoderPath = folder.resolve("honorable_sturgeon/model_fp32.pte").path,
        decoderPath = folder.resolve("magic_macaw/model_fp32.pte").path,
        lmModelPath = folder.resolve("chosen_planarian/context_lm.pte").path,
        lmVocabPath = folder.resolve("chosen_planarian/vocab.txt").path,
        scoringPath = folder.resolve("scoring.json").path,
        beamWidth = 100,
    )
    private var bound = longArrayOf()

    init {
        if (!decoder.hasDecoder() || !decoder.hasLm()) {
            decoder.close()
            error("Incomplete swipe model")
        }
    }

    fun recognize(
        lexicon: Lexicon, personal: Boolean, path: Gesture, history: List<String>, hint: String? = null,
    ): List<SwipeCandidate> {
        val gesture = (if (personal) lexicon.swipeAim.adjust(path) else path).forRecognition()
        val preferred = hint?.takeIf { personal && history.isNotEmpty() }
        return withHistory(history) {
            // FUTO's final score already incorporates the context model.
            val results = lexicon.withTries(personal, preferred) { tries ->
                if (!tries.contentEquals(bound)) {
                    check(decoder.setMode(letters, cx, cy, tries))
                    bound = tries
                }
                decoder.recognize(gesture.x, gesture.y, gesture.time, topK = if (preferred != null) 32 else SHORTLIST)
            }
            // The native decoder switches scoring profiles inside
            // recognize(). Read the active coefficient after that switch.
            val alpha = if (history.isEmpty()) 0f else decoder.scoring.alpha
            val candidates = results.distinctBy { it.word }.map {
                SwipeCandidate(it.word, it.score, it.ctcScore, it.lmScore, lmWeight = alpha)
            }
            // A fifth option can be a better correction even when the
            // first result is clear. FUTO scores the wider list in the
            // same pass. Leave deeper hints for explicit personal ranking.
            val head = candidates.take(SHORTLIST)
            val closeFirst = head.size > 1 && head[0].score - head[1].score <= MAX_CHANGE
            val closeFourth = head.size > 4 && head[3].score - head[4].score <= MAX_CHANGE
            if (!closeFirst && !closeFourth) candidates else {
                val priors = lexicon.swipePriors(history, head)
                refine(head, gesture, priors, history.isNotEmpty()) + candidates.drop(SHORTLIST)
            }
        }
    }

    fun predict(history: List<String>): NextWords = withHistory(history) {
        // The model has already scored its vocabulary. Keep a wider
        // shortlist for prefixes without running it again per letter.
        val results = decoder.predictNext(128)
        val count = minOf(12, results.size)
        NextWords(Array(count) { results[it].word }, FloatArray(count) { results[it].score },
            Array(results.size) { results[it].word })
    }

    private inline fun <T> withHistory(history: List<String>, query: () -> T): T {
        return try {
            decoder.setContext(history)
            query()
        } finally {
            decoder.clearContext()
        }
    }

    override fun close() = decoder.close()

    companion object {
        private const val SHORTLIST = 8
        private const val MAX_CHANGE = 2f
        private const val letters = "abcdefghijklmnopqrstuvwxyz"
        private val cx = FloatArray(26)
        private val cy = FloatArray(26)
        init {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { index, row ->
                row.forEachIndexed { i, c ->
                    cx[c - 'a'] = (i + (10 - row.length) * .5f + .5f) / 10
                    cy[c - 'a'] = listOf(.167f, .5f, .833f)[index]
                }
            }
        }

        internal fun verticalError(word: String, down: Float, lift: Float): Float? {
            fun error(letter: Char, position: Float): Float? {
                val index = letter.lowercaseChar() - 'a'
                if (index !in cy.indices || !position.isFinite()) return null
                return ((position - cy[index]) * 3).coerceIn(-.6f, .6f)
            }
            if (word.isEmpty()) return null
            val first = error(word.first(), down) ?: return null
            val last = error(word.last(), lift) ?: return null
            return (first + last) * .5f
        }

        // FUTO has already scored the path and its neural context. Use
        // independent counts and distances in key pitches. Cap the
        // relative shift, even for an outlier lift.
        internal fun refine(
            head: List<SwipeCandidate>, path: Gesture, priors: FloatArray, hasHistory: Boolean,
        ): List<SwipeCandidate> {
            if (head.size < 2) return head
            require(priors.size == head.size)
            fun length(x: Float, y: Float) = hypot(x * 10, y * 3)
            fun distance(letter: Char?, point: Int): Float {
                val key = letter?.lowercaseChar() ?: return 1f
                if (key !in 'a'..'z') return 1f
                val i = key - 'a'
                return length(path.x[point] - cx[i], path.y[point] - cy[i]).coerceAtMost(1.75f)
            }
            // The contextual and standalone decoders have different
            // length priors. Only the contextual one benefits from
            // comparing total travel to the key-to-key route.
            var travelled = 0f
            if (hasHistory) for (i in 1..path.x.lastIndex) {
                travelled += length(path.x[i] - path.x[i - 1], path.y[i] - path.y[i - 1])
            }
            fun evidence(index: Int): Float {
                val word = head[index].word
                val miss = distance(word.firstOrNull(), 0) + distance(word.lastOrNull(), path.x.lastIndex)
                if (!hasHistory) return priors[index] - .5f * miss
                var route = 0f
                var previous = -1
                for (c in word) {
                    val key = c.lowercaseChar() - 'a'
                    if (key !in cx.indices) continue
                    if (previous >= 0) route += length(cx[key] - cx[previous], cy[key] - cy[previous])
                    previous = key
                }
                return priors[index] - miss - .2f * abs(travelled - route).coerceAtMost(6f)
            }
            val best = head.first()
            val base = evidence(0)
            val ranked = head.mapIndexed { i, candidate ->
                if (i == 0) candidate else {
                    // Both model components agree. Require a clearer
                    // spatial or count advantage to reverse that order.
                    val margin = if (hasHistory && best.ctcScore > candidate.ctcScore &&
                        best.lmScore > candidate.lmScore) .25f else 0f
                    val boost = (evidence(i) - base - margin).coerceIn(-MAX_CHANGE, MAX_CHANGE)
                    if (boost.isFinite()) candidate.copy(ranking = candidate.score + boost) else candidate
                }
            }.sortedByDescending { it.ranking }
            // Do not make a generic adjustment impossible to reverse
            // from the visible strip, even in a dense cluster of ties.
            if (ranked.indexOf(best) < 4) return ranked
            return ranked.take(3) + best + ranked.drop(3).filterNot { it === best }
        }
    }
}
