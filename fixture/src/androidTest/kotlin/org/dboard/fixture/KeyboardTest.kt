// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.PointF
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.FutureTask

/** Runs in the editor's UID. The IME receives real remote InputConnection and touch events. */
class KeyboardTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val automation get() = runner.uiAutomation
    private lateinit var activity: EditorActivity

    private fun <T> main(action: () -> T): T {
        val result = FutureTask(action)
        runner.runOnMainSync(result)
        return result.get()
    }

    private fun waitFor(reason: String, seconds: Int = 60, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + seconds * 1000L
        do {
            if (condition()) return
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis() < until)
        fail("Timed out waiting for $reason")
    }

    private fun node(label: String): AccessibilityNodeInfo? {
        val window = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val root = window?.root ?: return null
        if (root.packageName != "org.dboard") return null
        return root.findAccessibilityNodeInfosByText(label).firstOrNull {
            it.isVisibleToUser && (label.equals(it.contentDescription?.toString(), ignoreCase = true) ||
                label.equals(it.text?.toString(), ignoreCase = true))
        }
    }

    private fun bounds(key: String): Rect {
        var target: Rect? = null
        waitFor("key $key") {
            target = node(key)?.let { item -> Rect().also(item::getBoundsInScreen) }
            target?.isEmpty == false
        }
        return checkNotNull(target)
    }

    private fun button(name: String) {
        assertTrue(main { activity.window.decorView.findViewWithTag<Button>(name).performClick() })
    }

    private fun expect(text: String) {
        waitFor("editor update") { main { activity.editor.text.toString() == text } }
    }

    private fun inject(event: MotionEvent, synchronous: Boolean = false) {
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("Event rejected", automation.injectInputEvent(event, synchronous))
        } finally {
            event.recycle()
        }
    }

    private fun tap(key: String) = tap(bounds(key))

    private fun tap(rect: Rect) {
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            inject(MotionEvent.obtain(time, time + action, action, rect.exactCenterX(), rect.exactCenterY(), 0),
                synchronous = action == MotionEvent.ACTION_UP)
        }
    }

    private fun hold(key: String, drop: PointF? = null) {
        val rect = bounds(key)
        val start = SystemClock.uptimeMillis()
        val from = PointF(rect.exactCenterX(), rect.exactCenterY())
        fun send(action: Int, point: PointF) {
            inject(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point.x, point.y, 0),
                synchronous = true)
        }
        send(MotionEvent.ACTION_DOWN, from)
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout().coerceAtLeast(350) + 200L)
        if (drop != null) send(MotionEvent.ACTION_MOVE, drop)
        send(MotionEvent.ACTION_UP, drop ?: from)
    }

    @Before fun open() {
        assumeTrue("Run on a dedicated test profile with -e liveIme true", args.getString("liveIme") == "true")
        val context = runner.targetContext
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        assertEquals("Select DBoard first", "org.dboard", ComponentName.unflattenFromString(current)?.packageName)
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val intent = Intent(context, EditorActivity::class.java)
            .putExtra("images", args.getString("images") == "true")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity = runner.startActivitySync(intent) as EditorActivity
        waitFor("editor focus") { main { activity.hasWindowFocus() } }
        button("Text")
        bounds("Space")
    }

    @After fun close() {
        if (::activity.isInitialized) main { activity.finishAndRemoveTask() }
    }

    @Test fun switchingKeyboardsKeepsServiceProcessAlive() {
        assumeTrue("Opt in on the AOSP test emulator", args.getString("switchIme") == "true")
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
            automation.executeShellCommand(command)
        ).bufferedReader().use { it.readText().trim() }

        val other = "com.android.inputmethod.latin/.LatinIME"
        val board = "org.dboard/.Board"
        assertTrue("Enable LatinIME first", other in shell("ime list -s").lines())
        val pid = shell("pidof org.dboard")
        assertTrue(pid.isNotEmpty())
        tap("t")
        expect("T")
        try {
            repeat(3) {
                shell("ime set $other")
                waitFor("LatinIME") {
                    automation.windows.any {
                        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                            it.root?.packageName == "com.android.inputmethod.latin"
                    }
                }
                shell("ime set $board")
                bounds("Space")
                assertEquals("DBoard process restarted", pid, shell("pidof org.dboard"))
            }
            tap("h")
            expect("Th")
        } finally {
            shell("ime set $board")
        }
    }

    @Test fun emojiSearchAndPrivateRecents() {
        assumeTrue("This test clears recent emoji", args.getString("emoji") == "true")
        tap(",")
        expect(",")
        tap("Backspace")
        expect("")
        hold(",")
        tap("Search emoji")
        for (c in "cax") tap(c.toString())
        tap("Delete search character")
        tap("t")
        bounds("cat")
        expect("")
        tap("cat")
        expect("🐈")
        tap("Back")
        tap("Back")
        hold(",")
        bounds("Clear recent emoji")
        bounds("cat")
        tap("Back")
        button("Private")
        bounds("Settings")
        hold(",")
        bounds("Search emoji")
        assertNull(node("Clear recent emoji"))
        assertNull(node("Recent emoji"))
        tap("Back")
        button("Text")
        bounds("Clipboard")
        hold(",")
        bounds("cat")
        tap("Clear recent emoji")
        waitFor("recent emoji cleared") { node("Clear recent emoji") == null }
        tap("Back")
        tap("t")
        expect("T")
    }

    @Test fun holdShiftForCapitals() {
        tap("a")
        expect("A")
        val shift = bounds("Shift")
        val letters = "bcd".map { bounds(it.toString()) }
        val start = SystemClock.uptimeMillis()
        val fingers = Array(2) { i -> MotionEvent.PointerProperties().apply {
            id = i
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        fun point(rect: Rect) = MotionEvent.PointerCoords().apply {
            x = rect.exactCenterX()
            y = rect.exactCenterY()
            pressure = 1f
        }
        fun send(action: Int, letter: Rect? = null) {
            val points = if (letter == null) arrayOf(point(shift)) else arrayOf(point(shift), point(letter))
            val index = points.lastIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            inject(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action or index, points.size,
                fingers, points, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0),
                synchronous = action != MotionEvent.ACTION_POINTER_DOWN)
        }
        send(MotionEvent.ACTION_DOWN)
        for (letter in letters) {
            send(MotionEvent.ACTION_POINTER_DOWN, letter)
            send(MotionEvent.ACTION_POINTER_UP, letter)
        }
        expect("ABCD")
        send(MotionEvent.ACTION_UP)
        tap("e")
        expect("ABCDe")
        hold("Shift")
        bounds("Caps lock on")
        tap("f")
        tap("g")
        tap("Caps lock on")
        tap("h")
        expect("ABCDeFGh")
    }

    @Test fun correctionUndoAndNextWord() {
        tap("t")
        expect("T")
        tap("e")
        tap("h")
        expect("Teh")
        bounds("The")
        tap("Space")
        expect("The ")
        tap("Backspace")
        expect("Teh")
        tap("Space")
        expect("Teh ")
        button("Text")
        for (c in "thank") tap(c.toString())
        tap("Space")
        expect("Thank ")
        tap("you")
        expect("Thank you")
    }

    @Test fun imagePasteAndDismissal() {
        assumeTrue("Enable the rich editor with -e images true", args.getString("images") == "true")
        val clipboard = activity.getSystemService(ClipboardManager::class.java)!!
        button("Copy image")
        bounds("Paste image")
        assertEquals(0, main { activity.receivedImages })
        tap("Dismiss image preview")
        waitFor("preview dismissal") { node("Paste image") == null }
        button("Copy image")
        tap("Paste image")
        waitFor("original image") { main { activity.receivedImages == 1 } }
        assertEquals(Picture.uri, main { clipboard.primaryClip?.getItemAt(0)?.uri })
        expect("")
        button("Copy image")
        bounds("Paste image")
        button("Sensitive image")
        waitFor("sensitive replacement") { node("Paste image") == null }
        button("Copy image")
        bounds("Paste image")
        tap("t")
        expect("T")
        assertNull(node("Paste image"))
        button("Private")
        bounds("Settings")
        button("Copy image")
        SystemClock.sleep(700)
        assertNull(node("Paste image"))
        button("Only text")
        bounds("Clipboard")
        button("Copy image")
        SystemClock.sleep(700)
        assertNull(node("Paste image"))
        button("Images")
        bounds("Paste image")
        button("Copy")
        waitFor("text replacement") { node("Paste image") == null }
        assertEquals(1, main { activity.receivedImages })
    }

    @Test fun clipboardAndSystemPaste() {
        val clipboard = activity.getSystemService(ClipboardManager::class.java)!!
        val clean = "https://youtu.be/abc?t=45"
        val raw = "https://youtu.be/abc?si=tracking&t=45"
        fun current() = main { clipboard.primaryClip?.getItemAt(0)?.text?.toString() }
        val cleaning = args.getString("clean") != "disabled"
        val expected = if (cleaning) clean else raw
        button("Copy")
        waitFor("system clipboard") { current() == expected }
        if (!cleaning) SystemClock.sleep(1500)
        assertTrue(current() == expected)
        val description = main { clipboard.primaryClipDescription!! }
        assertEquals("Test clip", description.label)
        assertEquals(73, description.extras?.getInt("org.dboard.fixture"))
        button("Paste")
        expect(expected)
        button("Clear")
        button("Sensitive")
        waitFor("sensitive clip") { current() == raw }
        SystemClock.sleep(1500)
        assertTrue(current() == raw)
        button("Paste")
        expect(raw)
        tap("Clipboard")
        bounds("Back to keys")
        assertNull(node(raw))
        tap("Back to keys")
        bounds("Space")
    }

    @Test fun privatePasswordAndNumericFields() {
        bounds("Dictate")
        button("Search")
        bounds("Search")
        bounds("Dictate")
        button("Private")
        bounds("Settings")
        assertNull(node("Clipboard"))
        bounds("Dictate")
        button("Password")
        bounds("'")
        assertNull(node("Clipboard"))
        bounds("Dictate")
        tap("t")
        tap("e")
        tap("h")
        tap("Space")
        expect("teh ")
        button("Number")
        bounds("4")
        assertNull(node("Dictate"))
        assertNull(node("q"))
        tap("4")
        tap("2")
        expect("42")
        button("Text")
        bounds("Clipboard")
        bounds("Dictate")
    }

    private fun swipeThe() {
        val word = runner.context.assets.open("gestures.tsv").bufferedReader().use { it.readLine() }
        val q = bounds("q")
        val width = bounds("p").right - q.left
        val height = bounds("m").bottom - q.top
        val data = word.split('\t').drop(1).map { it.split(',').map(String::toFloat) }
        val down = SystemClock.uptimeMillis() - data.last()[2].toLong()
        fun point(index: Int, action: Int): MotionEvent {
            val (x, y, t) = data[index]
            return MotionEvent.obtain(down, down + t.toLong(), action, q.left + x * width, q.top + y * height, 0)
        }
        val first = point(0, MotionEvent.ACTION_DOWN)
        val move = point(1, MotionEvent.ACTION_MOVE)
        for (i in 2 until data.lastIndex) {
            val (x, y, t) = data[i]
            move.addBatch(down + t.toLong(), q.left + x * width, q.top + y * height, 1f, 1f, 0)
        }
        val last = point(data.lastIndex, MotionEvent.ACTION_UP)
        inject(first)
        inject(move)
        inject(last, synchronous = true)
    }

    @Test fun swipeInSearchAndPasswordFields() {
        assumeTrue(args.getString("swipe") == "required")
        button("Search")
        bounds("Search")
        bounds("Dictate")
        swipeThe()
        expect("the")
        button("Password")
        bounds("'")
        bounds("Dictate")
        swipeThe()
        expect("the")
        assertNull(node("Clipboard"))
    }

    @Test fun swipeFromRecordedTrajectory() {
        assumeTrue(args.getString("swipe") == "required")
        swipeThe()
        try {
            expect("The")
        } catch (failure: AssertionError) {
            val length = main { activity.editor.text.length }
            throw AssertionError("Swipe result differed, character count=$length", failure)
        }
        tap("Backspace")
        expect("Th")
        tap("The")
        expect("The")
        tap("Backspace")
        expect("Th")
    }

    @Test fun dragSuggestionToBin() {
        val mode = args.getString("forget")
        assumeTrue("This hides a suggestion on the test profile", mode == "true" || mode == "verify")
        for (c in "fuc") tap(c.toString())
        if (mode == "true") {
            val suggestion = bounds("Fuck")
            val centre = bounds("Space").exactCenterX()
            val y = suggestion.top - 114f * runner.targetContext.resources.displayMetrics.density
            hold("Fuck", PointF(centre / 3, y))
            expect("Fuc")
            bounds("Fuck")
            hold("Fuck", PointF(centre, y))
            expect("Fuc")
            waitFor("removed suggestion") { node("Fuck") == null }
            tap("Backspace")
            tap("c")
        }
        bounds("Fuc")
        waitFor("replacement suggestions") { node("Fuchs") != null }
        assertNull(node("Fuck"))
        tap("k")
        tap("Space")
        expect("Fuck ")
        // The transparent part of the IME window must still pass taps to the editor app.
        val clear = main {
            val view = activity.window.decorView.findViewWithTag<Button>("Clear")
            val xy = IntArray(2)
            view.getLocationOnScreen(xy)
            Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
        }
        tap(clear)
        expect("")
    }

    @Test fun alternativesReplaceWordAcrossCursor() {
        main {
            activity.editor.setText("A teh!")
            activity.editor.setSelection(3)
        }
        bounds("teh")
        tap("the")
        expect("A the!")
    }
}
