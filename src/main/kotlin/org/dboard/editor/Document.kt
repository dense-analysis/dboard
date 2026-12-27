// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

/** Read and write only through the InputConnection belonging to this session. */
interface Editor {
    fun read(): Window?
    fun write(value: String): Boolean
    fun compose(value: String): Boolean = false
    fun composingRegion(start: Int, end: Int): Boolean = false
    fun writeSpeech(value: String): Boolean = write(value)
    fun finishComposition() {}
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
    fun matchesInput() = !hasContext || matches(96, 24, allowSelection = true)

    private fun matches(behind: Int, ahead: Int, allowSelection: Boolean = false): Boolean {
        val old = window ?: return false
        val current = editor.read() ?: return false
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

    /** Preview updates use Android composition. Any replacement of a
     * previously displayed draft must still match the entire draft. */
    internal fun speech(
        value: String, previous: String, final: Boolean, fix: SpellingChange? = null,
    ): Boolean {
        val extended = if (final && fix != null) (fix.typed + previous).takeIf(before::endsWith) else null
        val suffix = extended ?: previous
        if (!before.endsWith(suffix) || (hasContext &&
                !matches(maxOf(96, suffix.length), 24, allowSelection = previous.isEmpty()))) return false
        // A dictated word can supply the missing space after a typo.
        // Extend the span only for the first confirmed commit so cancelling
        // an interim result leaves the preceding word exactly as typed.
        if (extended != null && fix != null && !selection && right >= suffix.length &&
            editor.composingRegion(right - suffix.length, right)) {
            val corrected = fix.replacement + value
            if (!editor.writeSpeech(corrected)) return false
            applied(corrected, suffix, "")
            return true
        }
        // Some views finish the span between updates. Reclaim only the
        // verified text we just supplied, so that the next commit cannot
        // append a second copy when the composing mark has gone away.
        if (previous.isNotEmpty() && (right < previous.length ||
                !editor.composingRegion(right - previous.length, right))) {
            if (!final) return false
            // Some editors accept a first preview but refuse to mark it
            // again. Finish that span and recheck the exact suffix before
            // replacing it once, just as for a selected suggestion.
            editor.finishComposition()
            return put(value, previous)
        }
        val written = if (final) editor.writeSpeech(value) else editor.compose(value)
        // A remote InputConnection can acknowledge dispatch even when
        // its view ignores setComposingText. Keep the old cursor and
        // draft if a read still sees the exact pre-edit window. The
        // caller checks it again before falling back to a final commit.
        if (written && !final && previous != value && matches(512, 128)) return false
        if (written) applied(value, previous, "")
        return written
    }

    internal fun finishComposition() = editor.finishComposition()

    private fun applied(value: String, remove: String, tail: String) {
        val position = minOf(left, right)
        window = window?.let {
            Window((it.before.dropLast(remove.length) + value).takeLast(512), it.after.drop(tail.length))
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
        window = Window(combined.take(minOf(next, anchor)), combined.drop(maxOf(next, anchor)), selected.take(512))
        if (!extend && (before.length < 24 || after.length < 16)) refresh()
        return true
    }
}
