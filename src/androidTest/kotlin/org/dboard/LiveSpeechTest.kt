// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.editor.Kind
import org.dboard.keyboard.Key
import org.dboard.keyboard.Keyboard
import org.dboard.language.Gesture
import org.dboard.models.Pack
import org.dboard.voice.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.SECONDS

/** Opt in only on a dedicated profile. The regular IME talks to a separate
 * app. Any replacements are confined to the instrumented process. */
class LiveSpeechTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext
    private val main = Handler(Looper.getMainLooper())

    private fun <T> ui(block: () -> T): T {
        val task = FutureTask(block)
        runner.runOnMainSync(task)
        return task.get(15, SECONDS)
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 45_000
        do {
            if (ui(condition)) return
            SystemClock.sleep(80)
        } while (SystemClock.elapsedRealtime() < until)
        fail("Timed out waiting for $description")
    }

    private fun keyboard(view: View): Keyboard? {
        if (view is Keyboard && view.isShown) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            keyboard(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun Keyboard.button(name: String): View? {
        val matches = ArrayList<View>()
        findViewsWithText(matches, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return matches.firstOrNull { it.contentDescription == name && it.isShown }
    }

    private class Clip(bytes: ByteArray, val seconds: Long = 60) : AudioStream {
        private val audio = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        private val stopped = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val gate = CountDownLatch(1)
        override fun read(frame: ShortArray): Boolean {
            check(ready.await(minOf(seconds, 300L), SECONDS))
            if (audio.remaining() < frame.size) {
                gate.countDown()
                check(stopped.await(seconds, SECONDS))
                return false
            }
            for (i in frame.indices) frame[i] = (audio.get() * 32767).toInt().toShort()
            return true
        }
        override fun stop() { ready.countDown(); stopped.countDown() }
        override fun close() = stop()
    }

    private fun Board.contents(): String {
        val connection = checkNotNull(currentInputConnection)
        return connection.getTextBeforeCursor(128, 0)?.toString().orEmpty() +
            connection.getSelectedText(0)?.toString().orEmpty() +
            connection.getTextAfterCursor(128, 0)?.toString().orEmpty()
    }

    private fun recording(): ByteArray {
        assertEquals(PackageManager.PERMISSION_GRANTED, app.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        return runner.context.assets.open("4446-2275-0004.f32").use { it.readBytes() }
    }

    private fun open(mode: String): Pair<Keyboard, Board> {
        val fixture = "org.dboard.fixture"
        app.startActivity(Intent().setClassName(fixture, "$fixture.EditorActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("voice", mode))
        lateinit var view: Keyboard
        lateinit var service: Board
        waitFor("$mode keyboard") {
            view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull(::keyboard)
                ?: return@waitFor false
            service = view.context as? Board ?: return@waitFor false
            if (service.currentInputEditorInfo?.packageName != fixture) return@waitFor false
            val policy = view.keys.policy
            when (mode) {
                "search" -> policy.action == EditorInfo.IME_ACTION_SEARCH
                "address" -> policy.kind == Kind.URL
                "raw" -> policy.keyEvents
                "number" -> policy.digits
                else -> policy.liveSpeech
            }
        }
        return view to service
    }

    // No broadcast, intent extra or test audio path in the IME.
    private fun Board.withVoice(session: Dictation, run: () -> Unit) {
        val field = Board::class.java.getDeclaredField("voice").apply { isAccessible = true }
        val previous = ui { field.get(this).also { field.set(this, session) } }
        try {
            run()
        } finally {
            ui { field.set(this, previous); session.close() }
        }
    }

    @Test fun separateEditorReceivesSpeechExactlyOnce() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeech") == "true")
        // Whisper waits for 2.7 seconds before its first preview. Extend
        // the 2.11 s fixture without repeating its initial 600 ms of quiet.
        // Only this controlled decoder uses the extended clip.
        val sample = recording()
        val data = sample + sample.copyOfRange(30 * Segments.FRAME * Float.SIZE_BYTES, sample.size)
        for (mode in listOf("text", "search", "address", "raw", "ignore", "number")) {
            val (view, service) = open(mode)
            if (mode == "number") {
                assertNull(ui { view.button("Dictate") })
                continue
            }
            if (mode == "text") {
                ui { for (c in "teh") service.key(Key(c.toString()), 0f, 0f, SystemClock.uptimeMillis()) }
                waitFor("the correction") {
                    val labels = ArrayList<View>()
                    view.findViewsWithText(labels, "The", View.FIND_VIEWS_WITH_TEXT)
                    labels.any { it.isShown }
                }
            }
            val initial = ui { service.contents() }
            val live = mode == "text"
            if (live) assertEquals("Teh", initial)
            if (mode == "search" || mode == "address") assertEquals("old query", initial)
            for (cancel in if (live) listOf(true, false) else listOf(false)) {
                val clip = Clip(data)
                val decoder = object : Decoder {
                    override fun reset() = clip.ready.countDown()
                    override fun decode(audio: FloatArray, finalSegment: Boolean) =
                        if (finalSegment) "short film" else "short"
                    override fun cancel() = Unit
                    override fun close() = Unit
                }
                val session = Dictation({ decoder }, { clip }, { main.post(it) })
                service.withVoice(session) {
                    ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
                    assertTrue("Capture in $mode", clip.gate.await(20, SECONDS))
                    if (mode == "ignore") waitFor("ignored draft to switch to final insertion") {
                        val labels = ArrayList<View>()
                        view.findViewsWithText(labels, "Text will appear when you stop", View.FIND_VIEWS_WITH_TEXT)
                        labels.any { it.isShown }
                    }
                    if (live) waitFor("interim words") { service.contents() == "Teh short" }
                    else assertEquals(initial, ui { service.contents() })
                    val action = if (cancel) "Cancel dictation" else "Stop and insert"
                    ui { assertTrue(checkNotNull(view.button(action)).performClick()) }
                    val expected = when {
                        cancel -> initial
                        live -> "The short film"
                        mode == "ignore" -> "Short film"
                        else -> "short film"
                    }
                    waitFor("final edit in $mode, cancel=$cancel") {
                        !view.showingPanel && service.contents() == expected
                    }
                    if ((live || mode == "search" || mode == "address") && !cancel) {
                        ui { service.key(Key("s"), 0f, 0f, SystemClock.uptimeMillis()) }
                        val suffix = if (mode == "address") "s" else " s"
                        waitFor("typing after speech in $mode") { service.contents() == expected + suffix }
                        if (live && InstrumentationRegistry.getArguments().getString("mixedEntry") == "true") {
                            resumeWithSwipe(view, service, expected)
                        }
                    }
                }
            }
        }
    }

    // Requires the installed English pack. Keep the same Android input
    // connection through the correction, speech, gesture and both picks.
    private fun resumeWithSwipe(view: Keyboard, service: Board, transcript: String) {
        val board = app.applicationContext as DBoardApp
        check(board.options.swipe && board.options.predict && Pack.SWIPE in board.installed)
        val points = runner.context.assets.open("gestures.tsv").bufferedReader().use {
            val row = it.readLine().split('\t')
            assertEquals("The", row.first())
            row.drop(1).map { point -> point.split(',').map(String::toFloat) }
        }
        fun axis(i: Int) = FloatArray(points.size) { points[it][i] }
        val path = Gesture(axis(0), axis(1), axis(2))
        fun tap(text: String) = ui {
            for (letter in text) service.key(Key(letter.toString()), 0f, 0f, SystemClock.uptimeMillis())
        }
        fun suggestion(node: View): TextView? {
            if (!node.isShown) return null
            if (node is TextView && node.isClickable && node.isEnabled && node.text.any(Char::isLetter)) return node
            if (node is ViewGroup) for (i in 0 until node.childCount) {
                suggestion(node.getChildAt(i))?.let { return it }
            }
            return null
        }
        fun pick(description: String): String {
            waitFor(description) { suggestion(view) != null }
            return ui {
                val button = checkNotNull(suggestion(view))
                button.text.toString().also { assertTrue(button.performClick()) }
            }
        }

        // The first 's' came from the tap immediately following speech.
        tap("tarts.")
        val sentence = "$transcript starts."
        waitFor("punctuation after speech") { service.contents() == sentence }
        ui { service.gesture(path) }
        waitFor("the recorded swipe") { service.contents() == "$sentence The" }
        val alternative = pick("swipe alternatives")
        assertNotEquals("The", alternative)
        waitFor("the chosen alternative") { service.contents() == "$sentence $alternative" }
        val prediction = pick("next word after the alternative")
        val result = "$sentence $alternative $prediction"
        waitFor("the chosen next word") { service.contents() == result }
        tap(".")
        waitFor("punctuation after the prediction") { service.contents() == "$result." }
    }

    /** Use a dedicated emulator with host audio disabled. Open the
     * production AudioRecord path twice, clearing each frame on read. */
    @Test fun emulatorRecorderCanReopenAfterStop() {
        assumeTrue(Build.VERSION.SDK_INT >= 29 && Build.HARDWARE == "ranchu")
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveRecorder") == "true")
        assertEquals(PackageManager.PERMISSION_GRANTED, app.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val board = app.applicationContext as DBoardApp
        val (view, service) = open("text")
        waitFor("installed voice model") { board.ready && board.options.engine(board.installed) != null }
        repeat(2) {
            val frames = CountDownLatch(3)
            val released = CountDownLatch(1)
            val decoder = object : Decoder {
                override fun reset() = Unit
                override fun decode(audio: FloatArray, finalSegment: Boolean) = error("Expected silence")
                override fun cancel() = Unit
                override fun close() = Unit
            }
            val session = Dictation({ decoder }, {
                val input = openMicrophone(board)
                object : AudioStream by input {
                    override fun read(frame: ShortArray): Boolean {
                        val read = try { input.read(frame) } finally { frame.fill(0) }
                        if (read) frames.countDown()
                        return read
                    }
                    override fun close() {
                        input.close()
                        released.countDown()
                    }
                }
            }, { main.post(it) })
            service.withVoice(session) {
                waitFor("Dictate") { view.button("Dictate") != null }
                ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
                assertTrue("AudioRecord input", frames.await(30, SECONDS))
                ui { assertTrue(checkNotNull(view.button("Stop and insert")).performClick()) }
                assertTrue("AudioRecord release", released.await(30, SECONDS))
                waitFor("return to keyboard") { !view.showingPanel }
                assertEquals("", ui { service.contents() })
            }
        }
    }

    /** A separate opt-in because a software-only emulator can take
     * minutes to run even one window. Gate audio instead of polling IPC
     * throughout model load and inference. */
    @Test fun recordedParakeetRevisesTheRemoteEditor() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val args = InstrumentationRegistry.getArguments()
        val name = args.getString("liveParakeet")
        assumeTrue(name != null)
        val pack = Pack.valueOf(checkNotNull(name))
        require(pack == Pack.ULTRA || pack == Pack.PARAKEET)
        val seconds = (args.getString("timeoutMinutes")?.toLong() ?: 5L) * 60L
        require(seconds in 60..7200L)
        val clip = Clip(recording(), seconds)
        val (view, service) = open("text")
        val models = (app.applicationContext as DBoardApp).models
        val draft = CountDownLatch(1)
        val final = CountDownLatch(1)
        var interim = ""
        var transcript = ""
        val started = SystemClock.elapsedRealtime()
        fun checkpoint(state: String) {
            val ms = SystemClock.elapsedRealtime() - started
            runner.sendStatus(0, Bundle().apply { putString("stream", "$pack $state ms=$ms\n") })
        }
        val session = Dictation({ model ->
            check(model == pack)
            val real = models.open(model) { loadDecoder(model, it, 1) }
            object : Decoder by real {
                override fun reset() {
                    real.reset()
                    clip.ready.countDown()
                }
                override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                    val result = real.decode(audio, finalSegment)
                    if (finalSegment) {
                        transcript = result.trim()
                        final.countDown()
                    } else if (result.isNotBlank()) {
                        interim = result.trim()
                        draft.countDown()
                    }
                    return result
                }
            }
        }, { clip }, { main.post(it) })
        service.withVoice(session) {
            assertEquals("", ui { service.contents() })
            ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
            assertTrue("Model and recording", clip.gate.await(310, SECONDS))
            checkpoint("captured")
            assertTrue("No interim words", draft.await(seconds, SECONDS))
            waitFor("draft in editor before Stop") {
                view.showingPanel && service.contents().equals(interim, ignoreCase = true)
            }
            checkpoint("draft")
            ui { assertTrue(checkNotNull(view.button("Stop and insert")).performClick()) }
            assertTrue("Final window", final.await(seconds, SECONDS))
            val words = transcript.lowercase().split(Regex("[^a-z]+")).toSet()
            assertTrue(words.intersect(setOf("alexander", "did", "not", "sit", "down")).size >= 3)
            waitFor("exactly one final transcript") {
                !view.showingPanel && service.contents().equals(transcript, ignoreCase = true)
            }
            checkpoint("committed")
        }
    }
}
