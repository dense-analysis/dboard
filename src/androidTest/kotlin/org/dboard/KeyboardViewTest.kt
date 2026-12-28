// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.text.InputType.*
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.inputmethod.BaseInputConnection
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.clipboard.ClipboardPanel
import org.dboard.editor.*
import org.dboard.keyboard.*
import org.dboard.language.*
import org.dboard.settings.Feedback
import org.dboard.settings.Options
import org.dboard.settings.Theme
import org.dboard.voice.VoiceStrip
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.FutureTask
import kotlin.math.roundToInt

class KeyboardViewTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val options = Options(feedback = Feedback.OFF)

    private class Actions : BoardActions {
        val pressed = mutableListOf<String>()
        val gestures = mutableListOf<Gesture>()
        var shiftHeld = false
        override fun holdShift(held: Boolean) { shiftHeld = held }
        override fun key(key: Key, x: Float, y: Float, time: Long) { pressed.add(key.display(shiftHeld)) }
        override fun gesture(path: Gesture) { gestures.add(path) }
        override fun move(steps: Int, selecting: Boolean) { pressed.add("move $steps $selecting") }
        override fun delete(count: Int) { pressed.add("delete $count") }
        override fun alternate(text: String) { pressed.add(text) }
        override fun caps() { pressed.add("caps") }
        override fun settings() { pressed.add("settings") }
        override fun emoji() { pressed.add("emoji") }
        override fun choose(word: String) = fail()
        override fun removeSuggestion(word: String) { pressed.add("remove $word") }
        override fun microphone() { pressed.add("dictate") }
        override fun clipboard() = fail()
    }

    private fun onMain(test: () -> Unit) {
        val run = FutureTask { test() }
        runner.runOnMainSync(run)
        run.get()
    }

    private fun screen(w: Int, h: Int, dpi: Int, scale: Float = 1f): Context {
        val app = runner.targetContext
        return app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            screenWidthDp = w
            screenHeightDp = h
            densityDpi = dpi
            fontScale = scale
            orientation = if (w > h) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        })
    }

    private fun View.arrange(maxDp: Int = resources.configuration.screenHeightDp) {
        val dp = resources.displayMetrics.density
        val width = (resources.configuration.screenWidthDp * dp).roundToInt()
        val height = (maxDp * dp).roundToInt()
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
        layout(0, 0, measuredWidth, measuredHeight)
        assertTrue(measuredHeight in 1..height)
        assertEquals(width, measuredWidth)
    }

    private val KeyGrid.tiles get() = List(childCount) { getChildAt(it) as Tile }
    private val Tile.centreX get() = (left + right) / 2f
    private val Tile.centreY get() = (top + bottom) / 2f

    @Test fun keysAndVoiceClearOnlyTheUncoveredNavigationArea() = onMain {
        val board = Keyboard(screen(360, 720, 320), Actions())
        board.configure(Field(), options)
        board.arrange()
        val original = board.height
        val keys = board.keys.height
        board.fitNavigation(96, 0)
        board.arrange()
        assertEquals(original + 96, board.height)
        assertEquals(keys, board.keys.height)
        val voice = VoiceStrip(board.context, board.colours, "Whisper tiny.en", {}, {})
        board.show(voice, inStrip = true)
        board.arrange()
        assertEquals(original - keys, voice.height)
        assertEquals(View.VISIBLE, board.keys.visibility)
        assertEquals(board.keys.top, voice.bottom)
        assertEquals(board.height - 96, board.keys.bottom)
        board.fitNavigation(96, 32)
        board.arrange()
        assertEquals(original + 64, board.height)
        board.arrange(220)
        assertEquals(board.height - 64, board.keys.bottom)
        assertEquals(board.keys.top, voice.bottom)
        board.fitNavigation(96, 96)
        board.arrange()
        assertEquals(original, board.height)
        board.closePanel()
    }

    @Test fun voiceControlsFitAboveTheKeysAndRemainAccessible() = onMain {
        for (context in listOf(screen(320, 568, 320, 1.5f), screen(360, 720, 320), screen(640, 360, 240))) {
            val actions = Actions()
            val board = Keyboard(context, actions)
            board.configure(Field(), options)
            board.arrange()
            val height = board.height
            val top = board.keys.top
            var stopped = false
            var cancelled = false
            val voice = VoiceStrip(context, board.colours, "Parakeet Ultra",
                cancel = { cancelled = true }, stop = { stopped = true })
            board.show(voice, inStrip = true)
            fun checkLabel(name: String) {
                board.arrange()
                assertEquals(height, board.height)
                assertEquals(top, board.keys.top)
                val hits = ArrayList<View>()
                voice.findViewsWithText(hits, name, View.FIND_VIEWS_WITH_TEXT)
                val label = hits.filterIsInstance<TextView>().single { it.text == name }
                assertEquals(name, 0, label.layout.getEllipsisCount(0))
                assertTrue(name, label.layout.height <= label.height)
            }
            fun button(name: String): View {
                val hits = ArrayList<View>()
                voice.findViewsWithText(hits, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                val button = hits.single()
                assertTrue(button.isFocusable)
                assertEquals(voice.height, button.height)
                assertTrue(button.width >= voice.height)
                return button
            }
            fun tapKey(letter: String) {
                val tile = board.keys.tiles.single { it.key.label == letter }
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, now, action, tile.centreX, top + tile.centreY, 0)
                    try { assertTrue(board.dispatchTouchEvent(event)) } finally { event.recycle() }
                }
            }
            voice.listen()
            voice.using("Parakeet Ultra")
            checkLabel("Listening…")
            checkLabel("Parakeet Ultra")
            tapKey("t")
            assertEquals(listOf("t"), actions.pressed)
            voice.mode(false)
            checkLabel("Listening · Text on stop")
            val stop = button("Stop dictation")
            assertTrue(stop.performClick())
            assertTrue(stopped)
            voice.working()
            checkLabel("Finishing…")
            tapKey("o")
            assertEquals(listOf("t", "o"), actions.pressed)
            assertFalse(stop.isEnabled)
            assertTrue(button("Cancel dictation").performClick())
            assertTrue(cancelled)
            board.closePanel()
        }
    }

    @Test fun suggestionsSettleAfterTypingAndClearImmediately() {
        lateinit var keyboard: Keyboard
        lateinit var typing: Typing
        val source = object : WordSource {
            override fun suggest(
                typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
            ) = done(Candidates(words = if (typed.isEmpty()) listOf("next") else emptyList()))

            override fun lookup(word: String, done: (Membership) -> Unit) = done(Membership.MISSING)
            override fun swipe(
                path: Gesture, history: List<String>, personal: Boolean, hint: String?,
                done: (List<SwipeCandidate>) -> Unit,
            ) =
                fail("Unexpected gesture")
        }
        fun label(word: String): TextView? {
            val matches = ArrayList<View>()
            keyboard.findViewsWithText(matches, word, View.FIND_VIEWS_WITH_TEXT)
            return matches.filterIsInstance<TextView>().firstOrNull { it.text.toString().equals(word, true) }
        }
        onMain {
            keyboard = Keyboard(screen(360, 720, 320), Actions())
            val field = Field()
            keyboard.configure(field, options)
            val editor = BaseInputConnection(keyboard, true)
            val doc = Document(AndroidEditor(editor) { true }, field, 0, 0)
            val vocabulary = Vocabulary {}
            vocabulary.preferences.apply { record(context(""), "Orchid", WordPreferences.Signal.CHOSEN) }
            typing = Typing(doc, field, options, vocabulary, source) { keyboard.render(typing) }
            typing.start()
            keyboard.render(typing)
            keyboard.arrange()
            assertNull(label("Orchid"))
            assertNull(label("Next"))
            typing.type("o", 100)
            typing.type("r", 140)
            assertNull(label("Orchid"))
        }
        // Let the real main-thread timer run between bursts of input.
        SystemClock.sleep(100)
        onMain {
            assertNotNull(label("Or"))
            val old = checkNotNull(label("Orchid"))
            assertTrue(old.isEnabled)
            typing.type("x", 300)
            assertFalse(old.isEnabled)
            old.performClick() // Actions fails on a stale tap or long press.
            old.performLongClick()
            typing.backspace()
            typing.choose("Orchid")
        }
        SystemClock.sleep(100)
        onMain {
            assertNotNull(label("next"))
            typing.deleteWords(1)
            assertEquals("", typing.doc.before)
            assertNull(label("next"))
            typing.insert(" \t\n ")
            typing.type("o", 500)
            typing.backspace()
            assertEquals(" \t\n ", typing.doc.before)
        }
        SystemClock.sleep(100)
        onMain {
            assertNull(label("Orchid"))
            assertNull(label("Next"))
            keyboard.endSession()
        }
    }

    @Test fun dragOnlyRemovesTheCurrentSuggestionOnDrop() = onMain {
        val context = screen(360, 720, 160, 1.5f)
        val actions = Actions()
        val keyboard = Keyboard(context, actions)
        val root = FrameLayout(context)
        root.addView(keyboard, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val field = Field()
        keyboard.configure(field, options)
        val source = object : WordSource {
            override fun suggest(
                typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
            ) = done(Candidates())

            override fun lookup(word: String, done: (Membership) -> Unit) = done(Membership.MISSING)
            override fun swipe(
                path: Gesture, history: List<String>, personal: Boolean, hint: String?,
                done: (List<SwipeCandidate>) -> Unit,
            ) =
                done(listOf("help", "helping", "helps", "a".repeat(32)).map { SwipeCandidate(it, 0f) })
        }
        val doc = Document(AndroidEditor(BaseInputConnection(keyboard, true)) { true }, field, 0, 0)
        lateinit var typing: Typing
        typing = Typing(doc, field, options, Vocabulary {}, source) { keyboard.render(typing) }
        typing.start()
        val points = floatArrayOf(0f, 1f)
        typing.wordSwipe(Gesture(points, points, points)) { assertTrue(it) }
        root.measure(MeasureSpec.makeMeasureSpec(360, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(720, MeasureSpec.EXACTLY))
        root.layout(0, 0, 360, 720)
        val labels = ArrayList<View>()
        keyboard.findViewsWithText(labels, "Helping", View.FIND_VIEWS_WITH_TEXT)
        val label = labels.single()
        val node = label.createAccessibilityNodeInfo()
        label.onInitializeAccessibilityNodeInfo(node)
        assertEquals("Remove Helping", node.actionList.single { it.id == R.id.remove_suggestion }.label)
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 180f, y, 0)
            try { keyboard.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        fun hold() {
            send(MotionEvent.ACTION_DOWN, 22f)
            assertTrue(label.performLongClick())
        }
        hold()
        root.draw(Canvas(Bitmap.createBitmap(360, 720, Bitmap.Config.ARGB_8888)))
        send(MotionEvent.ACTION_MOVE, -114f)
        send(MotionEvent.ACTION_UP, 22f)
        hold()
        send(MotionEvent.ACTION_CANCEL, -114f)
        assertTrue(actions.pressed.isEmpty())
        hold()
        send(MotionEvent.ACTION_UP, -114f)
        assertEquals(listOf("remove Helping"), actions.pressed)
        hold()
        typing.forget("Helping")
        send(MotionEvent.ACTION_UP, -114f)
        assertEquals(1, actions.pressed.size)
        assertEquals("Help", doc.before)
        keyboard.endSession()
    }

    @Test fun keyboardThemeFollowsSystemAndCanBeOverridden() = onMain {
        val app = runner.targetContext
        for (night in listOf(false, true)) {
            val config = Configuration(app.resources.configuration)
            val mode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            val keyboard = Keyboard(app.createConfigurationContext(config), Actions())
            keyboard.configure(Field(), Options())
            assertTrue(keyboard.colours.dark)
            keyboard.configure(Field(), options.copy(theme = Theme.LIGHT))
            val light = keyboard.colours
            assertFalse(light.dark)
            keyboard.configure(Field(), options.copy(theme = Theme.DARK))
            val dark = keyboard.colours
            assertTrue(dark.dark)
            assertNotEquals(light.board, dark.board)
            keyboard.configure(Field(), options.copy(theme = Theme.SYSTEM))
            assertEquals(if (night) dark else light, keyboard.colours)
        }
    }

    @Test fun keyFacesDistinguishShiftFromEnter() = onMain {
        val board = Keyboard(screen(360, 720, 320), Actions())
        board.configure(Field(), Options())
        board.arrange()
        fun corner(action: Action): Int {
            val tile = board.keys.tiles.first { it.key.action == action }
            val image = Bitmap.createBitmap(tile.width, tile.height, Bitmap.Config.ARGB_8888)
            image.eraseColor(board.colours.board)
            tile.draw(Canvas(image))
            return image.getPixel(board.dp(5), board.dp(7))
        }
        assertEquals(board.colours.modifier, corner(Action.SHIFT))
        assertEquals(board.colours.modifier, corner(Action.DELETE))
        assertEquals(board.colours.board, corner(Action.ENTER))
    }

    @Test fun layoutsAndOverlayHeight() {
        val screens = listOf(
            screen(320, 480, 160, 1.5f), screen(412, 830, 420), screen(720, 360, 320),
            screen(640, 300, 240, 1.3f), screen(900, 1270, 560),
        )
        for (context in screens) onMain {
            val board = Keyboard(context, Actions())
            val grid = board.keys
            for (theme in Theme.entries) {
                val config = options.copy(theme = theme, height = if (theme == Theme.DARK) 80 else 130,
                    numbers = theme != Theme.LIGHT)
                board.configure(Field(), config)
                for (page in Page.entries) {
                    grid.show(page)
                    board.arrange()
                    val keys = grid.tiles
                    assertTrue(grid.bottom <= board.height)
                    if (page == Page.ABC) {
                        assertEquals(26, keys.count { it.key.letter })
                        assertEquals(config.numbers, grid.letterTop > 0)
                    }
                    for (key in keys) {
                        assertTrue(key.top >= 0 && key.left >= 0)
                        assertTrue(key.bottom <= grid.height && key.right <= grid.width)
                        assertTrue(key.width > 0 && key.height > 0)
                        val hit = grid.hit(key.centreX, key.centreY)
                        if (key.isEnabled) assertSame(key, hit) else assertNull(hit)
                    }
                }
            }
            grid.show(Page.ABC)
            board.arrange(176)
            assertTrue(grid.bottom <= board.height)
            board.arrange()
            val before = board.height
            val history = ClipboardPanel(context, board.colours, true, {}, {}, {}, {})
            history.show(List(24) { "Example entry $it ".repeat(18) })
            board.show(history)
            board.arrange()
            assertEquals(before, board.height)
            assertEquals(before, history.height)
            board.closePanel()
            board.arrange()
            assertEquals(before, board.height)
        }
    }

    @Test fun twoRowMenusKeepShortSlidesNextToTheDefault() = onMain {
        for (context in listOf(screen(320, 480, 160), screen(360, 720, 320), screen(640, 300, 240))) {
            val actions = Actions()
            val board = Keyboard(context, actions)
            val grid = board.keys
            board.configure(Field(), options)
            fun checkMenu(page: Page, key: String, default: String, right: String, above: String) {
                grid.show(page)
                board.arrange()
                val tile = grid.tiles.single { it.key.label == key }
                val ribbon = Ribbon(tile, grid, tile.centreX)
                assertEquals(default, ribbon.selected())
                ribbon.move(tile.centreX, tile.centreY)
                assertEquals(default, ribbon.selected())
                ribbon.move(tile.centreX + grid.dp(24), tile.centreY)
                assertEquals(right, ribbon.selected())
                ribbon.move(tile.centreX, tile.top - grid.dp(52).toFloat())
                assertEquals(above, ribbon.selected())
                ribbon.move(tile.centreX, tile.top - grid.dp(120).toFloat())
                assertNull(ribbon.selected())
                val edge = tile.right - 1f
                val offset = Ribbon(tile, grid, edge)
                offset.move(edge, tile.centreY)
                assertEquals(default, offset.selected())
                offset.move(edge + grid.dp(24), tile.centreY)
                assertEquals(right, offset.selected())
                assertTrue(tile.performLongClick())
                val info = tile.createAccessibilityNodeInfo()
                tile.onInitializeAccessibilityNodeInfo(info)
                val action = info.actionList.single { it.label == "Type $right" }
                assertTrue(tile.performAccessibilityAction(action.id, null))
                assertEquals(listOf(default, right), actions.pressed)
                actions.pressed.clear()
            }
            checkMenu(Page.ABC, ".", ",", "?", ":")
            checkMenu(Page.SYMBOLS, ".", ">", "?", ":")
            checkMenu(Page.MORE, ".", ">", "?", ":")
            checkMenu(Page.SYMBOLS, "£", "€", "$", "¥")
        }
    }

    @Test fun alternativeCharactersAndNavigationActions() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(360, 720, 320), actions)
        val grid = board.keys
        board.configure(Field(), options)
        board.arrange()
        grid.case(true, false)
        val e = grid.tiles.first { it.key.label == "e" }
        // Unattached views have no window to populate the default node fields.
        assertEquals(Button::class.java.name, e.accessibilityClassName)
        val node = e.createAccessibilityNodeInfo()
        e.onInitializeAccessibilityNodeInfo(node)
        val accent = node.actionList.first { it.label == "Type É" }
        assertTrue(e.performAccessibilityAction(accent.id, null))
        assertTrue(grid.tiles.first { it.key.action == Action.SHIFT }.performAccessibilityAction(R.id.lock_shift, null))
        fun space() = grid.tiles.first { it.key.action == Action.SPACE }
        fun backspace() = grid.tiles.first { it.key.action == Action.DELETE }
        assertTrue(space().performAccessibilityAction(R.id.select_left, null))
        assertTrue(backspace().performAccessibilityAction(R.id.delete_word, null))
        val comma = grid.tiles.single { it.key.label == "," }
        assertTrue(comma.performClick())
        val info = comma.createAccessibilityNodeInfo()
        comma.onInitializeAccessibilityNodeInfo(info)
        assertTrue(comma.performAccessibilityAction(info.actionList.single { it.label == "Emoji" }.id, null))
        assertEquals(listOf("É", "caps", "move -1 true", "delete 1", ",", "emoji"), actions.pressed)
        board.configure(Field(Kind.PASSWORD, sensitive = true), options)
        assertFalse(space().performAccessibilityAction(R.id.select_left, null))
        assertFalse(backspace().performAccessibilityAction(R.id.delete_word, null))
        assertFalse(grid.tiles.single { it.key.label == "," }.isLongClickable)
        assertEquals(6, actions.pressed.size)
    }

    private fun KeyGrid.send(event: MotionEvent) {
        try { assertTrue(dispatchTouchEvent(event)) } finally { event.recycle() }
    }

    @Test fun microphoneAndGlideSurviveFieldChanges() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(360, 720, 320), actions)
        val grid = board.keys
        fun microphone(): View? {
            val hits = ArrayList<View>()
            board.findViewsWithText(hits, "Dictate", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            return hits.singleOrNull()
        }
        fun swipe() {
            fun send(key: String, action: Int, time: Long) {
                val tile = grid.tiles.single { it.key.label == key }
                grid.send(MotionEvent.obtain(0L, time, action, tile.centreX, tile.centreY, 0))
            }
            send("t", MotionEvent.ACTION_DOWN, 0)
            send("h", MotionEvent.ACTION_MOVE, 75)
            send("e", MotionEvent.ACTION_UP, 150)
        }
        val fields = listOf(
            Field.of(TYPE_CLASS_TEXT, 0, "nm"), Field.of(TYPE_CLASS_TEXT, 0, "app.noMicrophoneKey"),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_AUTO_COMPLETE, 0),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0),
            Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI, 0),
            Field.of(TYPE_CLASS_TEXT, 0, "incognito"), Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0),
            Field.of(TYPE_NULL, 0), Field(),
        )
        for (field in fields) {
            board.configure(field, options)
            board.arrange()
            assertTrue(checkNotNull(microphone()).performClick())
            assertEquals(Page.ABC, grid.page)
            swipe()
        }
        assertEquals(List(fields.size) { "dictate" }, actions.pressed)
        assertEquals(fields.size, actions.gestures.size)
        for (type in listOf(TYPE_CLASS_NUMBER, TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
            TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME)) {
            board.configure(Field.of(type, 0), options)
            board.arrange()
            assertEquals(Page.KEYPAD, grid.page)
            assertNull(microphone())
            assertTrue(grid.tiles.none { it.key.letter })
        }
        board.configure(Field(), options.copy(swipe = false))
        board.arrange()
        assertNotNull(microphone())
        swipe()
        assertEquals(fields.size, actions.gestures.size)
    }

    @Test fun trailTapersFadesAndClearsInBothThemes() = onMain {
        for (theme in listOf(Theme.LIGHT, Theme.DARK)) {
            val image = Bitmap.createBitmap(240, 40, Bitmap.Config.ARGB_8888)
            val trail = SwipeTrail()
            val painter = TrailPainter()
            val colours = Colours.of(runner.targetContext, theme)
            fun render(at: Long) {
                image.eraseColor(0)
                trail.frame(at, 6f, true)
                painter.draw(Canvas(image), trail, colours)
            }
            fun alpha(x: Int, y: Int) = image.getPixel(x, y) ushr 24
            fun thickness(x: Int) = (0 until image.height).count { alpha(x, it) > 0 }
            for (i in 0..20) trail.add(20f + 10 * i, 20f, i * 10L)
            trail.release(200)
            render(200)
            assertTrue(thickness(40) in 1 until thickness(200))
            val full = alpha(220, 20)
            assertTrue(full > 200)
            render(300)
            assertEquals(0, thickness(40))
            assertTrue(alpha(220, 20) in 1 until full)
            render(350)
            assertEquals(0, thickness(220))
        }
    }

    @Test fun passwordsKeepTheGestureAndHideTheTrail() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(360, 720, 160), actions)
        val grid = board.keys
        fun render() = Bitmap.createBitmap(grid.width, grid.height, Bitmap.Config.ARGB_8888).also {
            grid.draw(Canvas(it))
        }
        for (field in listOf(Field(), Field.of(TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD, 0))) {
            board.configure(field, options)
            board.arrange()
            val before = render()
            val start = SystemClock.uptimeMillis()
            grid.touch(start, MotionEvent.ACTION_DOWN, 0 to "t")
            grid.touch(start + 75, MotionEvent.ACTION_MOVE, 0 to "h")
            assertEquals(field.sensitive, before.sameAs(render()))
            grid.touch(start + 150, MotionEvent.ACTION_UP, 0 to "e")
            grid.cancelTouch()
            assertTrue(before.sameAs(render()))
        }
        assertEquals(2, actions.gestures.size)
        assertArrayEquals(actions.gestures[0].x, actions.gestures[1].x, .0001f)
        assertArrayEquals(actions.gestures[0].time, actions.gestures[1].time, .0001f)
    }

    @Test fun recordedTraceSurvivesBatchingAndNumberRow() {
        val line = runner.context.assets.open("gestures.tsv").bufferedReader().use { it.readLine() }
        val trace = line.split('\t').drop(1).map { it.split(',').map(String::toFloat) }
        onMain {
            val actions = Actions()
            val board = Keyboard(screen(640, 320, 240), actions)
            val grid = board.keys
            board.configure(Field(), options.copy(numbers = true))
            board.arrange()
            fun x(i: Int) = grid.width * trace[i][0]
            fun y(i: Int) = grid.letterTop + 3 * grid.rowHeight * trace[i][1]
            fun time(i: Int) = 3000L + trace[i][2].toLong()
            fun event(i: Int, type: Int) = MotionEvent.obtain(time(0), time(i), type, x(i), y(i), 0)
            fun start() {
                grid.send(event(0, MotionEvent.ACTION_DOWN))
                grid.send(event(1, MotionEvent.ACTION_MOVE).apply {
                    for (i in 2 until trace.lastIndex) addBatch(time(i), x(i), y(i), 1f, 1f, 0)
                })
            }
            start()
            grid.send(event(trace.lastIndex, MotionEvent.ACTION_CANCEL))
            assertTrue(actions.gestures.isEmpty())
            start()
            grid.send(event(trace.lastIndex, MotionEvent.ACTION_UP))
            assertTrue(actions.pressed.isEmpty())
            val path = actions.gestures.single()
            assertEquals(trace.size, path.time.size)
            for (i in trace.indices) {
                assertEquals(trace[i][0], path.x[i], .0001f)
                assertEquals(trace[i][1], path.y[i], .0001f)
                assertEquals(trace[i][2], path.time[i], 0f)
            }
        }
    }

    private fun KeyGrid.touch(time: Long, type: Int, vararg points: Pair<Int, String>, index: Int = points.lastIndex) {
        val fingers = Array(points.size) { i -> MotionEvent.PointerProperties().apply {
            id = points[i].first
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        val xy = Array(points.size) { i ->
            val tile = tiles.single { it.key.label == points[i].second }
            MotionEvent.PointerCoords().apply {
                x = tile.centreX
                y = tile.centreY
                pressure = 1f
            }
        }
        val action = if (type == MotionEvent.ACTION_POINTER_DOWN || type == MotionEvent.ACTION_POINTER_UP)
            type or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else type
        send(MotionEvent.obtain(0, time, action, points.size, fingers, xy, 0, 0, 1f, 1f,
            0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0))
    }

    @Test fun tapsCommitInPressOrderAndCancelDoesNotType() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(370, 740, 440), actions)
        val grid = board.keys
        board.configure(Field(), options)
        board.arrange()
        val t = 0 to "t"
        val h = 1 to "h"
        grid.touch(0, MotionEvent.ACTION_DOWN, t)
        grid.touch(30, MotionEvent.ACTION_POINTER_DOWN, t, h)
        grid.touch(66, MotionEvent.ACTION_POINTER_UP, t, h)
        grid.touch(82, MotionEvent.ACTION_UP, t)
        grid.touch(98, MotionEvent.ACTION_DOWN, t)
        grid.touch(107, MotionEvent.ACTION_CANCEL, t)
        assertEquals(listOf("t", "h"), actions.pressed)
    }

    @Test fun heldShiftSurvivesOverlappingLettersAndEitherLiftOrder() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(360, 720, 320), actions)
        val grid = board.keys
        board.configure(Field(), options)
        board.arrange()
        val shift = 4 to "Shift"
        val a = 7 to "a"
        val b = 2 to "b"
        val tile = grid.tiles.single { it.key.action == Action.SHIFT }
        grid.touch(0, MotionEvent.ACTION_DOWN, shift)
        assertTrue(actions.shiftHeld)
        grid.touch(1800, MotionEvent.ACTION_POINTER_DOWN, shift, a)
        grid.touch(1830, MotionEvent.ACTION_POINTER_DOWN, shift, a, b)
        grid.touch(1850, MotionEvent.ACTION_POINTER_UP, shift, a, b)
        grid.touch(1870, MotionEvent.ACTION_POINTER_UP, shift, a)
        assertEquals(listOf("A", "B"), actions.pressed)
        assertTrue(tile.isPressed)
        grid.touch(1900, MotionEvent.ACTION_POINTER_DOWN, shift, a)
        grid.touch(1950, MotionEvent.ACTION_POINTER_UP, shift, a)
        grid.touch(2000, MotionEvent.ACTION_UP, shift)
        assertFalse(actions.shiftHeld)
        assertFalse(tile.isPressed)
        grid.touch(2100, MotionEvent.ACTION_DOWN, shift)
        grid.touch(2130, MotionEvent.ACTION_POINTER_DOWN, shift, b)
        grid.touch(2150, MotionEvent.ACTION_POINTER_UP, shift, b, index = 0)
        grid.touch(2180, MotionEvent.ACTION_UP, b)
        grid.touch(2200, MotionEvent.ACTION_DOWN, a)
        grid.touch(2250, MotionEvent.ACTION_UP, a)
        assertEquals(listOf("A", "B", "A", "B", "a"), actions.pressed)
        assertTrue(actions.gestures.isEmpty())
    }

    @Test fun onlySoloShiftTapsOrHoldsToggleCase() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(360, 720, 320), actions)
        val grid = board.keys
        board.configure(Field(), options)
        board.arrange()
        val shift = 5 to "Shift"
        val key = 1 to "a"
        grid.touch(0, MotionEvent.ACTION_DOWN, shift)
        grid.touch(60, MotionEvent.ACTION_UP, shift)
        grid.touch(100, MotionEvent.ACTION_DOWN, shift)
        grid.touch(1800, MotionEvent.ACTION_UP, shift)
        assertEquals(listOf("Shift", "caps"), actions.pressed)
        grid.touch(2000, MotionEvent.ACTION_DOWN, shift)
        grid.touch(2040, MotionEvent.ACTION_POINTER_DOWN, shift, key)
        grid.touch(2060, MotionEvent.ACTION_CANCEL, shift, key)
        assertFalse(actions.shiftHeld)
        assertTrue(grid.tiles.none { it.isPressed })
        grid.touch(2100, MotionEvent.ACTION_DOWN, shift)
        grid.touch(2130, MotionEvent.ACTION_POINTER_DOWN, shift, key)
        grid.show(Page.SYMBOLS)
        assertFalse(actions.shiftHeld)
        assertTrue(grid.tiles.none { it.isPressed })
        assertEquals(listOf("Shift", "caps"), actions.pressed)
    }
}
