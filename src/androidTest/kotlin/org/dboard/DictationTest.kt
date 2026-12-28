// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock.elapsedRealtime
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.models.Pack
import org.dboard.voice.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Real capture pipeline and native decoders with reproducible, licensed PCM instead of a live mic. */
class DictationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as DBoardApp

    @Test fun recordedSpeech() {
        val name = InstrumentationRegistry.getArguments().getString("speech")
        assumeTrue("Set -e speech to the installed pack name", name != null)
        val pack = Pack.valueOf(checkNotNull(name))
        val options = InstrumentationRegistry.getArguments()
        val threads = options.getString("threads")?.toInt() ?: 3
        val minutes = options.getString("timeoutMinutes")?.toLong() ?: 20L
        require(threads in 1..8 && minutes in 1..120)
        assertTrue(pack.isSpeech && app.models.installed(pack))
        val bytes = instrumentation.context.assets.open("4446-2275-0004.f32").use { it.readBytes() }
        val audio = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val released = CountDownLatch(1)
        val source = object : AudioStream {
            override fun read(frame: ShortArray): Boolean {
                for (i in frame.indices) {
                    frame[i] = if (audio.hasRemaining()) (audio.get() * 32767).toInt().toShort() else 0
                }
                return true
            }
            override fun stop() = Unit
            override fun close() = released.countDown()
        }
        val done = CountDownLatch(1)
        var loaded = 0L
        var matches = 0
        var delivered = 0
        var drafts = 0
        var error: String? = null
        val main = Handler(Looper.getMainLooper())
        val start = elapsedRealtime()
        val session = Dictation(
            open = { model ->
                app.models.open(model) { loadDecoder(model, it, threads) }.also {
                    loaded = elapsedRealtime() - start
                    instrumentation.sendStatus(0, Bundle().apply {
                        putString("stream", "$pack threads=$threads loadWithVerifyMs=$loaded\n")
                    })
                }
            },
            stream = { source },
            dispatch = { main.post(it) },
        )
        val events = object : VoiceEvents {
            override fun listening() = Unit
            override fun level(volume: Float) = Unit
            override fun transcribing() = Unit
            val text = StringBuilder()
            override fun segment(text: String, final: Boolean, following: String) {
                drafts++
                if (final) this.text.append(text)
            }
            override fun complete() {
                val words = text.toString().lowercase().split(Regex("[^a-z]+")).toSet()
                matches = words.intersect(setOf("alexander", "did", "not", "sit", "down")).size
                delivered++
                done.countDown()
            }
            override fun problem(message: String) {
                error = message
                done.countDown()
            }
        }
        try {
            instrumentation.runOnMainSync { session.start(pack, 2, 0, events) }
            assertTrue(released.await(60, TimeUnit.SECONDS))
            assertTrue("Decoding exceeded $minutes minutes", done.await(minutes, TimeUnit.MINUTES))
            assertNull(error)
            assertFalse(session.active)
            assertEquals(1, delivered)
            assertTrue(drafts > 0)
            assertTrue("Only $matches of five expected words recognised", matches >= 3)
            val peak = File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmHWM:") } }
            instrumentation.sendStatus(0, Bundle().apply {
                putString("stream", "$pack loadWithVerifyMs=$loaded totalMs=${elapsedRealtime() - start} $peak\n")
            })
        } finally {
            instrumentation.runOnMainSync { session.close() }
        }
    }
}
