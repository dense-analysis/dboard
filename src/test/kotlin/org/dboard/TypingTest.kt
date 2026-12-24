// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.text.InputType.*
import android.view.inputmethod.EditorInfo
import org.dboard.editor.*
import org.dboard.language.*
import org.dboard.language.WordPreferences.Signal
import org.dboard.settings.Options
import org.junit.Assert.*
import org.junit.Test

class TypingTest {
    private class Port(var text: String = "") : Editor {
        var left = text.length
        var right = left
        var reads = 0
        var accepts = true
        var readable = true
        var action = -1
        override fun read(): Window? {
            reads++
            if (!readable) return null
            val start = minOf(left, right)
            val end = maxOf(left, right)
            return Window(text.take(start), text.drop(end), text.substring(start, end).take(512), right)
        }
        override fun write(value: String): Boolean {
            if (!accepts) return false
            val start = minOf(left, right)
            text = text.replaceRange(start, maxOf(left, right), value)
            return select(start + value.length, start + value.length)
        }
        override fun replace(suffix: String, value: String, tail: String): Boolean {
            if (!accepts) return false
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
            left = start
            right = end
            return true
        }
    }

    private class Source : WordSource {
        var gesture: ((List<String>) -> Unit)? = null
        val requests = mutableListOf<Pair<String, (Candidates) -> Unit>>()
        var history = emptyList<String>()
        var delay = false
        var private = true
        override fun suggest(
            typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
        ) {
            requests += typed to done
            if (personal) private = false
            if (!delay) done(when (typed) {
                "" -> Candidates(words = listOf("one", "two", "three"))
                "teh" -> Candidates(false, "the", listOf("the", "tech"))
                else -> Candidates()
            })
        }
        override fun swipe(path: Gesture, history: List<String>, personal: Boolean, done: (List<String>) -> Unit) {
            gesture = done
            this.history = history
            if (personal) private = false
        }
    }

    private val editor = Port()
    private val source = Source()
    private var now = 0L
    private val vocabulary = Vocabulary {}
    private val gesture = Gesture(floatArrayOf(.1f, .7f), floatArrayOf(.3f, .3f), floatArrayOf(0f, 70f))
    private fun open(field: Field = Field(), options: Options = Options()) = Typing(
        Document(editor, field, editor.left, editor.right), field, options, vocabulary, source, { now },
    ) {}.apply { start() }

    private fun Typing.typeAll(text: String) {
        text.forEachIndexed { index, c -> type(c.toString(), 1000 + index * 60L) }
    }

    @Test fun historyReadsOnlyTheLastEightWordsOfTheCurrentSentence() {
        assertEquals(listOf("she'll", "be", "there"), "Before? She’ll be there".history())
        val random = kotlin.random.Random(95)
        val token = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")
        val chars = "abCD'’-. !?\n…123é_"
        repeat(500) {
            val input = buildString { repeat(512) { append(chars.random(random)) } }
            val sentence = input.substring(input.lastIndexOfAny(".!?\n…".toCharArray()) + 1)
            val expected = token.findAll(sentence).map { it.value.replace('’', '\'').lowercase() }.toList()
            assertEquals(expected.takeLast(8), input.history())
        }
        assertEquals(List(8) { "word" }, "word ".repeat(5000).history())
    }

    @Test fun automaticAndManualCase() {
        val typing = open()
        assertTrue(typing.upper)
        typing.typeAll("teh ")
        assertEquals("The ", editor.text)
        typing.backspace()
        assertEquals("Teh", editor.text)
        typing.typeAll(" teh ")
        assertEquals("Teh teh ", editor.text)
        assertTrue(vocabulary.protected("teh"))
        typing.shift(2000)
        typing.shift(2120)
        typing.typeAll("abc")
        assertEquals("Teh teh ABC", editor.text)
        typing.shift(3000)
        assertFalse(typing.locked)
        typing.typeAll("x")
        assertTrue(editor.text.endsWith("ABCx"))
    }

    @Test fun heldShiftMakesManualCapitalsAcrossWordsWithoutLocking() {
        val typing = open()
        typing.holdShift(true)
        assertFalse(typing.locked)
        typing.typeAll("teh ")
        assertEquals("TEH ", editor.text)
        assertEquals(listOf("T", "TE", "TEH", ""), source.requests.map { it.first })
        assertEquals("ONE", typing.choices.first())
        typing.holdShift(false)
        assertEquals("one", typing.choices.first())
        typing.holdShift(true)
        typing.typeAll("ab")
        typing.backspace()
        typing.typeAll("é")
        assertTrue(typing.upper)
        typing.holdShift(false)
        assertFalse(typing.upper)
        typing.typeAll("c. d")
        assertEquals("TEH AÉc. D", editor.text)
    }

    @Test fun heldShiftPreservesCapsLockAndWorksWithoutEditorReads() {
        val typing = open(Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0))
        typing.holdShift(true)
        typing.typeAll("a2b")
        typing.holdShift(false)
        typing.typeAll("c")
        typing.caps()
        typing.holdShift(true)
        typing.typeAll("d")
        typing.holdShift(false)
        assertTrue(typing.locked)
        typing.typeAll("e")
        assertEquals("A2BcDE", editor.text)
        assertEquals(0, editor.reads)
    }

    @Test fun delayedInputUsesShiftFromTheOriginalTouch() {
        val typing = open(options = Options(capitalise = false))
        typing.holdShift(true)
        typing.wordSwipe(gesture) { assertTrue(it) }
        typing.holdShift(false)
        source.gesture!!(listOf("hello", "help"))
        assertEquals("HELLO", editor.text)
        assertEquals(listOf("HELP"), typing.choices)
        typing.type("x", 100, held = true)
        typing.holdShift(true)
        typing.type("y", 200, held = false)
        assertEquals("HELLO Xy", editor.text)
    }

    @Test fun punctuationAndDoubleSpace() {
        val typing = open()
        typing.typeAll("hello  world! how ")
        assertEquals("Hello. World! How ", editor.text)
        typing.type(" ", 4000)
        assertEquals("Hello. World! How  ", editor.text)
        typing.typeAll("are  ")
        typing.backspace()
        assertTrue(editor.text.endsWith("are "))
    }

    @Test fun explicitCapsLockForAssistiveInput() {
        val typing = open()
        typing.caps()
        assertTrue(typing.locked)
        typing.typeAll("hi")
        typing.caps()
        assertFalse(typing.locked)
        typing.typeAll("gh")
        assertEquals("HIgh", editor.text)
    }

    @Test fun acceptanceAndMovingThroughEmoji() {
        val typing = open()
        typing.typeAll("one")
        typing.choose("One")
        typing.typeAll("two ")
        assertEquals("One two ", editor.text)
        val family = "👨🏽‍👩🏽‍👧🏽‍👦🏽"
        typing.insert(family + "🇬🇧" + "e\u0301")
        typing.move(-2, true)
        assertEquals("🇬🇧e\u0301", editor.text.substring(editor.right, editor.left))
        typing.backspace()
        assertEquals("One two $family", editor.text)
        typing.backspace()
        assertEquals("One two ", editor.text)
        typing.deleteWords(1)
        assertEquals("One ", editor.text)
        typing.backspace()
        assertEquals("One two ", editor.text)
    }

    @Test fun gestureAlternativesReplaceOnlyTheirOwnWord() {
        val typing = open()
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("cat", "can", "car", "cut"))
        assertEquals("Cat", editor.text)
        assertEquals(listOf("Can", "Car", "Cut"), typing.choices)
        typing.choose("Car")
        typing.wordSwipe(gesture) { assertTrue(it) }
        assertEquals(listOf("car"), source.history)
        source.gesture!!(listOf("door", "doer"))
        assertEquals("Car door", editor.text)
        typing.choose("doer")
        assertEquals("Car doer", editor.text)
        typing.backspace()
        assertEquals("Car doe", editor.text)
    }

    @Test fun predictionsCanBeChainedWithoutOverwritingTheLastChoice() {
        val typing = open()
        typing.typeAll("one")
        typing.choose("One")
        assertEquals(listOf("one", "two", "three"), typing.choices)
        typing.choose("two")
        typing.choose("three")
        assertEquals("One two three", editor.text)
        typing.backspace()
        assertEquals("One two", editor.text)
        typing.typeAll(" ")
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("car", "cat"))
        typing.choose("cat")
        typing.choose("two")
        assertEquals("One two cat two", editor.text)
        typing.typeAll(".now")
        assertEquals("One two cat two. Now", editor.text)
    }

    @Test fun noRetrievalDisablesLearningAndAvoidsAllUppercase() {
        editor.readable = false
        val typing = open(options = Options(learn = true))
        typing.typeAll("dboard dboard dboard ")
        assertEquals("dboard dboard dboard ", editor.text)
        assertTrue(source.requests.isEmpty())
        assertTrue(vocabulary.words.isEmpty())
        typing.shift(4000)
        typing.typeAll("one")
        assertTrue(editor.text.endsWith("One"))
        typing.type(" ", 5000)
        assertTrue(typing.dictation("new words", typing.doc.version))
        assertTrue(editor.text.endsWith("One new words"))
    }

    @Test fun cursorOffsetGuardsRepeatedPassagesEvenBeforeASelectionCallback() {
        val repeated = "sample ".repeat(100)
        editor.text = repeated.repeat(3)
        editor.select(repeated.length, repeated.length)
        val typing = open()
        val before = typing.doc.version
        typing.wordSwipe(gesture) { assertFalse(it) }
        editor.select(repeated.length * 2, repeated.length * 2)
        source.gesture!!(listOf("unexpected"))
        assertFalse(typing.dictation("unexpected", before))
        assertEquals(repeated.repeat(3), editor.text)
    }

    @Test fun legacyEditorsAndPrivateOptions() {
        val legacy = Field.of(TYPE_NULL, 0)
        assertTrue(legacy.keyEvents)
        open(legacy).typeAll("teh  ")
        assertEquals("teh  ", editor.text)
        assertEquals(0, editor.reads)
        assertFalse(Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_AUTO_COMPLETE, 0).words)
        for (flags in listOf("nm", "org.example.noMicrophoneKey", "x, nm, y")) {
            val field = Field.of(TYPE_CLASS_TEXT, 0, flags)
            assertTrue(field.personal)
            val typing = open(field)
            assertTrue(typing.dictation("hello", typing.doc.version))
        }
        for (flags in listOf("incognitoMode", "com.example.noPersonalizedLearning")) {
            val field = Field.of(TYPE_CLASS_TEXT, 0, flags)
            assertFalse(field.clipboard || field.personal)
            val typing = open(field)
            assertTrue(typing.dictation("hello", typing.doc.version))
        }
    }

    @Test fun recognitionWithoutSuggestionsDoesNotUseOrTeachPrivateWords() {
        val variants = listOf(TYPE_TEXT_FLAG_AUTO_COMPLETE, TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            TYPE_TEXT_VARIATION_FILTER, TYPE_TEXT_VARIATION_PHONETIC, TYPE_TEXT_VARIATION_URI,
            TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        for (variant in variants) {
            val field = Field.of(TYPE_CLASS_TEXT or variant, EditorInfo.IME_ACTION_SEARCH, "app.nm")
            editor.text = "example"
            editor.select(3, 3)
            val typing = open(field)
            assertTrue(typing.dictation("test", typing.doc.version))
            typing.wordSwipe(gesture) { assertTrue(it) }
            assertEquals(listOf("exatest"), source.history)
            source.gesture!!(listOf("cat", "car"))
            assertEquals("exatestcatmple", editor.text)
            assertTrue(typing.choices.isEmpty())
        }
        assertTrue(source.private)
        assertTrue(source.requests.isEmpty())
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun searchSwipesUseAvailableContextAndKeepTheStripEmpty() {
        val typing = open(Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            EditorInfo.IME_ACTION_SEARCH, "nm"))
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("first", "fire"))
        typing.wordSwipe(gesture) { assertTrue(it) }
        assertEquals(listOf("first"), source.history)
        source.gesture!!(listOf("result"))
        assertEquals("first result", editor.text)
        assertTrue(typing.choices.isEmpty())
        assertTrue(source.private)
    }

    @Test fun passwordsAndKeyOnlyEditorsAcceptRecognitionWithoutReadingOrLearning() {
        val types = listOf(TYPE_NULL, TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        for (type in types) {
            val typing = open(Field.of(type, 0))
            typing.wordSwipe(gesture) { assertTrue(it) }
            source.gesture!!(listOf("cat", "car"))
            assertTrue(typing.dictation("dog", typing.doc.version))
            assertTrue(editor.text.endsWith("catdog"))
            assertTrue(typing.choices.isEmpty())
            assertTrue(source.history.isEmpty())
        }
        assertTrue(source.private)
        assertEquals(0, editor.reads)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun numericKeypadsSkipRecognition() {
        for (type in listOf(TYPE_CLASS_NUMBER, TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
            TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME)) {
            val typing = open(Field.of(type, 0))
            typing.wordSwipe(gesture) { assertFalse(it) }
            assertFalse(typing.dictation("123", typing.doc.version))
        }
        assertNull(source.gesture)
        assertEquals("", editor.text)
        assertEquals(0, editor.reads)
    }

    @Test fun recognitionReplacesOnlyTheOriginalSelection() {
        editor.text = "old query"
        editor.select(0, 3)
        val typing = open(Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0))
        assertTrue(typing.dictation("new", typing.doc.version))
        assertEquals("new query", editor.text)
        editor.select(4, 9)
        assertTrue(typing.selectionChanged(4, 9))
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("search"))
        assertEquals("new search", editor.text)
        val anchor = typing.doc.version
        editor.select(0, 3)
        assertFalse(typing.dictation("stale", anchor))
        assertEquals("new search", editor.text)
    }

    @Test fun dictationRetriesAfterAnEditorRewriteAtTheSameSelection() {
        editor.text = "old"
        editor.select(0, 3)
        val typing = open()
        editor.text = "new"
        assertFalse(typing.dictation("late", typing.doc.version))
        assertEquals("new", editor.text)
        assertTrue(typing.dictation("retry", typing.doc.version))
        assertEquals("Retry", editor.text)
    }

    @Test fun losingAccessDuringRecognitionDiscardsOnlyTheOutstandingResult() {
        val typing = open()
        typing.typeAll("hi")
        typing.wordSwipe(gesture) { assertFalse(it) }
        editor.readable = false
        source.gesture!!(listOf("late"))
        assertEquals("Hi", editor.text)
        assertTrue(typing.dictation("!", typing.doc.version))
        assertEquals("Hi!", editor.text)
    }

    @Test fun blindRecognitionStillChecksSessionAndCursorAndRespectsSwipeOptOut() {
        val field = Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0)
        open(field, Options(swipe = false)).wordSwipe(gesture) { assertFalse(it) }
        assertNull(source.gesture)
        val typing = open(field)
        val anchor = typing.doc.version
        typing.wordSwipe(gesture) { assertFalse(it) }
        assertTrue(typing.selectionChanged(1, 1))
        source.gesture!!(listOf("late"))
        assertFalse(typing.dictation("late", anchor))
        typing.wordSwipe(gesture) { assertFalse(it) }
        typing.close()
        source.gesture!!(listOf("late"))
        assertFalse(typing.dictation("late", typing.doc.version))
        assertEquals("", editor.text)
        assertEquals(0, editor.reads)
    }

    @Test fun staleGestureAndDictationAreRejected() {
        val typing = open()
        typing.typeAll("ok ")
        val id = typing.doc.version
        typing.wordSwipe(gesture) { assertFalse(it) }
        editor.text = "no "
        source.gesture!!(listOf("cat"))
        assertFalse(typing.dictation("Late", id))
        assertEquals("no ", editor.text)
        typing.wordSwipe(gesture) { assertFalse(it) }
        typing.close()
        source.gesture!!(listOf("cat"))
        assertFalse(typing.dictation("Late", id))
        assertEquals("no ", editor.text)
    }

    @Test fun delayedSuggestionAfterCursorAndTypingChanges() {
        source.delay = true
        val typing = open()
        typing.typeAll("teh")
        source.requests[1].second(Candidates(words = listOf("stale")))
        assertEquals(listOf("Teh"), typing.choices)
        val late = source.requests.last().second
        assertFalse(typing.selectionChanged(3, 3))
        editor.select(0, 0)
        assertTrue(typing.selectionChanged(0, 0))
        late(Candidates(false, "the", listOf("the")))
        // The cursor now reviews the word to its right. Only that lookup
        // may supply alternatives, even if the typed spelling is the same.
        assertEquals(listOf("Teh"), typing.choices)
        source.requests.last().second(Candidates(words = listOf("tech")))
        assertEquals(listOf("Teh", "Tech"), typing.choices)
        typing.typeAll(" ")
        assertEquals(" Teh", editor.text)
    }

    @Test fun aQuickSeparatorCanUseThePendingAnswerAndStillUndo() {
        val typing = open()
        source.delay = true
        typing.typeAll("teh ")
        assertEquals("Teh ", editor.text)
        val answer = source.requests.last { it.first == "teh" }.second
        answer(Candidates(false, "the"))
        assertEquals("The ", editor.text)
        answer(Candidates(false, "another"))
        assertEquals("The ", editor.text)
        typing.backspace()
        assertEquals("Teh", editor.text)
        assertTrue(vocabulary.protected("teh"))
    }

    @Test fun lateCorrectionCannotOverwriteANewTapOrAnExternalEdit() {
        val typing = open()
        source.delay = true
        typing.typeAll("teh a")
        source.requests.last { it.first == "teh" }.second(Candidates(false, "the"))
        assertEquals("Teh a", editor.text)
        typing.typeAll(" teh ")
        val late = source.requests.last { it.first == "teh" }.second
        editor.text = "Teh a own "
        late(Candidates(false, "the"))
        assertEquals("Teh a own ", editor.text)
        typing.close()
        late(Candidates(false, "the"))
        assertEquals("Teh a own ", editor.text)
    }

    @Test fun lateCorrectionDoesNotDiscardNewerSuggestions() {
        val typing = open()
        source.delay = true
        typing.typeAll("teh a")
        val old = source.requests.last { it.first == "teh" }.second
        val current = source.requests.last { it.first == "a" }.second
        current(Candidates(true, words = listOf("and", "apple")))
        val choices = typing.choices
        old(Candidates(false, "the"))
        assertEquals(listOf("a", "and", "apple"), choices)
        assertEquals(choices, typing.choices)
        typing.choose("apple")
        assertEquals("Teh apple", editor.text)
    }

    @Test fun firstWordWaitsForInputEvenWithLearnedPredictions() {
        vocabulary.preferences.apply { record(context(""), "Orchid", Signal.CHOSEN) }
        val typing = open()
        assertTrue(typing.choices.isEmpty())
        assertTrue(source.requests.isEmpty())
        typing.typeAll("o")
        assertTrue("Orchid" in typing.choices)
        typing.backspace()
        assertTrue(typing.choices.isEmpty())
        assertEquals(listOf("o"), source.requests.map { it.first })
    }

    @Test fun punctuationAloneDoesNotStartPredictions() {
        val typing = open()
        typing.typeAll(".")
        assertTrue(typing.choices.isEmpty())
        typing.typeAll(" ! ")
        assertTrue(source.requests.isEmpty())
        typing.typeAll("a")
        assertEquals("a", source.requests.last().first)
        typing.backspace()
        assertTrue(typing.choices.isEmpty())
    }

    @Test fun whitespaceAndLateRepliesCannotRevealSuggestionsAfterClearing() {
        editor.text = " \t\n "
        editor.select(1, 1)
        val typing = open()
        assertTrue(typing.choices.isEmpty())
        assertTrue(source.requests.isEmpty())
        source.delay = true
        typing.insert("a ")
        val reply = source.requests.last()
        assertEquals("", reply.first)
        typing.backspace()
        typing.backspace()
        reply.second(Candidates(words = listOf("private")))
        typing.caps()
        assertTrue(editor.text.isBlank())
        assertTrue(typing.choices.isEmpty())
    }

    @Test fun clearingTextInTheAppDropsThePreviousPrediction() {
        editor.text = "hello "
        editor.select(6, 6)
        val typing = open()
        assertEquals("one", typing.suggestionAt(1))
        editor.text = ""
        editor.select(0, 0)
        assertTrue(typing.selectionChanged(0, 0))
        typing.typeAll("  ")
        assertTrue(typing.choices.isEmpty())
        assertEquals(1, source.requests.size)
        typing.typeAll("hi ")
        assertEquals("one", typing.suggestionAt(1))
    }

    @Test fun shiftChangesPredictionsWithoutAnotherQuery() {
        editor.text = "Hi. "
        editor.select(4, 4)
        val typing = open()
        assertEquals("One", typing.choices.first())
        typing.shift(100)
        assertEquals("one", typing.choices.first())
        typing.shift(180)
        assertEquals("ONE", typing.choices.first())
        assertEquals(1, source.requests.size)
        typing.choose("ONE")
        assertEquals("Hi. ONE", editor.text)
        typing.caps()
        assertEquals("one", typing.choices.first())
    }

    @Test fun consecutivePunctuationKeepsAnAcceptedWordsSpace() {
        val typing = open()
        typing.typeAll("one")
        typing.choose("One")
        typing.typeAll("?!now")
        assertEquals("One?! Now", editor.text)
    }

    @Test fun strongestPredictionAndCorrectionOccupyTheCentre() {
        editor.text = "Hi. "
        editor.select(4, 4)
        val typing = open()
        fun visible() = (0..2).map(typing::suggestionAt)
        assertEquals(listOf("Two", "One", "Three"), visible())
        typing.typeAll("teh")
        assertEquals(listOf("Teh", "The", "Tech"), visible())
        typing.typeAll(" ")
        source.delay = true
        typing.typeAll("a")
        assertEquals(listOf("", "a", ""), visible())
        source.requests.last().second(Candidates(true, words = listOf("an", "and")))
        assertEquals(listOf("an", "a", "and"), visible())
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("word", "work", "worm", "world"))
        assertEquals(listOf("worm", "work", "world"), visible())
    }

    @Test fun personalCompletionDoesNotConcealAnAutomaticReplacement() {
        vocabulary.preferences.apply { record(context(""), "Tehran", Signal.CHOSEN) }
        val typing = open()
        typing.typeAll("teh")
        assertEquals(listOf("Teh", "The", "Tehran"), (0..2).map(typing::suggestionAt))
        typing.typeAll(" ")
        assertEquals("The ", editor.text)
    }

    @Test fun noDelayedCorrectionAfterDeadlineOrSelectionChange() {
        val typing = open()
        source.delay = true
        typing.typeAll("teh,")
        val late = source.requests.last { it.first == "teh" }.second
        now += 201_000_000L
        late(Candidates(false, "the"))
        assertEquals("Teh,", editor.text)
        typing.typeAll(" teh ")
        val moved = source.requests.last { it.first == "teh" }.second
        editor.select(0, 2)
        assertTrue(typing.selectionChanged(0, 2))
        moved(Candidates(false, "the"))
        assertEquals("Teh, teh ", editor.text)
    }

    @Test fun noRulesOrReadsInPasswords() {
        val flags = listOf(TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_TEXT_VARIATION_WEB_PASSWORD).map { TYPE_CLASS_TEXT or it } +
            (TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD)
        for (type in flags) {
            val field = Field.of(type, 0)
            assertTrue(field.sensitive)
            assertFalse(field.clipboard || field.personal)
            val typing = open(field, Options(learn = true))
            typing.typeAll("teh  ")
            typing.backspace()
            typing.move(-1, false)
            assertTrue(editor.text.endsWith("teh "))
        }
        assertTrue(source.requests.isEmpty())
        assertEquals(0, editor.reads)
        assertTrue(vocabulary.words.isEmpty())
    }

    @Test fun privateAndLiteralPolicies() {
        val private = Field.of(TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(private.personal || private.clipboard)
        val typing = open(private, Options(learn = true))
        assertTrue(typing.dictation("private", typing.doc.version))
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("words"))
        assertEquals("Private words", editor.text)
        typing.typeAll("local local local ")
        assertTrue(source.private)
        assertTrue(vocabulary.words.isEmpty())
        for (variant in listOf(TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_URI,
            TYPE_TEXT_FLAG_NO_SUGGESTIONS, TYPE_TEXT_VARIATION_FILTER)) {
            val field = Field.of(TYPE_CLASS_TEXT or variant, 0)
            assertFalse(field.words)
            open(field).typeAll("teh  ")
            assertTrue(editor.text.endsWith("teh  "))
        }
    }

    @Test fun failedCommitsAndSelectionReplacement() {
        val typing = open()
        editor.accepts = false
        typing.typeAll("hello")
        assertEquals("", editor.text)
        editor.accepts = true
        typing.typeAll("hello")
        editor.select(0, 5)
        assertTrue(typing.selectionChanged(0, 5))
        typing.typeAll("hi")
        assertEquals("Hi", editor.text)
        val search = open(Field.of(TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH))
        search.enter(2000)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, editor.action)
    }

    @Test fun learnOnlyWhenEnabled() {
        val typing = open(options = Options(learn = true))
        typing.typeAll("dboard dboard dboard ")
        assertTrue(vocabulary.contains("DBoard"))
        typing.typeAll("a@foo.bar a@foo.bar a@foo.bar ")
        assertFalse(vocabulary.contains("foo"))
        assertFalse(vocabulary.contains("bar"))
    }

    @Test fun swipeBackspaceOffersReplacementsAndLearnsCorrection() {
        val typing = open()
        typing.typeAll("my ")
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("cat", "car"))
        source.delay = true
        typing.backspace()
        assertEquals("My ca", editor.text)
        val (fragment, reply) = source.requests.last()
        assertEquals("ca", fragment)
        reply(Candidates(words = listOf("car", "cat")))
        typing.choose("car")
        assertEquals("My car", editor.text)
        assertEquals("car", vocabulary.preferences.run { rank(context("my"), listOf("cat", "car")) }.first())
        typing.backspace()
        assertEquals("My ca", editor.text)
    }

    @Test fun choosingAtTheCursorReplacesTheWholeWordAndPreservesPunctuation() {
        editor.text = "A cat, yes"
        editor.select(3, 3)
        source.delay = true
        val typing = open()
        val (word, reply) = source.requests.last()
        assertEquals("cat", word)
        reply(Candidates(true, words = listOf("car", "cap")))
        typing.choose("car")
        assertEquals("A car, yes", editor.text)
        assertEquals(5, editor.right)
        assertTrue(typing.doc.matches())
        typing.backspace()
        assertEquals("A ca, yes", editor.text)
        typing.move(-1, false)
        typing.typeAll("o")
        assertEquals("A coa, yes", editor.text)
        assertEquals("coa", source.requests.last().first)
    }

    @Test fun cursorSuggestionsCannotReplaceAnExternallyChangedTail() {
        editor.text = "a".repeat(30)
        editor.select(1, 1)
        source.delay = true
        val typing = open()
        source.requests.last().second(Candidates(words = listOf("answer")))
        editor.text = "a".repeat(29) + "x"
        typing.choose("answer")
        assertEquals("a".repeat(29) + "x", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun navigationAloneDoesNotTeachAnExistingWord() {
        editor.text = "some Existing"
        editor.select(editor.text.length, editor.text.length)
        val typing = open()
        assertEquals(listOf("Existing"), typing.choices)
        typing.typeAll(" ")
        typing.backspace()
        typing.typeAll(" ")
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun manualEditOutweighsOrdinaryChoice() {
        val typing = open()
        typing.typeAll("my cat")
        typing.backspace()
        typing.typeAll("r ")
        val prefs = vocabulary.preferences
        prefs.record(prefs.context("my"), "cat", Signal.CHOSEN)
        assertEquals("car", prefs.rank(prefs.context("my"), emptyList(), "").first())
        assertTrue(prefs.rank(prefs.context("other"), emptyList(), "").isEmpty())
    }

    @Test fun correctionsAndNamesBeforePunctuationNeedAWordBoundary() {
        val typing = open()
        typing.typeAll("my cat")
        typing.backspace()
        typing.typeAll("r.")
        vocabulary.preferences.apply {
            assertTrue(rank(context("my"), emptyList(), "").isEmpty())
        }
        typing.typeAll(" ")
        vocabulary.preferences.apply {
            assertEquals(listOf("car"), rank(context("my"), emptyList(), ""))
        }
        repeat(3) { typing.typeAll("swanland! ") }
        assertTrue(vocabulary.contains("Swanland"))
        repeat(3) { typing.typeAll("notaname.example ") }
        assertFalse(vocabulary.contains("notaname"))
        assertFalse(vocabulary.contains("example"))
    }

    @Test fun theNextSwipeCanConfirmACorrectionWithoutAnExplicitSpace() {
        val typing = open()
        typing.typeAll("my cat")
        typing.backspace()
        typing.typeAll("r")
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("works"))
        assertEquals("My car works", editor.text)
        vocabulary.preferences.apply {
            assertEquals(listOf("car"), rank(context("my"), emptyList(), ""))
        }
    }

    @Test fun completeCharacterByCharacterRewriteIsAlsoACorrection() {
        val typing = open()
        typing.typeAll("my ")
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("cat", "dog"))
        repeat(3) { typing.backspace() }
        assertEquals("My ", editor.text)
        typing.typeAll("dog ")
        vocabulary.preferences.apply {
            record(context("my"), "cat", Signal.CHOSEN)
            assertEquals(listOf("dog", "cat"), rank(context("my"), emptyList(), ""))
        }
    }

    @Test fun choosingAtTheStartOfAnExistingWordLeavesNoSuffix() {
        editor.text = "my cat."
        editor.select(3, 3)
        source.delay = true
        val typing = open()
        assertEquals("cat", source.requests.last().first)
        source.requests.last().second(Candidates(true, words = listOf("cattle")))
        typing.choose("cattle")
        assertEquals("my cattle.", editor.text)
        assertTrue(typing.doc.matches())
    }

    @Test fun forgottenPredictionStaysGoneAndCannotAutocorrect() {
        val typing = open()
        typing.typeAll("hi. ")
        assertTrue("One" in typing.choices)
        typing.forget("One")
        assertFalse("One" in typing.choices)
        typing.forget("the")
        typing.typeAll("teh ")
        assertEquals("Hi. Teh ", editor.text)
        assertFalse("one" in typing.choices)
    }

    @Test fun removingASpellingAllowsLiteralInputWithoutRelearningIt() {
        val typing = open()
        typing.forget("Teh")
        repeat(3) { typing.typeAll("teh ") }
        assertEquals("Teh teh teh ", editor.text)
        assertFalse(vocabulary.contains("teh"))
        assertTrue(vocabulary.preferences.excludes("teh"))
    }

    @Test fun noLearningWhenOffOrPrivate() {
        open(options = Options(learn = false)).typeAll("my name my name ")
        val private = open(Field(privateMode = true))
        private.typeAll("my name my name ")
        private.forget("one")
        val ended = open()
        ended.close()
        ended.forget("one")
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun staleWindowDropsOnlyTheAffectedSwipe() {
        val typing = open()
        editor.text = "changed"
        editor.select(7, 7)
        typing.wordSwipe(gesture) { assertFalse(it) }
        source.gesture!!(listOf("old"))
        assertEquals("changed", editor.text)
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("again"))
        assertEquals("changed again", editor.text)
    }

    @Test fun swipeRetriesAnInitiallyUnavailableEditorBeforeRecognition() {
        editor.readable = false
        val typing = open()
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("hello", "help"))
        assertEquals("hello", editor.text)
        assertTrue(typing.choices.isEmpty())
        assertTrue(source.private)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        editor.readable = true
        typing.wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(listOf("again"))
        assertEquals("hello again", editor.text)
    }

    @Test fun editorRewriteDoesNotPermanentlyBlockBackspace() {
        val typing = open()
        typing.typeAll("dog")
        editor.text = "Cat"
        typing.backspace()
        assertEquals("Cat", editor.text)
        typing.backspace()
        assertEquals("Ca", editor.text)
        assertEquals(listOf("Ca"), typing.choices)
    }

    @Test fun repeatedManualNameSurvivesDelayedLookup() {
        source.delay = true
        val typing = open()
        typing.typeAll("ask ")
        repeat(3) { i ->
            typing.shift(10000L + 1000 * i)
            typing.typeAll("zelda ")
        }
        assertEquals(listOf("Zelda"), vocabulary.words)
    }

    @Test fun aChosenSwipeAlternativeIsPreferredNextTimeOnlyInEligibleFields() {
        fun swipe(field: Field, options: Options = Options()): Typing {
            editor.text = "my "
            editor.select(3, 3)
            val typing = open(field, options)
            typing.wordSwipe(gesture) { assertTrue(it) }
            source.gesture!!(listOf("cat", "car", "cap"))
            return typing
        }
        swipe(Field()).choose("car")
        swipe(Field(privateMode = true))
        assertEquals("my cat", editor.text)
        swipe(Field(), Options(learn = false))
        assertEquals("my cat", editor.text)
        val typing = swipe(Field())
        assertEquals("my car", editor.text)
        typing.forget("car")
        swipe(Field())
        assertEquals("my cat", editor.text)
    }
}
