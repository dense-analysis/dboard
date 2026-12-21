// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.clipboard

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.*
import org.dboard.R
import org.dboard.keyboard.*

@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class ClipboardPanel(
    context: Context,
    private val colours: Colours,
    private val enabled: Boolean,
    back: () -> Unit,
    settings: () -> Unit,
    clear: () -> Unit,
    private val paste: (String) -> Unit,
) : LinearLayout(context) {
    private val list = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        setBackgroundColor(colours.board)
        val top = LinearLayout(context)
        top.addView(SymbolButton(context, Icon.LEFT, "Back to keys", colours, click = back), dp(46), -1)
        top.addView(TextView(context).apply {
            setText(R.string.clipboard)
            isSingleLine = true
            setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
            textSize = 17f
            setTextColor(colours.ink)
            gravity = Gravity.CENTER_VERTICAL
        }, LayoutParams(0, -1, 1f))
        if (enabled) top.addView(context.textButton(context.getString(R.string.clear_history), colours, clear).apply {
            setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_DIP)
        }, dp(118), -1)
        top.addView(SymbolButton(context, Icon.GEAR, "Clipboard settings", colours, click = settings), dp(46), -1)
        addView(top, -1, dp(46))
        addView(ScrollView(context).apply { addView(list) }, LayoutParams(-1, 0, 1f))
    }

    fun show(entries: List<String>) {
        list.removeAllViews()
        if (entries.isEmpty() || !enabled) {
            list.addView(TextView(context).apply {
                setText(if (enabled) R.string.history_empty else R.string.history_off)
                setTextColor(colours.muted)
                setPadding(dp(15), dp(8), dp(15), dp(12))
            })
        }
        entries.forEach { entry ->
            val card = context.textButton(entry.take(250), colours) { paste(entry) }
            card.isSingleLine = false
            card.maxLines = 2
            card.ellipsize = TextUtils.TruncateAt.END
            card.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            card.setPadding(dp(14), dp(8), dp(14), dp(8))
            card.background = context.ripple(colours, colours.key)
            card.minHeight = dp(58)
            list.addView(card, LayoutParams(-1, -2).apply { setMargins(dp(8), 0, dp(8), dp(6)) })
        }
    }
}
