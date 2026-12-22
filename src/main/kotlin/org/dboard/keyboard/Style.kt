// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.View
import org.dboard.settings.Feedback
import org.dboard.settings.Theme
import kotlin.math.roundToInt

data class Colours(
    val dark: Boolean, val board: Int, val key: Int, val ink: Int, val muted: Int, val modifier: Int,
    val accent: Int, val onAccent: Int, val pressed: Int, val line: Int, val trail: Int,
    val enter: Int = accent,
) {
    companion object {
        private val light = Colours(
            dark = false,
            board = 0xfff0f2f5.toInt(), key = Color.WHITE, modifier = 0xffd6dce3.toInt(),
            ink = 0xff20262b.toInt(), muted = 0xff455566.toInt(), line = 0xffbdc6d0.toInt(),
            accent = 0xff155bbb.toInt(), onAccent = Color.WHITE,
            pressed = 0xffc2dbff.toInt(), trail = 0xff246edf.toInt(),
        )
        private val night = Colours(
            dark = true,
            board = 0xff282e32.toInt(), key = 0xff474c4f.toInt(), modifier = 0xff363c40.toInt(),
            ink = Color.WHITE, muted = 0xffc4c5c7.toInt(), line = 0xff62696e.toInt(),
            accent = 0xffadcfff.toInt(), onAccent = 0xff0d315c.toInt(),
            pressed = 0xff546d95.toInt(), trail = 0xff84baff.toInt(),
            enter = 0xff4692f5.toInt(),
        )

        fun of(context: Context, theme: Theme): Colours {
            val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (theme == Theme.DARK || theme == Theme.SYSTEM && mode == Configuration.UI_MODE_NIGHT_YES)
                night else light
        }
    }
}

fun Context.dp(amount: Int) = (amount * resources.displayMetrics.density).roundToInt()
fun View.dp(amount: Int) = context.dp(amount)

fun View.buzz(feedback: Feedback) {
    if (feedback == Feedback.OFF) return
    performHapticFeedback(when (feedback) {
        Feedback.SOFT -> HapticFeedbackConstants.CLOCK_TICK
        Feedback.FIRM -> HapticFeedbackConstants.VIRTUAL_KEY
        else -> HapticFeedbackConstants.KEYBOARD_TAP
    })
}

/** All symbols use an original 24-unit stroke grid. */
fun Canvas.icon(glyph: Icon, pen: Paint, path: Path, x: Float, y: Float, size: Float, ink: Int, solid: Boolean = false) {
    save()
    translate(x - size / 2, y - size / 2)
    scale(size / 24, size / 24)
    val width = pen.strokeWidth
    val style = pen.style
    pen.color = ink
    pen.strokeWidth = 1.8f
    pen.strokeCap = Paint.Cap.ROUND
    pen.strokeJoin = Paint.Join.ROUND
    pen.style = Paint.Style.STROKE
    path.rewind()
    fun line(l: Int, t: Int, r: Int, b: Int) = drawLine(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), pen)
    fun round(l: Int, t: Int, r: Int, b: Int, radius: Float = 2f) =
        drawRoundRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), radius, radius, pen)
    when (glyph) {
        Icon.SHIFT, Icon.LOCK -> {
            path.moveTo(3f, 12f); path.lineTo(12f, 3f); path.lineTo(21f, 12f)
            path.lineTo(16f, 12f); path.lineTo(16f, 19f); path.lineTo(8f, 19f)
            path.lineTo(8f, 12f); path.close()
            if (glyph == Icon.LOCK) line(8, 22, 16, 22)
            if (solid) pen.style = Paint.Style.FILL_AND_STROKE
        }
        Icon.BIN -> {
            round(6, 6, 18, 21)
            line(4, 6, 20, 6)
            line(9, 3, 15, 3)
            line(10, 10, 10, 17)
            line(14, 10, 14, 17)
        }
        Icon.DELETE -> {
            path.moveTo(2f, 12f); path.lineTo(8f, 5f); path.lineTo(20f, 5f)
            path.quadTo(22f, 5f, 22f, 7f); path.lineTo(22f, 17f)
            path.quadTo(22f, 19f, 20f, 19f); path.lineTo(8f, 19f); path.close()
            line(11, 9, 17, 15); line(17, 9, 11, 15)
        }
        Icon.ENTER -> {
            line(22, 7, 22, 13); line(22, 13, 2, 13)
            line(2, 13, 7, 8); line(2, 13, 7, 18)
        }
        Icon.GO, Icon.NEXT -> {
            line(4, 12, 18, 12); line(12, 6, 18, 12); line(12, 18, 18, 12)
            if (glyph == Icon.NEXT) line(21, 6, 21, 18)
        }
        Icon.LEFT -> { line(20, 12, 4, 12); line(4, 12, 10, 6); line(4, 12, 10, 18) }
        Icon.DONE, Icon.CHECK -> { line(4, 12, 10, 18); line(10, 18, 21, 6) }
        Icon.ADD -> { line(4, 12, 20, 12); line(12, 4, 12, 20) }
        Icon.CLOSE -> { line(5, 5, 19, 19); line(19, 5, 5, 19) }
        Icon.STOP -> { pen.style = Paint.Style.FILL; round(5, 5, 19, 19) }
        Icon.SEARCH -> { drawCircle(10f, 10f, 6.5f, pen); line(15, 15, 21, 21) }
        Icon.CLOCK -> { drawCircle(12f, 12f, 9f, pen); line(12, 6, 12, 12); line(12, 12, 16, 15) }
        Icon.EMOJI -> {
            drawCircle(12f, 12f, 9f, pen)
            line(9, 9, 9, 10); line(15, 9, 15, 10)
            drawArc(7f, 8f, 17f, 17f, 28f, 124f, false, pen)
        }
        Icon.CLIP -> {
            round(5, 4, 19, 21); line(9, 11, 15, 11); line(9, 15, 13, 15)
            pen.style = Paint.Style.FILL_AND_STROKE; round(9, 2, 15, 6)
        }
        Icon.GEAR -> {
            drawCircle(12f, 12f, 7.7f, pen); drawCircle(12f, 12f, 3f, pen)
            repeat(8) { line(12, 2, 12, 4); rotate(45f, 12f, 12f) }
        }
        Icon.MIC -> {
            round(9, 2, 15, 14, 3f)
            drawArc(5f, 4f, 19f, 18f, 0f, 180f, false, pen)
            line(12, 18, 12, 22)
        }
    }
    if (!path.isEmpty) drawPath(path, pen)
    pen.style = style
    pen.strokeWidth = width
    restore()
}
