// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.dboard.R
import org.dboard.keyboard.*

/** The transcript belongs to the receiving editor. Keep controls in the
 * usual suggestion row so the keys and cursor stay where the user left them. */
@android.annotation.SuppressLint("ViewConstructor")
internal class VoiceStrip(
    context: Context, colours: Colours, engine: String, cancel: () -> Unit, stop: () -> Unit,
) : LinearLayout(context) {
    private val title = TextView(context).apply {
        setText(R.string.starting_microphone)
        setTextColor(colours.ink)
        maxLines = 1
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP)
        gravity = Gravity.CENTER_VERTICAL
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val model = TextView(context).apply {
        text = context.getString(R.string.loading_voice_model, engine)
        setTextColor(colours.muted)
        maxLines = 1
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val levels = FloatArray(17)
    private val wave = object : View(context) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            color = colours.accent
        }
        override fun onDraw(canvas: Canvas) {
            val step = minOf(dp(5).toFloat(), width.toFloat() / levels.size)
            pen.strokeWidth = step * .55f
            val mid = height * .5f
            for (i in levels.indices) {
                val x = width * .5f + (i - levels.size / 2) * step
                val extent = 1f + levels[i] * mid * .75f
                pen.alpha = 70 + (185 * i / levels.lastIndex)
                canvas.drawLine(x, mid - extent, x, mid + extent, pen)
            }
        }
    }
    private val finish = SymbolButton(context, Icon.STOP, context.getString(R.string.stop_dictation),
        colours, true, 20, stop)
    private var live = true
    private var listening = false

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        setBackgroundColor(colours.board)
        addView(SymbolButton(context, Icon.CLOSE, context.getString(R.string.cancel_dictation),
            colours, click = cancel), dp(44), -1)
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(title, LayoutParams(-1, 0, 1.15f))
            addView(model, LayoutParams(-1, 0, 1f))
        }
        addView(labels, LayoutParams(0, -1, 3f).apply { setMargins(dp(6), 0, 0, 0) })
        val waveWeight = if (resources.configuration.fontScale > 1.25f) .5f else 1f
        addView(wave, LayoutParams(0, -1, waveWeight).apply { setMargins(0, 0, dp(10), 0) })
        finish.background = InsetDrawable(finish.background, dp(2))
        addView(finish, dp(44), -1)
    }

    fun using(engine: String) { model.text = engine }

    fun listen() {
        listening = true
        mode(live)
    }

    fun mode(live: Boolean) {
        this.live = live
        if (listening && finish.isEnabled) {
            title.setText(if (live) R.string.listening else R.string.listening_on_stop)
        }
    }

    fun working() {
        title.setText(R.string.finishing_dictation)
        finish.isEnabled = false
        finish.alpha = .45f
        wave.visibility = INVISIBLE
    }

    fun meter(volume: Float) {
        if (!finish.isEnabled) return
        levels.copyInto(levels, 0, 1)
        levels[levels.lastIndex] = kotlin.math.sqrt(volume.coerceIn(0f, 1f))
        wave.invalidate()
    }
}
