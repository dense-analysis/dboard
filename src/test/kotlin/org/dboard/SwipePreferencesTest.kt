// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.SwipeCandidate
import org.dboard.language.WordPreferences
import org.dboard.language.WordPreferences.Signal
import org.junit.Assert.*
import org.junit.Test

class SwipePreferencesTest {
    private val memory = WordPreferences()
    private fun ranked(before: String, vararg scores: Pair<String, Float>) =
        memory.rankSwipe(memory.context(before), scores.map { SwipeCandidate(it.first, it.second) })

    @Test fun usageAloneNeverChangesTheAutomaticWinner() {
        repeat(256) { memory.record(memory.context(""), "the", Signal.TYPED) }
        assertEquals("he", ranked("", "he" to 1f, "the" to .99f).first())
        assertEquals("he", ranked("Finished. ", "he" to 1f, "the" to .99f).first())
        memory.record(memory.context(""), "the", Signal.CORRECTED, "he")
        assertEquals("the", ranked("", "he" to 1f, "the" to .99f).first())
        assertEquals("she", ranked("", "she" to 1f, "the" to .99f).first())
        assertEquals("he", ranked("", "he" to 11f, "the" to .99f).first())
    }

    @Test fun strongGesturesBeatOneCorrectionEvenWithTwoPreviousWords() {
        val prior = memory.context("fix this")
        memory.record(prior, "code", Signal.CORRECTED, "come")
        val words = arrayOf("come" to 18f, "core" to 17f, "cone" to 16f, "code" to 15f)
        assertEquals(listOf("code", "come", "core", "cone"), ranked("fix this", *words))
        assertEquals("come", ranked("read this", *words).first())
        assertEquals("come", ranked("this", *words).first())
        assertEquals("come", ranked("", *words).first())
        assertEquals(listOf("come", "code", "core"), ranked("fix this", "come" to 20f, "core" to 19f, "code" to 15f))
        assertEquals(listOf("come", "core"), ranked("fix this", "come" to 1f, "core" to .9f))
        assertEquals("come", ranked("fix this", "come" to Float.NaN, "code" to 1f).first())
        assertEquals("come", ranked("fix this", "come" to 3f, "code" to Float.NEGATIVE_INFINITY).first())
    }

    @Test fun repeatedCompletionsBreakTiesOnlyWithinTheSamePhrase() {
        val where = memory.context("build the")!!
        val offered = listOf("app", "list", "main", "branch", "package")
        val near = arrayOf("passage" to 8f, "package" to 7f)
        memory.record(where, "package", Signal.CHOSEN)
        assertEquals("passage", ranked("build the", *near).first())
        assertEquals("package", memory.rank(where, offered)[2])
        memory.record(where, "package", Signal.CHOSEN)
        assertEquals("package", memory.rank(where, offered).first())
        assertEquals("package", memory.rank(where, listOf("part", "paper"), "pa").first())
        assertEquals("package", ranked("build the", *near).first())
        assertEquals("passage", ranked("read the", *near).first())
        assertEquals("passage", ranked("the", *near).first())
        assertEquals("passage", ranked("build the", "passage" to 9f, "package" to 7f).first())
        memory.record(where, "passage", Signal.CHOSEN)
        memory.record(where, "passage", Signal.CHOSEN)
        assertEquals("passage", ranked("build the", *near).first())
    }

    @Test fun aMissingOldCorrectionDoesNotPreventASecondOneMatching() {
        val here = memory.context("for my")
        repeat(2) { memory.record(here, "car", Signal.CORRECTED, "cab") }
        memory.record(here, "daughter", Signal.CORRECTED, "doctor")
        assertEquals("daughter", ranked("for my", "doctor" to 5f, "daughter" to 4f).first())
        assertEquals("car", ranked("for my", "cab" to 5f, "car" to 4f).first())
        assertNull(memory.swipeHint(memory.context("")!!))
    }

    @Test fun erasureCanVetoAPersonalPromotionButNeverCreatesOne() {
        val here = memory.context("meet my")!!
        val candidates = listOf(SwipeCandidate("cat", 2f), SwipeCandidate("car", 1f))
        memory.record(here, "car", Signal.CORRECTED, "cat")
        assertEquals("car", memory.rankSwipe(here, candidates).first())
        val saved = memory.snapshot().encode()
        assertEquals("cat", memory.rankSwipe(here, candidates, listOf("Car")).first())
        assertEquals(saved, memory.snapshot().encode())
        assertEquals("car", memory.rankSwipe(here, candidates).first())
    }

    @Test fun repeatedSelectionsRespectTheStrengthOfTheRejectedGesture() {
        val where = memory.context("please send")
        fun select(gap: Float) = memory.record(where, "logs", Signal.CORRECTED, "legs", gap = gap)
        select(6.6f)
        assertEquals("legs", ranked("please send", "legs" to 7f, "logs" to .4f).first())
        select(6.2f)
        val restored = WordPreferences.load(memory.snapshot().encode())
        fun winner(gap: Float) = restored.rankSwipe(restored.context("please send"),
            listOf(SwipeCandidate("legs", gap), SwipeCandidate("logs", 0f))).first()
        assertEquals("logs", winner(7.7f))
        assertEquals("legs", winner(8.1f))
        // A history of near ties cannot overrule an unambiguous new swipe.
        repeat(12) { select(.1f) }
        assertEquals("legs", ranked("please send", "legs" to 7f, "logs" to .4f).first())
        repeat(12) { select(32f) }
        assertEquals("legs", ranked("please send", "legs" to 20f, "logs" to 1f).first())
    }

    @Test fun aNewMistakeInTheSamePhraseNeedsACloserMatch() {
        memory.record(memory.context("please open"), "browser", Signal.CORRECTED, "browse", gap = 1.2f)
        assertEquals("browser", ranked("please open", "browsers" to 2.2f, "browser" to 1f).first())
        assertEquals("browsers", ranked("please open", "browsers" to 2.3f, "browser" to 1f).first())
        assertEquals("browsers", ranked("now open", "browsers" to 1.1f, "browser" to 1f).first())
    }

    @Test fun aSpecificCorrectionCanOvercomeAnUnlikelyNameWhenTheMotionFits() {
        val where = memory.context("please ask")
        memory.record(where, "Elise", Signal.CORRECTED, "else")
        val name = SwipeCandidate("Elise", 1f, -2f, -10f)
        val best = SwipeCandidate("else", 7f, -1f, -3f)
        fun pick(other: SwipeCandidate, candidate: SwipeCandidate = name) =
            memory.rankSwipe(where, listOf(other, candidate)).first()
        assertEquals("Elise", pick(best))
        assertEquals("else", pick(best, name.copy(ctcScore = -9f)))
        assertEquals("else", pick(best, name.copy(lmScore = -3f)))
        assertEquals("else", pick(best, name.copy(lmScore = Float.NaN)))
        assertEquals("else", pick(best, name.copy(ctcScore = Float.NEGATIVE_INFINITY)))
        assertEquals("else", pick(best, name.copy(ranking = Float.POSITIVE_INFINITY)))
        assertEquals("ease", pick(best.copy(word = "ease")))
        assertEquals("else", memory.rankSwipe(memory.context("now ask"), listOf(best, name)).first())
        assertEquals("Elise", pick(best, name.copy(score = 3.5f, ranking = 2f, lmScore = -3f)))
    }

    @Test fun aChangedMistakeNeedsMatchingMotionAndAFullPhrase() {
        val here = memory.context("the new")
        memory.record(here, "plan", Signal.CORRECTED, "play")
        val result = listOf(SwipeCandidate("plant", 5f, -5f, -3f), SwipeCandidate("plan", 3f, -2f, -2f))
        assertEquals("plan", memory.rankSwipe(here, result).first())
        assertEquals("plant", memory.rankSwipe(memory.context("a new"), result).first())
        assertEquals("plant", memory.rankSwipe(here, listOf(result.first(),
            result.last().copy(ctcScore = -6f))).first())
        assertEquals("plant", memory.rankSwipe(here, listOf(result.first(),
            SwipeCandidate("plan", 1f, -2f, -2f))).first())
    }

    @Test fun repeatedChoicesCanRescueADeeperResultDespiteDifferentEarlierMistakes() {
        val prior = memory.context("send the")!!
        val results = listOf("within", "Gothic", "nothing", "tithing", "GitHub").mapIndexed { i, word ->
            SwipeCandidate(word, 7f - 1.5f * i)
        }
        assertNull(memory.swipeHint(prior))
        memory.record(prior, "GitHub", Signal.CORRECTED, "within")
        assertEquals("GitHub", memory.swipeHint(prior))
        assertEquals(listOf("within", "GitHub", "Gothic", "nothing"), memory.rankSwipe(prior, results))
        memory.record(prior, "GitHub", Signal.CORRECTED, "Gothic")
        val restored = WordPreferences.load(memory.snapshot().encode())
        assertEquals("GitHub", restored.rankSwipe(restored.context("send the"), results).first())
        assertEquals("within", restored.rankSwipe(restored.context("from the"), results).first())
        restored.hide("GitHub")
        assertEquals("within", restored.rankSwipe(prior, results).first())
        assertFalse("GitHub" in restored.rankSwipe(prior, results))
        restored.allow("GitHub")
        assertEquals("within", restored.rankSwipe(prior, results).first())
    }

    @Test fun choosingTheOriginalCancelsAPromotionWithoutMakingTheOppositeRule() {
        val prior = memory.context("my")
        repeat(3) { memory.record(prior, "car", Signal.CORRECTED, "cat") }
        assertEquals("car", ranked("my", "cat" to 2f, "car" to 1.9f).first())
        memory.record(prior, "cat", Signal.CORRECTED, "car", "cat")
        assertEquals("cat", ranked("my", "cat" to 2f, "car" to 1.9f).first())
        assertEquals("car", ranked("my", "car" to 2f, "cat" to 1.9f).first())
    }
}
