// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.models.BadModel
import org.dboard.models.Pack
import org.dboard.voice.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class VoiceTest {
    private val frame = ShortArray(Segments.FRAME) { 1200 }
    private val quiet = ShortArray(Segments.FRAME)

    @Test fun silenceAndBriefHesitation() {
        val windows = Segments(2)
        repeat(300) { assertNull(windows.append(quiet, false)) }
        repeat(12) { assertNull(windows.append(frame, true)) }
        repeat(25) { assertNull(windows.append(quiet, false)) }
        repeat(2) { assertNull(windows.append(frame, true)) }
        assertFalse(windows.shouldStop)
        repeat(34) { assertNull(windows.append(quiet, false)) }
        val segment = windows.append(quiet, false)!!
        assertTrue(segment.size < 90 * Segments.FRAME)
        assertTrue(windows.atPause)
        assertFalse(windows.shouldStop)
        repeat(65) { assertNull(windows.append(quiet, false)) }
        assertTrue(windows.shouldStop)
        assertNull(windows.finish())
        val manual = Segments(0)
        repeat(800) { manual.append(quiet, false) }
        assertFalse(manual.shouldStop)
    }

    @Test fun longWindowsAreBoundedAndDisjoint() {
        val windows = Segments(0)
        var samples = 0
        var previews = 0
        repeat(5500) { i ->
            val part = windows.append(if (i % 491 == 0) quiet else frame, true)
            if (part != null) {
                assertTrue(part.size in 425 * Segments.FRAME..600 * Segments.FRAME)
                samples += part.size
            }
            windows.preview()?.let { previews++ }
        }
        samples += windows.finish()!!.size
        assertEquals(5500 * Segments.FRAME, samples)
        assertTrue("Unexpected preview count $previews", previews in 25..41)
    }

    @Test fun parakeetKeepsOfferingFreshWordsThroughoutContinuousSpeech() {
        val windows = Segments(0)
        val sizes = mutableListOf<Int>()
        repeat(420) {
            windows.append(frame, true)
            windows.preview(fast = true)?.let { sizes.add(it.size / Segments.FRAME) }
        }
        assertEquals(36, sizes.first())
        assertTrue(sizes.size >= 19)
        assertTrue(sizes.zipWithNext().all { (a, b) -> b - a == 20 })
        assertEquals(420 * Segments.FRAME, windows.finish()!!.size)
    }

    @Test fun anEmptyParakeetResultGetsMoreAudioSooner() {
        val windows = Segments(0)
        repeat(36) { windows.append(frame, true) }
        assertNotNull(windows.preview(fast = true))
        repeat(13) {
            windows.append(frame, true)
            assertNull(windows.preview(fast = true, retryBlank = true))
        }
        windows.append(frame, true)
        assertEquals(50 * Segments.FRAME, windows.preview(fast = true, retryBlank = true)!!.size)
        repeat(19) {
            windows.append(frame, true)
            assertNull(windows.preview(fast = true))
        }
        windows.append(frame, true)
        assertEquals(70 * Segments.FRAME, windows.preview(fast = true)!!.size)
    }

    @Test fun anIdleWorkerGetsTheLatestAudioAndOneTrimmedPause() {
        val windows = Segments(0)
        repeat(200) { windows.append(frame, true) }
        assertEquals(200 * Segments.FRAME, windows.preview(true)!!.size)
        repeat(7) { windows.append(quiet, false); assertNull(windows.preview(true)) }
        repeat(5) { windows.append(quiet, false) }
        val last = windows.preview(true)!!
        assertEquals(212 * Segments.FRAME, last.size)
        repeat(22) { windows.append(quiet, false); assertNull(windows.preview(true)) }
        assertArrayEquals(last, windows.append(quiet, false), 0f)
        repeat(36) { windows.append(frame, true) }
        assertEquals(36 * Segments.FRAME, windows.preview(true)!!.size)
    }

    @Test fun aContinuousCutKeepsOnlyWordsBeyondAnAgreedPrefix() {
        assertEquals(" just now", afterCut("Good morning, just now", "Good, morning."))
        assertEquals(" go home", afterCut("go go home", "Go"))
        assertEquals(" home", afterCut("go go home", "Go go"))
        assertEquals("", afterCut("we were here yesterday", "They were here"))
        assertEquals("", afterCut("he'll go tomorrow", "He"))
        assertEquals("", afterCut("ice-cream for two", "Ice"))
        assertEquals(" for two", afterCut("ice-cream for two", "Ice cream"))
        assertEquals("", afterCut("cafe\u0301 next door", "Cafe"))
        assertEquals(" next door", afterCut("cafe\u0301 next door", "Cafe\u0301"))
        assertEquals("", afterCut("the next word", "The next word."))
        assertEquals("", afterCut("no words", ""))
    }

    @Test fun fadingPauseStraddlingMaximumWindowEmitsOnce() {
        val windows = Segments(2)
        repeat(570) { assertNull(windows.append(frame, true)) }
        val segments = mutableListOf<FloatArray>()
        repeat(35) { i ->
            val fading = ShortArray(Segments.FRAME) { (40 - i).toShort() }
            windows.append(fading, false)?.let(segments::add)
        }
        assertEquals(1, segments.size)
        assertEquals(582 * Segments.FRAME, segments.single().size)
        assertTrue(windows.atPause)
        repeat(65) { assertNull(windows.append(quiet, false)) }
        assertTrue(windows.shouldStop)
        assertNull(windows.finish())
    }

    @Test fun hesitationAtMaximumWindowPreservesEverySpokenFrame() {
        for (pause in 1..34) {
            val windows = Segments(0)
            val segments = mutableListOf<FloatArray>()
            repeat(599) { assertNull(windows.append(frame, true)) }
            repeat(pause) { windows.append(quiet, false)?.let(segments::add) }
            repeat(80) { windows.append(frame, true)?.let(segments::add) }
            windows.finish()?.let(segments::add)
            assertTrue(segments.all { it.size in 1..600 * Segments.FRAME })
            assertEquals(679 * Segments.FRAME, segments.sumOf { it.count { sample -> sample > 0 } })
        }
    }

    private class Events : VoiceEvents {
        val terminal = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val loaded = CountDownLatch(1)
        var complete = 0
        var result = ""
        var failures = 0
        var drafts = 0
        var selected: Pack? = null
        val changes = CountDownLatch(2)
        private val partials = mutableSetOf<String>()
        val stable = StringBuilder()
        override fun using(pack: Pack) {
            selected = pack
            loaded.countDown()
        }
        override fun listening() = ready.countDown()
        override fun level(volume: Float) = Unit
        override fun transcribing() = Unit
        override fun segment(text: String, final: Boolean, following: String) {
            if (final) stable.append(text) else {
                drafts++
                if (text.isNotBlank() && partials.add(text)) changes.countDown()
            }
        }
        override fun complete() {
            result = stable.toString()
            complete++
            terminal.countDown()
        }
        override fun problem(message: String) {
            failures++
            terminal.countDown()
        }
    }

    private class DelayedDecoder : Decoder {
        val decoding = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val closed = CountDownLatch(1)
        override fun reset() = Unit
        override fun decode(audio: FloatArray, finalSegment: Boolean): String {
            decoding.countDown()
            resume.await(4, TimeUnit.SECONDS)
            return "test"
        }
        override fun cancel() = resume.countDown()
        override fun close() = closed.countDown()
    }

    private fun requireNative() = assumeTrue(File("build/host/libdboard_audio.so").isFile)

    private class ReferenceAudio(copies: Int) : AudioStream {
        private val file = File("src/androidTest/assets/4446-2275-0004.f32")
        private val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val fullFrames = data.remaining() / Segments.FRAME
        private var remaining = copies
        override fun read(frame: ShortArray): Boolean {
            for (i in frame.indices) {
                frame[i] = if (remaining > 0) (data.get() * 32767).toInt().toShort() else 0
                if (remaining > 0 && !data.hasRemaining()) {
                    remaining--
                    data.rewind()
                }
            }
            return true
        }
        override fun stop() = Unit
        override fun close() = Unit
    }

    private fun firstPreviewFrame(): Int {
        val reference = ReferenceAudio(1)
        val segments = Segments(0)
        val pcm = ShortArray(Segments.FRAME)
        VoiceDetector().use { vad ->
            for (index in 1..100) {
                reference.read(pcm)
                segments.append(pcm, vad.speech(pcm))
                if (segments.preview(true) != null) return index
            }
        }
        error("Expected speech in reference audio")
    }

    @Test fun stopOnlyReusesAPreviewOfExactlyTheFinalSamples() {
        requireNative()
        val first = firstPreviewFrame()
        for (extra in listOf(0, 1)) {
            val events = Events()
            val decoding = CountDownLatch(1)
            val interrupted = CountDownLatch(1)
            val reference = ReferenceAudio(1)
            val microphone = object : AudioStream by reference {
                var frames = 0
                override fun read(frame: ShortArray): Boolean {
                    if (frames == 0) check(events.loaded.await(4, TimeUnit.SECONDS))
                    if (frames == first) check(decoding.await(4, TimeUnit.SECONDS))
                    return frames++ < first + extra && reference.read(frame)
                }
            }
            val decoder = object : Decoder {
                override val reusablePreview = true
                var finals = 0
                override fun reset() = Unit
                override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                    if (finalSegment) {
                        finals++
                        return "complete"
                    }
                    decoding.countDown()
                    if (extra == 0) return "identical"
                    check(interrupted.await(4, TimeUnit.SECONDS))
                    error("Obsolete preview interrupted")
                }
                override fun interruptPreview() = interrupted.countDown()
                override fun cancel() = Unit
                override fun close() = Unit
            }
            Dictation({ decoder }, { microphone }, { it() }).use { session ->
                session.start(Pack.ULTRA, 0, 0, events)
                assertTrue(events.terminal.await(6, TimeUnit.SECONDS))
                assertEquals(1, events.complete)
                assertEquals(if (extra == 0) "identical" else "complete", events.result)
                assertEquals(extra, decoder.finals)
                assertEquals(1L - extra, interrupted.count)
            }
        }
    }

    @Test fun stoppingBeforeSpeechReleasesTypingEvenDuringModelLoad() {
        requireNative()
        val opening = CountDownLatch(1)
        val load = CountDownLatch(1)
        val stop = CountDownLatch(1)
        val events = Events()
        val decoder = DelayedDecoder()
        val source = object : AudioStream {
            override fun read(frame: ShortArray): Boolean {
                check(stop.await(5, TimeUnit.SECONDS))
                return false
            }
            override fun stop() = stop.countDown()
            override fun close() = Unit
        }
        Dictation({
            opening.countDown()
            check(load.await(5, TimeUnit.SECONDS))
            decoder
        }, { source }, { it() }).use { session ->
            try {
                session.start(Pack.ULTRA, 0, 0, events)
                assertTrue(opening.await(2, TimeUnit.SECONDS))
                assertTrue(events.ready.await(2, TimeUnit.SECONDS))
                session.stop()
                assertTrue(events.terminal.await(2, TimeUnit.SECONDS))
                assertFalse(session.active)
                assertEquals(1, events.failures)
                assertEquals(0, events.complete)
            } finally {
                load.countDown()
            }
            assertTrue(decoder.closed.await(2, TimeUnit.SECONDS))
        }
    }

    @Test fun continuousWindowsRespectEngineContextAndDeliverOnce() {
        requireNative()
        for (pack in listOf(Pack.PARAKEET, Pack.ULTRA, Pack.SMALL)) {
            val events = Events()
            val decoder = object : Decoder {
                var count = 0
                override fun reset() { count = 0 }
                override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                    if (!finalSegment) return "preview"
                    return (++count).toString()
                }
                override fun cancel() = Unit
                override fun close() = Unit
            }
            Dictation({ decoder }, { ReferenceAudio(7) }, { it() }).use { session ->
                session.start(pack, 2, 0, events)
                assertTrue(events.terminal.await(4, TimeUnit.SECONDS))
                assertEquals(1, events.complete)
                assertEquals(pack.name, if (pack == Pack.PARAKEET) "1 1" else "1 2", events.result)
            }
        }
    }

    @Test fun recordedSpeechReachesFinalCallbackWithEachEngine() {
        requireNative()
        val root = System.getProperty("dboard.models").orEmpty()
        assumeTrue(root.isNotEmpty())
        for (pack in listOf(Pack.PARAKEET, Pack.ULTRA, Pack.SMALL)) {
            val events = Events()
            val folder = if (pack.isWhisper) "whisper" else pack.name.lowercase()
            Dictation({
                val path = File(root, folder)
                if (pack.isWhisper) Whisper(path.resolve("ggml-small.en.bin"), 3)
                else loadDecoder(pack, path)
            }, { ReferenceAudio(1) }, { it() }).use { session ->
                session.start(pack, 2, 0, events)
                assertTrue(pack.name, events.terminal.await(90, TimeUnit.SECONDS))
                assertEquals(pack.name, 1, events.complete)
                val words = events.result.lowercase().split(Regex("[^a-z]+")).toSet()
                val target = setOf("alexander", "did", "not", "sit", "down")
                assertTrue(pack.name, words.intersect(target).size >= 3)
            }
        }
    }

    @Test fun parakeetRevisesAnUnfinishedWindowBeforeTheRecordingEnds() {
        requireNative()
        val root = System.getProperty("dboard.models").orEmpty()
        assumeTrue(root.isNotEmpty())
        for (pack in listOf(Pack.PARAKEET, Pack.ULTRA)) {
            val events = Events()
            val decoded = LinkedBlockingQueue<Int>()
            val reference = ReferenceAudio(1)
            val microphone = object : AudioStream by reference {
                var frameNumber = 0
                override fun read(frame: ShortArray): Boolean {
                    if (frameNumber == 0) check(events.loaded.await(60, TimeUnit.SECONDS))
                    // Let the worker catch up before the next update even
                    // when v3 returns no text for the shortest window.
                    if (frameNumber == 56 || frameNumber == 76 || frameNumber == 96) {
                        checkNotNull(decoded.poll(30, TimeUnit.SECONDS)) { "$pack at frame $frameNumber" }
                    }
                    // v3 can repeat one guess. Keep capture open through
                    // the last full frame, until two distinct edits land.
                    if (frameNumber == reference.fullFrames) check(events.changes.await(30, TimeUnit.SECONDS))
                    // The decoder returns before the worker publishes its
                    // result. Feed the next frames at microphone speed.
                    if (frameNumber in 56 until reference.fullFrames) Thread.sleep(20)
                    frameNumber++
                    return reference.read(frame)
                }
            }
            Dictation({
                val real = loadDecoder(pack, File(root, pack.name.lowercase()))
                object : Decoder by real {
                    override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                        val result = real.decode(audio, finalSegment)
                        if (!finalSegment) decoded.add(audio.size)
                        return result
                    }
                }
            }, { microphone }, { it() }).use { session ->
                session.start(pack, 2, 0, events)
                assertTrue(events.terminal.await(100, TimeUnit.SECONDS))
                assertEquals("Expected successive words with $pack", 0L, events.changes.count)
                assertEquals(1, events.complete)
                assertTrue(events.result.contains("sit", ignoreCase = true))
            }
        }
    }

    @Test fun cancelWhileDecodingReleasesAndNeverCommits() {
        requireNative()
        val decoder = DelayedDecoder()
        val events = Events()
        val released = CountDownLatch(1)
        val source = object : AudioStream {
            var seed = 241
            override fun read(frame: ShortArray): Boolean {
                for (i in frame.indices) {
                    seed = (seed * 1664525 + 1013904223)
                    frame[i] = (seed shr 18).toShort()
                }
                Thread.sleep(1)
                return true
            }
            override fun stop() = Unit
            override fun close() = released.countDown()
        }
        Dictation({ decoder }, { source }, { it() }).use { session ->
            session.start(Pack.TINY, 0, 0, events)
            assertTrue(events.ready.await(2, TimeUnit.SECONDS))
            assertTrue(decoder.decoding.await(3, TimeUnit.SECONDS))
            session.cancel()
            assertTrue(released.await(2, TimeUnit.SECONDS))
            assertTrue(decoder.closed.await(2, TimeUnit.SECONDS))
            assertFalse(session.active)
        }
        assertEquals(0, events.drafts + events.failures + events.complete)
    }

    @Test fun aLostAudioRouteFinishesSpeechOnceButNeverCommitsSilence() {
        requireNative()
        for (spoken in listOf(true, false)) {
            val events = Events()
            val source = ReferenceAudio(if (spoken) 1 else 0)
            val interrupted = object : AudioStream by source {
                var frames = 0
                override fun read(frame: ShortArray) = frames++ < 90 && source.read(frame)
            }
            val decoder = DelayedDecoder().apply { resume.countDown() }
            Dictation({ decoder }, { interrupted }, { it() }).use { session ->
                session.start(Pack.ULTRA, 0, 0, events, previews = false)
                assertTrue(events.terminal.await(5, TimeUnit.SECONDS))
                assertEquals(if (spoken) 1 else 0, events.complete)
                assertEquals(if (spoken) 0 else 1, events.failures)
                assertEquals(0, events.drafts)
            }
        }
    }

    @Test fun queuedAudioUsesTheWorkingLocalPackWithoutRestartingTheRecorder() {
        requireNative()
        val loaded = mutableListOf<Pack>()
        val recorded = CountDownLatch(1)
        val streams = AtomicInteger()
        val events = Events()
        val decoder = object : Decoder {
            var count = 0
            override fun reset() { count = 0 }
            override fun decode(audio: FloatArray, finalSegment: Boolean) = (++count).toString()
            override fun cancel() = Unit
            override fun close() = Unit
        }
        Dictation({ pack ->
            loaded.add(pack)
            check(recorded.await(4, TimeUnit.SECONDS))
            when (pack) {
                Pack.ULTRA -> throw BadModel()
                Pack.SMALL -> throw MemoryShortage()
                Pack.PARAKEET -> decoder
                else -> error("Unexpected pack")
            }
        }, {
            streams.incrementAndGet()
            val source = ReferenceAudio(7)
            object : AudioStream by source {
                override fun close() { source.close(); recorded.countDown() }
            }
        }, { it() }).use { session ->
            val alternatives = listOf(Pack.SWIPE, Pack.ULTRA, Pack.SMALL, Pack.SMALL, Pack.PARAKEET)
            session.start(Pack.ULTRA, 2, 0, events, alternatives = alternatives)
            assertTrue(events.terminal.await(6, TimeUnit.SECONDS))
            assertEquals(listOf(Pack.ULTRA, Pack.SMALL, Pack.PARAKEET), loaded)
            assertEquals(1, streams.get())
            assertEquals(Pack.PARAKEET, events.selected)
            assertEquals("1 1", events.result) // v3 resets across the continuous cut.
            assertEquals(1, events.complete)
            assertEquals(0, events.failures)
        }
    }

    @Test fun fallbackIsLimitedToModelStartup() {
        requireNative()
        for (duringOpen in listOf(true, false)) {
            val calls = AtomicInteger()
            val events = Events()
            val decoder = object : Decoder {
                override fun reset() = Unit
                override fun decode(audio: FloatArray, finalSegment: Boolean): String = error("Decoder failed")
                override fun cancel() = Unit
                override fun close() = Unit
            }
            Dictation({
                calls.incrementAndGet()
                if (duringOpen) throw SecurityException()
                decoder
            }, { ReferenceAudio(1) }, { it() }).use { session ->
                session.start(Pack.ULTRA, 2, 0, events, previews = false, alternatives = listOf(Pack.TINY))
                assertTrue(events.terminal.await(4, TimeUnit.SECONDS))
                assertEquals(1, events.failures)
                assertEquals(1, calls.get())
                assertEquals(0, events.complete)
            }
        }
    }

    @Test fun captureOrLoadFailureCanRetry() {
        requireNative()
        val calls = AtomicInteger()
        Dictation({
            if (calls.incrementAndGet() == 1) throw MemoryShortage()
            DelayedDecoder()
        }, { throw SecurityException() }, { it() }).use { session ->
            for (n in 1..2) {
                val events = Events()
                session.start(Pack.BASE, 4, 0, events)
                assertTrue(events.terminal.await(2, TimeUnit.SECONDS))
                assertEquals(1, events.failures)
                assertEquals(0, events.complete)
                assertFalse(session.active)
            }
        }
    }

    @Test fun failureReleasesABlockingRecorderAndSuppressesQueuedCallbacks() {
        requireNative()
        val callbacks = LinkedBlockingQueue<() -> Unit>()
        val reading = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val released = CountDownLatch(1)
        val stream = object : AudioStream {
            override fun read(frame: ShortArray): Boolean {
                reading.countDown()
                stopped.await(5, TimeUnit.SECONDS)
                return false
            }
            override fun stop() = stopped.countDown()
            override fun close() = released.countDown()
        }
        val events = Events()
        Dictation({
            check(reading.await(2, TimeUnit.SECONDS))
            throw MemoryShortage()
        }, { stream }, { callbacks.add(it) }).use { session ->
            session.start(Pack.PARAKEET, 4, 60, events)
            assertTrue(reading.await(2, TimeUnit.SECONDS))
            val listening = callbacks.poll(2, TimeUnit.SECONDS)!!
            val failure = callbacks.poll(2, TimeUnit.SECONDS)!!
            listening()
            failure()
            assertEquals(1L, events.ready.count)
            assertEquals(1, events.failures)
            assertEquals(0, events.complete)
            assertTrue(stopped.await(2, TimeUnit.SECONDS))
            assertTrue(released.await(2, TimeUnit.SECONDS))
            assertFalse(session.active)
        }
    }

    @Test fun cancellingDuringLoadDiscardsLateEventsAndClosesTheModel() {
        requireNative()
        val callbacks = LinkedBlockingQueue<() -> Unit>()
        val started = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        val decoder = DelayedDecoder()
        val events = Events()
        Dictation({
            started.countDown()
            releaseLoad.await(5, TimeUnit.SECONDS)
            decoder
        }, {
            started.await(2, TimeUnit.SECONDS)
            throw SecurityException()
        }, { callbacks.add(it) }).use { session ->
            session.start(Pack.TINY, 0, 300, events)
            assertTrue(started.await(2, TimeUnit.SECONDS))
            session.cancel()
            releaseLoad.countDown()
            assertTrue(decoder.closed.await(2, TimeUnit.SECONDS))
            while (callbacks.isNotEmpty()) callbacks.remove().invoke()
            assertEquals(0, events.failures + events.complete + events.drafts)
            assertFalse(session.active)
        }
    }
}
