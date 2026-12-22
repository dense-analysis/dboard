// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.os.Bundle
import android.os.Debug
import android.os.SystemClock.elapsedRealtime
import android.view.View
import android.view.inputmethod.BaseInputConnection
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.editor.AndroidEditor
import org.dboard.editor.Document
import org.dboard.editor.Field
import org.dboard.editor.Typing
import org.dboard.language.Gesture
import org.dboard.language.LanguageWorker
import org.dboard.language.Vocabulary
import org.dboard.models.Pack
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit.SECONDS

/** Opt-in long run with a real model, a local editor and disposable learning. */
class SwipeSessionTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext.applicationContext as DBoardApp

    private fun <T> main(action: () -> T): T {
        val task = FutureTask(action)
        runner.runOnMainSync(task)
        return task.get()
    }

    @Test fun sustainedSwiping() {
        val args = InstrumentationRegistry.getArguments()
        val minutes = args.getString("swipeMinutes")?.toInt() ?: 0
        val recovery = args.getString("swipeRecovery") == "true"
        assumeTrue(minutes > 0 || recovery)
        val ready = CountDownLatch(1)
        main { app.inspectModels { ready.countDown() } }
        assertTrue(ready.await(30, SECONDS))
        val options = main {
            check(app.ready && app.options.swipe && Pack.SWIPE in app.installed) {
                "Enable Swipe typing and install the English pack"
            }
            app.options
        }
        val paths = runner.context.assets.open("gestures.tsv").bufferedReader().useLines { lines ->
            lines.map { line ->
                val points = line.split('\t').drop(1).map { it.split(',').map(String::toFloat) }
                fun axis(i: Int) = FloatArray(points.size) { points[it][i] }
                Gesture(axis(0), axis(1), axis(2))
            }.toList()
        }
        val worker = LanguageWorker(app)
        val field = Field()
        val session = main {
            val connection = BaseInputConnection(View(app), true)
            val document = Document(AndroidEditor(connection) { true }, field, 0, 0)
            worker.prepare(options.language, field.personal)
            Typing(document, field, options, Vocabulary {}, worker) {}.apply { start() }
        }
        try {
            val start = elapsedRealtime()
            val duration = minutes * 60_000L
            var count = 0
            var nextReport = 0L
            do {
                val committed = CompletableFuture<Boolean>()
                main {
                    // Exercise both the model timeout and idle memory trim
                    // paths without having to exhaust the device's memory.
                    if (recovery && count == 1) {
                        worker.cancelSwipe(reopen = true)
                        session.cancelPending()
                        assertTrue(worker.openingSwipe)
                    }
                    if (recovery && count == 2) worker.release()
                    worker.prepare(options.language, field.personal)
                    session.wordSwipe(paths[count % paths.size]) { committed.complete(it) }
                }
                assertTrue("Swipe $count failed", committed.get(30, SECONDS))
                count++
                if (count % 5 == 0) main {
                    val before = session.doc.before
                    session.backspace()
                    assertEquals(before.dropLast(1), session.doc.before)
                    session.type("s", elapsedRealtime())
                    session.type(" ", elapsedRealtime())
                    assertTrue(session.doc.matches())
                }
                val elapsed = elapsedRealtime() - start
                if (elapsed >= nextReport || elapsed >= duration) {
                    val heap = Debug.getNativeHeapAllocatedSize() / 1024
                    runner.sendStatus(0, Bundle().apply {
                        putString("stream", "swipes=$count elapsedMs=$elapsed nativeKiB=$heap\n")
                    })
                    nextReport = elapsed + 60_000L
                }
            } while (elapsed < duration || (recovery && count < 3))
        } finally {
            main { session.close(); worker.close() }
        }
    }
}
