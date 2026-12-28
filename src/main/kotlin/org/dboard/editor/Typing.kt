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
    private data class Undo(
        val inserted: String, val original: String, val reject: Boolean = false,
        val following: Int = 0,
    )
    private data class Accepted(
        val inserted: String, val space: String,
        val swipe: Boolean = false, val prediction: Boolean = false,
    )
    // The displayed word can be a personalised alternative. Keep the
    // decoder winner through a manual edit so it can undo that preference.
    private data class Original(
        val word: String, val base: String = word, val gap: Float? = null, val spelling: Boolean = false,
        val verticalError: Float? = null,
    )

    // Follow consecutive deletions of the last swipe, including the
    // whole-word gesture. Only a complete erasure can affect a retry.
    private data class Attempt(
        val original: Original, val earlier: List<String>, val remaining: Int, val erasedAt: Long = 0,
        val offered: List<SwipeCandidate>, val downY: Float, val liftY: Float,
    ) {
        fun correctedTo(word: String): Original {
            val best = offered.firstOrNull { it.word == original.base } ?: return original
            val choice = offered.firstOrNull { it.word.equals(word, true) } ?: return original
            return original.copy(gap = best.ranking - choice.ranking,
                verticalError = Swipe.verticalError(word, downY, liftY))
        }

        fun retry(now: Long): List<String> {
            if (remaining != 0 || now - erasedAt !in 0..8_000_000_000L) return emptyList()
            return earlier.takeLast(2) + original.word
        }
    }
    private var attempt: Attempt? = null
    private data class PendingCorrection(
        val request: Long, val word: String, val separator: String,
        val capital: Boolean, val start: Long, val observation: Observation?,
    )
    private data class TapCorrection(val typed: String, val taps: FloatArray)
    private data class Observation(
        val context: WordPreferences.Context?, val word: String,
        val membership: Membership?, val signal: Signal,
        val rejected: Original? = null, val deliberate: Boolean = false,
        val dictionary: Long? = null, val correction: TapCorrection? = null,
    )
    private var unsettled: Observation? = null
    private var learningRevision = 0L
    // In this field, repeating the same short phrase is a single vote
    // for an unfamiliar spelling, even when the longer context changes.
    private val seen = linkedSetOf<Pair<Long, Long>>()
    private var pending: PendingCorrection? = null
    private var undo: Undo? = null
    private var accepted: Accepted? = null
    private var forced: Boolean? = null
    private var shiftAt = -1L
    private var spaceAt = -1L
    private var version = 0L
    private var active = true
    private var automatic = false
    private var editedFrom: Original? = null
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

    private fun rank(words: List<String>, context: WordPreferences.Context?, prefix: String) =
        if (field.personal) preferences.rank(context, words, prefix)
        else words

    fun forget(word: String) {
        if (!active || !field.personal || word.isBlank()) return
        learningRevision++
        attempt = null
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
        return capitalAfter(before)
    }

    private fun capitalAfter(before: String): Boolean {
        val automatic = options.capitalise && (doc.hasContext || field.capitals == Capitalisation.ALL)
        return locked || (forced ?: (automatic && before.needsCapital(field.capitals)))
    }

    fun start() = resumeWord()

    fun close(keepChoice: Boolean = true) {
        if (!active) return
        // An explicit pick can be the last action in a field. Re-read
        // only the same live editor. Moving away or undoing invalidates it.
        val pick = accepted
        val use = unsettled
        if (keepChoice && learning && pick != null && use?.membership == Membership.INDEXED &&
            doc.before.endsWith(pick.inserted) && doc.after.firstOrNull()?.joined() != true && doc.matches()) {
            learn(use)
        }
        active = false
        reset()
    }

    fun selectionChanged(start: Int, end: Int): Boolean {
        if (!doc.selectionChanged(start, end)) return false
        learningRevision++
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
        attempt = null
        unsettled = null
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

    private fun nextSpace(replacingWords: Boolean = false): String {
        val last = doc.before.lastOrNull() ?: return ""
        if (doc.selection && !replacingWords) return ""
        // In app-managed search, separate terms only at the end of
        // the query. Leave edits inside a term and search operators alone.
        if (field.literalSearch && doc.after.isEmpty() && last.isLetterOrDigit()) return " "
        return if (field.wordSpacing && (last.isLetterOrDigit() || last in ".,?!:;)]”")) " " else ""
    }

    fun type(value: String, time: Long, x: Float = 0f, y: Float = 0f, held: Boolean = shiftHeld) {
        if (!active || value.isEmpty()) return
        attempt = null
        if (held) shiftAt = -1
        val c = value.singleOrNull()
        when {
            c != null && c.isLetter() -> letter(value, x, y, held)
            c != null && c in "'’-" && typed.isNotEmpty() -> letter(value, x, y, held)
            c != null && c in " .,?!:;\n" -> separator(value, time)
            else -> insert(value)
        }
        changed()
    }

    private fun letter(text: String, x: Float, y: Float, held: Boolean) {
        val previous = unsettled
        unsettled = null
        val capital = held || nextUpper
        val letter = text.formatted(capital, locked)
        if (!reviewedTail.isNullOrEmpty()) {
            // Direct input edits at the actual cursor, not at the word end.
            val original = editedFrom ?: Original(typed)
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
        if (space.isNotEmpty()) previous?.let(::learn)
        pending?.takeIf { it.separator.isBlank() }?.observation?.let(::learn)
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
        val here = context
        val literal = query()
        source.suggest(literal, prior, taps, field.personal) { candidates ->
            if (!active || version != token && pending?.request != token) return@suggest
            val replacement = if (learning && !candidates.known && candidates.replacement.isNotEmpty()) {
                preferences.correction(here, literal, candidates.words)
            } else null
            val ranked = if (replacement == null) candidates else candidates.copy(replacement = replacement)
            val boundary = pending
            if (boundary?.request == token) {
                finishCorrection(boundary, ranked)
                return@suggest
            }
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

    private fun readyFix(): String = answer?.replacement.orEmpty()
        .takeUnless(::blocked).orEmpty().formatted(automatic)

    private fun boundaryFix(gap: String): String {
        if (gap.isEmpty() || typed.isEmpty() || reviewedTail != null || !mayCorrect(typed)) return ""
        return readyFix().takeUnless { it == typed }.orEmpty()
    }

    private fun observation(): Observation? {
        if (!learning) return null
        if (typed.isEmpty()) return unsettled
        // Merely visiting a word, or splitting it, must not teach it.
        if (reviewedTail != null && (editedFrom == null || !reviewedTail.isNullOrEmpty())) return null
        val signal = if (editedFrom == null) Signal.TYPED else Signal.CORRECTED
        return Observation(context, query(), answer?.membership, signal, editedFrom,
            deliberate = editedFrom != null || (intentional && typed.any(Char::isUpperCase)))
    }

    private fun observe(use: Observation, separator: String) {
        // A dot may be inside a domain name. Only confirm a punctuated
        // word when whitespace follows, never when another letter follows.
        if (!separator.single().isWhitespace()) {
            unsettled = use
            return
        }
        learn(use)
    }

    /** Exactly one event for the final word. Never publish a provisional
     * spelling via the successor table while the dictionary is still unsure. */
    private fun learn(use: Observation) {
        val here = use.context ?: return
        if (!learning || !doc.hasContext || !Vocabulary.valid(use.word) || blocked(use.word)) return
        val revision = learningRevision
        val dictionary = vocabulary.version
        if (use.dictionary != null && use.dictionary != dictionary) return
        fun confirmed(status: Membership) {
            if (!active || revision != learningRevision || dictionary != vocabulary.version ||
                status == Membership.EXCLUDED || blocked(use.word)) return
            use.rejected?.word?.takeUnless { it.equals(use.word, true) }?.let(preferences::discard)
            val spelling = if (status == Membership.MISSING && !vocabulary.contains(use.word)) {
                if (!seen.add(here.last to preferences.id(use.word))) return
                if (seen.size > 256) seen.remove(seen.first())
                vocabulary.observe(use.word, here, use.deliberate) ?: return
            } else use.word
            use.correction?.let { source.acceptTaps(it.typed, spelling, it.taps) }
            val original = use.rejected
            original?.verticalError?.let(source::acceptSwipe)
            preferences.record(here, spelling, use.signal, original?.word, original?.base, original?.gap,
                spelling = original?.spelling == true)
        }
        if (use.membership == null) source.lookup(use.word, ::confirmed) else confirmed(use.membership)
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
            } else if (fix.isEmpty() && boundary.observation != null && doc.matches()) {
                observe(boundary.observation.copy(membership = ranked.membership), boundary.separator)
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
        val fix = if (check) readyFix() else ""
        val deferred = if (check && answer == null && separator != "\n")
            PendingCorrection(version, typed, separator, automatic, nanos(), observation()) else null
        undo = null
        val saved = typed
        when {
            double && doc.put(". ", " ") -> undo = Undo(". ", " ")
            fix.isNotEmpty() && fix != saved && doc.put(fix + separator, saved) ->
                undo = Undo(fix + separator, saved, true)
            !doc.put(separator) -> { reset(); return }
        }
        val use = pending?.observation ?: if (undo == null && deferred == null) observation() else null
        clearWord()
        if (use != null) observe(use, separator)
        gapAfterPunctuation = addGap
        spaceAt = if (space && !double) time else -1
        forced = null
        pending = deferred
        if (deferred == null) predict()
    }

    // Only a fresh word with a real key hit for every letter can provide
    // spatial feedback. Wait for the same confirmation as a language choice.
    private fun tapCorrection(word: String): TapCorrection? {
        if (typed.length < 2 || typed.length != word.length || typed.equals(word, true) ||
            reviewedTail != null || editedFrom != null || !typed.all(Char::isLetter) ||
            answer?.words?.any { it.equals(word, true) } != true) return null
        if (typed.indices.any { offsets[2 * it] == 0f && offsets[2 * it + 1] == 0f }) return null
        return TapCorrection(query(), offsets.copyOf(2 * typed.length))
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
            val use = if (learning) {
                if (prediction && gap.isNotEmpty()) unsettled?.let(::learn)
                val rejected = when {
                    priorChoice != null -> attempt?.correctedTo(word) ?: Original(priorChoice.inserted)
                    editedFrom != null -> editedFrom
                    reviewedTail != null -> Original(typed)
                    typed.length >= 3 && answer?.known == false && !word.startsWith(typed, true) &&
                        !answer?.replacement.isNullOrEmpty() && word.length <= typed.length + 1 ->
                        Original(query(), spelling = true)
                    else -> null
                }
                val signal = if (rejected != null) Signal.CORRECTED else Signal.CHOSEN
                val status = if (word == typed) answer?.membership else Membership.INDEXED
                Observation(previous, if (word == typed) query() else word, status, signal,
                    rejected, deliberate = true, dictionary = vocabulary.version, correction = tapCorrection(word))
            } else null
            reset()
            unsettled = use
            accepted = Accepted(word, gap, prediction = prediction)
            predict()
            changed()
        }
    }

    fun backspace() {
        if (!active) return
        learningRevision++
        val reversal = undo
        val last = accepted
        val deleting = attempt?.takeIf { it.remaining > 0 && !doc.selection }
        attempt = null
        val original = if (learning && !doc.selection && doc.before.lastOrNull()?.wordPart() == true) {
            // A manual edit still rejects the original winner, but the
            // score gap and endpoint heights described a different choice.
            deleting?.original ?: editedFrom ?: unsettled?.rejected?.copy(gap = null, verticalError = null) ?:
                Original(last?.inserted ?: typed.ifEmpty { doc.before.takeLastWhile { it.wordPart() } })
        } else null
        undo = null
        forced = null
        spaceAt = -1
        when {
            reversal != null && reversal.following == 0 && (reversal.inserted.isNotEmpty() || doc.matches()) &&
                doc.put(reversal.original, reversal.inserted) -> {
                clearWord()
                if (reversal.reject) {
                    if (field.personal) vocabulary.reject(reversal.original)
                    typed = reversal.original
                    editedFrom = Original(reversal.inserted.dropLast(1))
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
            else -> {
                if (reviewedTail == null && typed.isNotEmpty() && doc.before.endsWith(typed.dropLast(1))) {
                    editedFrom = original
                    intentional = true
                    typed = typed.dropLast(1)
                    if (typed.isNotEmpty()) request() else resumeWord(original)
                } else resumeWord(original)
                if (deleting != null) attempt = deleting.copy(remaining = deleting.remaining - 1, erasedAt = nanos())
                if (reversal != null && reversal.following > 0) {
                    undo = reversal.copy(following = reversal.following - 1)
                }
            }
        }
        changed()
    }

    private fun resumeWord(original: Original? = null) {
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
            if (original != null && tail.isEmpty() && start.canStartWord()) {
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
        val gap = if (field.kind == Kind.LITERAL && !field.literalSearch && accepted?.swipe == true)
            " " else nextSpace()
        val fix = boundaryFix(gap)
        val original = if (fix.isEmpty()) "" else typed
        val preceding = if (fix.isEmpty()) doc.before else doc.before.dropLast(original.length) + fix
        val previousUse = if (fix.isEmpty()) pending?.observation ?: observation() else null
        val separated = pending?.separator?.isBlank() == true
        pending = null
        val token = ++version
        val anchor = doc.version
        val suggest = field.words && doc.hasContext
        val previous = if (suggest) contextOf(preceding) else null
        val history = preceding.history()
        val upperCase = capitalAfter(preceding + gap)
        val allCaps = held || locked
        val hint = previous?.let(preferences::swipeHint)
        val erased = attempt?.retry(nanos()).orEmpty()
        attempt = null
        val downY = gesture.y.first()
        val liftY = gesture.y.last()
        source.swipe(gesture, history, suggest && field.personal, hint) { result ->
            if (token != version || result.isEmpty() || !canInsertRecognition(anchor)) {
                complete(false)
                return@swipe
            }
            val ranked = when {
                !suggest -> listOf(result.first().word)
                field.personal -> preferences.rankSwipe(previous, result, erased)
                else -> result.take(4).map { it.word }
            }
            val alternatives = ranked.map { it.formatted(upperCase, allCaps) }.distinct()
            val best = alternatives.firstOrNull()
            // The implicit space is a word boundary. Commit the fix and
            // swipe together only after the editor and gesture check out.
            if (best == null || !doc.put(fix + gap + best, original)) {
                complete(false)
                return@swipe
            }
            if (suggest && (gap.isNotEmpty() || separated)) previousUse?.let(::learn)
            reset()
            if (fix.isNotEmpty()) undo = Undo(fix + gap, original, true, following = best.length)
            if (suggest || (field.kind == Kind.LITERAL && doc.hasContext)) {
                // The automatic winner supplies no evidence. Keep its identity
                // so a subsequent choice can reverse a learned promotion.
                accepted = Accepted(best, gap, swipe = true)
                if (learning) {
                    val base = result.first { !blocked(it.word) }.word
                    attempt = Attempt(Original(best, base), erased, best.length,
                        offered = result.filter { it.word in ranked },
                        downY = downY, liftY = liftY)
                }
                choices = alternatives.drop(1).take(3)
            }
            changed()
            complete(true)
        }
    }

    fun cancelPending() {
        learningRevision++
        attempt = null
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

    internal fun beginSpeech(): SpeechInput {
        if (!doc.matchesInput()) {
            reset()
            doc.refresh()
        }
        // A selection can include the space after the preceding word.
        // Separate spoken words on both sides of the replacement.
        val gap = nextSpace(replacingWords = field.wordSpacing)
        val fix = boundaryFix(gap).takeIf { it.isNotEmpty() }?.let { SpellingChange(typed, it) }
        val previous = if (fix == null) pending?.observation ?: observation() else null
        val separated = pending?.separator?.isBlank() == true
        // A late suggestion must not replace words entered by dictation.
        pending = null
        val token = ++version
        val capital = shiftHeld || capitalAfter(doc.before + gap)
        return SpeechInput(doc, field, gap, capital, { active && version == token && field.recognition }, fix) { result ->
            if (result == SpeechEnd.CHANGED) {
                learningRevision++
                reset()
            } else if (result == SpeechEnd.INSERTED || result == SpeechEnd.PARTIAL) {
                if (result == SpeechEnd.INSERTED && (gap.isNotEmpty() || separated)) previous?.let(::learn)
                reset()
                // Dictated text provides context, never a vote for itself.
                if ((field.wordSpacing || field.literalSearch) && doc.hasContext) accepted = Accepted("", "")
                predict()
            }
            changed()
        }
    }

    fun dictation(text: String, anchor: Long): Boolean {
        if (text.isBlank() || !canInsertRecognition(anchor)) return false
        val input = beginSpeech()
        return input.segment(text.trim(), final = true) && input.finish()
    }

    fun move(steps: Int, select: Boolean) {
        if (!active || !field.canMove || !doc.move(steps, select)) return
        learningRevision++
        reset()
        resumeWord()
        changed()
    }

    fun deleteWords(count: Int) {
        if (!active || !field.canMove || doc.selection) return
        val removed = doc.before.lastWords(count)
        if (removed.isEmpty()) return
        val deleting = attempt?.takeIf { removed == it.original.word.take(it.remaining) }
        learningRevision++
        reset()
        if (doc.put("", removed)) {
            if (deleting != null) {
                attempt = deleting.copy(remaining = 0, erasedAt = nanos())
                editedFrom = deleting.original
                intentional = true
            }
            undo = Undo("", removed)
            predict()
        }
        changed()
    }

    fun enter(time: Long) {
        if (!active) return
        if (field.multiline && field.action <= 1) type("\n", time)
        else {
            val use = pending?.observation ?: observation()
            reset()
            if (doc.enter() && use != null) learn(use)
            changed()
        }
    }
}
