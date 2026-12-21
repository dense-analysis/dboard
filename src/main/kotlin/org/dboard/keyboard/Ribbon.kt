// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.min

/** Keep the default variant over the pressed key, even at the right edge. */
internal class Ribbon(tile: Tile, private val grid: KeyGrid) {
    private val variants = tile.variants()
    private val width = min(grid.dp(38).toFloat(), (grid.width - grid.dp(8)).toFloat() / variants.size)
    private val h = grid.dp(42).toFloat()
    private val centre = (tile.left + tile.right) / 2f
    private val start = (centre - width * .5f).coerceIn(grid.dp(4).toFloat(), grid.width - variants.size * width - grid.dp(3))
    private val end = start + variants.size * width
    private val anchor = ((centre - start) / width).toInt().coerceIn(variants.indices)
    private val bottom = tile.top.toFloat().coerceAtLeast(0f)
    private val limit = tile.bottom + h * .4f
    private val labels = variants.indices.map { variants[(it - anchor + variants.size) % variants.size] }
    private var index = anchor

    fun move(x: Float, y: Float) {
        index = if (x < start - width || x > end + width || y > limit || y < bottom - 2 * h) -1
            else ((x - start) / width).toInt().coerceIn(labels.indices)
    }

    fun selected() = labels.getOrNull(index)

    fun draw(canvas: Canvas, pen: Paint) {
        val radius = grid.dp(8).toFloat()
        val top = bottom - h
        val colours = grid.colours
        pen.color = colours.modifier
        canvas.drawRoundRect(start, top, end, bottom, radius, radius, pen)
        pen.textSize = grid.dp(20).toFloat()
        for ((i, label) in labels.withIndex()) {
            val x = start + i * width
            if (i == index) {
                pen.color = colours.accent
                canvas.drawRoundRect(x, top, x + width, bottom, radius, radius, pen)
            }
            pen.color = if (i == index) colours.onAccent else colours.ink
            canvas.drawText(label, x + width * .5f, bottom - (h + pen.ascent() + pen.descent()) / 2, pen)
        }
    }
}
