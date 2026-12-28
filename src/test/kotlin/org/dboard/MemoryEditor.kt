// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.editor.*

/** Bounded reads and independent selection endpoints, as in AndroidEditor. */
internal class MemoryEditor(var text: String = "") : Editor {
    var left = text.length
    var right = left
    var reads = 0
    var accepts = true
    var readable = true
    var withholdSelection = false
    var reportCursor = true
    var ignoreSelection = false
    var ignoreNextMove = false
    var ignoreNextEdit = false
    var rejectNextEdit = false
    var delayNextEdit = false
    private var stale: Window? = null
    val speechWrites = mutableListOf<String>()
    val replacements = mutableListOf<Pair<String, String>>()
    var action = -1
    override fun read(): Window? {
        reads++
        if (!readable) return null
        stale?.let { stale = null; return it }
        val start = minOf(left, right)
        val end = maxOf(left, right)
        return Window(text.take(start).takeLast(BEFORE_LIMIT), text.drop(end).take(AFTER_LIMIT),
            if (withholdSelection) "" else text.substring(start, end).take(BEFORE_LIMIT),
            if (reportCursor) right else -1, !withholdSelection)
    }
    override fun write(value: String): Boolean {
        if (!accepts) return false
        val start = minOf(left, right)
        text = text.replaceRange(start, maxOf(left, right), value)
        return select(start + value.length, start + value.length)
    }
    override fun writeSpeech(value: String, suffix: String, cursor: Int): Boolean {
        if (cursor >= 0) check(cursor == right)
        if (suffix.isNotEmpty()) return replace(suffix, value)
        if (!accepts || rejectNextEdit) { rejectNextEdit = false; return false }
        if (ignoreNextEdit) { ignoreNextEdit = false; return true }
        if (delayNextEdit) { stale = read(); delayNextEdit = false }
        speechWrites.add(value)
        return write(value)
    }
    override fun replace(suffix: String, value: String, tail: String): Boolean {
        if (!accepts || rejectNextEdit) { rejectNextEdit = false; return false }
        if (ignoreNextEdit) { ignoreNextEdit = false; return true }
        if (delayNextEdit) { stale = read(); delayNextEdit = false }
        replacements.add(suffix to value)
        check(left == right && text.take(left).endsWith(suffix))
        check(text.drop(right).startsWith(tail))
        left -= suffix.length
        right += tail.length
        return write(value)
    }
    override fun backspace(): Boolean {
        left = (left - 1).coerceAtLeast(0)
        return write("")
    }
    override fun enter(action: Int): Boolean { this.action = action; return true }
    override fun select(start: Int, end: Int): Boolean {
        require(start in 0..text.length && end in 0..text.length)
        if (ignoreNextMove) { ignoreNextMove = false; return true }
        if (ignoreSelection && start != end) return true
        left = start
        right = end
        return true
    }
}
