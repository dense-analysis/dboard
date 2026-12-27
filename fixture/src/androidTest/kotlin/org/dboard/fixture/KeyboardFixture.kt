// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Button
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import java.util.concurrent.FutureTask

/** Only inject into the selected test keyboard while the fixture has focus. */
abstract class KeyboardFixture {
    private lateinit var packageName: String
    protected val runner = InstrumentationRegistry.getInstrumentation()
    protected val args = InstrumentationRegistry.getArguments()
    protected val automation get() = runner.uiAutomation
    protected lateinit var activity: EditorActivity

    protected fun <T> main(action: () -> T): T {
        val result = FutureTask(action)
        runner.runOnMainSync(result)
        return result.get()
    }

    protected fun waitFor(reason: String, seconds: Int = 60, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + seconds * 1000L
        do {
            if (condition()) return
            SystemClock.sleep(90)
        } while (SystemClock.uptimeMillis() < until)
        fail("Timed out waiting for $reason")
    }

    protected fun keyboardRoot(): AccessibilityNodeInfo? {
        val window = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        return window?.root?.takeIf { it.packageName == packageName }
    }

    protected fun node(label: String): AccessibilityNodeInfo? {
        val root = keyboardRoot() ?: return null
        return root.findAccessibilityNodeInfosByText(label).firstOrNull {
            it.isVisibleToUser && (label.equals(it.contentDescription?.toString(), ignoreCase = true) ||
                label.equals(it.text?.toString(), ignoreCase = true))
        }
    }

    protected fun bounds(key: String): Rect {
        var target: Rect? = null
        waitFor("key $key") {
            target = node(key)?.let { item -> Rect().also(item::getBoundsInScreen) }
            target?.isEmpty == false
        }
        return checkNotNull(target)
    }

    protected fun button(name: String) {
        assertTrue(main { activity.window.decorView.findViewWithTag<Button>(name).performClick() })
    }

    protected fun expect(text: String) {
        waitFor("editor update") { main { activity.editor.text.toString() == text } }
    }

    protected fun inject(event: MotionEvent, synchronous: Boolean = false) {
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            assertTrue("Event rejected", automation.injectInputEvent(event, synchronous))
        } finally {
            event.recycle()
        }
    }

    protected fun openEditor(ime: String) {
        packageName = ime
        assumeTrue("Run on a dedicated test profile with -e liveIme true", args.getString("liveIme") == "true")
        val context = runner.targetContext
        val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        assertEquals("Select the requested keyboard first", ime, ComponentName.unflattenFromString(current)?.packageName)
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val intent = Intent(context, EditorActivity::class.java)
            .putExtra("images", args.getString("images") == "true")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        activity = runner.startActivitySync(intent) as EditorActivity
        waitFor("editor focus") { main { activity.hasWindowFocus() } }
        button("Text")
    }

    @After fun close() {
        if (::activity.isInitialized) main { activity.finishAndRemoveTask() }
    }
}
