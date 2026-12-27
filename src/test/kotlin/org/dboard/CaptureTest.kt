// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.voice.AudioStream
import org.dboard.voice.Segments
import org.dboard.voice.openCapture
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class CaptureTest {
    private class Tone(val rate: Int, val hz: Int) : AudioStream {
        var position = 0
        var stopped = false
        var closed = false
        override fun read(frame: ShortArray): Boolean {
            if (stopped) return false
            assertEquals(rate / 50, frame.size)
            for (i in frame.indices) frame[i] = sample(position++.toDouble()).toInt().toShort()
            return true
        }

        fun sample(i: Double) = 12000 * sin(2 * PI * hz * i / rate)
        override fun stop() { stopped = true }
        override fun close() { closed = true }
    }

    @Test fun triesTheOrdinaryMicrophoneAndOnlyConvertsIfNeeded() {
        val attempts = mutableListOf<Pair<Boolean, Int>>()
        val stream = Tone(16000, 500)
        val source = openCapture { voice, rate ->
            attempts += voice to rate
            if (voice) throw UnsupportedOperationException()
            stream
        }
        assertSame(stream, source)
        assertEquals(listOf(true to 16000, false to 16000), attempts)
        source.close()
    }

    @Test fun permissionAndUnexpectedErrorsNeverTryAnotherRecorder() {
        for (exception in listOf(SecurityException(), IndexOutOfBoundsException())) {
            var calls = 0
            assertSame(exception, assertThrows(exception.javaClass) {
                openCapture { _, _ -> calls++; throw exception }
            })
            assertEquals(1, calls)
        }
        var attempts = 0
        assertThrows(IllegalStateException::class.java) {
            openCapture { _, _ -> attempts++; throw IllegalArgumentException() }
        }
        assertEquals(6, attempts)
    }

    @Test fun filtersHighFrequenciesWithoutDroppingSamplesAtFrameBoundaries() {
        for (rate in listOf(44100, 48000)) {
            for (hz in listOf(1037, 12000)) {
                val original = Tone(rate, hz)
                val converted = openCapture { _, requested ->
                    check(requested == rate)
                    original
                }
                val frame = ShortArray(Segments.FRAME)
                var error = 0.0
                converted.use {
                    repeat(50) { block ->
                        assertTrue(it.read(frame))
                        for (i in frame.indices) {
                            val index = block * frame.size + i
                            if (index < 30) continue
                            val sample = index * rate / 16000.0 - 24
                            val expected = if (hz == 12000) 0.0 else original.sample(sample)
                            error = maxOf(error, abs(frame[i] - expected))
                        }
                    }
                    assertTrue("rate=$rate hz=$hz peak error=$error", error < 40)
                    assertEquals(rate, original.position)
                    it.stop()
                    assertFalse(it.read(frame))
                    assertTrue(original.stopped)
                }
                assertTrue(original.closed)
            }
        }
    }
}
