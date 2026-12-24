// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.*
import android.widget.Button
import org.dboard.editor.Field
import org.dboard.language.Gesture
import org.dboard.settings.Options
import kotlin.math.min
import kotlin.math.roundToInt

interface KeyActions {
    fun key(key: Key, x: Float, y: Float, time: Long)
    fun holdShift(held: Boolean)
    fun gesture(path: Gesture)
    fun move(steps: Int, selecting: Boolean)
    fun delete(count: Int)
    fun alternate(text: String)
    fun caps()
    fun emoji()
}

internal class Tile(context: Context) : View(context) {
    private companion object {
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val scale = resources.displayMetrics.density
    lateinit var key: Key
    lateinit var colours: Colours
    var upper = false
    var locked = false

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    fun variants() = key.alternatives.map { if (upper) it.uppercase() else it.toString() }

    fun update(shift: Boolean, lock: Boolean) {
        upper = shift
        locked = lock
        contentDescription = when {
            key.action == Action.SHIFT && locked -> "Caps lock on"
            key.action == Action.SHIFT && upper -> "Shift on"
            key.action == Action.SPACE -> "Space"
            else -> key.display(shift)
        }
        isEnabled = key.action != Action.NONE
        isFocusable = isEnabled
        importantForAccessibility = if (isEnabled) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (key.action == Action.NONE) return
        val x = width * .5f
        val y = height * .5f
        val action = key.action
        val gap = min(2.5f * scale, width * .07f)
        val top = min(5f * scale, height * .1f)
        val enter = action == Action.ENTER
        val capsule = enter || action == Action.SYMBOLS || action == Action.ABC || action == Action.MORE
        val radius = if (capsule) y - top else min(5.5f * scale, width * .22f)
        val left = gap
        val right = width - gap
        val bottom = height - top
        if (!colours.dark && !isPressed) {
            pen.color = colours.line
            canvas.drawRoundRect(left, top + scale, right, bottom + scale, radius, radius, pen)
        }
        val active = isPressed || isFocused
        val modifier = key.special || action == Action.SPACE && width < height * 1.8f
        pen.color = when {
            active -> colours.pressed
            enter -> colours.enter
            modifier -> colours.modifier
            else -> colours.key
        }
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, pen)
        val ink = when {
            active -> colours.ink
            enter -> Color.WHITE
            modifier -> colours.muted
            else -> colours.ink
        }
        val symbol = key.icon
        if (key.opensEmoji) {
            val size = min(18f * scale, min(height * .36f, width * .6f))
            canvas.icon(Icon.EMOJI, pen, path, x, height * .34f, size, ink)
            pen.typeface = Typeface.SANS_SERIF
            pen.textSize = min(23f * scale, height * .48f)
            canvas.drawText(key.label, x, height * .72f, pen)
            return
        }
        if (symbol != null) {
            val glyph = if (symbol == Icon.SHIFT && locked) Icon.LOCK else symbol
            val size = min(25f * scale, min(height * .59f, width * .64f))
            canvas.icon(glyph, pen, path, x, y, size, ink, upper && symbol == Icon.SHIFT)
            return
        }
        val text = key.display(upper)
        val compact = action == Action.SPACE || text.length > 1
        pen.color = ink
        pen.typeface = if (capsule) medium else Typeface.SANS_SERIF
        val preferred = when {
            capsule -> 15f
            compact -> 13.5f
            else -> 23f
        }
        pen.textSize = min(scale * preferred, height * (if (compact) .37f else .51f))
        val max = width - 2 * gap - 5 * scale
        val actual = pen.measureText(text)
        if (actual > max && actual > 0) pen.textSize *= (max / actual).coerceIn(.5f, 1f)
        val hint = key.hint.isNotEmpty() && key.letter && height > scale * 42
        val cy = y - .5f * (pen.ascent() + pen.descent()) + if (hint) scale * 1.5f else 0f
        canvas.drawText(text, x, cy, pen)
        if (hint) {
            pen.color = if (active) colours.ink else colours.muted
            pen.typeface = medium
            pen.textSize = 9.5f * scale
            canvas.drawText(key.hint, right - 6f * scale, top + 9.7f * scale, pen)
        }
    }
}

@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class KeyGrid(context: Context, val actions: KeyActions) : ViewGroup(context) {
    private var rows = emptyList<Row>()
    private var tiles = emptyList<Tile>()
    private val touch = Touch(this)
    private val keyAccessibility = KeyAccessibility(this)
    private var shift = false
    private var lock = false
    var page = Page.ABC
        private set
    var policy = Field()
        private set
    var options = Options()
        private set
    var colours = Colours.of(context, options.theme)
        private set
    var rowHeight = 0f
        private set
    var letterTop = 0f
        private set

    init {
        clipChildren = false
        isMotionEventSplittingEnabled = false
    }

    fun configure(policy: Field, options: Options, colours: Colours) {
        this.policy = policy
        this.options = options
        this.colours = colours
        show(if (policy.digits) Page.KEYPAD else Page.ABC)
    }

    fun show(target: Page) {
        touch.cancel()
        page = target
        rows = Keys.rows(page, policy, options)
        val keys = rows.flatMap { it.keys }
        while (childCount > keys.size) removeViewAt(childCount - 1)
        tiles = keys.mapIndexed { i, key ->
            val tile = if (i < childCount) getChildAt(i) as Tile else createTile()
            tile.key = key
            tile.colours = colours
            tile.update(shift, lock)
            tile.isLongClickable = key.alternatives.isNotEmpty() || key.opensEmoji || key.action == Action.SHIFT
            tile
        }
        requestLayout()
    }

    private fun createTile(): Tile {
        val tile = Tile(context)
        tile.accessibilityDelegate = keyAccessibility
        tile.setOnClickListener {
            actions.key(tile.key, 0f, 0f, android.os.SystemClock.uptimeMillis())
        }
        tile.setOnLongClickListener {
            when {
                tile.key.action == Action.SHIFT -> actions.caps()
                tile.key.opensEmoji -> actions.emoji()
                tile.key.alternatives.isNotEmpty() -> actions.alternate(tile.variants()[tile.key.defaultIndex])
                else -> return@setOnLongClickListener false
            }
            true
        }
        addView(tile)
        return tile
    }

    fun case(shift: Boolean, locked: Boolean) {
        if (shift == this.shift && lock == locked) return
        this.shift = shift
        lock = locked
        for (tile in tiles) {
            if (tile.key.letter || tile.key.action == Action.SHIFT) tile.update(shift, lock)
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val config = resources.configuration
        val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val screen = config.screenHeightDp.toFloat()
        val base = if (landscape) (.11f * screen).coerceIn(32f, 45f) else (.075f * screen).coerceIn(47f, 56f)
        val units = rows.sumOf { it.height.toDouble() }.toFloat().coerceAtLeast(1f)
        val cap = (screen * (if (landscape) .68f else .54f) - 46f) / units
        val scale = resources.displayMetrics.density
        val desired = min(base * options.height / 100, cap.coerceAtLeast(30f)) * scale
        val total = resolveSize((desired * units + 5f * scale).roundToInt(), h)
        // Multi-window can give the input area less height than screenHeightDp implies.
        rowHeight = ((total - 5f * scale) / units).coerceAtLeast(0f)
        letterTop = if (page == Page.ABC && options.numbers) rowHeight * rows.first().height else 0f
        setMeasuredDimension(MeasureSpec.getSize(w), total)
        position(measuredWidth, measure = true)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        position(width, measure = false)
        if (page == Page.ABC) touch.geometry(width.toFloat(), letterTop, rowHeight)
    }

    private fun position(width: Int, measure: Boolean) {
        var n = 0
        var y = 0f
        for (row in rows) {
            val top = y.roundToInt()
            y += row.height * rowHeight
            val bottom = y.roundToInt()
            var x = row.inset
            for (key in row.keys) {
                val tile = tiles[n++]
                val left = (x * width / 10).roundToInt()
                x += key.width
                val right = (x * width / 10).roundToInt()
                if (measure) {
                    tile.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(bottom - top, MeasureSpec.EXACTLY))
                } else tile.layout(left, top, right, bottom)
            }
        }
    }

    internal fun hit(x: Float, y: Float): Tile? {
        val rowY = y.coerceIn(0f, (height - dp(6)).coerceAtLeast(0).toFloat())
        var nearest: Tile? = null
        var distance = Float.MAX_VALUE
        for (tile in tiles) {
            if (rowY < tile.top || rowY >= tile.bottom) continue
            val delta = kotlin.math.abs((tile.left + tile.right) * .5f - x) / tile.width
            if (delta < distance) { nearest = tile; distance = delta }
        }
        return nearest?.takeIf { it.isEnabled }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = touch.event(event)

    override fun onDetachedFromWindow() {
        touch.cancel()
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        touch.draw(canvas)
    }

    fun cancelTouch() = touch.cancel()
}
