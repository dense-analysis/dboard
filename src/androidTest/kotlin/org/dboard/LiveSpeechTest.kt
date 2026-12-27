// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inspector.WindowInspector
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.editor.Kind
import org.dboard.keyboard.Key
import org.dboard.keyboard.Keyboard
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
 * app. Replace the recorder and decoder in the test process only. */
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

    private class Clip(bytes: ByteArray) : AudioStream {
        private val audio = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        private val stopped = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val gate = CountDownLatch(1)
        override fun read(frame: ShortArray): Boolean {
            check(ready.await(10, SECONDS))
            if (audio.position() >= 90 * Segments.FRAME) {
                gate.countDown()
                check(stopped.await(60, SECONDS))
                return false
            }
            for (i in frame.indices) frame[i] = (audio.get() * 32767).toInt().toShort()
            return true
        }
        override fun stop() = stopped.countDown()
        override fun close() = stop()
    }

    private fun Board.contents(): String {
        val connection = checkNotNull(currentInputConnection)
        return connection.getTextBeforeCursor(128, 0)?.toString().orEmpty() +
            connection.getSelectedText(0)?.toString().orEmpty() + connection.getTextAfterCursor(128, 0)?.toString().orEmpty()
    }

    @Test fun separateEditorReceivesSpeechExactlyOnce() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveSpeech") == "true")
        assertEquals(PackageManager.PERMISSION_GRANTED, app.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        val data = runner.context.assets.open("4446-2275-0004.f32").use { it.readBytes() }
        val field = Board::class.java.getDeclaredField("voice").apply { isAccessible = true }
        val fixture = "org.dboard.fixture"
        for (mode in listOf("text", "search", "address", "raw", "number")) {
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
                // No broadcast, intent extra or test audio path in the IME.
                val previous = ui { field.get(service).also { field.set(service, session) } }
                try {
                    ui { assertTrue(checkNotNull(view.button("Dictate")).performClick()) }
                    assertTrue("Capture in $mode", clip.gate.await(20, SECONDS))
                    if (live) waitFor("interim words") { service.contents() == "Teh short" }
                    else assertEquals(initial, ui { service.contents() })
                    val action = if (cancel) "Cancel dictation" else "Stop and insert"
                    ui { assertTrue(checkNotNull(view.button(action)).performClick()) }
                    val expected = if (cancel) initial else if (live) "The short film" else "short film"
                    waitFor("final edit in $mode, cancel=$cancel") {
                        !view.showingPanel && service.contents() == expected
                    }
                    if (live && !cancel) {
                        ui { service.key(Key("s"), 0f, 0f, SystemClock.uptimeMillis()) }
                        waitFor("typing after speech") { service.contents() == "The short film s" }
                    }
                } finally {
                    ui { field.set(service, previous); session.close() }
                }
            }
        }
    }
}
