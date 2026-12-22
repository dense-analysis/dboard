// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.Button
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.clipboard.ClipboardPanel
import org.dboard.editor.Field
import org.dboard.editor.Kind
import org.dboard.keyboard.*
import org.dboard.language.Gesture
import org.dboard.settings.Feedback
import org.dboard.settings.Options
import org.dboard.settings.Theme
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
        override fun key(key: Key, x: Float, y: Float, time: Long) { pressed.add(key.label) }
        override fun gesture(path: Gesture) { gestures.add(path) }
        override fun move(steps: Int, selecting: Boolean) { pressed.add("move $steps $selecting") }
        override fun delete(count: Int) { pressed.add("delete $count") }
        override fun alternate(text: String) { pressed.add(text) }
        override fun caps() { pressed.add("caps") }
        override fun settings() { pressed.add("settings") }
        override fun choose(word: String) = fail()
        override fun dictionary(word: String) = fail()
        override fun microphone() = fail()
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

    @Test fun wordActionsKeepConfirmationAndCancelReachable() = onMain {
        val view = Keyboard(screen(320, 480, 160, 1.5f), Actions())
        view.configure(Field(), options)
        val word = "A".repeat(32)
        var saved = 0
        var removed = 0
        fun click(description: String) {
            view.arrange()
            val items = ArrayList<View>()
            view.findViewsWithText(items, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            val item = items.single { it.contentDescription == description }
            assertTrue(item.width >= view.dp(40))
            assertTrue(item.performClick())
        }
        view.wordActions(word, { saved++ }) { removed++ }
        click("Save $word")
        assertEquals(1, saved)
        view.wordActions(word, null) { removed++ }
        click("Remove $word")
        click("Cancel")
        assertEquals(0, removed)
        view.wordActions(word, null) { removed++ }
        click("Remove $word")
        assertEquals(0, removed)
        click("Confirm removal of $word")
        assertEquals(1, removed)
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
        assertTrue(grid.tiles.first { it.key.label == "," }.performLongClick())
        assertEquals(listOf("É", "caps", "move -1 true", "delete 1", "settings"), actions.pressed)
        board.configure(Field(Kind.PASSWORD, sensitive = true), options)
        assertFalse(space().performAccessibilityAction(R.id.select_left, null))
        assertFalse(backspace().performAccessibilityAction(R.id.delete_word, null))
        assertEquals(5, actions.pressed.size)
    }

    private fun KeyGrid.send(event: MotionEvent) {
        try { assertTrue(dispatchTouchEvent(event)) } finally { event.recycle() }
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

    @Test fun tapsCommitInPressOrderAndCancelDoesNotType() = onMain {
        val actions = Actions()
        val board = Keyboard(screen(370, 740, 440), actions)
        val grid = board.keys
        board.configure(Field(), options)
        board.arrange()
        val keys = listOf("t", "h").map { name -> grid.tiles.first { it.key.label == name } }
        val fingers = Array(2) { i -> MotionEvent.PointerProperties().apply {
            id = i
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        val xy = Array(2) { i -> MotionEvent.PointerCoords().apply {
            x = keys[i].centreX
            y = keys[i].centreY
            pressure = 1f
        } }
        fun send(time: Long, type: Int, both: Boolean = false) {
            val action = if (both) type or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT) else type
            grid.send(MotionEvent.obtain(0, time, action, if (both) 2 else 1, fingers, xy, 0, 0, 1f, 1f,
                0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0))
        }
        send(0, MotionEvent.ACTION_DOWN)
        send(30, MotionEvent.ACTION_POINTER_DOWN, true)
        send(66, MotionEvent.ACTION_POINTER_UP, true)
        send(82, MotionEvent.ACTION_UP)
        send(98, MotionEvent.ACTION_DOWN)
        send(107, MotionEvent.ACTION_CANCEL)
        assertEquals(listOf("t", "h"), actions.pressed)
    }
}
