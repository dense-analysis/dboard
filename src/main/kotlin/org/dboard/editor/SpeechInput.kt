// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

internal enum class SpeechEnd { INSERTED, PARTIAL, CANCELLED, CHANGED }

/** One destination for a recording. Live editors already contain every
 * confirmed window. Only the current window can still change. */
internal class SpeechInput(
    private val doc: Document,
    field: Field,
    private val gap: String,
    private val capital: Boolean,
    private val current: () -> Boolean,
    private val fix: SpellingChange? = null,
    private val done: (SpeechEnd) -> Unit,
) {
    private val target = if (field.liveSpeech) doc.speechTarget() else null
    private val tail = if (field.wordSpacing && doc.after.firstOrNull()?.isLetterOrDigit() == true) " " else ""
    private val singleLine = !field.multiline || field.terminal || field.keyEvents
    private var delayed = if (target == null) StringBuilder() else null
    private var anchor = doc.version
    private var shown = ""
    private var inserted = false
    private var closed = false
    val live get() = delayed == null

    private fun valid() = !closed && current() && doc.version == anchor

    private fun format(text: String): String {
        if (text.isEmpty()) return ""
        val clean = if (singleLine) text.replace(CONTROLS, " ") else text
        if (inserted) return clean
        val prefix = if (clean.first() in ".,?!:;") "" else gap
        return prefix + clean.formatted(capital)
    }

    /** The decoder supplies the space, if any, between windows. A partial
     * replaces its predecessor. A final closes that window immediately. */
    fun segment(text: String, final: Boolean, following: String = ""): Boolean {
        if (!valid()) return false
        delayed?.let {
            if (final) it.append(text)
            return true
        }
        if (!final && text.isBlank()) return true
        if (apply(text, final, following)) return true
        // An editor may accept dispatch but ignore the edit. Fall back
        // only while the original destination and shown text still match.
        if (final || !valid() || !doc.matchesInput(shown)) return false
        delayed = StringBuilder()
        return true
    }

    private fun apply(text: String, final: Boolean, following: String = ""): Boolean {
        if (text.isEmpty()) return !final || discardWindow()
        // A preview can extend beyond the quiet point chosen for a cut.
        // Carry only words that were actually visible in this editor.
        val remainder = if (following.isNotEmpty() && shown.endsWith(following + tail)) following else ""
        val value = format(text) + remainder + tail
        // Leave room for the preceding typed word and a spelling fix.
        if (!final && (shown == value || value.length > BEFORE_LIMIT - 32)) return true
        // Keep the preceding typed word untouched until speech confirms
        // its boundary. A cancelled first guess must leave it alone.
        val correction = fix?.takeIf { final && !inserted && live && value.startsWith(" ") }
        val ok = if (correction != null) {
            doc.speech(correction.replacement + value, correction.typed + shown, verify = true)
        } else {
            // A single finished write may also need to move the cursor
            // back over a separator. Verify the write before moving.
            doc.speech(value, shown, verify = target != null || tail.isNotEmpty())
        }
        if (!ok) return false
        anchor = doc.version
        // Keep the space in front of existing text when the next window
        // starts. Punctuation at the join can replace that space.
        shown = if (final) remainder + tail else value
        if (final) inserted = true
        return true
    }

    fun finish(): Boolean {
        if (!valid()) return false
        delayed?.let { if (!apply(it.toString(), true)) return false }
        if (!inserted || (live && !doc.matchesInput()) || !placeCursor()) return false
        closed = true
        done(SpeechEnd.INSERTED)
        return true
    }

    // The separating space belongs in front of the next existing word.
    // Leave the cursor before it so punctuation and typing can continue.
    private fun placeCursor(): Boolean {
        if (tail.isEmpty()) return true
        val point = doc.cursor - 1
        return doc.move(-1, false) && doc.cursor == point && doc.after.startsWith(tail) && doc.matchesInput()
    }

    private fun discardWindow(): Boolean {
        if (shown.isEmpty() || (inserted && shown == tail)) return true
        val original = if (inserted) tail else target?.text.orEmpty()
        if (!doc.speech(original, shown, verify = true)) return false
        if (!inserted && target != null && target.text.isNotEmpty() && !doc.reselect(target)) return false
        anchor = doc.version
        shown = if (inserted) tail else ""
        return true
    }

    /** Only a deliberate Cancel should undo words the user can see.
     * Return whether queued manual edits still have their destination. */
    fun cancel(discard: Boolean = true): Boolean {
        if (closed || !current()) return false
        closed = true
        var resume = doc.version == anchor && if (discard) {
            discardWindow() && doc.matchesInput()
        } else doc.matchesInput(shown)
        if (resume && (inserted || shown.isNotEmpty())) resume = placeCursor()
        if (!resume) doc.refresh()
        done(when {
            !resume -> SpeechEnd.CHANGED
            inserted -> SpeechEnd.INSERTED
            shown.isNotEmpty() -> SpeechEnd.PARTIAL
            else -> SpeechEnd.CANCELLED
        })
        return resume
    }

    private companion object {
        val CONTROLS = Regex("[\\p{Cc}\\u2028\\u2029]+")
    }
}
