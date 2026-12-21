// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.language.Trace
import org.junit.Assert.*
import org.junit.Test

class GestureTest {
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
