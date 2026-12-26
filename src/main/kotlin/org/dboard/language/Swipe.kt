// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import org.futo.ml.inference.SwipeDecoder
import java.io.File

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
        val gesture = path.forRecognition()
        val preferred = hint?.takeIf { personal && history.isNotEmpty() }
        return withHistory(history) {
            // FUTO's final score already incorporates the context model.
            val results = lexicon.withTries(personal, preferred) { tries ->
                if (!tries.contentEquals(bound)) {
                    check(decoder.setMode(letters, cx, cy, tries))
                    bound = tries
                }
                decoder.recognize(gesture.x, gesture.y, gesture.time, topK = if (preferred != null) 32 else 4)
            }
            // FUTO retains the best raw gesture match in its last slot after
            // language reranking. Preserve the four-word slate when asking
            // for more candidates for a known correction.
            val raw = results.maxByOrNull { it.ctcScore }
            val ordered = if (preferred != null && raw != null && raw !in results.take(4)) {
                results.take(3) + raw + results.drop(3)
            } else results
            ordered.distinctBy { it.word }.map { SwipeCandidate(it.word, it.score) }
        }
    }

    fun predict(history: List<String>): Array<String> = withHistory(history) {
        decoder.predictNext(12).map { it.word }.toTypedArray()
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
    }
}
