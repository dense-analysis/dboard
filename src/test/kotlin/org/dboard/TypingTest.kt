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
    private class Source : WordSource {
        val heights = mutableListOf<Float>()
        override fun acceptSwipe(verticalError: Float) {
            heights += verticalError
        }

        val hits = mutableListOf<Triple<String, String, List<Float>>>()
        override fun acceptTaps(typed: String, chosen: String, taps: FloatArray) {
            hits += Triple(typed, chosen, taps.toList())
        }

        var gesture: ((List<String>) -> Unit)? = null
        var scores = emptyList<Float>()
        var hint: String? = null
        var delayLookup = false
        val lookups = mutableListOf<Pair<String, (Membership) -> Unit>>()
        private fun known(word: String) = word.lowercase() in setOf("cat", "car", "dog", "my", "works", "the")
        override fun lookup(word: String, done: (Membership) -> Unit) {
            lookups += word to done
            if (!delayLookup) done(if (known(word)) Membership.INDEXED else Membership.MISSING)
        }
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
                else -> Candidates(known = known(typed))
            })
        }
        override fun swipe(
            path: Gesture, history: List<String>, personal: Boolean, hint: String?,
            done: (List<SwipeCandidate>) -> Unit,
        ) {
            this.hint = hint
            gesture = { words -> done(words.mapIndexed { i, word ->
                SwipeCandidate(word, scores.getOrElse(i) { -i * .2f })
            }) }
            this.history = history
            if (personal) private = false
        }
    }

    private val editor = MemoryEditor()
    private val source = Source()
    private var now = 0L
    private val vocabulary = Vocabulary {}
    private val gesture = Gesture(floatArrayOf(.1f, .7f), floatArrayOf(.3f, .3f), floatArrayOf(0f, 70f))
    private fun open(field: Field = Field(), options: Options = Options()) = Typing(
        Document(editor, field, editor.left, editor.right), field, options, vocabulary, source, { now },
    ) {}.apply { start() }

    private fun SpeechInput.end(part: String) = segment(part, final = true) && finish()

    private fun Typing.typeAll(text: String) {
        text.forEachIndexed { index, c -> type(c.toString(), 1000 + index * 60L) }
    }

    private fun Typing.swipe(vararg results: String) {
        wordSwipe(gesture) { assertTrue(it) }
        source.gesture!!(results.toList())
    }

    @Test fun swipingAcrossATypoUsesTheCorrectedHistoryAndBackspacesThroughTheBoundary() {
        val typing = open()
        typing.typeAll("teh")
        typing.wordSwipe(gesture) { assertTrue(it) }
        assertEquals("Teh", editor.text)
        assertEquals(listOf("the"), source.history)
        source.gesture!!(listOf("cat", "car"))
        assertEquals("The cat", editor.text)
        assertEquals(listOf("car"), typing.choices)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        repeat(3) { typing.backspace() }
        assertEquals("The ", editor.text)
        typing.backspace()
        assertEquals("Teh", editor.text)
        typing.swipe("dog")
        assertEquals("Teh dog", editor.text)
        assertEquals(listOf("teh"), source.history)
    }

    @Test fun failedOrStaleSwipeLeavesThePrecedingTextAlone() {
        val typing = open()
        typing.typeAll("teh")
        typing.wordSwipe(gesture) { assertFalse(it) }
        source.gesture!!(emptyList())
        assertEquals("Teh", editor.text)
        typing.wordSwipe(gesture) { assertFalse(it) }
        editor.text = "Tea"
        source.gesture!!(listOf("cat"))
        assertEquals("Tea", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun implicitBoundariesRespectCapitalisationAndCorrectionSettings() {
        val typing = open(Field(capitals = Capitalisation.WORDS), Options(correct = false))
        typing.typeAll("teh")
        typing.swipe("cat")
        assertEquals("Teh Cat", editor.text)
        typing.typeAll("teh")
        assertTrue(typing.beginSpeech().end("dog"))
        assertEquals("Teh Cat Teh Dog", editor.text)
    }

    @Test fun onlyCommittedSpeechCanApplyThePrecedingCorrection() {
        val typing = open()
        typing.typeAll("teh")
        val cancelled = typing.beginSpeech()
        assertTrue(cancelled.segment("cats", false))
        assertEquals("Teh cats", editor.text)
        cancelled.cancel()
        assertEquals("Teh", editor.text)
        val accepted = typing.beginSpeech()
        assertTrue(accepted.segment("cat", true))
        assertTrue(accepted.finish())
        assertEquals("The cat", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.swipe("works")
        assertEquals(listOf("the", "cat"), source.history)
        assertEquals("The cat works", editor.text)
    }

    @Test fun aNewRecordingReanchorsAfterASilentEditWithoutLearningTheDisplacedWord() {
        val typing = open()
        typing.typeAll("teh")
        editor.text = "Tea"
        val speech = typing.beginSpeech()
        assertTrue(speech.end("for two"))
        assertEquals("Tea for two", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun closingConfirmsOnlyTheLastExplicitPickStillVisibleInItsOwnEditor() {
        fun select(): Typing {
            editor.text = "we need "
            editor.select(editor.text.length, editor.text.length)
            return open().apply { choose("two") }
        }
        val memory = vocabulary.preferences
        val detached = select()
        val reads = editor.reads
        detached.close(keepChoice = false)
        assertEquals(reads, editor.reads)
        select().apply {
            editor.text = "we need ten"
            close()
        }
        select().apply { backspace(); close() }
        select().apply { vocabulary.clear(); close() }
        assertEquals("", memory.snapshot().encode())
        select().close()
        val saved = memory.snapshot().encode()
        val restored = WordPreferences.load(saved)
        assertEquals(listOf("two"), restored.rank(restored.context("we need"), emptyList()))
        assertNull(restored.swipeHint(restored.context("they need")!!))
        editor.text = ""
        editor.select(0, 0)
        open().apply { swipe("we"); swipe("need"); swipe("one", "two"); close() }
        assertEquals(saved, memory.snapshot().encode())
    }

    @Test fun choosingAnAlternativeFixTwiceChangesOnlyTheMatchingPhraseAndPreservesUndo() {
        fun typo(prefix: String, field: Field = Field(), options: Options = Options()): Typing {
            editor.text = prefix
            editor.select(prefix.length, prefix.length)
            return open(field, options).apply { typeAll("teh") }
        }
        repeat(2) {
            typo("all new ").apply {
                assertEquals("the", suggestionAt(1))
                choose("tech")
                type(" ", 2000)
                close()
            }
        }
        assertEquals("the", typo("this new ").suggestionAt(1))
        assertEquals("the", typo("all new ", Field(privateMode = true)).suggestionAt(1))
        assertEquals("the", typo("all new ", options = Options(learn = false)).suggestionAt(1))
        val typing = typo("all new ")
        assertEquals("tech", typing.suggestionAt(1))
        typing.type(" ", 2000)
        assertEquals("all new tech ", editor.text)
        typing.backspace()
        assertEquals("all new teh", editor.text)
        typing.type(" ", 2100)
        assertEquals("all new teh ", editor.text)
    }

    @Test fun erasingRepeatedSwipesTriesOtherPlausibleWordsAndKeepsTheOriginalAvailable() {
        val typing = open()
        fun retry() = typing.swipe("cat", "car", "cap", "can")
        retry()
        assertEquals("Cat", editor.text)
        repeat(3) { typing.backspace() }
        retry()
        assertEquals("Car", editor.text)
        assertEquals("Cat", typing.suggestionAt(1))
        typing.backspace()
        typing.deleteWords(1)
        retry()
        assertEquals("Cap", editor.text)
        assertTrue("Car" in typing.choices)
        typing.deleteWords(1)
        retry()
        assertEquals("Can", editor.text)
        typing.typeAll(" ")
        assertEquals("", vocabulary.preferences.snapshot().encode())
        retry()
        assertEquals("Can cat", editor.text)
    }

    @Test fun retryRespectsNewMotionStrongScoresAndExpiry() {
        val typing = open()
        typing.swipe("cat", "car")
        typing.deleteWords(1)
        typing.swipe("dog", "cat")
        assertEquals("Dog", editor.text)
        repeat(3) { typing.backspace() }
        source.scores = listOf(8f, 4.9f)
        typing.swipe("dog", "dot")
        assertEquals("Dog", editor.text)
        typing.deleteWords(1)
        source.scores = emptyList()
        now += 9_000_000_000L
        typing.swipe("dog", "dot")
        assertEquals("Dog", editor.text)
        typing.deleteWords(1)
        typing.backspace()
        assertEquals("Dog", editor.text)
        typing.swipe("dog", "dot")
        assertEquals("Dog dog", editor.text)
    }

    @Test fun editingOrMovingElsewhereCancelsTheRetry() {
        val typing = open()
        typing.swipe("cat", "car")
        typing.backspace()
        typing.swipe("cat", "car")
        assertEquals("Ca cat", editor.text)
        typing.deleteWords(1)
        typing.move(-1, false)
        typing.move(1, false)
        typing.swipe("cat", "car")
        assertEquals("Ca cat", editor.text)
        typing.deleteWords(2)
        typing.swipe("cat", "car")
        assertEquals("Cat", editor.text)
    }

    @Test fun retryChoiceIsLocalUntilAnotherWordIsExplicitlyChosenAndKept() {
        val typing = open()
        typing.swipe("my")
        typing.swipe("cat", "car", "cap")
        typing.deleteWords(1)
        typing.swipe("cat", "car", "cap")
        assertEquals("My car", editor.text)
        typing.choose("cap")
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.swipe("works")
        assertEquals("My cap works", editor.text)
        editor.text = "my "
        editor.select(3, 3)
        open().swipe("cat", "car", "cap")
        assertEquals("cap", source.hint)
        assertEquals("my cap", editor.text)
    }

    @Test fun deletingThroughAnApostropheKeepsTheOriginalWrongWinner() {
        val typing = open()
        typing.swipe("my")
        typing.swipe("can't", "cat")
        repeat(5) { typing.backspace() }
        typing.typeAll("cat ")
        assertEquals("My cat ", editor.text)
        vocabulary.preferences.apply {
            val result = listOf(SwipeCandidate("can't", 1.2f), SwipeCandidate("cat", 1f))
            assertEquals("cat", rankSwipe(context("my"), result).first())
        }
    }

    @Test fun aManualRewriteCanReverseAPreviousPromotion() {
        vocabulary.preferences.apply {
            repeat(3) { record(context("my"), "car", Signal.CORRECTED, "cat") }
        }
        val typing = open()
        typing.swipe("my")
        typing.swipe("cat", "car")
        assertEquals("My car", editor.text)
        typing.backspace()
        typing.typeAll("t ")
        assertEquals("My cat ", editor.text)
        vocabulary.preferences.apply {
            val cat = SwipeCandidate("cat", 1f)
            val car = SwipeCandidate("car", 1f)
            assertEquals("cat", rankSwipe(context("my"), listOf(cat, car)).first())
            assertEquals("car", rankSwipe(context("my"), listOf(car, cat)).first())
        }
    }

    @Test fun aTwelveWordPhraseWorksTwiceAfterCorrectionAndReload() {
        // A deterministic scored source exercises the editor on machines
        // without the model pack. SwipeReplayTest supplies real FUTO scores.
        val words = "please send the latest server logs before our team meets tomorrow morning".split(" ")
        val confusions = mapOf(
            "send" to listOf("sand", "sent", "end", "send"),
            "server" to listOf("sever", "serve", "sewer", "server"),
            "logs" to listOf("legs", "logos", "logs"),
        )
        fun pass(profile: Vocabulary, round: Int, correct: Boolean): Int {
            editor.text = ""
            editor.select(0, 0)
            val field = Field()
            val typing = Typing(Document(editor, field, 0, 0), field, Options(), profile, source) {}
            typing.start()
            var missed = 0
            for (target in words) {
                val candidates = confusions[target] ?: listOf(target)
                val gap = when (target) {
                    "send" -> .8f
                    "server" -> 6.3f
                    else -> 2.7f
                }
                source.scores = candidates.indices.map { -it * (gap + round * .05f) / candidates.size }
                typing.swipe(*candidates.toTypedArray())
                if (!editor.text.substringAfterLast(' ').equals(target, true)) {
                    missed++
                    if (correct) typing.choose(typing.choices.single { it.equals(target, true) })
                }
            }
            typing.close()
            assertEquals(words.joinToString(" "), editor.text.lowercase())
            return missed
        }
        assertEquals(3, pass(vocabulary, 1, true))
        assertEquals(1, pass(vocabulary, 2, true))
        val restored = Vocabulary(WordPreferences.load(vocabulary.preferences.snapshot().encode())) {}
        val frozen = restored.preferences.snapshot().encode()
        assertEquals(0, pass(restored, 3, false))
        assertEquals(0, pass(restored, 4, false))
        assertEquals(frozen, restored.preferences.snapshot().encode())
    }

    @Test fun disablingLearningAndPrivateFieldsDoNotTrackRetries() {
        for (private in listOf(true, false)) {
            val typing = open(Field(privateMode = private), Options(learn = private))
            typing.swipe("cat", "car")
            typing.deleteWords(1)
            typing.swipe("cat", "car")
            assertEquals("Cat", editor.text)
            typing.deleteWords(1)
            typing.close()
        }
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun swipesAndAutomaticFixesDoNotTeachTheirOwnGuesses() {
        val typing = open()
        repeat(6) { typing.swipe("cat", "car") }
        typing.typeAll(" teh ")
        assertTrue(editor.text.endsWith(" the "))
        typing.close()
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun choosingThenUndoingDoesNotRewardTheChoice() {
        val typing = open()
        typing.swipe("cat", "car")
        typing.choose("Car")
        typing.choose("one")
        typing.backspace()
        assertEquals("Car", editor.text)
        vocabulary.preferences.apply {
            assertEquals(listOf("Car"), rank(context(""), emptyList()))
            assertTrue(rank(context("car"), emptyList()).isEmpty())
        }
        vocabulary.clear()
        typing.swipe("cat", "car")
        typing.choose("car")
        repeat(3) { typing.backspace() }
        typing.close()
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun choosingAnAlternativeTwiceBeforeMovingOnCountsOnlyTheFinalSpelling() {
        val typing = open()
        typing.swipe("my")
        typing.swipe("cat", "car")
        typing.choose("car")
        typing.backspace()
        typing.typeAll("t ")
        assertEquals("My cat ", editor.text)
        vocabulary.preferences.apply {
            assertFalse("car" in rank(context("my"), emptyList()))
            assertEquals("cat", rankSwipe(context("my"),
                listOf(SwipeCandidate("cat", 1f), SwipeCandidate("car", .99f))).first())
        }
    }

    @Test fun quickTypingUsesExactLookupAndDropsStaleReplies() {
        source.delay = true
        source.delayLookup = true
        val typing = open()
        typing.typeAll("cat d")
        assertEquals(listOf("cat"), source.lookups.map { it.first })
        val reply = source.lookups.single().second
        typing.move(-1, false)
        reply(Membership.INDEXED)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.move(1, false)
        typing.typeAll("og c")
        assertEquals("dog", source.lookups.last().first)
        source.lookups.last().second(Membership.EXCLUDED)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.typeAll("ar t")
        assertEquals("car", source.lookups.last().first)
        vocabulary.clear()
        source.lookups.last().second(Membership.INDEXED)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.typeAll("he c")
        typing.close()
        source.lookups.last().second(Membership.MISSING)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun anUnknownLiteralCannotBypassTheDictionaryThroughPredictions() {
        fun field() = open(options = Options(correct = false, capitalise = false))
        val first = field()
        first.typeAll("my vex-loria")
        first.choose("vex-loria")
        first.typeAll(" my vex-loria ")
        assertFalse(vocabulary.contains("vex-loria"))
        vocabulary.preferences.apply {
            assertTrue(rank(context("my"), emptyList()).isEmpty())
            assertFalse("vex-loria" in java.util.Base64.getDecoder().decode(snapshot().encode()).decodeToString())
        }
        first.close()
        field().typeAll("ask vex-loria ")
        assertTrue(vocabulary.contains("vex-loria"))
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

    @Test fun liveSpeechRevisesOnlyItsOwnSpanThenReturnsToTypingAndSwiping() {
        val typing = open()
        typing.swipe("my", "me")
        val speech = typing.beginSpeech()
        assertTrue(speech.live)
        assertTrue(speech.segment("cot", false))
        assertEquals("My cot", editor.text)
        assertFalse(typing.selectionChanged(6, 6))
        assertTrue(speech.segment("cat", true))
        assertTrue(speech.segment(" sleeps", false))
        assertEquals("My cat sleeps", editor.text)
        assertTrue(speech.segment(" works", true))
        assertTrue(speech.finish())
        assertFalse(speech.finish())
        assertEquals("My cat works", editor.text)
        assertEquals(listOf(" cot", " sleeps"), editor.speechWrites)
        assertEquals(listOf("ot" to "at", "sleeps" to "works"), editor.replacements)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        assertEquals("one", typing.suggestionAt(1))
        typing.typeAll("teh ")
        typing.swipe("dog", "dogs")
        assertEquals("My cat works the dog", editor.text)
        assertEquals(listOf("my", "cat", "works", "the"), source.history)
    }

    @Test fun cancellationRestoresTheOriginalTextAndNeverEditsAnExternalChange() {
        val typing = open()
        typing.typeAll("hello ")
        val profile = vocabulary.preferences.snapshot().encode()
        val cancelled = typing.beginSpeech()
        assertTrue(cancelled.segment("test", false))
        cancelled.cancel()
        assertEquals("Hello ", editor.text)
        assertFalse(cancelled.end("stale"))
        val second = typing.beginSpeech()
        assertTrue(second.segment("test", false))
        editor.text = "Hello user"
        assertFalse(second.segment("late", false))
        assertFalse(second.end("stale"))
        second.cancel()
        assertEquals("Hello user", editor.text)
        assertEquals(profile, vocabulary.preferences.snapshot().encode())
    }

    @Test fun selectionAndSessionChangesInvalidateEveryDraft() {
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("some text", false))
        editor.select(0, 0)
        assertTrue(typing.selectionChanged(0, 0))
        assertFalse(speech.segment("late", true))
        speech.cancel()
        assertEquals("Some text", editor.text)
        editor.select(0, 4)
        typing.selectionChanged(0, 4)
        val selection = typing.beginSpeech()
        assertTrue(selection.live)
        assertTrue(selection.segment("draft", false))
        assertEquals("Draft text", editor.text)
        assertTrue(selection.end("new"))
        assertEquals("New text", editor.text)
        val late = typing.beginSpeech()
        typing.close()
        assertFalse(late.end("late"))
        assertEquals("New text", editor.text)
    }

    @Test fun longSpeechUsesEachFinalWindowOnceAndPreservesItsPunctuation() {
        val typing = open()
        val speech = typing.beginSpeech()
        val part = "word ".repeat(53).trimEnd()
        val whole = listOf(part, " $part", " $part", ",", " end.")
        for (segment in whole) {
            assertTrue(speech.segment(" interim", false))
            assertTrue(speech.segment(segment, true))
        }
        val text = whole.joinToString("")
        assertTrue(speech.finish())
        assertEquals(text.formatted(true), editor.text)
        assertEquals(whole.size, editor.speechWrites.size)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        typing.typeAll("ok")
        assertTrue(editor.text.endsWith(", end. Ok"))
    }

    @Test fun shorteningALongPartialRestoresNewlyVisibleContext() {
        val initial = "Old sentence. ".repeat(60)
        editor.text = initial
        editor.select(initial.length, initial.length)
        val typing = open()
        val speech = typing.beginSpeech()
        val long = "word ".repeat(96).trimEnd()
        assertTrue(speech.segment(long, false))
        assertTrue(speech.segment("new", false))
        assertEquals(initial + "New", editor.text)
        assertTrue(speech.segment(long, false))
        assertTrue(speech.cancel())
        assertEquals(initial, editor.text)
        assertTrue(typing.beginSpeech().end("next"))
        assertEquals(initial + "Next", editor.text)
    }

    @Test fun aQuietSplitLeavesFollowingWordsVisibleUntilTheirOwnRevision() {
        val speech = open().beginSpeech()
        assertTrue(speech.segment("we need to meet", false))
        assertTrue(speech.segment("we need", final = true, following = " to meet"))
        assertEquals("We need to meet", editor.text)
        assertEquals(listOf("We need to meet"), editor.speechWrites)
        assertTrue(editor.replacements.isEmpty())
        assertTrue(speech.segment(" to eat", false))
        assertEquals("We need to eat", editor.text)
        assertTrue(speech.end(" to eat now."))
        assertEquals("We need to eat now.", editor.text)
    }

    @Test fun cancelAfterAQuietSplitRemovesOnlyTheUnconfirmedWords() {
        val speech = open().beginSpeech()
        assertTrue(speech.segment("say hello again", false))
        assertTrue(speech.segment("say hello.", final = true, following = " again"))
        assertEquals("Say hello. again", editor.text)
        assertTrue(speech.cancel())
        assertEquals("Say hello.", editor.text)
    }

    @Test fun editsNearTheStartOfALongPartialStopRevisionsAndCancellation() {
        val speech = open().beginSpeech()
        val long = "word ".repeat(68).trimEnd()
        assertTrue(speech.segment(long, false))
        val changed = "Note" + long.drop(4)
        editor.text = changed
        assertFalse(speech.segment("new", false))
        assertFalse(speech.cancel())
        assertEquals(changed, editor.text)
    }

    @Test fun anAmbiguousRepeatedSuffixCannotTriggerADuplicateFinalWrite() {
        val initial = "ha ".repeat(220).trimEnd()
        editor.text = initial
        editor.select(initial.length, initial.length)
        editor.reportCursor = false
        val speech = open().beginSpeech()
        assertTrue(speech.live)
        assertFalse(speech.segment("ha", false))
        assertFalse(speech.end("ha"))
        assertFalse(speech.cancel())
        assertEquals("$initial ha", editor.text)
        assertEquals(listOf(" ha"), editor.speechWrites)
    }

    @Test fun anOversizePartialWaitsForAFullResultWithoutTruncation() {
        val speech = open().beginSpeech()
        val long = "word ".repeat(121).trimEnd()
        assertTrue(speech.segment("start", false))
        assertTrue(speech.segment(long, false))
        assertEquals("Start", editor.text)
        assertTrue(speech.segment(long, true))
        assertEquals(long.formatted(true), editor.text)
        assertTrue(speech.end(" end"))
        assertEquals(long.formatted(true) + " end", editor.text)
    }

    @Test fun literalAndPrivateEditorsGetOneFinishedCommitEvenWhenTheyAskForNoMic() {
        for (field in listOf(
            Field.of(TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH, "nm", "com.google.android.youtube"),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO, "noMicrophoneKey"),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_AUTO_COMPLETE, 0, "nm"),
            Field.of(TYPE_NULL, 0, "nm", "com.termux"),
            Field.of(TYPE_CLASS_TEXT, 0, "nm", "com.termux"),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0, "nm"),
            Field.of(TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
        )) {
            editor.text = ""
            editor.select(0, 0)
            editor.speechWrites.clear()
            editor.reads = 0
            val speech = open(field).beginSpeech()
            assertTrue(field.recognition)
            assertFalse(speech.live)
            assertTrue(speech.segment("provisional", false))
            assertTrue(speech.segment("Query", true))
            assertTrue(speech.segment("\nwith Unicode café 🦉", true))
            assertEquals("", editor.text)
            assertTrue(speech.finish())
            assertEquals("Query with Unicode café 🦉", editor.text)
            assertEquals(1, editor.speechWrites.size)
            if (field.terminal || field.sensitive) assertEquals(0, editor.reads)
        }
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun selectedAddressCanBeReplacedEvenIfTheBrowserWithholdsSelectedText() {
        val address = Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO, "nm")
        editor.withholdSelection = true
        editor.text = "https://old.example"
        editor.select(0, editor.text.length)
        val typing = open(address)
        val speech = typing.beginSpeech()
        assertFalse(speech.live)
        assertTrue(speech.end("search query"))
        assertEquals("search query", editor.text)
        assertEquals(-1, editor.action)
        assertEquals(1, editor.speechWrites.size)
        editor.select(0, editor.text.length)
        typing.selectionChanged(0, editor.text.length)
        val another = typing.beginSpeech()
        editor.select(0, 0)
        typing.selectionChanged(0, 0)
        assertFalse(another.end("wrong place"))
        assertEquals("search query", editor.text)
    }

    @Test fun aStaleReadAfterAnEditDoesNotStopDictationOrRepeatTheWrite() {
        val speech = open().beginSpeech()
        editor.delayNextEdit = true
        assertTrue(speech.segment("ship", false))
        assertTrue(speech.live)
        assertEquals("Ship", editor.text)
        editor.delayNextEdit = true
        assertTrue(speech.segment("shop", false))
        assertTrue(speech.live)
        assertEquals("Shop", editor.text)
        assertTrue(speech.end("shop now"))
        assertEquals("Shop now", editor.text)
        assertEquals(listOf("Ship", " now"), editor.speechWrites)
        assertEquals(listOf("ip" to "op"), editor.replacements)
    }

    @Test fun acknowledgedButIgnoredFirstPreviewDoesNotLoseTheFinalTranscript() {
        val typing = open()
        typing.typeAll("my ")
        editor.ignoreNextEdit = true
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("new", false))
        assertFalse(speech.live)
        assertTrue(speech.segment("new song", true))
        assertEquals("My ", editor.text)
        assertTrue(speech.finish())
        assertEquals("My new song", editor.text)
        assertEquals(1, editor.speechWrites.size)
    }

    @Test fun aRepeatedlyIgnoredEditCannotClaimSuccessOrTeachAPreviousPick() {
        val typing = open()
        typing.swipe("car", "cat")
        typing.choose("Cat")
        assertEquals("Cat", editor.text)
        val speech = typing.beginSpeech()
        editor.ignoreNextEdit = true
        assertTrue(speech.segment("has", false))
        assertFalse(speech.live)
        editor.ignoreNextEdit = true
        assertFalse(speech.end("has whiskers"))
        assertTrue(speech.cancel())
        assertEquals("Cat", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun cannotResumeQueuedEditsWhenTheAppIgnoresRestoringTheSelection() {
        editor.text = "old text"
        editor.select(0, 3)
        val speech = open().beginSpeech()
        assertTrue(speech.segment("new", false))
        editor.ignoreSelection = true
        assertFalse(speech.cancel())
        assertEquals("old text", editor.text)
    }

    @Test fun ignoredRevisionReplacesOnlyTheLastVisibleDraft() {
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("east", false))
        editor.ignoreNextEdit = true
        assertTrue(speech.segment("west", false))
        assertFalse(speech.live)
        assertEquals("East", editor.text)
        assertTrue(speech.end("west coast"))
        assertEquals("West coast", editor.text)
        assertEquals(1, editor.speechWrites.size)
    }

    @Test fun ignoredInsertionNeverRetargetsAChangedField() {
        val typing = open()
        editor.ignoreNextEdit = true
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("now", false))
        assertFalse(speech.live)
        editor.text = "new"
        editor.select(3, 3)
        assertFalse(speech.end("now"))
        speech.cancel()
        assertEquals("new", editor.text)
        assertEquals(0, editor.speechWrites.size)
    }

    @Test fun rejectedRevisionStillAllowsOneCheckedFinalReplacement() {
        val typing = open()
        typing.typeAll("my ")
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("ear", false))
        editor.rejectNextEdit = true
        assertTrue(speech.segment("air", false))
        assertFalse(speech.live)
        assertEquals("My ear", editor.text)
        assertTrue(speech.end("hair is wet"))
        assertEquals("My hair is wet", editor.text)
        assertFalse(speech.end("late copy"))
    }

    @Test fun aRejectedRevisionCannotReplaceChangedSurroundingText() {
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("ear", false))
        editor.rejectNextEdit = true
        assertTrue(speech.segment("air", false))
        editor.text = "Old"
        assertFalse(speech.end("hair is wet"))
        speech.cancel()
        assertEquals("Old", editor.text)
    }

    @Test fun rejectedFirstWordFallsBackToOneCommitWithoutLosingThePreviousChoice() {
        val typing = open()
        typing.typeAll("my ")
        typing.swipe("car", "cat")
        typing.choose("cat")
        editor.rejectNextEdit = true
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("has", false))
        assertFalse(speech.live)
        assertEquals("My cat", editor.text)
        assertTrue(speech.end("has whiskers"))
        assertEquals("My cat has whiskers", editor.text)
        val preferences = vocabulary.preferences
        assertEquals(listOf("cat"), preferences.rank(preferences.context("my "), emptyList()))
        assertTrue(preferences.rank(preferences.context("cat "), emptyList()).isEmpty())
    }

    @Test fun eachNewWordIsCommittedBeforeTheNextAndStopDoesNotReplayAnything() {
        val speech = open().beginSpeech()
        for (part in listOf("one", "one two", "one two three")) {
            assertTrue(speech.segment(part, false))
            assertEquals(part.formatted(true), editor.text)
        }
        assertTrue(speech.segment("one two three", false))
        assertTrue(speech.segment("", false))
        assertTrue(speech.segment("one two three", true))
        assertEquals(listOf("One", " two", " three"), editor.speechWrites)
        assertTrue(speech.segment(" four", false))
        assertTrue(speech.segment(" four.", true))
        assertTrue(speech.finish())
        assertEquals("One two three four.", editor.text)
        assertEquals(listOf("One", " two", " three", " four", "."), editor.speechWrites)
        assertTrue(editor.replacements.isEmpty())
    }

    @Test fun revisionKeepsTheSharedPrefixAndWholeGraphemes() {
        val speech = open().beginSpeech()
        assertTrue(speech.segment("a cafe", false))
        assertTrue(speech.segment("a cafe\u0301 🐦", false))
        assertTrue(speech.segment("a cafe\u0301 🐧", true))
        assertTrue(speech.finish())
        assertEquals("A cafe\u0301 🐧", editor.text)
        assertEquals(listOf("e" to "e\u0301 🐦", "🐦" to "🐧"), editor.replacements)
    }

    @Test fun aPauseProtectsEarlierWordsFromLaterCancellationOrFallback() {
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("first phrase", true))
        assertEquals("First phrase", editor.text)
        assertTrue(speech.segment(" second", false))
        assertEquals("First phrase second", editor.text)
        speech.cancel()
        assertEquals("First phrase", editor.text)
        assertFalse(speech.segment(" late", true))
        val next = typing.beginSpeech()
        assertTrue(next.segment("again", true))
        assertTrue(next.segment(" more", false))
        editor.ignoreNextEdit = true
        assertTrue(next.segment(" less", false))
        assertFalse(next.live)
        assertTrue(next.segment(" less", true))
        assertTrue(next.end(" noise."))
        assertEquals("First phrase again less noise.", editor.text)
        assertEquals("more" to "less noise.", editor.replacements.last())
    }

    @Test fun aBlankFinalRetractsJustItsOwnWords() {
        val speech = open().beginSpeech()
        assertTrue(speech.segment("yes", true))
        assertTrue(speech.segment(" or no", false))
        assertTrue(speech.segment("", true))
        assertEquals("Yes", editor.text)
        assertTrue(speech.end("!"))
        assertEquals("Yes!", editor.text)
    }

    @Test fun interruptedRecognitionKeepsTheVisibleWordsWithoutConfirmingAPick() {
        val typing = open()
        typing.swipe("car", "cat")
        typing.choose("Cat")
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("has whiskers", false))
        assertTrue(speech.cancel(discard = false))
        assertEquals("Cat has whiskers", editor.text)
        assertEquals("", vocabulary.preferences.snapshot().encode())
        assertFalse(speech.end("late"))
        typing.typeAll("and")
        assertEquals("Cat has whiskers and", editor.text)
    }

    @Test fun onErrorOnlyResumeTypingAtTheUnchangedVisibleResult() {
        val speech = open().beginSpeech()
        assertTrue(speech.segment("keep", false))
        editor.ignoreNextEdit = true
        assertFalse(speech.end("keep this"))
        assertTrue(speech.cancel(discard = false))
        assertEquals("Keep", editor.text)
        assertTrue(editor.replacements.isEmpty())

        val again = open().beginSpeech()
        assertTrue(again.segment("that", false))
        editor.text = "Keep this"
        assertFalse(again.cancel(discard = false))
        assertEquals("Keep this", editor.text)
    }

    @Test fun liveInsertionInTheMiddleKeepsBothNeighboursAndOneSpace() {
        editor.text = "one four"
        editor.select(4, 4)
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.live)
        assertTrue(speech.segment("to", false))
        assertEquals("one to four", editor.text)
        assertTrue(speech.segment("two", true))
        assertTrue(speech.segment(",", true))
        assertTrue(speech.segment(" three", false))
        assertEquals("one two, three four", editor.text)
        speech.cancel()
        assertEquals("one two, four", editor.text)
        assertEquals(8, editor.right)
        assertTrue(typing.beginSpeech().end("three"))
        assertEquals("one two, three four", editor.text)
    }

    @Test fun typingAfterLiveSpeechInTheMiddleLeavesTheNextWordAlone() {
        editor.text = "one five"
        editor.select(4, 4)
        val typing = open()
        val speech = typing.beginSpeech()
        assertTrue(speech.segment("to", false))
        assertTrue(speech.end("two"))
        assertEquals("one two five", editor.text)
        assertEquals("one two".length, editor.right)
        typing.typeAll(",")
        assertEquals("one two, five", editor.text)
        typing.typeAll("three")
        typing.swipe("four")
        assertEquals("one two, three four five", editor.text)
    }

    @Test fun typingAfterOneFinishedWriteAlsoKeepsBothNeighboursSeparate() {
        for (private in listOf(true, false)) {
            editor.text = "one old four"
            editor.select(3, 8)
            editor.withholdSelection = !private
            editor.speechWrites.clear()
            val typing = open(Field(privateMode = private))
            val speech = typing.beginSpeech()
            assertFalse(speech.live)
            assertTrue(speech.segment("to", false))
            assertEquals("one old four", editor.text)
            assertTrue(speech.end("two"))
            assertEquals(listOf(" two "), editor.speechWrites)
            assertEquals("one two four", editor.text)
            assertEquals("one two".length, editor.right)
            typing.typeAll(",three")
            assertEquals("one two, three four", editor.text)
        }
    }

    @Test fun anIgnoredFinishedWriteCannotMoveTheCursorIntoExistingText() {
        editor.text = "one three"
        editor.select(4, 4)
        val speech = open(Field(privateMode = true)).beginSpeech()
        editor.ignoreNextEdit = true
        assertFalse(speech.end("two"))
        assertEquals("one three", editor.text)
        assertEquals(4, editor.right)
    }

    @Test fun anIgnoredCursorMoveCannotSendQueuedKeysIntoTheNextWord() {
        for (known in listOf(false, true)) {
            editor.reportCursor = known
            editor.text = "one three"
            editor.select(4, 4)
            val speech = open().beginSpeech()
            assertTrue(speech.segment("two", true))
            editor.ignoreNextMove = true
            assertFalse(speech.finish())
            assertFalse(speech.cancel(discard = false))
            assertEquals("one two three", editor.text)
        }
    }

    @Test fun aReadableSelectionCanBeRevisedAndCancelledInEitherDirection() {
        for ((start, end) in listOf(4 to 8, 8 to 4)) {
            editor.text = "one café left"
            editor.select(start, end)
            val typing = open()
            val speech = typing.beginSpeech()
            assertTrue(speech.live)
            assertTrue(speech.segment("sharp", false))
            assertEquals("one sharp left", editor.text)
            assertTrue(speech.segment("shop", false))
            assertEquals("one shop left", editor.text)
            speech.cancel()
            assertEquals("one café left", editor.text)
            assertEquals(start to end, editor.left to editor.right)
            assertTrue(typing.beginSpeech().end("table"))
            assertEquals("one table left", editor.text)
        }
    }

    @Test fun replacingASelectionThatIncludesSpacesKeepsBothWordsSeparate() {
        for ((start, end) in listOf(3 to 8, 8 to 3)) {
            editor.text = "one old four"
            editor.select(start, end)
            val typing = open()
            val speech = typing.beginSpeech()
            assertTrue(speech.segment("to", false))
            assertEquals("one to four", editor.text)
            assertTrue(speech.cancel())
            assertEquals("one old four", editor.text)
            assertEquals(start to end, editor.left to editor.right)
            assertTrue(typing.beginSpeech().end("two three"))
            assertEquals("one two three four", editor.text)
            assertEquals("one two three".length, editor.right)
        }
    }

    @Test fun aTruncatedOrWithheldSelectionWaitsForOneFinishedWrite() {
        for (hidden in listOf(true, false)) {
            editor.withholdSelection = hidden
            editor.text = if (hidden) "hidden" else "a".repeat(513)
            editor.select(0, editor.text.length)
            val original = editor.text
            val speech = open().beginSpeech()
            assertFalse(speech.live)
            assertTrue(speech.segment("new", false))
            assertTrue(speech.segment("new", true))
            assertEquals(original, editor.text)
            assertTrue(speech.end(" words"))
            assertEquals("New words", editor.text)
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

    @Test fun disablingSuggestionsAloneStillAllowsLiveWordsWithoutLearning() {
        val plain = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val field = Field.of(plain, EditorInfo.IME_ACTION_NONE)
        val typing = open(field)
        val speech = typing.beginSpeech()
        assertTrue(speech.live)
        assertTrue(speech.segment("their", false))
        assertEquals("their", editor.text)
        assertTrue(speech.end("there it is"))
        assertEquals("there it is", editor.text)
        assertTrue(typing.choices.isEmpty())
        assertTrue(source.requests.isEmpty())
        assertEquals("", vocabulary.preferences.snapshot().encode())
        assertFalse(Field.of(plain, EditorInfo.IME_ACTION_SEARCH).liveSpeech)
        assertFalse(Field.of(plain, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING).liveSpeech)
        assertFalse(Field.of(plain or TYPE_TEXT_VARIATION_URI, 0).liveSpeech)
        assertFalse(Field.of(plain or TYPE_TEXT_FLAG_AUTO_COMPLETE, 0).liveSpeech)
        assertFalse(Field.of(plain or TYPE_TEXT_VARIATION_PASSWORD, 0).liveSpeech)
    }

    @Test fun speechKeepsWordsSeparateWhenAnEditorTurnsOffSuggestions() {
        val plain = TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val typing = open(Field.of(plain, 0))
        typing.typeAll("meet")
        assertTrue(typing.beginSpeech().end("me"))
        assertTrue(typing.beginSpeech().end("at"))
        typing.typeAll("the")
        assertTrue(typing.beginSpeech().end("train"))
        typing.swipe("station")
        assertEquals("meet me at the train station", editor.text)
        assertTrue(typing.choices.isEmpty())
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

    @Test fun changingInputMethodAtTheEndOfASearchSeparatesTermsWithoutLearning() {
        for (flag in listOf(TYPE_TEXT_FLAG_NO_SUGGESTIONS, TYPE_TEXT_FLAG_AUTO_COMPLETE,
            TYPE_TEXT_VARIATION_FILTER)) {
            editor.text = ""
            editor.select(0, 0)
            val typing = open(Field.of(TYPE_CLASS_TEXT or flag, EditorInfo.IME_ACTION_SEARCH, "nm"))
            typing.typeAll("how")
            assertTrue(typing.beginSpeech().end("to"))
            typing.swipe("make")
            typing.typeAll("a")
            typing.swipe("short")
            assertTrue(typing.beginSpeech().end("film"))
            typing.typeAll("at ")
            assertTrue(typing.beginSpeech().end("home"))
            assertEquals("how to make a short film at home", editor.text)
            assertTrue(typing.choices.isEmpty())
            assertEquals(-1, editor.action)
        }
        assertTrue(source.private)
        assertTrue(source.requests.isEmpty())
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun searchOperatorsAndOtherLiteralFieldsKeepTheirExactSpacing() {
        val search = open(Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            EditorInfo.IME_ACTION_SEARCH))
        search.typeAll("site:")
        search.swipe("example")
        search.typeAll(".com")
        assertEquals("site:example.com", editor.text)
        for (variant in listOf(TYPE_TEXT_VARIATION_URI, TYPE_TEXT_VARIATION_EMAIL_ADDRESS)) {
            editor.text = ""
            editor.select(0, 0)
            val address = open(Field.of(TYPE_CLASS_TEXT or variant, EditorInfo.IME_ACTION_SEARCH))
            address.typeAll("open")
            assertTrue(address.beginSpeech().end("source"))
            address.swipe("code")
            address.typeAll("base")
            assertEquals("opensourcecodebase", editor.text)
        }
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
        vocabulary.preferences.apply { repeat(2) { record(context(""), "Tehran", Signal.CHOSEN) } }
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
        typing.typeAll("dboard dboard with dboard ")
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
        typing.typeAll(" ")
        val close = listOf(SwipeCandidate("cat", 2f), SwipeCandidate("car", 1.5f))
        assertEquals("car", vocabulary.preferences.run { rankSwipe(context("my"), close) }.first())
        typing.backspace()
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

    private fun Typing.freshTaps() {
        source.delay = true
        for (letter in "cat") type(letter.toString(), 1500, .25f, -.1f)
        source.requests.last().second(Candidates(known = true, words = listOf("car")))
    }

    @Test fun spatialFeedbackWaitsForConfirmationAndSurvivesTheNextTap() {
        val typing = open()
        typing.freshTaps()
        typing.choose("Car")
        assertTrue(source.hits.isEmpty())
        typing.type("w", 2000, -.5f, .3f)
        assertEquals("Car w", editor.text)
        assertEquals(Triple("cat", "Car", List(3) { listOf(.25f, -.1f) }.flatten()), source.hits.single())
        typing.close()
        assertEquals(1, source.hits.size)
    }

    @Test fun onlyAConfirmedReplacementSuppliesSwipeHeight() {
        val typing = open()
        typing.swipe("cat", "dog")
        typing.choose("Dog")
        assertTrue(source.heights.isEmpty())
        typing.typeAll(" ")
        assertEquals(-.6f, source.heights.single(), 1e-5f)
        typing.swipe("cat", "dog")
        typing.typeAll(" ")
        typing.swipe("cat", "dog")
        typing.choose("dog")
        typing.close()
        assertEquals(2, source.heights.size)
        assertEquals(-.6f, source.heights.last(), 1e-5f)
    }

    @Test fun editsRetriesAndErasingTheProfileDiscardSwipeHeight() {
        val typing = open()
        typing.swipe("cat", "dog")
        typing.choose("Dog")
        typing.backspace()
        typing.typeAll("g ")
        typing.swipe("cat", "dog")
        repeat(3) { typing.backspace() }
        typing.swipe("dog", "cat")
        typing.typeAll(" ")
        typing.swipe("cat", "dog")
        typing.choose("dog")
        vocabulary.forgetEvidence()
        typing.close()
        assertTrue(source.heights.isEmpty())
    }

    @Test fun privateOrDisabledLearningDiscardsSwipeHeight() {
        for ((field, options) in listOf(Field(privateMode = true) to Options(), Field() to Options(learn = false))) {
            val typing = open(field, options)
            typing.swipe("cat", "dog")
            typing.choose(typing.choices.single { it.equals("dog", true) })
            typing.typeAll(" ")
            typing.close()
            assertTrue(source.heights.isEmpty())
        }
    }

    @Test fun spatialFeedbackRejectsAbandonedAndProgrammaticChoices() {
        val typing = open()
        typing.freshTaps()
        typing.choose("Car")
        typing.backspace()
        typing.typeAll("t ")
        typing.typeAll("cat")
        source.requests.last().second(Candidates(known = true, words = listOf("car")))
        typing.choose("car")
        typing.typeAll(" ")
        typing.swipe("cat", "car")
        typing.choose("car")
        typing.typeAll(" ")
        typing.freshTaps()
        typing.choose("car")
        vocabulary.clear()
        typing.close()
        assertTrue(source.hits.isEmpty())
    }

    @Test fun clearingEvidenceInvalidatesAnAlreadyChosenCorrection() {
        val typing = open()
        typing.freshTaps()
        typing.choose("Car")
        vocabulary.forgetEvidence()
        typing.close()
        assertTrue(source.hits.isEmpty())
        assertEquals("", vocabulary.preferences.snapshot().encode())
    }

    @Test fun privateOrDisabledLearningDiscardsTapFeedback() {
        for ((field, options) in listOf(Field(privateMode = true) to Options(), Field() to Options(learn = false))) {
            val typing = open(field, options)
            typing.freshTaps()
            val choice = typing.choices.single { it.equals("car", true) }
            typing.choose(choice)
            typing.typeAll(" ")
            typing.close()
            assertTrue(source.hits.isEmpty())
        }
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
        typing.typeAll("in swanland! near swanland! visit swanland! ")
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
        swipe(Field()).apply { choose("car"); typeAll(" ") }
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
