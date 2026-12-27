// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.*
import android.widget.*
import org.dboard.R
import org.dboard.keyboard.*

@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
internal class VoicePanel(
    context: Context, colours: Colours, engine: String, cancel: () -> Unit, stop: () -> Unit,
) : LinearLayout(context) {
    private val title = TextView(context).apply {
        setTextColor(colours.ink)
        isSingleLine = true
        setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val status = TextView(context).apply {
        setTextColor(colours.muted)
        isSingleLine = true
        setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
        gravity = Gravity.CENTER
    }
    private val levels = FloatArray(35)
    private val wave = object : View(context) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            color = colours.accent
        }
        override fun onDraw(canvas: Canvas) {
            val step = minOf(dp(7).toFloat(), width.toFloat() / levels.size)
            pen.strokeWidth = step * .5f
            val mid = height * .5f
            val scale = minOf(mid * .85f, dp(32).toFloat())
            for (i in levels.indices) {
                val x = width * .5f + (i - levels.size / 2) * step
                val extent = 1f + levels[i] * scale
                pen.alpha = 65 + (190 * i / levels.lastIndex)
                canvas.drawLine(x, mid - extent, x, mid + extent, pen)
            }
        }
    }
    private val finish = SymbolButton(context, Icon.STOP, "Stop and insert", colours, true, 27, stop)
    private val model = TextView(context).apply {
        text = engine
        textSize = 13f
        setTextColor(colours.muted)
        gravity = Gravity.CENTER
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(colours.board)
        val header = LinearLayout(context)
        header.addView(SymbolButton(context, Icon.CLOSE, "Cancel dictation", colours, click = cancel), dp(48), -1)
        header.addView(title, LayoutParams(0, -1, 1f))
        header.addView(Space(context), dp(48), -1)
        addView(header, -1, dp(44))
        title.setText(R.string.starting_microphone)
        addView(wave, LayoutParams(-1, 0, 1f))
        addView(status, -1, dp(24))
        val size = if (resources.configuration.screenHeightDp < 430) 48 else 62
        addView(finish, LayoutParams(dp(size), dp(size)).apply { setMargins(0, dp(6), 0, dp(6)) })
        addView(model, -1, dp(28))
    }

    fun using(engine: String) { model.text = engine }

    fun listen() {
        if (finish.isEnabled) title.setText(R.string.listening)
    }

    fun working() {
        title.setText(R.string.transcribing)
        finish.isEnabled = false
        finish.alpha = .45f
        finish.scaleX = 1f
        finish.scaleY = 1f
    }

    fun meter(volume: Float) {
        if (!finish.isEnabled) return
        levels.copyInto(levels, 0, 1)
        levels[levels.lastIndex] = kotlin.math.sqrt(volume.coerceIn(0f, 1f))
        wave.invalidate()
    }

    fun mode(live: Boolean) {
        status.text = if (live) "Dictating into the field" else "Text will appear when you stop"
    }
}
