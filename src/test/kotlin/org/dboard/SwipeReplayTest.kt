// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.editor.*
import org.dboard.language.*
import org.dboard.settings.Options
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.random.Random

/** Host replay through the native FUTO decoder, DBoard's tries and the
 * editor. No target word or future prompt is passed to the recogniser. */
class SwipeReplayTest {
    private val prompts = listOf(
        "Please send the latest server logs before our team meets tomorrow morning",
        "Can we test the Android keyboard after lunch and fix those errors",
        "After dinner we can review the Kotlin update on your new tablet",
        "Please ask Vexloria to check the database backup before we leave tonight",
        "Your phone should download the new package when wireless service comes back",
        "Our neighbours will bring some fresh bread when they visit this weekend",
        "Could you pick the children up from school before the rain starts",
        "We should leave early because the train station gets busy before breakfast",
        "The build failed because the compiler could not find the missing module",
        "Open the browser and check whether the website works without that plugin",
        "Send the GitHub link to our friends before they start testing tomorrow",
        "The weather looks lovely so let us walk along the river together",
    )

    private class Buffer : Editor {
        var text = ""
        override fun read() = Window(text, "", cursor = text.length)
        override fun write(value: String): Boolean { text += value; return true }
        override fun replace(suffix: String, value: String, tail: String): Boolean {
            check(text.endsWith(suffix) && tail.isEmpty())
            text = text.dropLast(suffix.length) + value
            return true
        }
        override fun backspace(): Boolean { text = text.dropLast(1); return true }
        override fun enter(action: Int) = true
        override fun select(start: Int, end: Int) = false
    }

    private class Source(val words: Lexicon, val engine: Swipe) : WordSource {
        var decoderWinner: String? = null
            private set
        var profile = Vocabulary {}
            set(value) {
                if (value !== field) loaded = -1L
                field = value
            }
        private var loaded = -1L

        private fun prepare() {
            if (loaded != profile.version) {
                words.personal(profile.words)
                loaded = profile.version
            }
        }
        override fun lookup(word: String, done: (Membership) -> Unit) = done(words.membership(word))
        override fun acceptSwipe(verticalError: Float) = words.swipeAim.add(verticalError)
        override fun suggest(
            typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
        ) {
            prepare()
            val predictions = if (history.isEmpty()) null else engine.predict(history)
            done(words.suggest(typed, history, taps, personal, predictions))
        }

        override fun swipe(
            path: Gesture, history: List<String>, personal: Boolean, hint: String?,
            done: (List<SwipeCandidate>) -> Unit,
        ) {
            prepare()
            val result = engine.recognize(words, personal, path, history, hint)
            decoderWinner = result.firstOrNull()?.word
            done(result)
        }
    }

    private fun withSource(run: (Source) -> Unit) {
        val folder = System.getProperty("dboard.swipe").orEmpty()
        assumeTrue("Supply -PswipeModels and build the host swipe_jni target", folder.isNotEmpty())
        fun data(name: String) = File("src/main/assets/dictionaries/$name.gzip").readBytes()
        Lexicon(data("en_GB_wordlist.combined"), data("context.tsv")).use { words ->
            Swipe(File(folder)).use { engine -> run(Source(words, engine)) }
        }
    }

    /** Smooth key-to-key movements with fresh timing and imperfect aim.
     * Generate in key units then use the same Trace as the Android view. */
    private fun path(word: String, seed: Int): Gesture {
        val keys = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val random = Random(seed)
        fun miss() = (random.nextFloat() - .5f) * .28f
        val points = word.lowercase().map { c ->
            val row = keys.indexOfFirst { c in it }
            val x = keys[row].indexOf(c) + (10 - keys[row].length) * .5f + .5f
            x + miss() to row + .5f + miss()
        }
        var time = 0L
        val trace = Trace(1000f, 50f, 120f)
        fun add(x: Float, y: Float) = trace.add(x * 100, 50 + y * 120, time)
        add(points.first().first, points.first().second)
        for ((a, b) in points.zipWithNext()) {
            val dx = b.first - a.first
            val dy = b.second - a.second
            val steps = random.nextInt(4, 9) + (hypot(dx, dy) * 1.6f).toInt()
            for (i in 1..steps) {
                val u = (.5 - .5 * cos(PI * i / steps)).toFloat()
                time += 10
                add(a.first + dx * u, a.second + dy * u)
            }
        }
        return requireNotNull(trace.finish()) { word }
    }

    private data class Result(val first: Int, val visible: Int)

    private class Example(val profile: Int, val words: List<String>, val stroke: (Int, Int) -> Gesture)

    private fun sentence(source: Source, example: Example, attempt: Int, practise: Boolean): Result {
        val editor = Buffer()
        val field = Field()
        val session = Typing(Document(editor, field, 0, 0), field, Options(), source.profile, source) {}
        session.start()
        var first = 0
        var visible = 0
        assertEquals(12, example.words.size)
        for ((i, target) in example.words.withIndex()) {
            session.wordSwipe(example.stroke(attempt, i)) { assertTrue(it) }
            val inserted = editor.text.substringAfterLast(' ')
            val option = session.choices.firstOrNull { it.equals(target, true) }
            if (target.equals(inserted, true)) {
                first++
                visible++
            } else {
                if (option != null) visible++
                if (practise) {
                    if (option != null) session.choose(option) else {
                        repeat(inserted.length) { session.backspace() }
                        target.forEach { session.type(it.toString(), 1000) }
                    }
                }
            }
        }
        if (practise) {
            session.type(" ", 2000)
            assertEquals(example.words.joinToString(" ").lowercase(), editor.text.trim().lowercase())
        }
        session.close()
        return Result(first, visible)
    }

    /** Choose the next word if possible, then a completion, otherwise
     * finish typing the literal. Never supply a gesture during practice. */
    private fun practiseTaps(source: Source, example: Example): Int {
        val editor = Buffer()
        val field = Field()
        val typing = Typing(Document(editor, field, 0, 0), field, Options(), source.profile, source) {}
        typing.start()
        var time = 0L
        var predicted = 0
        for (word in example.words) {
            for ((i, c) in word.withIndex()) {
                val pick = typing.choices.firstOrNull { it.equals(word, true) }
                if (pick != null) {
                    if (i == 0) predicted++
                    typing.choose(pick)
                    break
                }
                time += 100
                typing.type(c.lowercase(), time, held = c.isUpperCase() && !typing.upper)
            }
            time += 100
            typing.type(" ", time)
        }
        assertEquals(example.words.joinToString(" ").lowercase(), editor.text.trim().lowercase())
        typing.close()
        return predicted
    }

    /** Test passes run without intervention. Mistakes become the context
     * of later swipes. Neither test pass learns from the answers. */
    private fun exercise(source: Source, examples: List<Example>, taps: Boolean = false): Int {
        val people = mutableMapOf<Int, Vocabulary>()
        fun load(example: Example) {
            source.profile = people.getOrPut(example.profile) { Vocabulary {} }
        }
        fun pass(attempt: Int, practise: Boolean) = examples.map { example ->
            load(example)
            sentence(source, example, attempt, practise)
        }.also { run ->
            println("pass=$attempt practise=$practise first=" + run.sumOf { it.first } +
                " visible=" + run.sumOf { it.visible } + " complete=" + run.count { it.first == 12 })
        }
        fun twice(passes: List<List<Result>>) = examples.indices.count { i -> passes.all { it[i].first == 12 } }
        val cold = listOf(pass(4, false), pass(5, false))
        if (taps) {
            val predicted = List(3) {
                examples.sumOf { example ->
                    load(example)
                    practiseTaps(source, example)
                }
            }
            println("practice by tapping, next words available=$predicted")
            assertTrue(predicted.last() > predicted.first())
        } else repeat(3) { pass(it + 1, true) }
        people.replaceAll { _, learned ->
            Vocabulary(WordPreferences.load(learned.preferences.snapshot().encode())) {}.apply {
                restore(learned.words.toSet())
            }
        }
        val warm = listOf(pass(4, false), pass(5, false))
        println("sentences=" + examples.size + " profiles=" + people.size +
            " coldTwice=" + twice(cold) + " warmTwice=" + twice(warm))
        assertTrue(warm.flatten().sumOf { it.first } > cold.flatten().sumOf { it.first })
        assertTrue(twice(warm) > twice(cold))
        return twice(warm)
    }

    private fun synthetic() = prompts.mapIndexed { i, prompt ->
        val words = prompt.split(" ")
        Example(0, words) { attempt, j -> path(words[j], 10000 * attempt + 100 * i + j) }
    }

    @Test fun learnRepeatedSentences() = withSource { source ->
        val examples = synthetic()
        assertEquals(examples.size, exercise(source, examples))
        assertTrue(source.profile.contains("Vexloria"))
    }

    @Test fun tappingAndChoosingPredictionsHelpSubsequentSwipes() = withSource { source ->
        assertTrue(exercise(source, synthetic(), taps = true) >= 11)
        assertTrue(source.profile.contains("Vexloria"))
    }

    @Test fun prefixSuggestionsReachBeyondTheTwelveGeneralPredictions() = withSource { source ->
        val history = "please send me the".history()
        val pool = source.engine.predict(history)
        assertEquals(12, pool.words.size)
        val newlyReachable = ('a'..'z').flatMap { letter ->
            val typed = letter.toString()
            val matches = pool.matching(typed).orEmpty()
            assertTrue(matches.size <= 6)
            val result = source.words.suggest(typed, history, floatArrayOf(), false, pool)
            result.words.take(2).filter { candidate ->
                matches.any { it.equals(candidate, true) } &&
                    pool.words.none { it.equals(candidate, true) }
            }
        }
        assertTrue(newlyReachable.isNotEmpty())
    }

    @Test fun frequentNextWordStillLetsOtherClearStrokesThrough() = withSource { source ->
        val memory = source.profile.preferences
        val before = "send the"
        val context = memory.context(before)!!
        repeat(3) { memory.record(context, "GitHub", WordPreferences.Signal.CHOSEN) }
        val hint = memory.swipeHint(context)
        var correct = 0
        for (target in listOf("within", "nothing", "link", "package", "details", "report", "logs")) {
            repeat(6) { attempt ->
                val stroke = path(target, attempt)
                val result = source.engine.recognize(source.words, true, stroke, before.history(), hint)
                val ranked = memory.rankSwipe(context, result)
                if (result.firstOrNull()?.word.equals(target, true)) {
                    correct++
                    assertEquals(target, ranked.first().lowercase())
                }
            }
        }
        assertTrue(correct >= 30)
    }

    @Test fun teachANameByTappingThenPredictSwipeAndRemoveIt() = withSource { source ->
        val name = "Vexloria"
        fun edit(before: String, private: Boolean = false, action: Typing.(Buffer) -> Unit) {
            val text = Buffer().apply { this.text = before }
            val field = Field(privateMode = private)
            val doc = Document(text, field, before.length, before.length)
            val typing = Typing(doc, field, Options(), source.profile, source) {}
            typing.start()
            typing.action(text)
            typing.close()
        }
        fun Typing.tap(value: String) = value.forEachIndexed { i, c -> type(c.toString(), 1000L + i * 60L) }
        fun teach(before: String) = edit(before) {
            shift(900)
            tap("vexloria ")
            assertEquals(before + name + " ", it.text)
        }
        assertEquals(Membership.MISSING, source.words.membership(name))
        teach("ask ")
        assertFalse(source.profile.contains(name))
        teach("invite ")
        val profile = source.profile
        assertTrue(profile.contains(name))
        edit("invite ") {
            tap("vex")
            assertTrue(name in choices)
            choose(name)
            tap(" ")
            assertEquals("invite $name ", it.text)
        }
        source.profile = Vocabulary(WordPreferences.load(profile.preferences.snapshot().encode())) {}.apply {
            restore(profile.words.toSet())
        }
        val gesture = path(name, 24)
        edit("invite ") {
            assertEquals(name, suggestionAt(1))
            wordSwipe(gesture) { ok -> assertTrue(ok) }
            assertEquals("invite $name", it.text)
        }
        fun checkAbsent(private: Boolean) = edit("invite ", private) {
            assertFalse(name in choices)
            wordSwipe(gesture) { ok -> assertTrue(ok) }
            assertFalse(it.text.endsWith(name, true))
            assertFalse(name in choices)
        }
        checkAbsent(private = true)
        source.profile.remove(name)
        checkAbsent(private = false)
    }

    private fun recorded(points: List<String>): Gesture? {
        val trace = Trace(1000f, 0f, 120f)
        for ((index, point) in points.withIndex()) {
            val (sx, sy, time) = point.split(',')
            val x = sx.toFloat()
            val y = sy.toFloat()
            if (index == 0 && (x < 0 || x >= 1 || y < 0 || y >= 1 ||
                    (y >= 2f / 3 && (x < .15f || x >= .85f)))) return null
            trace.add(x * 1000, y * 360, time.toLong())
        }
        return trace.finish()
    }

    // Deterministic offsets and speed changes simulate imperfect repeats
    // of the same recording. These are not independent recordings.
    private fun variation(stroke: Gesture, seed: Int): Gesture {
        val random = Random(seed)
        val x = (random.nextFloat() - .5f) * .14f / 10
        val y = (random.nextFloat() - .5f) * .14f / 3
        val speed = .9f + .2f * random.nextFloat()
        val size = stroke.time.size
        return Gesture(FloatArray(size) { stroke.x[it] + x }, FloatArray(size) { stroke.y[it] + y },
            FloatArray(size) { stroke.time[it] * speed })
    }

    private class HistoryComparison {
        private var firstGains = 0
        private var firstLosses = 0
        private var visibleGains = 0
        private var visibleLosses = 0
        private var pairs = 0

        fun add(without: List<SwipeCandidate>, target: String, hit: Boolean, visible: Boolean) {
            val position = without.take(4).indexOfFirst { it.word.equals(target, true) }
            pairs++
            if (position != 0 && hit) firstGains++
            if (position == 0 && !hit) firstLosses++
            if (position < 0 && visible) visibleGains++
            if (position >= 0 && !visible) visibleLosses++
        }

        fun report() {
            assertTrue("No strokes with preceding words", pairs > 0)
            println("withHistory=$pairs firstGains=$firstGains firstLosses=$firstLosses " +
                "visibleGains=$visibleGains visibleLosses=$visibleLosses")
        }
    }

    @Test fun compareColdRankingOnPublicStrokes() {
        val input = System.getProperty("dboard.strokes").orEmpty()
        assumeTrue("Optional public stroke set", input.isNotEmpty())
        withSource { source ->
            val comparison = if (java.lang.Boolean.getBoolean("dboard.compareHistory")) HistoryComparison() else null
            var count = 0
            var original = 0
            var fixed = 0
            var displaced = 0
            var visible = 0
            var recovered = 0
            var lost = 0
            var scored = 0
            File(input).forEachLine { line ->
                val cells = line.split('\t')
                val path = recorded(cells.drop(2)) ?: return@forEachLine
                val history = cells[1].trim().split(' ').filter(String::isNotBlank)
                val result = source.engine.recognize(source.words, false, path, history)
                val raw = result.maxByOrNull { it.score }
                val winner = result.firstOrNull()
                val old = raw?.word.equals(cells[0], true)
                val hit = winner?.word.equals(cells[0], true)
                count++
                if (old) original++
                if (!old && hit) fixed++
                if (old && !hit) displaced++
                // Reconstruct FUTO's four results. Its context reranker
                // reserves the last place for the raw motion winner.
                val oldFour = result.sortedByDescending { it.score }.take(4)
                val motion = result.maxByOrNull { it.ctcScore }
                val originalFour = if (history.isNotEmpty() && motion != null && motion !in oldFour) {
                    oldFour.take(3) + motion
                } else oldFour
                val available = result.take(4).any { it.word.equals(cells[0], true) }
                val formerly = originalFour.any { it.word.equals(cells[0], true) }
                if (available) visible++
                if (available && !formerly) recovered++
                if (formerly && !available) lost++
                // Run the same adapter and dictionary again. Change only
                // the preceding words and keep both outcomes in the pair.
                if (comparison != null && history.isNotEmpty()) {
                    val without = source.engine.recognize(source.words, false, path, emptyList())
                    comparison.add(without, cells[0], hit, available)
                }
                if (winner != null && winner.lmScore != 0f) scored++
                if (raw != null && winner != null) {
                    assertTrue(raw in result.take(4))
                    assertTrue(raw.score - winner.score <= 2.001f)
                    assertTrue(result.all { it.ctcScore.isFinite() && it.lmScore.isFinite() })
                }
            }
            println("strokes=$count neural=$scored baseline=$original fixed=$fixed displaced=$displaced " +
                "ranked=${original + fixed - displaced} visible=$visible recovered=$recovered lost=$lost")
            comparison?.report()
            assertTrue(count > 0)
        }
    }

    @Test fun publicSentenceReplay() {
        val input = System.getProperty("dboard.sentences").orEmpty()
        assumeTrue("Optional twelve-word recording set", input.isNotEmpty())
        val examples = File(input).useLines { lines ->
            lines.chunked(12).mapIndexedNotNull { i, rows ->
                require(rows.size == 12)
                val cells = rows.map { it.split('\t') }
                val paths = cells.map { recorded(it.drop(2)) ?: return@mapIndexedNotNull null }
                val words = cells.map { it[1] }
                require(cells.all { it.first() == cells.first().first() })
                Example(cells[0][0].toInt(), words) { attempt, j ->
                    if (attempt == 1) paths[j] else variation(paths[j], 1000000 * attempt + 100 * i + j)
                }
            }.toList()
        }
        require(examples.isNotEmpty())
        withSource { source ->
            retryErasedWords(source, examples)
            exercise(source, examples)
        }
    }

    // Pair adjacent occurrences of the same context in file order. The
    // next gesture can come from a different person and seek a different
    // word. Give the earlier feedback two votes as a stress test.
    // Compare adjusted and untouched traces in the same session. The
    // reference is available only after ranking, for scoring and feedback.
    @Test fun swipeHeightAcrossIndependentStrokes() {
        val input = System.getProperty("dboard.profiles").orEmpty()
        assumeTrue(input.isNotEmpty())
        class Session {
            val aim = SwipeAim()
            var net = 0
        }
        class Trial(val rate: Int) {
            val sessions = mutableMapOf<Int, Session>()
            var gained = 0
            var lost = 0
            var visible = 0
            var picks = 0
            var adjusted = 0
        }
        val trials = listOf(Trial(100), Trial(50))
        var row = 0
        var scored = 0
        var control = 0
        withSource { source ->
            File(input).forEachLine { line ->
                row++
                val cells = line.split('\t')
                val profile = cells[0].toInt()
                val path = recorded(cells.drop(3)) ?: return@forEachLine
                val history = cells[2].trim().split(' ').filter(String::isNotBlank)
                fun rank(stroke: Gesture) = source.engine.recognize(source.words, false, stroke, history)
                    .take(4).indexOfFirst { it.word.equals(cells[1], true) }
                val plain = rank(path)
                scored++
                if (plain == 0) control++
                for (trial in trials) {
                    val session = trial.sessions.getOrPut(profile) { Session() }
                    val adjusted = session.aim.adjust(path)
                    val result = if (adjusted === path) plain else {
                        trial.adjusted++
                        rank(adjusted)
                    }
                    if (result == 0 && plain != 0) {
                        session.net++
                        trial.gained++
                    }
                    if (result != 0 && plain == 0) {
                        session.net--
                        trial.lost++
                    }
                    if (result >= 0 && plain < 0) trial.visible++
                    if (result < 0 && plain >= 0) trial.visible--
                    // Simulate choosing only a missed, visible target.
                    if (result > 0 && row * 37 % 100 < trial.rate && Vocabulary.valid(cells[1])) {
                        val error = Swipe.verticalError(cells[1], path.y.first(), path.y.last()) ?: continue
                        session.aim.add(error)
                        trial.picks++
                    }
                }
            }
        }
        assertTrue(scored > 0)
        for (trial in trials) with(trial) {
            assertEquals(gained - lost, sessions.values.sumOf { it.net })
            println("height rate=$rate n=$scored original=$control picks=$picks adjusted=$adjusted " +
                "gained=$gained lost=$lost visibleDelta=$visible sessions=${sessions.size} " +
                "better=${sessions.values.count { it.net > 0 }} worse=${sessions.values.count { it.net < 0 }}")
        }
    }

    @Test fun transferAcrossIndependentStrokes() {
        val input = System.getProperty("dboard.transfer").orEmpty()
        assumeTrue("Optional public stroke set", input.isNotEmpty())
        data class Pick(val word: String, val wrong: String?, val gap: Float?)
        class Totals {
            var count = 0
            var cold = 0
            var gained = 0
            var lost = 0
            var hidden = 0
            override fun toString() = "n=$count cold=$cold gained=$gained lost=$lost hidden=$hidden"
        }
        val file = File(input)
        val seen = HashSet<String>()
        val repeated = HashSet<String>()
        fun key(line: String) = line.substringAfter('\t').substringBefore('\t').trim()
            .split(' ').takeLast(3).joinToString(" ")
        file.forEachLine { line ->
            val phrase = key(line)
            if (phrase.isNotEmpty() && !seen.add(phrase)) repeated.add(phrase)
        }
        val last = HashMap<String, Pick>()
        val same = Totals()
        val other = Totals()
        val memory = WordPreferences()
        withSource { source ->
            file.forEachLine { line ->
                val phrase = key(line)
                if (phrase !in repeated) return@forEachLine
                val cells = line.split('\t')
                val gesture = recorded(cells.drop(2)) ?: return@forEachLine
                val history = cells[1].trim().split(' ')
                val context = memory.context(phrase) ?: return@forEachLine
                val engine = source.engine
                val raw = engine.recognize(source.words, false, gesture, history)
                val best = raw.firstOrNull() ?: return@forEachLine
                val prior = last.remove(phrase)
                if (prior != null) {
                    memory.clear()
                    val signal = if (prior.wrong == null) WordPreferences.Signal.CHOSEN
                        else WordPreferences.Signal.CORRECTED
                    repeat(2) { memory.record(context, prior.word, signal, prior.wrong, gap = prior.gap) }
                    val hint = memory.swipeHint(context)
                    val results = if (hint == null) raw
                        else engine.recognize(source.words, true, gesture, history, hint)
                    val ranked = memory.rankSwipe(context, results)
                    val expected = cells[0]
                    val stats = if (prior.word.equals(expected, true)) same else other
                    val before = best.word.equals(expected, true)
                    val after = ranked.firstOrNull().equals(expected, true)
                    stats.count++
                    if (before) stats.cold++
                    if (!before && after) stats.gained++
                    if (before && !after) stats.lost++
                    if (before && ranked.none { it.equals(expected, true) }) stats.hidden++
                }
                // Only teach the next trial after scoring this trial. Skip
                // names that would require admission to a personal dictionary.
                val word = cells[0]
                if (Vocabulary.valid(word) && source.words.membership(word) == Membership.INDEXED) {
                    val wrong = best.word.takeUnless { it.equals(word, true) }
                    val gap = raw.find { it.word.equals(word, true) }?.let { best.ranking - it.ranking }
                    last[phrase] = Pick(word, wrong, gap)
                }
            }
        }
        println("transfer repeat=$same")
        println("transfer different=$other")
        assertTrue(same.count + other.count > 0)
        assertEquals(0, same.hidden + other.hidden)
    }

    // Isolate the effect of erasing a result. Also erase correct words
    // to measure the cost if the user actually wants the original again.
    private fun retryErasedWords(source: Source, examples: List<Example>) {
        var misses = 0
        var plain = 0
        var recovered = 0
        var displaced = 0
        var unchanged = 0
        val field = Field()
        for (example in examples) for ((i, target) in example.words.withIndex()) {
            val editor = Buffer()
            if (i > 0) editor.text = example.words.take(i).joinToString(" ", postfix = " ")
            val pos = editor.text.length
            val session = Typing(Document(editor, field, pos, pos), field, Options(predict = false),
                source.profile, source) {}
            session.start()
            session.wordSwipe(example.stroke(1, i)) { assertTrue(it) }
            val original = editor.text.substring(pos)
            session.deleteWords(1)
            assertEquals(pos, editor.text.length)
            session.wordSwipe(example.stroke(4, i)) { assertTrue(it) }
            val retry = editor.text.substring(pos)
            val decoderCorrect = source.decoderWinner.equals(target, true)
            if (!original.equals(target, true)) {
                misses++
                if (decoderCorrect) plain++
                if (retry.equals(target, true)) recovered++
                if (retry != original && source.decoderWinner.equals(original, true)) {
                    assertTrue(original in session.choices)
                }
            } else if (decoderCorrect) {
                unchanged++
                if (!retry.equals(target, true)) displaced++
            }
            session.close()
        }
        println("retry misses=$misses plain=$plain recovered=$recovered displaced=$displaced/$unchanged")
        assertEquals("", source.profile.preferences.snapshot().encode())
        assertTrue(recovered > plain)
    }

    @Test fun recordedGesturesRetainDecoderScores() = withSource { source ->
        var first = 0
        var visible = 0
        File("src/androidTest/assets/gestures.tsv").forEachLine { row ->
            val cells = row.split('\t')
            val p = cells.drop(1).map { it.split(',').map(String::toFloat) }
            fun axis(i: Int) = FloatArray(p.size) { p[it][i] }
            val stroke = Gesture(axis(0), axis(1), axis(2))
            val results = source.engine.recognize(source.words, false, stroke, emptyList())
            assertTrue(results.all { it.score.isFinite() })
            if (results.firstOrNull()?.word.equals(cells[0], true)) first++
            if (results.take(4).any { it.word.equals(cells[0], true) }) visible++
        }
        println("recorded first=$first visible=$visible")
        assertTrue(first >= 24)
        assertTrue(visible >= 28)
    }

    @Test fun languageWeightFollowsTheCurrentGestureNotThePreviousMode() = withSource { source ->
        val gesture = path("report", 3)
        for (history in listOf(emptyList(), listOf("the"), emptyList(), listOf("see", "the"))) {
            val results = source.engine.recognize(source.words, false, gesture, history)
            assertTrue(results.isNotEmpty())
            if (history.isEmpty()) assertTrue(results.all { it.lmWeight == 0f })
            else assertTrue(results.all { it.lmWeight.isFinite() && it.lmWeight > 0f })
        }
    }
}
