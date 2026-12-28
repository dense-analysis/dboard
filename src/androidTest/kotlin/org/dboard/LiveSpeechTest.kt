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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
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
            check(ready.await(seconds, SECONDS))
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

    // Give even the slower Whisper schedule time for a preview.
    // Only controlled decoders get this extended 2.11 s sample.
    private fun spokenPhrase(): ByteArray {
        val sample = recording()
        return sample + sample.copyOfRange(30 * Segments.FRAME * Float.SIZE_BYTES, sample.size)
    }

    private fun open(mode: String): Pair<Keyboard, Board> {
        val fixture = "org.dboard.fixture"
        val field = "$mode-${SystemClock.elapsedRealtimeNanos()}"
        app.startActivity(Intent().setClassName(fixture, "$fixture.EditorActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("voice", mode).putExtra("voiceField", field))
        lateinit var view: Keyboard
        lateinit var service: Board
        waitFor("$mode keyboard") {
            view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull(::keyboard)
                ?: return@waitFor false
            service = view.context as? Board ?: return@waitFor false
            val info = service.currentInputEditorInfo
            if (info?.packageName != fixture || info.fieldName != field) return@waitFor false
            val policy = view.keys.policy
            when (mode) {
                "search" -> policy.action == EditorInfo.IME_ACTION_SEARCH
                "address" -> policy.kind == Kind.URL
                "autocomplete" -> policy.kind == Kind.LITERAL && !policy.liveSpeech
                "private", "privateSpaced" -> policy.privateMode && !policy.liveSpeech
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
        val data = spokenPhrase()
        val modes = listOf("text", "selection", "spaced", "middle", "plain", "ignore", "reject",
            "search", "address", "autocomplete", "private", "privateSpaced", "raw", "number")
        for (mode in modes) {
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
            val interim = when (mode) {
                "text" -> "Teh short"
                "selection" -> "Short text"
                "spaced", "middle" -> "keep short going"
                "plain" -> "short"
                "ignore" -> "Short"
                else -> null
            }
            val betweenWords = mode == "middle" || mode == "spaced" || mode == "privateSpaced"
            if (mode == "text") assertEquals("Teh", initial)
            if (mode == "privateSpaced") assertEquals("keep old going", initial)
            if (mode == "search" || mode == "address") assertEquals("old query", initial)
            for (cancel in if (interim != null) listOf(true, false) else listOf(false)) {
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
                    assertTrue(ui { view.keys.isShown && view.button("Dictate") == null })
                    if (interim == null) waitFor("text on stop indicator in $mode") {
                        val labels = ArrayList<View>()
                        view.findViewsWithText(labels, "Text on stop", View.FIND_VIEWS_WITH_TEXT)
                        labels.any { it.isShown }
                    }
                    if (interim != null) waitFor("interim words in $mode") { service.contents() == interim }
                    else assertEquals(initial, ui { service.contents() })
                    val action = if (cancel) "Cancel dictation" else "Stop dictation"
                    ui { assertTrue(checkNotNull(view.button(action)).performClick()) }
                    val expected = when {
                        cancel -> initial
                        mode == "text" -> "The short film"
                        mode == "selection" -> "Short film text"
                        betweenWords -> "keep short film going"
                        mode == "ignore" || mode == "reject" || mode == "private" -> "Short film"
                        else -> "short film"
                    }
                    waitFor("final edit in $mode, cancel=$cancel") {
                        !view.showingPanel && service.contents() == expected
                    }
                    if (cancel && (mode == "selection" || mode == "spaced")) {
                        val original = if (mode == "spaced") " old " else "old"
                        assertEquals(original, ui { service.currentInputConnection.getSelectedText(0)?.toString() })
                    }
                    if (!cancel && betweenWords) {
                        ui {
                            assertEquals(" going", service.currentInputConnection.getTextAfterCursor(16, 0)?.toString())
                            for (c in "night") service.key(Key(c.toString()), 0f, 0f, SystemClock.uptimeMillis())
                        }
                        waitFor("typing between dictated and existing words") {
                            service.contents() == "keep short film night going"
                        }
                    }
                    if (!cancel && mode in listOf("text", "plain", "search", "address")) {
                        ui { service.key(Key("s"), 0f, 0f, SystemClock.uptimeMillis()) }
                        val suffix = if (mode == "address") "s" else " s"
                        waitFor("typing after speech in $mode") { service.contents() == expected + suffix }
                        if (mode == "text" && InstrumentationRegistry.getArguments().getString("mixedEntry") == "true") {
                            resumeWithSwipe(view, service, expected)
                        }
                    }
                }
            }
        }
    }

    @Test fun cancelKeepsBothOccurrencesOfARepeatedSentenceAfterPauses() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeech") == "true")
        val (view, service) = open("typing")
        val earlier = "The book was open. ".repeat(32)
        fun text() = service.currentInputConnection.getTextBeforeCursor(1024, 0)?.toString()
        ui { service.alternate(earlier) }
        waitFor("text beyond the keyboard lookback") { text() == earlier }
        val phrase = spokenPhrase()
        val frameSize = Segments.FRAME * Float.SIZE_BYTES
        val sentence = phrase + ByteArray(50 * frameSize)
        val clip = Clip(sentence + sentence + phrase)
        val resume = CountDownLatch(1)
        val microphone = object : AudioStream by clip {
            var frames = 0
            override fun read(frame: ShortArray): Boolean {
                if (frames++ == 2 * sentence.size / frameSize) check(resume.await(60, SECONDS))
                return clip.read(frame)
            }
            override fun stop() { resume.countDown(); clip.stop() }
        }
        val decoder = object : Decoder {
            override fun reset() = clip.ready.countDown()
            override fun decode(audio: FloatArray, finalSegment: Boolean) =
                if (finalSegment) "I said yes." else "I said"
            override fun cancel() = Unit
            override fun close() = Unit
        }
        val confirmed = earlier + "I said yes. I said yes."
        service.withVoice(Dictation({ decoder }, { microphone }, { main.post(it) })) {
            ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
            waitFor("two complete sentences before Stop") { view.showingPanel && text() == confirmed }
            resume.countDown()
            waitFor("next phrase") { text() == "$confirmed I said" }
            ui { assertTrue(checkNotNull(view.button("Cancel dictation")).performClick()) }
            waitFor("only the open phrase removed") { !view.showingPanel && text() == confirmed }
        }
    }

    private enum class Finish { SUCCESS, MOVE, REWRITE, SWITCH, FAILURE, CANCEL, SWIPE }

    @Test fun typingStopsRecordingAndFollowsTheFinalRevision() = duringFinish(Finish.SUCCESS)

    @Test fun movingTheCursorRejectsBothTheLateResultAndQueuedKeys() = duringFinish(Finish.MOVE)

    @Test fun aRewriteAtTheSameCursorRejectsBothTheLateResultAndQueuedKeys() = duringFinish(Finish.REWRITE)

    @Test fun anotherFieldCannotReceiveTheRecordingOrWaitingKeys() = duringFinish(Finish.SWITCH)

    @Test fun recognitionFailureKeepsTheVisibleWordsAndQueuedKeys() = duringFinish(Finish.FAILURE)

    @Test fun cancellingWhileFinishingUndoesOnlySpeech() = duringFinish(Finish.CANCEL)

    @Test fun aSwipeWhileRecordingFollowsTheFinalWords() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mixedEntry") == "true")
        duringFinish(Finish.SWIPE)
    }

    private fun duringFinish(ending: Finish) {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeech") == "true")
        val clip = Clip(spokenPhrase())
        val (view, service) = open("typing")
        val finishing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val decoder = object : Decoder {
            override fun reset() = clip.ready.countDown()
            override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                if (!finalSegment) return "their"
                finishing.countDown()
                check(release.await(30, SECONDS))
                if (ending == Finish.FAILURE) error("Interrupted final pass")
                return if (ending == Finish.SWIPE) "there." else "there are"
            }
            override fun cancel() = release.countDown()
            override fun close() = closed.countDown()
        }
        service.withVoice(Dictation({ decoder }, { clip }, { main.post(it) })) {
            val height = ui { view.height }
            ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
            assertTrue(clip.gate.await(20, SECONDS))
            waitFor("words while listening") { service.contents() == "Their" }
            assertNotNull("Lowercase keys after a word", ui { view.button("t") })
            fun key(letter: String) = ui {
                assertEquals(height, view.height)
                assertTrue(view.keys.isShown)
                val tile = view.button(letter) ?: view.button(letter.uppercase())
                assertTrue(checkNotNull(tile).performClick())
            }
            if (ending == Finish.SWIPE) {
                val path = recordedGesture()
                ui { service.gesture(path) }
            } else key("t")
            assertTrue("First edit should stop capture", finishing.await(15, SECONDS))
            if (ending != Finish.SWIPE) {
                key("w")
                key("o")
            }
            assertEquals("Their", ui { service.contents() })
            if (ending == Finish.SWITCH) {
                val (nextView, nextService) = open("typing")
                assertTrue("Old model released", closed.await(20, SECONDS))
                ui {
                    assertFalse(nextView.showingPanel)
                    assertEquals("", nextService.contents())
                    nextService.key(Key("k"), 0f, 0f, SystemClock.uptimeMillis())
                }
                waitFor("only the new key in the next field") { nextService.contents() == "K" }
                return@withVoice
            }
            if (ending == Finish.MOVE) {
                ui { assertTrue(service.currentInputConnection.setSelection(0, 0)) }
                assertTrue("Cancelled model released", closed.await(20, SECONDS))
                waitFor("unmodified words and moved cursor") {
                    !view.showingPanel && service.contents() == "Their" &&
                        service.currentInputConnection.getTextBeforeCursor(1, 0)?.length == 0
                }
                return@withVoice
            }
            if (ending == Finish.REWRITE) ui {
                val connection = service.currentInputConnection
                connection.beginBatchEdit()
                try {
                    assertTrue(connection.deleteSurroundingText(5, 0))
                    assertTrue(connection.commitText("Other", 1))
                } finally {
                    connection.endBatchEdit()
                }
                assertEquals("Other", service.contents())
            }
            if (ending == Finish.CANCEL) {
                ui { assertTrue(checkNotNull(view.button("Cancel dictation")).performClick()) }
                assertTrue("Cancelled model released", closed.await(20, SECONDS))
            } else release.countDown()
            val expected = when (ending) {
                Finish.FAILURE -> "Their two"
                Finish.CANCEL -> "Two"
                Finish.SWIPE -> "There. The"
                Finish.REWRITE -> "Other"
                else -> "There are two"
            }
            waitFor("visible speech and ordered edits after $ending") {
                !view.showingPanel && service.contents() == expected
            }
        }
    }

    private fun recordedGesture(): Gesture {
        val board = app.applicationContext as DBoardApp
        check(board.options.swipe && board.options.predict && Pack.SWIPE in board.installed)
        val points = runner.context.assets.open("gestures.tsv").bufferedReader().use {
            val row = it.readLine().split('\t')
            assertEquals("The", row.first())
            row.drop(1).map { point -> point.split(',').map(String::toFloat) }
        }
        fun axis(i: Int) = FloatArray(points.size) { points[it][i] }
        return Gesture(axis(0), axis(1), axis(2))
    }

    // Requires the installed English pack. Keep the same Android input
    // connection through the correction, speech, gesture and both picks.
    private fun resumeWithSwipe(view: Keyboard, service: Board, transcript: String) {
        val path = recordedGesture()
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
        waitFor("the recorded swipe") { service.contents().startsWith("$sentence ") }
        assertEquals("$sentence The", ui { service.contents() })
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
                ui { assertTrue(checkNotNull(view.button("Stop dictation")).performClick()) }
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
        val bytes = recording()
        val clip = Clip(bytes, seconds).apply { ready.countDown() }
        val (view, service) = open("text")
        val board = app.applicationContext as DBoardApp
        waitFor("$pack installed and selected") { board.ready && board.options.engine(board.installed) == pack }
        val loaded = CompletableFuture<Unit>()
        val attempts = LinkedBlockingQueue<String>()
        // Ultra starts with the first frame. For v3, let capture get
        // ahead during model loading, then give the idle worker the
        // last frame. Stop should reuse that exact second preview.
        val reuse = pack == Pack.PARAKEET
        val startAt = if (reuse) 60 else 0
        val resumeAt = if (reuse) bytes.size / (Segments.FRAME * Float.SIZE_BYTES) - 1 else 56
        val captured = CountDownLatch(1)
        val start = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val microphone = object : AudioStream by clip {
            var frames = 0
            override fun read(frame: ShortArray): Boolean {
                if (frames == startAt) {
                    captured.countDown()
                    check(start.await(seconds, SECONDS))
                }
                if (frames == resumeAt) check(resume.await(seconds, SECONDS))
                if (frames >= resumeAt) SystemClock.sleep(20)
                frames++
                return clip.read(frame)
            }
            override fun stop() {
                start.countDown()
                resume.countDown()
                clip.stop()
            }
        }
        val finished = CountDownLatch(1)
        var finalPasses = 0
        var transcript = ""
        val started = SystemClock.elapsedRealtime()
        fun checkpoint(state: String) {
            val ms = SystemClock.elapsedRealtime() - started
            runner.sendStatus(0, Bundle().apply { putString("stream", "$pack $state ms=$ms\n") })
        }
        val session = Dictation({ model ->
            val real = try {
                check(model == pack)
                board.models.open(model) { loadDecoder(model, it, 1) }
            } catch (error: Throwable) {
                loaded.completeExceptionally(error)
                throw error
            }
            object : Decoder by real {
                override fun reset() {
                    real.reset()
                    // This single-window recording resets the model on
                    // open and completion, including when Stop reuses a pass.
                    if (loaded.isDone) finished.countDown() else {
                        check(captured.await(seconds, SECONDS))
                        loaded.complete(Unit)
                    }
                }
                override fun decode(audio: FloatArray, finalSegment: Boolean): String {
                    val result = real.decode(audio, finalSegment)
                    transcript = result.trim()
                    if (finalSegment) finalPasses++ else attempts.add(transcript)
                    return result
                }
            }
        }, { microphone }, { main.post(it) })
        service.withVoice(session) {
            assertEquals("", ui { service.contents() })
            ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
            loaded.get(seconds, SECONDS)
            waitFor("listening with the installed model") {
                val labels = ArrayList<View>()
                view.findViewsWithText(labels, pack.title, View.FIND_VIEWS_WITH_TEXT)
                labels.any { it is TextView && it.isShown && it.text == pack.title }
            }
            checkpoint("ready")
            start.countDown()
            var previous = ""
            for (index in 1..2) {
                val interim = checkNotNull(attempts.poll(seconds, SECONDS))
                assertTrue("Expected two distinct edits", interim.isNotBlank() && interim != previous)
                waitFor("words in editor before Stop") {
                    view.showingPanel && view.keys.isShown &&
                        service.contents().equals(interim, ignoreCase = true)
                }
                previous = interim
                checkpoint("edit $index")
                resume.countDown()
            }
            assertTrue("Complete recording", clip.gate.await(30, SECONDS))
            ui { assertTrue(checkNotNull(view.button("Stop dictation")).performClick()) }
            assertTrue("Final window", finished.await(seconds, SECONDS))
            if (reuse) assertEquals("Stop repeated the last pass", 0, finalPasses)
            val words = transcript.lowercase().split(Regex("[^a-z]+")).toSet()
            assertTrue(words.intersect(setOf("alexander", "did", "not", "sit", "down")).size >= 3)
            waitFor("exactly one final transcript") {
                !view.showingPanel && service.contents().equals(transcript, ignoreCase = true)
            }
            checkpoint("committed finalPasses=$finalPasses")
        }
    }
}
