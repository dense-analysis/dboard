// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Smooth the two edges independently, ending exactly under the finger. */
internal class TrailPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    fun draw(canvas: Canvas, trail: SwipeTrail, colours: Colours) {
        if (trail.size == 0) return
        val end = trail.size - 1
        val x = trail.x[end]
        val y = trail.y[end]
        paint.color = colours.trail
        paint.alpha = (44 * trail.opacity).toInt()
        outline(canvas, trail, 1.6f)
        canvas.drawCircle(x, y, trail.radius * 1.8f, paint)
        paint.alpha = (186 * trail.opacity).toInt()
        outline(canvas, trail, 1f)
        canvas.drawCircle(x, y, trail.radius * 1.16f, paint)
        paint.color = colours.onAccent
        paint.alpha = (215 * trail.opacity).toInt()
        canvas.drawCircle(x, y, trail.radius * .44f, paint)
    }

    private fun outline(canvas: Canvas, trail: SwipeTrail, width: Float) {
        if (trail.size < 2) return
        path.rewind()
        path.moveTo(trail.x[0], trail.y[0])
        edge(trail, 0, trail.size - 1, 1, width)
        edge(trail, trail.size - 1, 0, -1, -width)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun edge(trail: SwipeTrail, start: Int, end: Int, step: Int, width: Float) {
        var x = trail.x[start] + width * trail.dx[start]
        var y = trail.y[start] + width * trail.dy[start]
        if (step < 0) path.lineTo(x, y)
        var i = start
        while (i != end) {
            i += step
            val nextX = trail.x[i] + width * trail.dx[i]
            val nextY = trail.y[i] + width * trail.dy[i]
            path.quadTo(x, y, (x + nextX) * .5f, (y + nextY) * .5f)
            x = nextX
            y = nextY
        }
        path.lineTo(x, y)
    }
}
