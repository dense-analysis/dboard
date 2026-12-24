// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.dboard.language.Trace
import kotlin.math.*

/** One typing path plus an optional Shift finger. Older taps commit first. */
internal class Touch(private val grid: KeyGrid) {
    private enum class Mode { TAP, HOLD, REPEAT, GLIDE, MOVE, SELECT, ERASE, CONSUMED }
    private var trace: Trace? = null
    private var pathWidth = 0f
    private var pathTop = 0f
    private var pathRow = 0f
    private var mode = Mode.TAP
    private var id = -1
    private var initial: Tile? = null
    private var shift: Tile? = null
    private var shiftId = -1
    private var shiftAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = 0
    private var presses = 0
    private val unit get() = grid.width / 10f
    private val longPress get() = ViewConfiguration.getLongPressTimeout().toLong().coerceIn(350L, 1500L)
    private val hold = Runnable { hold() }
    private val repeat = object : Runnable {
        override fun run() {
            if (mode != Mode.REPEAT || id == -1) return
            initial?.let { press(it, SystemClock.uptimeMillis()) }
            grid.postDelayed(this, if (++presses < 12) 61 else 38)
        }
    }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trail = Path()
    private var endTime = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var ribbon: Ribbon? = null
    private var preview = ""

    fun geometry(width: Float, top: Float, row: Float) {
        if (width == pathWidth && top == pathTop && row == pathRow) return
        cancel()
        trace = Trace(width, top, row)
        pathWidth = width
        pathTop = top
        pathRow = row
    }

    fun event(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancel()
                begin(event, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (mode == Mode.TAP) {
                    // Shift stays down across any number of overlapping taps.
                    initial?.takeUnless { it === shift }?.let { press(it, event.eventTime) }
                    clearPath()
                    begin(event, event.actionIndex)
                }
            }
            MotionEvent.ACTION_MOVE -> handlePoints(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                when (event.getPointerId(event.actionIndex)) {
                    id -> {
                        handlePoints(event)
                        finish(event.eventTime)
                    }
                    shiftId -> releaseShift()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun begin(event: MotionEvent, index: Int) {
        downX = event.getX(index)
        downY = event.getY(index)
        val tile = grid.hit(downX, downY) ?: return
        if (tile === shift) return
        id = event.getPointerId(index)
        initial = tile
        mode = Mode.TAP
        tile.isPressed = true
        grid.buzz(grid.options.feedback)
        if (tile.key.action == Action.SHIFT) {
            shift = tile
            shiftId = id
            shiftAt = event.eventTime
            grid.actions.holdShift(true)
        }
        if (canSwipe(tile)) {
            trace?.add(downX, downY, event.eventTime)
            trail.moveTo(downX, downY)
            lastX = downX
            lastY = downY
        }
        grid.postDelayed(hold, if (tile.key.action == Action.DELETE) 385L else longPress)
    }

    private fun canSwipe(tile: Tile) = tile.key.letter && grid.options.swipe && grid.policy.recognition

    private fun hold() {
        val tile = initial ?: return
        if (mode != Mode.TAP) return
        val key = tile.key
        when {
            // Give feedback now, but only lock on release if no other key joins.
            key.action == Action.SHIFT -> Unit
            key.action == Action.DELETE -> {
                mode = Mode.REPEAT
                repeat.run()
            }
            key.opensEmoji -> {
                mode = Mode.CONSUMED
                tile.isPressed = false
                grid.actions.emoji()
            }
            key.action == Action.SPACE && grid.policy.canMove -> {
                mode = Mode.SELECT
                preview = "Select text"
            }
            key.alternatives.isNotEmpty() -> {
                mode = Mode.HOLD
                ribbon = Ribbon(tile, grid, downX)
            }
            else -> return
        }
        grid.buzz(grid.options.feedback)
        grid.invalidate()
    }

    private fun handlePoints(ev: MotionEvent) {
        val index = ev.findPointerIndex(id)
        if (index < 0) return
        for (sample in 0 until ev.historySize) {
            move(ev.getHistoricalX(index, sample), ev.getHistoricalY(index, sample), ev.getHistoricalEventTime(sample))
        }
        move(ev.getX(index), ev.getY(index), ev.eventTime)
    }

    private fun move(x: Float, y: Float, time: Long) {
        val tile = initial ?: return
        val dx = x - downX
        when {
            mode == Mode.HOLD -> {
                ribbon?.move(x, y)
                grid.invalidate()
            }
            mode == Mode.CONSUMED || mode == Mode.REPEAT -> return
            tile.key.action == Action.SPACE && grid.policy.canMove -> moveCursor(dx)
            tile.key.action == Action.DELETE && grid.policy.canMove -> erase(dx)
            canSwipe(tile) -> {
                trace?.add(x, y, time)
                if (x == lastX && y == lastY) return
                trail.quadTo(lastX, lastY, (lastX + x) / 2, (lastY + y) / 2)
                lastX = x
                lastY = y
                if (trace?.swipe == true) {
                    mode = Mode.GLIDE
                    tile.isPressed = false
                    grid.removeCallbacks(hold)
                    grid.invalidate()
                }
            }
            abs(dx) > unit * 1.45f || abs(y - downY) > grid.rowHeight -> {
                mode = Mode.CONSUMED
                tile.isPressed = false
                if (tile === shift) releaseShift()
                grid.removeCallbacks(hold)
            }
        }
    }

    private fun moveCursor(dx: Float) {
        val step = max(grid.dp(9).toFloat(), unit * .30f)
        if (mode == Mode.TAP && abs(dx) < step) return
        grid.removeCallbacks(hold)
        val steps = (dx / step).toInt()
        if (mode == Mode.TAP) mode = Mode.MOVE
        if (steps != moved) {
            grid.actions.move(steps - moved, mode == Mode.SELECT)
            moved = steps
        }
    }

    private fun erase(dx: Float) {
        if (mode != Mode.ERASE && dx > -unit * .6f) return
        grid.removeCallbacks(hold)
        mode = Mode.ERASE
        val count = (-dx / (unit * .85f)).roundToInt().coerceIn(0, 24)
        if (count != moved) {
            moved = count
            preview = when (count) {
                0 -> "Cancel"
                1 -> "Delete 1 word"
                else -> "Delete $count words"
            }
            grid.invalidate()
        }
    }

    private fun press(tile: Tile, time: Long) {
        val x = (downX - tile.left) / tile.width - .5f
        val y = (downY - tile.top) / tile.height - .5f
        grid.actions.key(tile.key, x.coerceIn(-.6f, .6f), y.coerceIn(-.6f, .6f), time)
    }

    private fun finish(time: Long) {
        val tile = initial ?: return
        when (mode) {
            Mode.TAP -> if (tile === shift && time - shiftAt >= longPress) grid.actions.caps() else press(tile, time)
            Mode.GLIDE -> {
                trail.lineTo(lastX, lastY)
                endTime = SystemClock.uptimeMillis()
                val result = trace?.finish()
                if (result == null) press(tile, time) else grid.actions.gesture(result)
            }
            Mode.HOLD -> ribbon?.selected()?.let { grid.actions.alternate(it) }
            Mode.ERASE -> if (moved > 0) grid.actions.delete(moved)
            else -> Unit
        }
        if (tile === shift) releaseShift()
        clear()
    }

    private fun releaseShift() {
        shiftId = -1
        shift?.isPressed = false
        // If Shift lifts first, the letter already under the other finger
        // keeps its case until it commits or is cancelled.
        if (initial != null && initial !== shift) return
        shift = null
        grid.actions.holdShift(false)
    }

    private fun clear() {
        grid.removeCallbacks(hold)
        grid.removeCallbacks(repeat)
        if (initial !== shift) initial?.isPressed = false
        initial = null
        if (shift != null && shiftId == -1) releaseShift()
        id = -1
        presses = 0
        mode = Mode.TAP
        moved = 0
        preview = ""
        ribbon = null
        trace?.clear()
        grid.invalidate()
    }

    private fun clearPath() {
        endTime = 0
        trail.rewind()
        clear()
    }

    fun cancel() {
        shiftId = -1
        clearPath()
    }

    fun draw(canvas: Canvas) {
        val colours = grid.colours
        if (!grid.policy.sensitive && (mode == Mode.GLIDE || endTime != 0L)) {
            val age = if (endTime == 0L) 0 else SystemClock.uptimeMillis() - endTime
            pen.style = Paint.Style.STROKE
            pen.color = colours.trail
            pen.strokeWidth = grid.dp(7).toFloat()
            pen.alpha = ((1f - age / 160f) * 168).toInt().coerceIn(0, 168)
            canvas.drawPath(trail, pen)
            pen.style = Paint.Style.FILL
            canvas.drawCircle(lastX, lastY, grid.dp(6).toFloat(), pen)
            if (endTime != 0L && age < 160) grid.postInvalidateOnAnimation()
            else if (age >= 160) endTime = 0
        }
        ribbon?.draw(canvas, pen)
        if (preview.isNotEmpty()) {
            val x = grid.width * .5f
            val y = grid.height * .5f
            pen.color = colours.accent
            canvas.drawRoundRect(x - grid.dp(78), y - grid.dp(20), x + grid.dp(78), y + grid.dp(20),
                grid.dp(20).toFloat(), grid.dp(20).toFloat(), pen)
            pen.color = colours.onAccent
            pen.textSize = grid.dp(15).toFloat()
            canvas.drawText(preview, x, y - (pen.descent() + pen.ascent()) / 2, pen)
        }
    }
}
