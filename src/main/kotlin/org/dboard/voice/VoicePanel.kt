// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import android.content.Context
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
    private val draft = TextView(context).apply {
        setTextColor(colours.ink)
        textSize = 18f
        gravity = Gravity.CENTER
        setPadding(dp(15), dp(6), dp(15), dp(6))
    }
    private val scroll = ScrollView(context).apply { addView(draft, -1, -2) }
    private val finish = SymbolButton(context, Icon.STOP, "Stop and insert", colours, true, 27, stop)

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
        addView(scroll, LayoutParams(-1, 0, 1f))
        val size = if (resources.configuration.screenHeightDp < 430) 48 else 62
        addView(finish, LayoutParams(dp(size), dp(size)).apply { setMargins(0, dp(6), 0, dp(6)) })
        addView(TextView(context).apply {
            text = engine
            textSize = 13f
            setTextColor(colours.muted)
            gravity = Gravity.CENTER
        }, -1, dp(28))
    }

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
        val scale = 1f + volume.coerceIn(0f, 1f) * .24f
        finish.animate().scaleX(scale).scaleY(scale).setDuration(75).start()
    }

    fun update(text: String) {
        draft.text = text
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
