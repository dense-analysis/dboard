// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.keyboard.SwipeTrail
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class SwipeTrailTest {
    private fun line() = SwipeTrail().apply {
        for (i in 0..5) add(i * 60f, 5f, i * 60L)
    }

    @Test fun tailClipsBetweenTouchSamplesAndTapersAlongThePath() {
        val trail = line()
        assertTrue(trail.frame(300L, 5f, true))
        assertEquals(5, trail.size)
        assertEquals(70f, trail.x[0], .001f)
        assertEquals(300f, trail.x[4], .001f)
        assertEquals(0f, trail.dy[0], .001f)
        assertEquals(5f, trail.dy[4], .001f)
        for (i in 1 until trail.size) {
            assertEquals(0f, trail.dx[i], .001f)
            assertTrue(trail.dy[i] > trail.dy[i - 1])
        }
        assertTrue(trail.frame(307L, 5f, true))
        assertEquals(77f, trail.x[0], .001f)
        assertFalse(trail.frame(540L, 5f, true))
        assertEquals(1, trail.size)
        assertEquals(300f, trail.x[0], .001f)
    }

    @Test fun releaseIsIndependentOfTheDisplayFrameRate() {
        val once = line()
        val frequent = line()
        once.release(300)
        frequent.release(300)
        for (now in 300L..374L step 8) assertTrue(frequent.frame(now, 5f, true))
        for (trail in listOf(once, frequent)) {
            assertTrue(trail.frame(375, 5f, true))
            assertEquals(185f, trail.x[0], .001f)
            assertEquals(.75f, trail.opacity, .001f)
            assertTrue(trail.radius in 4f..4.9f)
            assertTrue(trail.frame(449, 5f, true))
            assertFalse(trail.frame(450, 5f, true))
            assertEquals(0, trail.size)
            assertFalse(trail.released)
        }
    }

    @Test fun staticFeedbackAndCancellationDoNotScheduleExtraFrames() {
        val trail = line()
        assertFalse(trail.frame(1000, 3f, false))
        assertEquals(5, trail.size)
        trail.release(1000)
        assertFalse(trail.frame(1001, 3f, false))
        assertEquals(0, trail.size)
        trail.add(3f, 4f, 2000)
        trail.clear()
        assertFalse(trail.frame(2001, 3f, true))
        assertEquals(0, trail.size)
    }

    @Test fun ringOverwritesOldSamplesAndHandlesReversalsAndBatches() {
        val trail = SwipeTrail()
        repeat(900) { i -> trail.add(i.toFloat(), 0f, i.toLong()) }
        trail.add(Float.NaN, 0f, 900)
        trail.add(0f, 0f, 100)
        trail.add(899f, 0f, 900)
        trail.add(901f, 0f, 901)
        trail.add(900f, 0f, 901)
        trail.add(899f, 0f, 902)
        assertTrue(trail.frame(902, 4f, true))
        assertEquals(128, trail.size)
        assertEquals(900f, trail.x[126], 0f)
        assertEquals(899f, trail.x[127], 0f)
        for (i in 0 until trail.size) assertTrue(hypot(trail.dx[i], trail.dy[i]) in 0f..4.001f)
    }
}
