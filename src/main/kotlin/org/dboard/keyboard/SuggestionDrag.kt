// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.dboard.R
import kotlin.math.min

/** Draw in the IME's own window. No system drag, ClipData or overlay permission. */
@android.annotation.SuppressLint("ViewConstructor")
internal class SuggestionDrag(private val keyboard: Keyboard, val label: TextView) : View(label.context) {
    val word = label.text.toString()
    private val host = keyboard.rootView as ViewGroup
    private val board = Rect(0, 0, keyboard.width, keyboard.height).also {
        host.offsetDescendantRectToMyCoords(keyboard, it)
    }
    private val slot = Rect().also {
        label.getDrawingRect(it)
        host.offsetDescendantRectToMyCoords(label, it)
    }
    private val pen = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val title = context.getString(R.string.remove_suggestion)
    private val colours = keyboard.colours
    // In a very short split-screen window there may be no editor space above the strip.
    private val below = board.top < dp(96)
    private val room = if (below) board.bottom - slot.bottom else board.top
    private val scale = min(1f, room.toFloat() / dp(220))
    private val radius = (dp(44) * scale).coerceAtLeast(dp(24).toFloat())
    private val binX = board.exactCenterX()
    private val binY = if (below) slot.bottom + room * .6f else board.top - dp(114) * scale
    private val titleY = if (below) slot.bottom + room * .16f else board.top - dp(196) * scale
    private val font = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18f, resources.displayMetrics)
    private val titleSize = run {
        pen.textSize = min(font, room * .14f)
        pen.textSize * min(1f, board.width() * .92f / pen.measureText(title))
    }
    private val wordSize = min(font * 1.1f, dp(26).toFloat())
    private val chipWidth = (slot.width() + dp(10)).toFloat()
    private val caption = TextUtils.ellipsize(word, pen.apply { textSize = wordSize },
        chipWidth - dp(8), TextUtils.TruncateAt.END).toString()
    private var x = slot.exactCenterX()
    private var y = slot.exactCenterY()
    private var inside = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        layout(0, 0, host.width, host.height)
        host.overlay.add(this)
    }

    fun move(localX: Float, localY: Float): Boolean {
        x = board.left + localX
        y = board.top + localY
        val dx = x - binX
        val dy = y - binY
        val hit = dx * dx + dy * dy <= radius * radius
        if (hit && !inside) keyboard.buzz(keyboard.keys.options.feedback)
        inside = hit
        invalidate()
        return hit
    }

    fun dismiss() = host.overlay.remove(this)

    override fun onDraw(canvas: Canvas) {
        pen.color = 0x66000000
        canvas.drawRect(0f, 0f, width.toFloat(), if (below) board.bottom.toFloat() else board.top.toFloat(), pen)
        pen.color = 0xff999999.toInt()
        canvas.drawRect(slot, pen)
        pen.color = Color.WHITE
        pen.textSize = titleSize
        canvas.drawText(title, binX, titleY - (pen.ascent() + pen.descent()) / 2, pen)
        pen.color = if (inside) colours.enter else 0x55000000
        canvas.drawCircle(binX, binY, radius, pen)
        canvas.icon(Icon.BIN, pen, path, binX, binY, radius * .86f, Color.WHITE)
        if (inside) return

        val half = chipWidth / 2
        val cx = x.coerceIn(half, width - half)
        val cy = (y - dp(32)).coerceAtLeast(dp(24).toFloat())
        pen.color = colours.key
        canvas.drawRect(cx - half, cy - dp(24), cx + half, cy + dp(24), pen)
        pen.color = colours.ink
        pen.textSize = wordSize
        canvas.drawText(caption, cx, cy - (pen.ascent() + pen.descent()) / 2, pen)
    }
}
