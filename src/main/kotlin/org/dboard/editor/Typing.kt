// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

import org.dboard.language.*
import org.dboard.settings.Options

class Typing(
    val doc: Document,
    val field: Field,
    private val options: Options,
    private val vocabulary: Vocabulary,
    private val source: WordSource,
    private val nanos: () -> Long = System::nanoTime,
    private val changed: () -> Unit,
) {
    private data class Undo(val inserted: String, val original: String, val reject: Boolean = false)
    private data class Accepted(
        val inserted: String, val space: String,
        val swipe: Boolean = false, val prediction: Boolean = false,
    )
    private data class PendingCorrection(
        val request: Long, val word: String, val separator: String, val capital: Boolean, val start: Long,
    )
    private var pending: PendingCorrection? = null
    private var undo: Undo? = null
    private var accepted: Accepted? = null
    private var forced: Boolean? = null
    private var shiftAt = -1L
    private var spaceAt = -1L
    private var version = 0L
    private var active = true
    private var automatic = false
    // When revisiting a word, typed spans both sides of the cursor. Keep
    // the right side so a selected replacement never leaves a suffix.
    private var reviewedTail: String? = null
    private var intentional = false
    private val offsets = FloatArray(64)
    private var gapAfterPunctuation = false
    private var answer: Candidates? = null
    private var typed = ""
    private var prior = emptyList<String>()
    private var predictions = emptyList<String>()
    var choices: List<String> = emptyList()
        private set
    var locked = false
        private set
    val upper: Boolean get() {
        val before = if (gapAfterPunctuation || accepted != null) doc.before + " " else doc.before
        val automatic = options.capitalise && (doc.hasContext || this.field.capitals == Capitalisation.ALL)
        return locked || (forced ?: (automatic && before.needsCapital(this.field.capitals)))
    }

    fun start() = resumeWord()

    fun close() {
        active = false
        reset()
    }

    fun selectionChanged(start: Int, end: Int): Boolean {
        if (!doc.selectionChanged(start, end)) return false
        reset()
        resumeWord()
        return true
    }

    fun shift(time: Long) {
        if (!active) return
        if (shiftAt >= 0 && time - shiftAt in 0..360) {
            locked = true
            forced = null
            shiftAt = -1
        } else {
            forced = if (locked) null else !upper
            locked = false
            shiftAt = time
        }
        updatePredictionCase()
        changed()
    }

    fun caps() {
        if (!active) return
        locked = !locked
        forced = null
        shiftAt = -1
        updatePredictionCase()
        changed()
    }

    private fun clearWord() {
        version++
        pending = null
        answer = null
        choices = emptyList()
        predictions = emptyList()
        typed = ""
        prior = emptyList()
        reviewedTail = null
        automatic = false
        intentional = false
        accepted = null
        gapAfterPunctuation = false
    }

    private fun reset() {
        clearWord()
        undo = null
        spaceAt = -1
        forced = null
        shiftAt = -1
    }

    private fun nextSpace(): String {
        val last = doc.before.lastOrNull() ?: return ""
        return if (field.words && !doc.selection && (last.isLetterOrDigit() || last in ".,?!:;)]”")) " " else ""
    }

    fun type(value: String, time: Long, x: Float = 0f, y: Float = 0f) {
        if (!active || value.isEmpty()) return
        val c = value.singleOrNull()
        when {
            c != null && c.isLetter() -> letter(value, x, y)
            c != null && c in "'’" && typed.isNotEmpty() -> letter(value, x, y)
            c != null && c in " .,?!:;\n" -> separator(value, time)
            else -> insert(value)
        }
        changed()
    }

    private fun letter(text: String, x: Float, y: Float) {
        if (!reviewedTail.isNullOrEmpty()) {
            // Direct input edits at the actual cursor, not at the word end.
            val inserted = doc.put(text.formatted(upper, locked))
            reset()
            if (inserted) resumeWord()
            return
        }
        reviewedTail = null
        val first = typed.isEmpty()
        val start = doc.before
        val space = if (accepted != null || gapAfterPunctuation) nextSpace() else ""
        val track = doc.hasContext && field.words && (typed.isNotEmpty() || space.isNotEmpty() ||
            (start.canStartWord() && doc.after.firstOrNull()?.joined() != true))
        val automaticCase = upper && forced == null && !locked
        val letter = text.formatted(upper, locked)
        val manual = forced == true || locked
        undo = null
        accepted = null
        gapAfterPunctuation = false
        shiftAt = -1
        spaceAt = -1
        forced = null
        if (!doc.put(space + letter) || !track || typed.length + letter.length > 32) {
            clearWord()
            return
        }
        if (first) {
            prior = start.history()
            automatic = automaticCase
        }
        intentional = intentional || manual
        val index = 2 * typed.count { it.isLetter() }
        offsets[index] = x
        offsets[index + 1] = y
        typed += letter
        request()
    }

    private fun query() = if (automatic) typed.replaceFirstChar { it.lowercaseChar() } else typed

    private fun request() {
        val token = ++version
        pending = null
        predictions = emptyList()
        answer = null
        choices = listOf(typed)
        val taps = offsets.copyOf(2 * typed.count { it.isLetter() })
        source.suggest(query(), prior, taps, field.personal) { ranked ->
            val boundary = pending
            if (active && boundary?.request == token) {
                finishCorrection(boundary, ranked)
                return@suggest
            }
            if (!active || version != token) return@suggest
            answer = ranked
            val others = ranked.words.map { it.formatted(typed.first().isUpperCase(), locked) }
            choices = (listOf(typed) + others).distinct().take(3)
            changed()
        }
    }

    private fun predict() {
        val token = ++version
        predictions = emptyList()
        choices = emptyList()
        if (!active || !doc.hasContext || !field.words || !options.predict || doc.selection ||
            (accepted == null && doc.before.lastOrNull()?.joined() == true) ||
            doc.after.firstOrNull()?.joined() == true) return
        source.suggest("", doc.before.history(), floatArrayOf(), field.personal) { suggestions ->
            if (!active || version != token) return@suggest
            predictions = suggestions.words.take(3)
            updatePredictionCase()
            changed()
        }
    }

    private fun updatePredictionCase() {
        if (predictions.isEmpty()) return
        val capital = upper
        choices = predictions.map { it.formatted(capital, locked) }.distinct()
    }

    /** Keep a proposed correction in the centre and the original on the left.
     * For a recognised word, next word or swipe alternative, rank one goes in the centre. */
    fun suggestionAt(slot: Int): String {
        val ranked = answer
        val originalFirst = typed.isNotEmpty() && choices.size > 1 &&
            (ranked?.known == false || !ranked?.replacement.isNullOrEmpty())
        val index = if (!originalFirst && slot < 2) 1 - slot else slot
        return choices.getOrNull(index).orEmpty()
    }

    private fun mayCorrect(word: String) =
        options.correct && !intentional && (!field.personal || !vocabulary.protected(word))

    // If space wins a race with ranking, it is still committed immediately.
    // Only the last outstanding spelling may be replaced, for a short interval.
    private fun finishCorrection(boundary: PendingCorrection, ranked: Candidates) {
        pending = null
        val original = boundary.word
        if (nanos() - boundary.start in 0..200_000_000L && mayCorrect(original)) {
            val fix = ranked.replacement.formatted(boundary.capital)
            val updated = fix + boundary.separator
            if (fix.isNotEmpty() && fix != original && doc.put(updated, original + boundary.separator)) {
                undo = Undo(updated, original, true)
            } else if (fix.isEmpty() && !ranked.known && field.personal && options.learn &&
                boundary.separator == " " && doc.matches()) {
                vocabulary.observe(original)
            }
        }
        predict()
        changed()
    }

    private fun separator(separator: String, time: Long) {
        val space = separator == " "
        val addGap = (accepted != null || gapAfterPunctuation) && separator.single() in ".,?!:;"
        val double = space && options.fullStop && field.words && spaceAt >= 0 &&
            time - spaceAt in 0..700 && doc.before.endsWith(" ") &&
            doc.before.getOrNull(doc.before.length - 2)?.isLetterOrDigit() == true
        val check = typed.isNotEmpty() && mayCorrect(typed)
        val fix = if (check) answer?.replacement.orEmpty().formatted(automatic) else ""
        val deferred = if (check && answer == null && separator != "\n")
            PendingCorrection(version, typed, separator, automatic, nanos()) else null
        undo = null
        val saved = typed
        val typedNewWord = reviewedTail == null && answer?.known == false && saved.length >= 3
        when {
            double && doc.put(". ", " ") -> undo = Undo(". ", " ")
            fix.isNotEmpty() && fix != saved && doc.put(fix + separator, saved) ->
                undo = Undo(fix + separator, saved, true)
            !doc.put(separator) -> { reset(); return }
            typedNewWord && field.personal && options.learn && space -> vocabulary.observe(saved)
        }
        clearWord()
        gapAfterPunctuation = addGap
        spaceAt = if (space && !double) time else -1
        forced = null
        pending = deferred
        if (deferred == null) predict()
    }

    fun choose(word: String) {
        if (!active || word !in choices) return
        val priorChoice = accepted?.takeIf { it.swipe }
        val tail = reviewedTail.orEmpty()
        val original = priorChoice?.inserted ?: typed.dropLast(tail.length)
        val prediction = priorChoice == null && typed.isEmpty()
        val gap = priorChoice?.space ?: if (typed.isEmpty()) nextSpace() else ""
        val suffix = if (original.isEmpty()) "" else priorChoice?.space.orEmpty() + original
        val unchanged = tail.isEmpty() && suffix == gap + word
        if ((suffix.isEmpty() || unchanged) && !doc.matches()) return
        if (unchanged || doc.put(gap + word, suffix, tail)) {
            if (word == typed && field.personal) vocabulary.reject(typed)
            reset()
            accepted = Accepted(word, gap, prediction = prediction)
            predict()
            changed()
        }
    }

    fun backspace() {
        if (!active) return
        val reversal = undo
        val last = accepted
        undo = null
        forced = null
        spaceAt = -1
        when {
            reversal != null && (reversal.inserted.isNotEmpty() || doc.matches()) &&
                doc.put(reversal.original, reversal.inserted) -> {
                clearWord()
                if (reversal.reject) {
                    if (field.personal) vocabulary.reject(reversal.original)
                    typed = reversal.original
                    intentional = true
                    prior = doc.before.dropLast(typed.length).history()
                    offsets.fill(0f)
                    request()
                } else predict()
            }
            last?.prediction == true && doc.put("", last.space + last.inserted) -> { clearWord(); predict() }
            !doc.erase() -> {
                // An editor can rewrite the text without moving the cursor.
                // Refuse this deletion, then re-anchor the following key.
                reset()
                doc.refresh()
                resumeWord()
            }
            reviewedTail == null && typed.isNotEmpty() && doc.before.endsWith(typed.dropLast(1)) -> {
                intentional = true
                typed = typed.dropLast(1)
                if (typed.isNotEmpty()) request() else resumeWord()
            }
            else -> resumeWord()
        }
        changed()
    }

    private fun resumeWord() {
        clearWord()
        if (!field.words || !doc.hasContext || doc.selection) return
        val head = doc.before.takeLastWhile { it.wordPart() }
        val tail = doc.after.takeWhile { it.wordPart() }
        val start = doc.before.dropLast(head.length)
        val word = head + tail
        if (!Vocabulary.valid(word) || !start.canStartWord() ||
            doc.after.getOrNull(tail.length)?.joined() == true) {
            predict()
            return
        }
        typed = word
        reviewedTail = tail
        prior = start.history()
        intentional = true
        offsets.fill(0f)
        request()
    }

    fun wordSwipe(gesture: Gesture, complete: (Boolean) -> Unit) {
        if (!active || !field.words || !options.swipe) { complete(false); return }
        if (!doc.hasContext) {
            doc.refresh()
            if (!doc.hasContext) { complete(false); return }
        }
        pending = null
        val token = ++version
        val anchor = doc.version
        val history = doc.before.history()
        val upperCase = upper
        source.swipe(gesture, history, field.personal) { result ->
            if (!active || token != version || anchor != doc.version) { complete(false); return@swipe }
            val alternatives = result.map { it.formatted(upperCase, locked) }.distinct()
            val best = alternatives.firstOrNull()
            val gap = nextSpace()
            if (best != null && !doc.matches()) {
                // Discard this result. A stale or unavailable editor window
                // must not prevent every subsequent swipe in this session.
                reset()
                doc.refresh()
                changed()
                complete(false)
                return@swipe
            }
            if (best == null || !doc.put(gap + best)) {
                complete(false)
                return@swipe
            }
            reset()
            accepted = Accepted(best, gap, swipe = true)
            choices = alternatives.drop(1).take(3)
            changed()
            complete(true)
        }
    }

    fun cancelPending() {
        pending = null
        version++
    }

    fun insert(value: String): Boolean {
        if (!active) return false
        reset()
        val inserted = doc.put(value)
        predict()
        changed()
        return inserted
    }

    fun dictation(text: String, anchor: Long): Boolean {
        if (!active || !field.voice || text.isBlank() || doc.version != anchor || !doc.matches()) return false
        val gap = nextSpace()
        val tail = if (doc.after.firstOrNull()?.isLetterOrDigit() == true) " " else ""
        reset()
        val result = doc.put(gap + text.trim().formatted(upper) + tail)
        predict()
        changed()
        return result
    }

    fun move(steps: Int, select: Boolean) {
        if (!active || !field.canMove || !doc.move(steps, select)) return
        reset()
        resumeWord()
        changed()
    }

    fun deleteWords(count: Int) {
        if (!active || !field.canMove || doc.selection) return
        val removed = doc.before.lastWords(count)
        if (removed.isEmpty()) return
        reset()
        if (doc.put("", removed)) {
            undo = Undo("", removed)
            predict()
        }
        changed()
    }

    fun enter(time: Long) {
        if (!active) return
        if (field.multiline && field.action <= 1) type("\n", time)
        else {
            reset()
            doc.enter()
            changed()
        }
    }
}
