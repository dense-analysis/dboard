// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

class AndroidEditor(
    private val connection: InputConnection,
    private val keyEvents: Boolean = false,
    private val current: () -> Boolean,
) : Editor {
    private inline fun <T> attempt(fallback: T, run: InputConnection.() -> T): T {
        if (!current()) return fallback
        return try { connection.run() } catch (_: RuntimeException) { fallback }
    }

    override fun read() = attempt<Window?>(null) {
        if (Build.VERSION.SDK_INT >= 31) {
            val around = getSurroundingText(BEFORE_LIMIT, AFTER_LIMIT, 0)
            if (around != null) {
                val start = minOf(around.selectionStart, around.selectionEnd)
                val end = maxOf(around.selectionStart, around.selectionEnd)
                val value = around.text
                val offset = around.offset
                val position = if (offset >= 0) offset + around.selectionEnd else -1
                val selected = value.substring(start, minOf(start + BEFORE_LIMIT, end))
                return@attempt Window(value.substring(0, start), value.substring(end), selected, position)
            }
        }
        val before = getTextBeforeCursor(BEFORE_LIMIT, 0) ?: return@attempt null
        val after = getTextAfterCursor(AFTER_LIMIT, 0) ?: return@attempt null
        val selected = getSelectedText(0)
        Window(before.toString(), after.toString(), selected?.take(BEFORE_LIMIT)?.toString().orEmpty(),
            selectionKnown = selected != null)
    }

    override fun write(value: String) = attempt(false) {
        if (!keyEvents) return@attempt commitText(value, 1)
        if (value.isEmpty()) return@attempt backspace()
        val virtual = KeyCharacterMap.VIRTUAL_KEYBOARD
        val events = if (value.length <= 32) KeyCharacterMap.load(virtual).getEvents(value.toCharArray()) else null
        if (events != null) events.all { sendKeyEvent(it) }
        else sendKeyEvent(KeyEvent(SystemClock.uptimeMillis(), value, virtual, KeyEvent.FLAG_SOFT_KEYBOARD))
    }

    override fun writeSpeech(value: String, suffix: String, cursor: Int) = attempt(false) {
        if (suffix.isNotEmpty()) {
            // Only use an absolute range from the just-verified editor
            // snapshot. Otherwise replace relative to the cursor in a batch.
            if (Build.VERSION.SDK_INT >= 34 && cursor >= suffix.length) {
                return@attempt replaceText(cursor - suffix.length, cursor, value, 1, null)
            }
            return@attempt replace(suffix, value)
        }
        // Termux accepts commitText even in TYPE_NULL mode. Only retry
        // through keys on an explicit rejection by a raw editor.
        commitText(value, 1) || (keyEvents && value.isNotEmpty() && write(value))
    }

    override fun replace(suffix: String, value: String, tail: String) = attempt(false) {
        beginBatchEdit()
        try {
            if (!deleteSurroundingText(suffix.length, tail.length)) return@attempt false
            if (value.isEmpty() || commitText(value, 1)) return@attempt true
            commitText(suffix + tail, 1)
            false
        } finally {
            endBatchEdit()
        }
    }

    private fun key(code: Int) = attempt(false) {
        val down = sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) && down
    }

    override fun backspace() = key(KeyEvent.KEYCODE_DEL)

    override fun enter(action: Int): Boolean {
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            attempt(false) { performEditorAction(action) }) return true
        return key(KeyEvent.KEYCODE_ENTER)
    }

    override fun select(start: Int, end: Int) = attempt(false) { setSelection(start, end) }
}
