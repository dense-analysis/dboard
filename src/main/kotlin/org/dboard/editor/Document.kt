// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

internal const val BEFORE_LIMIT = 512
internal const val AFTER_LIMIT = 128

/** Read and write only through the InputConnection belonging to this session. */
interface Editor {
    fun read(): Window?
    fun write(value: String): Boolean
    fun writeSpeech(value: String, suffix: String, cursor: Int): Boolean =
        if (suffix.isEmpty()) write(value) else replace(suffix, value)
    fun replace(suffix: String, value: String, tail: String = ""): Boolean
    fun backspace(): Boolean
    fun enter(action: Int): Boolean
    fun select(start: Int, end: Int): Boolean
}

data class Window(
    val before: String, val after: String, val selected: String = "", val cursor: Int = -1,
    val selectionKnown: Boolean = true,
)

internal data class SpellingChange(val typed: String, val replacement: String)
internal data class SpeechTarget(val start: Int, val end: Int, val text: String)

class Document(
    private val editor: Editor,
    private val field: Field,
    start: Int,
    end: Int,
) {
    private var left = start
    private var right = end
    private var window: Window? = null
    private val pending = ArrayDeque<Pair<Int, Int>>()
    val hasContext get() = window != null
    val before get() = window?.before.orEmpty()
    val after get() = window?.after.orEmpty()
    val selection get() = left != right
    val cursor get() = right
    private var selected = ""
    var version = 0L
        private set

    init { refresh() }

    fun refresh() {
        window = if (!field.sensitive && !field.digits && !field.keyEvents && !field.terminal) editor.read() else null
        window?.let {
            if (it.selectionKnown && it.selected.isEmpty() && it.cursor >= 0) {
                left = it.cursor
                right = it.cursor
            }
        }
        selected = ""
        version++
    }

    // Android can coalesce selection callbacks from several consecutive commits.
    fun selectionChanged(start: Int, end: Int): Boolean {
        val acknowledged = pending.indexOf(start to end)
        if (acknowledged >= 0) {
            repeat(acknowledged + 1) { pending.removeFirst() }
            return false
        }
        if (start == left && end == right) return false
        pending.clear()
        left = start
        right = end
        refresh()
        return true
    }

    private fun moved(start: Int, end: Int = start) {
        left = start
        right = end
        if (start >= 0 && end >= 0) pending.addLast(start to end)
        if (pending.size > 32) pending.removeFirst()
        version++
    }

    fun matches(): Boolean = matches(96, 24)

    // Explicit input can replace the original selection. A write-only editor
    // has only the session and selection callbacks to guard a delayed result.
    fun matchesInput(previous: String = "") = matchesInput(previous, readWindow())

    private fun readWindow() = if (hasContext) editor.read() else null

    private fun matchesInput(previous: String, current: Window?) = before.endsWith(previous) &&
        (!hasContext || matches(maxOf(96, previous.length), 24, previous.isEmpty(), current))

    private fun matches(
        behind: Int, ahead: Int, allowSelection: Boolean = false,
        current: Window? = readWindow(),
    ): Boolean {
        val old = window ?: return false
        if (current == null) return false
        if (current.cursor >= 0 && right >= 0 && current.cursor != right) return false
        if (selection && !allowSelection) return false
        // Some address bars expose both sides of a selection but do
        // not implement getSelectedText. Allow only explicit recognition,
        // with both reads agreeing and no intervening selection callback.
        val withheld = selection && allowSelection && !old.selectionKnown && !current.selectionKnown
        return (withheld || old.selected.isNotEmpty() == selection) && current.selected == old.selected &&
            current.before.endsWith(old.before.takeLast(behind)) &&
            current.after.startsWith(old.after.take(ahead)) &&
            (old.before.length >= behind || old.before == current.before) &&
            (old.after.length >= ahead || old.after == current.after)
    }

    fun put(value: String, remove: String = "", tail: String = ""): Boolean {
        val replacing = remove.isNotEmpty() || tail.isNotEmpty()
        if (replacing && (!before.endsWith(remove) || !after.startsWith(tail) ||
            !matches(maxOf(96, remove.length), maxOf(24, tail.length)))) return false
        val done = if (replacing) editor.replace(remove, value, tail) else editor.write(value)
        if (!done) {
            refresh()
            return false
        }
        applied(value, remove, tail)
        return true
    }

    /** Only replace a selection live if Cancel can restore it in full. */
    internal fun speechTarget(): SpeechTarget? {
        val original = window ?: return null
        val start = minOf(left, right)
        if (start < before.length || maxOf(left, right) - start != original.selected.length) return null
        if (start > 0 && before.isEmpty()) return null
        if (selection && !original.selectionKnown) return null
        return SpeechTarget(left, right, original.selected)
    }

    internal fun reselect(target: SpeechTarget): Boolean {
        if (!editor.select(target.start, target.end)) return false
        moved(target.start, target.end)
        refresh()
        return selection && window?.selected == target.text
    }

    /** Commit the changed suffix of this window. Even a pure append must
     * still belong to the same field, cursor and preceding hypothesis. */
    internal fun speech(value: String, previous: String, verify: Boolean): Boolean {
        val current = readWindow()
        if (!matchesInput(previous, current)) return false
        if (previous == value) return true
        var shared = 0
        while (shared < previous.length && shared < value.length) {
            val end = previous.nextCluster(shared)
            if (value.nextCluster(shared) != end || !previous.regionMatches(shared, value, shared, end - shared)) break
            shared = end
        }
        val remove = previous.substring(shared)
        val add = value.substring(shared)
        if (!editor.writeSpeech(add, remove, current?.cursor ?: -1)) return false
        // A remote editor can acknowledge dispatch before a read sees
        // the edit. Recheck a stale snapshot once, without writing again.
        fun unchanged(read: Window?) =
            matches(BEFORE_LIMIT, AFTER_LIMIT, allowSelection = true, current = read)
        var result = if (verify) editor.read() else null
        if (verify && unchanged(result)) {
            result = editor.read()
            if (unchanged(result)) {
                // With a bounded read and no absolute cursor, inserting a
                // repeated phrase can look identical to an ignored edit.
                // Invalidate the destination instead of trying it twice.
                if (result?.cursor == -1 && !selection && (right > before.length || before.length == BEFORE_LIMIT)) {
                    val expected = (before.dropLast(remove.length) + add).takeLast(before.length)
                    if (before.endsWith(expected)) refresh()
                }
                return false
            }
        }
        applied(add, remove, "")
        if (verify) {
            // Shortening a long guess can reveal older text that had
            // fallen outside our read. Verify the part we know, then
            // retain the newly visible context for the next revision.
            val known = if (right > before.length) before.length else BEFORE_LIMIT
            if (!matches(known, 24, current = result)) {
                refresh()
                return false
            }
            window = result
        }
        return true
    }

    private fun applied(value: String, remove: String, tail: String) {
        val position = minOf(left, right)
        window = window?.let {
            Window((it.before.dropLast(remove.length) + value).takeLast(BEFORE_LIMIT), it.after.drop(tail.length))
        }
        selected = ""
        moved(if (position < 0) -1 else (position + value.length - remove.length).coerceAtLeast(0))
    }

    fun erase(): Boolean {
        if (selection) return put("")
        if (before.isEmpty()) {
            val ok = editor.backspace()
            refresh()
            if (ok && right > 0 && (window?.cursor ?: -1) < 0) moved(right - 1)
            return ok
        }
        val start = before.previousCluster()
        return put("", before.substring(start))
    }

    fun enter(): Boolean = editor.enter(field.action)

    /** Move a collapsed cursor, or extend/shrink from a stable selection anchor. */
    fun move(steps: Int, extend: Boolean): Boolean {
        if (right < 0 || steps == 0) return false
        if (selection && selected.isEmpty()) {
            val point = if (steps < 0) minOf(left, right) else maxOf(left, right)
            if (!editor.select(point, point)) return false
            moved(point)
            refresh()
            return true
        }
        val combined = before + selected + after
        val base = minOf(left, right) - before.length
        val here = right - base
        var next = here
        repeat(kotlin.math.abs(steps).coerceAtMost(40)) {
            next = if (steps < 0) combined.previousCluster(next) else combined.nextCluster(next)
        }
        if (next == here || base + next < 0) return false
        val anchor = if (extend) left - base else next
        if (!editor.select(base + anchor, base + next)) return false
        moved(base + anchor, base + next)
        selected = combined.substring(minOf(next, anchor), maxOf(next, anchor))
        window = Window(combined.take(minOf(next, anchor)), combined.drop(maxOf(next, anchor)), selected.take(BEFORE_LIMIT))
        if (!extend && (before.length < 24 || after.length < 16)) refresh()
        return true
    }
}
