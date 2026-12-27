// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Gesture
import org.dboard.language.Swipe
import org.dboard.language.SwipeAim
import org.dboard.language.SwipeCandidate
import org.dboard.language.SwipeShape
import org.dboard.language.Trace
import org.junit.Assert.*
import org.junit.Test

class GestureTest {
    @Test fun onlyAClearVerticalTrendAdjustsTheRecognitionCopy() {
        val path = Gesture(floatArrayOf(.4f, .45f), floatArrayOf(.8f, .2f), floatArrayOf(0f, 180f))
        val aim = SwipeAim()
        repeat(10) {
            aim.add(Float.NaN)
            aim.add(.7f)
            aim.add(-.9f)
        }
        repeat(2) { aim.add(.6f) }
        assertSame(path, aim.adjust(path))
        aim.add(-.6f)
        assertSame(path, aim.adjust(path))
        aim.clear()
        repeat(32) { aim.add(.02f) }
        assertSame(path, aim.adjust(path))
        repeat(64) { aim.add(.6f) }
        val adjusted = aim.adjust(path)
        assertSame(path.x, adjusted.x)
        assertSame(path.time, adjusted.time)
        assertArrayEquals(floatArrayOf(.8f, .2f), path.y, 0f)
        assertArrayEquals(floatArrayOf(.8f - .16f / 3, .2f - .16f / 3), adjusted.y, 1e-6f)
        repeat(64) { aim.add(-.6f) }
        assertTrue(aim.adjust(path).y.first() > .8f)
        aim.clear()
        assertSame(path, aim.adjust(path))
    }

    @Test fun swipeHeightAveragesOnlyRecognisedLetterEndpointsInRowUnits() {
        assertEquals(.15f, Swipe.verticalError("Cat", .933f, .167f)!!, 1e-5f)
        assertEquals(-.6f, Swipe.verticalError("DOG", .03f, .04f)!!, 1e-5f)
        assertEquals(0f, Swipe.verticalError("it's", .267f, .4f)!!, 1e-5f)
        assertNull(Swipe.verticalError("3d", .3f, .1f))
        assertNull(Swipe.verticalError("hi!", .3f, .1f))
        assertNull(Swipe.verticalError("", .3f, .1f))
        assertNull(Swipe.verticalError("cat", Float.NaN, .4f))
    }

    @Test fun aCrowdedTieKeepsTheOriginalFirstResultOneTapAway() {
        val path = Gesture(floatArrayOf(.4f, .45f), floatArrayOf(.833f, .167f), floatArrayOf(0f, 180f))
        val first = SwipeCandidate("car", 5f)
        val head = listOf(first) + listOf("cat", "cot", "cut", "cast", "cart").mapIndexed { i, word ->
            SwipeCandidate(word, 4.9f - .1f * i)
        }
        val ranked = Swipe.refine(head, path, floatArrayOf(0f, 1f, 1f, 1f, 1f, 2f), false)
        assertEquals("cart", ranked.first().word)
        assertEquals(first, ranked[3])
        assertEquals(head.map { it.word }.sorted(), ranked.map { it.word }.sorted())
    }

    @Test fun aTurnCanSeparateIdenticalEndpointsEvenAtSentenceStart() {
        val path = Gesture(floatArrayOf(.4f, .1f, .45f), floatArrayOf(.833f, .5f, .167f),
            floatArrayOf(0f, 150f, 300f))
        val first = SwipeCandidate("cut", 2f, -1f, -1f)
        val other = SwipeCandidate("cat", 1.8f, -2f, -.5f)
        fun winner(word: SwipeCandidate, history: Boolean) =
            Swipe.refine(listOf(first, word), path, FloatArray(2), history).first().word
        assertEquals("cat", winner(other, true))
        assertEquals("cat", winner(other, false))
        assertEquals("cut", winner(other.copy(score = -.1f, ranking = -.1f), true))
        assertTrue(Swipe.refine(emptyList(), path, FloatArray(0), true).isEmpty())
    }

    @Test fun agreementBetweenTheTwoModelScoresStillProtectsANarrowLead() {
        val path = Gesture(floatArrayOf(.45f, .85f), floatArrayOf(.167f, .167f), floatArrayOf(0f, 100f))
        val first = SwipeCandidate("to", 2f, -1f, -1f)
        fun winner(lm: Float): String {
            val other = SwipeCandidate("too", 1.8f, -2f, lm)
            return Swipe.refine(listOf(first, other), path, floatArrayOf(0f, .4f), true).first().word
        }
        assertEquals("too", winner(-.5f))
        assertEquals("to", winner(-2f))
    }

    @Test fun curveComparisonIgnoresTranslationSpeedAndRepeatedSamples() {
        val cx = floatArrayOf(.1f, .3f, .7f)
        val cy = FloatArray(3) { .5f }
        val path = Gesture(floatArrayOf(.2f, .2f, .24f, .4f), FloatArray(4) { .6f },
            floatArrayOf(0f, 100f, 200f, 210f))
        val shape = SwipeShape(path, 6)
        fun score(word: String, history: Boolean = false) = shape.score(word, cx, cy, history)
        assertEquals(1f, score("ab"), 1e-4f)
        assertEquals(1f, score("Aa'b-b", true), 1e-4f)
        assertTrue(score("ba") < score("ab"))
        assertEquals(.8f, score("ac") - score("ac", true), 1e-4f)
        assertTrue(score("aa").isFinite())
        assertEquals(0f, score("---"), 0f)
        assertEquals(1f, score("ab"), 1e-4f)
    }

    @Test fun nearbyEndpointsAndCountsBreakTiesButPreserveRawScoresAndStrongWinners() {
        val path = Gesture(floatArrayOf(.4f, .45f), floatArrayOf(.833f, .167f), floatArrayOf(0f, 180f))
        val words = listOf(SwipeCandidate("car", 5f), SwipeCandidate("cat", 4.5f, -2f, 1f))
        val ranked = Swipe.refine(words, path, floatArrayOf(0f, 0f), true)
        assertEquals("cat", ranked.first().word)
        assertEquals(4.5f, ranked.first().score)
        assertEquals(-2f, ranked.first().ctcScore)
        assertEquals(1f, ranked.first().lmScore)
        assertEquals("car", Swipe.refine(words, path, floatArrayOf(1.4f, 0f), true).first().word)
        val clear = listOf(SwipeCandidate("car", 7f), words.last())
        assertEquals("car", Swipe.refine(clear, path, floatArrayOf(0f, 20f), true).first().word)
    }

    @Test fun recognitionPreservesCornersAndSparsePaths() {
        val turn = Gesture(FloatArray(18) { minOf(it, 8) / 10f },
            FloatArray(18) { maxOf(it - 8, 0) / 10f }, FloatArray(18) { 16f * it })
        assertSame(turn, turn.forRecognition())
        val sparse = Gesture(FloatArray(10) { (it % 2) * .4f }, FloatArray(10), FloatArray(10) { it * 28f })
        assertSame(sparse, sparse.forRecognition())
        val short = Gesture(sparse.x.copyOf(7), FloatArray(7), FloatArray(7) { it * 8f })
        assertSame(short, short.forRecognition())
    }

    @Test fun sustainedJitterIsReducedWithoutMovingEndpointsOrChangingTime() {
        val path = Gesture(FloatArray(12) { it * .06f + .1f }, FloatArray(12) {
            if (it % 2 == 0) .45f else .55f
        }, FloatArray(12) { it * 15f })
        val original = path.y.copyOf()
        val filtered = path.forRecognition()
        assertNotSame(path, filtered)
        assertArrayEquals(original, path.y, 0f)
        assertSame(path.time, filtered.time)
        assertArrayEquals(path.x, filtered.x, .00001f)
        assertEquals(path.y.first(), filtered.y.first())
        assertEquals(path.y.last(), filtered.y.last())
        for (i in 1 until path.y.lastIndex) assertEquals(.5f, filtered.y[i], .004f)
    }

    @Test fun resolutionRowOffsetAndRateIndependence() {
        for (width in listOf(320f, 720f, 1440f, 2100f)) {
            for (row in listOf(40f, 132f, 168f)) {
                for (steps in listOf(3, 12, 60, 126, 1500)) {
                    val top = row + 88f
                    val trace = Trace(width, top, row)
                    repeat(steps + 1) { i ->
                        val progress = i.toFloat() / steps
                        trace.add(width * (.05f + progress * .75f), top + row * (.5f + 2f * progress),
                            200_000L + 600L * i / steps)
                    }
                    val path = trace.finish()!!
                    assertEquals(.05f, path.x.first(), .001f)
                    assertEquals(.8f, path.x.last(), .001f)
                    assertEquals(.167f, path.y.first(), .001f)
                    assertEquals(.833f, path.y.last(), .001f)
                    assertEquals(600f, path.time.last())
                    assertTrue(path.x.size in 2..512)
                    assertTrue((1 until path.time.size).all { path.time[it] >= path.time[it-1] })
                }
            }
        }
    }

    @Test fun maximumDisplacementAndCancel() {
        val trace = Trace(1000f, 0f, 100f)
        trace.add(100f, 50f, 0L)
        trace.add(142f, 90f, 50L)
        assertFalse(trace.swipe)
        assertNull(trace.finish())
        trace.add(166f, 50f, 80L)
        trace.add(100f, 50f, 100L)
        assertTrue(trace.swipe)
        assertNotNull(trace.finish())
        trace.clear()
        assertNull(trace.finish())
    }
}
