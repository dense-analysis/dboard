// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

/**
 * One recording, one input connection. Keep the current hypothesis in
 * Android's composing span. A pause finalises a decoder window, not the
 * entire recording. Bound the revisable text to the readable editor window.
 */
internal class SpeechInput(
    private val doc: Document,
    field: Field,
    private val gap: String,
    private val capital: Boolean,
    private val current: () -> Boolean,
    private val fix: SpellingChange? = null,
    private val done: (Boolean) -> Unit,
) {
    private val tail = if (field.words && doc.after.firstOrNull()?.isLetterOrDigit() == true) " " else ""
    private val singleLine = !field.multiline || field.terminal || field.keyEvents
    private val confirmed = StringBuilder()
    private var anchor = doc.version
    private var preview = ""
    private var sent = 0
    private var closed = false
    var live = field.liveSpeech && doc.hasContext && !doc.selection && doc.cursor >= doc.before.length && tail.isEmpty()
        private set

    private fun valid() = !closed && current() && doc.version == anchor

    private fun commit(value: String) =
        doc.speech(value, preview, true, fix.takeIf { sent == 0 && live })

    private fun format(text: String): String {
        if (text.isEmpty()) return ""
        val clean = if (singleLine) text.replace(CONTROLS, " ") else text
        if (sent > 0) return clean
        val prefix = if (clean.first() in ".,?!:;") "" else gap
        return prefix + clean.formatted(capital)
    }

    /** Each segment already includes the join chosen by the decoder.
     * Provisional results replace each other and never advance the offset. */
    fun segment(text: String, final: Boolean): Boolean {
        if (!valid()) return false
        if (!live) return true
        val part = confirmed.toString() + text
        if (final) confirmed.append(text)
        if (!final && part.length > 480) return true
        val seal = final && part.length >= 256
        val value = format(part)
        if (!seal && preview == value) return true
        val applied = if (seal) commit(value) else doc.speech(value, preview, false)
        if (!applied) {
            // Keep the existing preview until the final write if this
            // editor cannot revise it. Never retry in a new location.
            if (seal || !doc.matchesInput()) return false
            live = false
            confirmed.clear()
            return true
        }
        anchor = doc.version
        preview = if (seal) "" else value
        if (seal) {
            sent += part.length
            confirmed.clear()
        }
        return true
    }

    fun finish(transcript: String): Boolean {
        if (!valid() || transcript.isBlank() || transcript.length < sent) return false
        val value = format(transcript.drop(sent)) + tail
        if ((value.isNotEmpty() || preview.isNotEmpty()) && !commit(value)) return false
        closed = true
        done(true)
        return true
    }

    fun cancel() {
        if (closed) return
        val same = valid()
        closed = true
        if (preview.isNotEmpty() && (!same || !doc.speech("", preview, true))) {
            doc.finishComposition()
            if (same) doc.refresh()
        }
        if (same) done(sent > 0)
    }

    private companion object {
        val CONTROLS = Regex("[\\p{Cc}\\u2028\\u2029]+")
    }
}
