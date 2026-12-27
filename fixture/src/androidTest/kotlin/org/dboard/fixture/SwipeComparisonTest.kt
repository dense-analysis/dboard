// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/** Opt-in public gestures through a real IME. No editor words or paths
 * go into the report. Scores are paired by position in the input file. */
class SwipeComparisonTest : KeyboardFixture() {
    private class Point(val x: Float, val y: Float, val time: Long)
    private class Sample(val word: String, val before: String, val path: List<Point>)
    private val english = Regex("[A-Za-z]+(?:['-][A-Za-z]+)*")
    private var singleLetters = 0
    private var lastWords = 0
    private val delays = ArrayList<Long>()

    // Some keyboards draw their keys in a single accessibility node.
    // Opt in with Q, P and M centres from this device in screen pixels.
    private val measured = args.getString("compareKeys")?.let { coordinates ->
        val values = coordinates.split(',').map(String::toInt)
        require(values.size == 6)
        values.chunked(2).map { (x, y) -> Rect(x - 1, y - 1, x + 1, y + 1) }
    }

    private data class Layout(val area: Rect, val keys: List<Rect>)

    private fun layout(): Layout? {
        val root = keyboardRoot()?.takeIf { it.isVisibleToUser } ?: return null
        val area = Rect().also(root::getBoundsInScreen)
        val keys = measured ?: listOf("q", "p", "m").map { label ->
            val key = node(label) ?: return null
            Rect().also(key::getBoundsInScreen)
        }
        if (keys.any { it.isEmpty || !area.contains(it) }) return null
        val (q, p, m) = keys
        val width = (p.exactCenterX() - q.exactCenterX()) / 9f
        val height = (m.exactCenterY() - q.exactCenterY()) / 2f
        if (width <= 0 || height <= 0 || abs(p.exactCenterY() - q.exactCenterY()) >= .2f * height ||
            abs(m.exactCenterX() - q.exactCenterX() - 7.5f * width) >= .5f * width) return null
        if (measured != null && (width !in area.width() * .09f..area.width() * .11f ||
                q.exactCenterX() - area.left !in 1f..width || area.right - p.exactCenterX() !in 1f..width ||
                height * 2 !in width..4 * width)) return null
        return Layout(area, keys)
    }

    private fun keys(first: Boolean): List<Rect> {
        // A keyboard switch can move the window between reading Q and P.
        // Wait for two matching layouts before starting the first clock.
        var previous: Layout? = null
        waitFor("aligned Q, P and M in the selected IME") {
            val current = layout()
            val ready = current != null && (!first || current == previous)
            previous = current
            ready
        }
        return checkNotNull(previous).keys
    }

    // Use the same filtering before looking at either keyboard's answer.
    private fun sample(row: String, context: Boolean): Sample? {
        val cells = row.split('\t')
        val word = cells.first()
        val start = if (context) 2 else 1
        if (cells.size !in start + 3..start + 512 || word.length !in 2..32 || !english.matches(word)) return null
        val before = if (context) cells[1] else ""
        if (before.isNotEmpty()) {
            val history = before.trim().split(' ')
            if (history.size > 8 || history.any { !english.matches(it) || it.length > 32 }) return null
            require(before.endsWith(' '))
        }
        val path = cells.drop(start).map {
            val (x, y, t) = it.split(',')
            Point(x.toFloat(), y.toFloat(), t.toFloat().toLong())
        }
        val first = path.first()
        if (first.time != 0L || path.last().time !in 1..10_000 ||
            path.zipWithNext().any { (a, b) -> b.time < a.time } ||
            path.any { it.x !in 0f..1f || it.y !in -.1f..1.1f }) return null
        // Never start on the number row, Shift, Backspace or a toolbar.
        val inset = when {
            first.y !in 0f..1f -> return null
            first.y < 1f / 3 -> 0f
            first.y < 2f / 3 -> .05f
            else -> .15f
        }
        if (first.x !in inset..(1f - inset) ||
            path.none { hypot(10 * (it.x - first.x), 3 * (it.y - first.y)) >= .65f }) return null
        return Sample(word, before, path)
    }

    private fun replay(sample: Sample, first: Boolean): Char {
        main {
            val editor = activity.editor
            editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            editor.setText(sample.before)
            editor.setSelection(editor.length())
            val manager = activity.getSystemService(InputMethodManager::class.java)!!
            manager.restartInput(editor)
            manager.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
        }
        automation.waitForIdle(150, 10_000)
        val (q, p, m) = keys(first)
        val width = (p.exactCenterX() - q.exactCenterX()) / 9f
        val height = (m.exactCenterY() - q.exactCenterY()) / 2f
        check(main { activity.hasWindowFocus() && activity.editor.hasFocus() })
        val down = SystemClock.uptimeMillis()
        var latest = 0L
        for ((i, point) in sample.path.withIndex()) {
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                sample.path.lastIndex -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val at = down + point.time
            val delay = at - SystemClock.uptimeMillis()
            if (delay > 0) SystemClock.sleep(delay)
            val x = q.exactCenterX() + (10 * point.x - .5f) * width
            val y = q.exactCenterY() + (3 * point.y - .5f) * height
            // Injection itself can fall behind on an emulator. Keep the
            // original timestamps and report the worst delay per stroke.
            latest = maxOf(latest, SystemClock.uptimeMillis() - at)
            inject(MotionEvent.obtain(down, at, action, x, y, 0), synchronous = action == MotionEvent.ACTION_UP)
        }
        delays.add(latest)
        // Allow revisions and trailing spaces. A timeout is a miss and
        // remains in the pair, including for a cold model.
        val deadline = SystemClock.uptimeMillis() + if (first) 40_000 else 8_000
        var last = sample.before
        var changed = 0L
        do {
            val actual = main { activity.editor.text.toString() }
            val now = SystemClock.uptimeMillis()
            if (actual != last) {
                last = actual
                changed = now
            }
            if (actual != sample.before && now - changed >= 500) {
                // A keyboard without glide support can type just the key
                // under the lift point. Count this without logging text.
                if (actual.startsWith(sample.before, ignoreCase = true) &&
                    actual.substring(sample.before.length).trim().length == 1) singleLetters++
                val result = actual.trimEnd()
                // Detect a match obscured by an extra space or by a
                // change to the prompt. Still score the whole field.
                if (result.substringAfterLast(' ').equals(sample.word, ignoreCase = true)) lastWords++
                return if (result.equals(sample.before + sample.word, ignoreCase = true)) '1' else '0'
            }
            SystemClock.sleep(80)
        } while (now < deadline)
        return '-'
    }

    @Test fun firstChoices() {
        val ime = args.getString("compareIme")
        assumeTrue("Supply the selected IME package on an isolated profile", !ime.isNullOrBlank())
        val count = args.getString("compareCount")?.toInt() ?: 32
        require(count in 1..2048)
        openEditor(checkNotNull(ime))
        val context = args.getString("compareFile") == "true"
        val input = if (context) runner.targetContext.openFileInput("public-swipes.tsv")
            else runner.context.assets.open("gestures.tsv")
        val scores = StringBuilder()
        input.bufferedReader().useLines { rows ->
            rows.mapNotNull { sample(it, context) }.take(count).forEach { sample ->
                scores.append(replay(sample, scores.isEmpty()))
                if (scores.length == 1 || scores.length % 8 == 0) {
                    runner.sendStatus(0, Bundle().apply { putString("stream", "replayed=${scores.length}\n") })
                }
            }
        }
        assertTrue("No eligible gestures", scores.isNotEmpty())
        delays.sort()
        val median = (delays[delays.lastIndex / 2] + delays[delays.size / 2]) / 2.0
        val p95 = delays[(delays.size * 95 - 1) / 100]
        val summary = "strokes=${scores.length} first=${scores.count { it == '1' }} " +
            "timeout=${scores.count { it == '-' }} single=$singleLetters lastWord=$lastWords " +
            "delayMs=$median p95Ms=$p95 paired=$scores\n"
        runner.sendStatus(0, Bundle().apply { putString("stream", summary) })
    }
}
