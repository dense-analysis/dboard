// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.min

/** Keep the default variant over the pressed key, even at the right edge. */
internal class Ribbon(tile: Tile, private val grid: KeyGrid, downX: Float) {
    private val labels: List<String>
    private val columns: Int
    private val width: Float
    private val h: Float
    private val start: Float
    private var index: Int

    init {
        val variants = tile.variants()
        val margin = grid.dp(4).toFloat()
        if (tile.key.twoRows) {
            labels = variants
            columns = labels.size / 2
            index = tile.key.defaultIndex
            // Anchor the default at the finger, even on wide keys or near an edge.
            val offset = index % columns + .5f
            width = minOf(grid.dp(32).toFloat(), (downX - margin) / offset,
                (grid.width - margin - downX) / (columns - offset))
            start = downX - offset * width
            // The currency menu can extend into the toolbar above the first row.
            h = min(grid.dp(36).toFloat(), (grid.top + tile.top) / 2f)
        } else {
            columns = variants.size
            width = min(grid.dp(38).toFloat(), (grid.width - 2 * margin) / columns)
            h = grid.dp(42).toFloat()
            val centre = (tile.left + tile.right) / 2f
            val lastStart = (grid.width - columns * width - margin).coerceAtLeast(margin)
            start = (centre - width * .5f).coerceIn(margin, lastStart)
            index = ((centre - start) / width).toInt().coerceIn(variants.indices)
            labels = variants.indices.map { variants[(it - index + columns) % columns] }
        }
    }

    private val rows = labels.size / columns
    private val end = start + columns * width
    private val bottom = tile.top.toFloat()
    private val top = bottom - rows * h
    private val limit = tile.bottom + h * .4f

    fun move(x: Float, y: Float) {
        if (x < start - width || x > end + width || y > limit || y < top - h) {
            index = -1
            return
        }
        val row = ((y - top) / h).toInt().coerceIn(0, rows - 1)
        val col = ((x - start) / width).toInt().coerceIn(0, columns - 1)
        index = row * columns + col
    }

    fun selected() = labels.getOrNull(index)

    fun draw(canvas: Canvas, pen: Paint) {
        val radius = grid.dp(8).toFloat()
        val colours = grid.colours
        pen.color = colours.modifier
        canvas.drawRoundRect(start, top, end, bottom, radius, radius, pen)
        pen.textSize = grid.dp(20).toFloat()
        val baseline = (h - pen.ascent() - pen.descent()) / 2
        for ((i, label) in labels.withIndex()) {
            val x = start + (i % columns) * width
            val y = top + (i / columns) * h
            if (i == index) {
                pen.color = colours.accent
                canvas.drawRoundRect(x, y, x + width, y + h, radius, radius, pen)
            }
            pen.color = if (i == index) colours.onAccent else colours.ink
            canvas.drawText(label, x + width * .5f, y + baseline, pen)
        }
    }
}
