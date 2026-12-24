// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

import org.dboard.language.*
import org.dboard.language.WordPreferences.Signal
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
        val request: Long, val previous: WordPreferences.Context?, val word: String,
        val separator: String, val capital: Boolean, val start: Long,
    )
    private class Observation(
        val context: WordPreferences.Context?, val word: String,
        val unknownSpelling: String?, val rejected: String? = null,
    )
    private var beforePunctuation: Observation? = null
    private var pending: PendingCorrection? = null
    private var undo: Undo? = null
    private var accepted: Accepted? = null
    private var forced: Boolean? = null
    private var shiftAt = -1L
    private var spaceAt = -1L
    private var version = 0L
    private var active = true
    private var automatic = false
    private var editedFrom: String? = null
    private var context: WordPreferences.Context? = null
    // When revisiting a word, typed spans both sides of the cursor. Keep
    // the right side so a selected replacement never leaves a suffix.
    private var reviewedTail: String? = null
    private val preferences get() = vocabulary.preferences
    private val learning get() = options.learn && field.personal
    private fun contextOf(before: String) = if (learning) preferences.context(before) else null

    private fun wordStart(before: String) {
        prior = before.history()
        context = contextOf(before)
    }

    internal fun blocked(word: String) = field.personal && preferences.excludes(word)

    private fun rank(words: List<String>, context: WordPreferences.Context?, prefix: String? = null) =
        if (field.personal) preferences.rank(context, words, prefix)
        else words

    fun forget(word: String) {
        if (!active || !field.personal || word.isBlank()) return
        vocabulary.remove(word)
        choices = choices.filterNot(::blocked)
        predictions = predictions.filterNot(::blocked)
        changed()
    }

    private var intentional = false
    private val offsets = FloatArray(64)
    private var gapAfterPunctuation = false
    private var answer: Candidates? = null
    private var typed = ""
    private var prior = emptyList<String>()
    private var predictions = emptyList<String>()
    var choices: List<String> = emptyList()
        private set
    internal val hasWordInput get() = doc.before.any(Char::isLetterOrDigit) || doc.after.any(Char::isLetterOrDigit)
    internal val showingSwipeAlternatives get() = accepted?.swipe == true
    var locked = false
        private set
    var shiftHeld = false
        private set
    val upper get() = shiftHeld || nextUpper
    private val nextUpper: Boolean get() {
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

    fun holdShift(held: Boolean) {
        if (!active || shiftHeld == held) return
        shiftHeld = held
        updatePredictionCase()
        changed()
    }

    fun shift(time: Long) {
        if (!active) return
        if (shiftAt >= 0 && time - shiftAt in 0..360) {
            locked = true
            forced = null
            shiftAt = -1
        } else {
            forced = if (locked) null else !nextUpper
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
        beforePunctuation = null
        pending = null
        answer = null
        choices = emptyList()
        predictions = emptyList()
        typed = ""
        prior = emptyList()
        automatic = false
        editedFrom = null
        context = null
        reviewedTail = null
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

    fun type(value: String, time: Long, x: Float = 0f, y: Float = 0f, held: Boolean = shiftHeld) {
        if (!active || value.isEmpty()) return
        if (held) shiftAt = -1
        val c = value.singleOrNull()
        when {
            c != null && c.isLetter() -> letter(value, x, y, held)
            c != null && c in "'’" && typed.isNotEmpty() -> letter(value, x, y, held)
            c != null && c in " .,?!:;\n" -> separator(value, time)
            else -> insert(value)
        }
        changed()
    }

    private fun letter(text: String, x: Float, y: Float, held: Boolean) {
        beforePunctuation = null
        val capital = held || nextUpper
        val letter = text.formatted(capital, locked)
        if (!reviewedTail.isNullOrEmpty()) {
            // Direct input edits at the actual cursor, not at the word end.
            val original = editedFrom ?: typed
            val inserted = doc.put(letter)
            reset()
            if (inserted) resumeWord(original)
            return
        }
        reviewedTail = null
        val first = typed.isEmpty()
        val start = doc.before
        val space = if (accepted != null || gapAfterPunctuation) nextSpace() else ""
        val track = doc.hasContext && field.words && (typed.isNotEmpty() || space.isNotEmpty() ||
            (start.canStartWord() && doc.after.firstOrNull()?.joined() != true))
        val manual = held || forced == true || locked
        val automaticCase = capital && !manual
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
            wordStart(start)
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
        choices = listOf(typed).filterNot(::blocked)
        val taps = offsets.copyOf(2 * typed.count { it.isLetter() })
        source.suggest(query(), prior, taps, field.personal) { ranked ->
            val boundary = pending
            if (active && boundary?.request == token) {
                finishCorrection(boundary, ranked)
                return@suggest
            }
            if (!active || version != token) return@suggest
            answer = ranked
            val others = rank(ranked.words, context, typed).map { it.formatted(typed.first().isUpperCase(), locked) }
            // If a separator would apply a correction, keep it visible in
            // the centre even when a learned completion matches the prefix.
            val fix = ranked.replacement.takeIf { it.isNotEmpty() && mayCorrect(typed) && !blocked(it) }
            val primary = listOfNotNull(typed.takeUnless(::blocked), fix?.formatted(automatic))
            choices = (primary + others).distinct().take(3)
            changed()
        }
    }

    private fun predict() {
        val token = ++version
        predictions = emptyList()
        choices = emptyList()
        if (!active || !doc.hasContext || !field.words || !options.predict || doc.selection || !hasWordInput ||
            (accepted == null && doc.before.lastOrNull()?.joined() == true) ||
            doc.after.firstOrNull()?.joined() == true) return
        source.suggest("", doc.before.history(), floatArrayOf(), field.personal) { suggestions ->
            if (!active || version != token) return@suggest
            predictions = rank(suggestions.words, contextOf(doc.before), "").take(3)
            updatePredictionCase()
            changed()
        }
    }

    private fun updatePredictionCase() {
        if (predictions.isEmpty()) return
        val capital = upper
        choices = predictions.map { it.formatted(capital, locked || shiftHeld) }.distinct()
    }

    /** Keep a proposed correction in the centre and the original on the left.
     * For a recognised word, next word or swipe alternative, rank one goes in the centre. */
    fun suggestionAt(slot: Int): String {
        val ranked = answer
        val originalFirst = choices.size > 1 && choices.first() == typed &&
            (ranked?.known == false || !ranked?.replacement.isNullOrEmpty())
        val index = if (!originalFirst && slot < 2) 1 - slot else slot
        return choices.getOrNull(index).orEmpty()
    }

    private fun mayCorrect(word: String) =
        options.correct && !intentional && (!field.personal || (!vocabulary.protected(word) && !blocked(word)))

    private fun observation(): Observation? {
        if (!learning) return null
        if (typed.isEmpty()) return beforePunctuation
        // Merely visiting a word, or splitting it, must not teach it.
        if (reviewedTail != null && (editedFrom == null || !reviewedTail.isNullOrEmpty())) return null
        // Manual capitals can beat an asynchronous dictionary lookup.
        val unknown = answer?.known == false || (answer == null && intentional && typed.any(Char::isUpperCase))
        return Observation(context, query(), typed.takeIf { unknown }, editedFrom)
    }

    private fun observe(use: Observation, separator: String) {
        // A dot may be inside a domain name. Only confirm a punctuated
        // word when whitespace follows, never when another letter follows.
        if (!separator.single().isWhitespace()) {
            beforePunctuation = use
            return
        }
        val signal = if (use.rejected == null) Signal.TYPED else Signal.CORRECTED
        preferences.record(use.context, use.word, signal, use.rejected)
        use.unknownSpelling?.let(vocabulary::observe)
    }

    // If space wins a race with ranking, it is still committed immediately.
    // Only the last outstanding spelling may be replaced, for a short interval.
    private fun finishCorrection(boundary: PendingCorrection, ranked: Candidates) {
        pending = null
        val original = boundary.word
        if (nanos() - boundary.start in 0..200_000_000L && mayCorrect(original)) {
            val fix = ranked.replacement.takeUnless(::blocked).orEmpty().formatted(boundary.capital)
            val updated = fix + boundary.separator
            if (fix.isNotEmpty() && fix != original && doc.put(updated, original + boundary.separator)) {
                undo = Undo(updated, original, true)
            } else if (fix.isEmpty() && learning && doc.matches()) {
                val word = if (boundary.capital) original.replaceFirstChar { it.lowercaseChar() } else original
                observe(Observation(boundary.previous, word, original.takeUnless { ranked.known }), boundary.separator)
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
        val fix = if (check) answer?.replacement.orEmpty().takeUnless(::blocked).orEmpty().formatted(automatic) else ""
        val deferred = if (check && answer == null && separator != "\n")
            PendingCorrection(version, context, typed, separator, automatic, nanos()) else null
        undo = null
        val saved = typed
        when {
            double && doc.put(". ", " ") -> undo = Undo(". ", " ")
            fix.isNotEmpty() && fix != saved && doc.put(fix + separator, saved) ->
                undo = Undo(fix + separator, saved, true)
            !doc.put(separator) -> { reset(); return }
        }
        val use = if (undo == null && deferred == null) observation() else null
        clearWord()
        if (use != null) observe(use, separator)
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
        val prediction = priorChoice == null && typed.isEmpty() && editedFrom == null
        val gap = priorChoice?.space ?: if (typed.isEmpty()) nextSpace() else ""
        val suffix = if (original.isEmpty()) "" else priorChoice?.space.orEmpty() + original
        val previous = contextOf(doc.before.dropLast(suffix.length))
        val unchanged = tail.isEmpty() && suffix == gap + word
        if ((suffix.isEmpty() || unchanged) && !doc.matches()) return
        if (unchanged || doc.put(gap + word, suffix, tail)) {
            if (word == typed && field.personal) vocabulary.reject(typed)
            if (learning) {
                if (prediction && gap.isNotEmpty()) beforePunctuation?.let { observe(it, gap) }
                val rejected = priorChoice?.inserted ?: editedFrom ?: typed.takeIf { reviewedTail != null }
                val signal = if (rejected != null) Signal.CORRECTED else Signal.CHOSEN
                preferences.record(previous, word, signal, rejected)
                if (word == typed && answer?.known != true) vocabulary.observe(word)
            }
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
        val original = if (learning && !doc.selection && doc.before.lastOrNull()?.wordPart() == true) {
            editedFrom ?: last?.inserted ?: typed.ifEmpty { doc.before.takeLastWhile { it.wordPart() } }
        } else null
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
                    editedFrom = reversal.inserted.dropLast(1)
                    intentional = true
                    wordStart(doc.before.dropLast(typed.length))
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
                editedFrom = original
                intentional = true
                typed = typed.dropLast(1)
                if (typed.isNotEmpty()) request() else resumeWord(original)
            }
            else -> resumeWord(original)
        }
        changed()
    }

    private fun resumeWord(original: String? = null) {
        clearWord()
        if (!field.words || !doc.hasContext || doc.selection) return
        val head = doc.before.takeLastWhile { it.wordPart() }
        val tail = doc.after.takeWhile { it.wordPart() }
        val start = doc.before.dropLast(head.length)
        val word = head + tail
        if (!Vocabulary.valid(word) || !start.canStartWord() ||
            doc.after.getOrNull(tail.length)?.joined() == true) {
            // Keep the correction signal through deletion of the last letter.
            // Moving the cursor or deleting the preceding space clears it.
            if (word.isEmpty() && original != null && start.canStartWord()) {
                editedFrom = original
                intentional = true
            }
            predict()
            return
        }
        typed = word
        reviewedTail = tail
        wordStart(start)
        editedFrom = original
        intentional = true
        offsets.fill(0f)
        request()
    }

    private fun canInsertRecognition(anchor: Long): Boolean {
        if (!active || !field.recognition || anchor != doc.version) return false
        if (doc.matchesInput()) return true
        // Drop the stale result, then allow the next attempt at the new cursor.
        reset()
        doc.refresh()
        changed()
        return false
    }

    fun wordSwipe(gesture: Gesture, held: Boolean = shiftHeld, complete: (Boolean) -> Unit) {
        if (!active || !field.recognition || !options.swipe) { complete(false); return }
        if (!doc.hasContext) doc.refresh()
        pending = null
        val token = ++version
        val anchor = doc.version
        val suggest = field.words && doc.hasContext
        val previous = if (suggest) contextOf(doc.before) else null
        val history = doc.before.history()
        val upperCase = nextUpper
        val allCaps = held || locked
        source.swipe(gesture, history, suggest && field.personal) { result ->
            if (token != version || result.isEmpty() || !canInsertRecognition(anchor)) {
                complete(false)
                return@swipe
            }
            val ranked = if (suggest) rank(result, previous) else result.take(1)
            val alternatives = ranked.map { it.formatted(upperCase, allCaps) }.distinct()
            val best = alternatives.firstOrNull()
            val gap = if (field.kind == Kind.LITERAL && accepted?.swipe == true) " " else nextSpace()
            if (best == null || !doc.put(gap + best)) {
                complete(false)
                return@swipe
            }
            if (suggest && learning) {
                if (gap.isNotEmpty()) observation()?.let { observe(it, gap) }
                val replaced = editedFrom?.takeIf { typed.isEmpty() }
                preferences.record(previous, best, if (replaced == null) Signal.TYPED else Signal.CORRECTED, replaced)
            }
            reset()
            if (suggest || (field.kind == Kind.LITERAL && doc.hasContext)) {
                accepted = Accepted(best, gap, swipe = true)
                choices = alternatives.drop(1).take(3)
            }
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
        if (text.isBlank() || !canInsertRecognition(anchor)) return false
        val gap = nextSpace()
        val tail = if (field.words && doc.after.firstOrNull()?.isLetterOrDigit() == true) " " else ""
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
