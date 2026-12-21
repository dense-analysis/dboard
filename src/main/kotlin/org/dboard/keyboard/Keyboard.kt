// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.*
import android.widget.*
import org.dboard.editor.Field
import org.dboard.editor.Typing
import org.dboard.settings.Options

interface BoardActions : KeyActions {
    fun choose(word: String)
    fun dictionary(word: String)
    fun microphone()
    fun clipboard()
}

/** The grid always determines the height, even under the three transient panels. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class Keyboard(context: Context, private val events: BoardActions) : FrameLayout(context) {
    val keys = KeyGrid(context, events)
    private val strip = LinearLayout(context)
    private val centre = FrameLayout(context)
    private val suggestions = LinearLayout(context)
    private val labels = mutableListOf<TextView>()
    private var panel: View? = null
    private var notice: TextView? = null
    private val dismiss = Runnable { clearNotice() }
    val colours get() = keys.colours
    val showingPanel get() = panel != null

    init {
        clipChildren = false
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(strip, -1, dp(44))
            addView(keys, -1, -2)
        }
        addView(body, -1, -2)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val body = getChildAt(0)
        body.measure(widthMeasureSpec, heightMeasureSpec)
        val w = body.measuredWidth
        val h = body.measuredHeight
        panel?.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    fun configure(policy: Field, options: Options) {
        closePanel()
        clearNotice()
        keys.configure(policy, options, Colours.of(context, options.theme))
        setBackgroundColor(colours.board)
        strip.removeAllViews()
        suggestions.removeAllViews()
        labels.clear()
        centre.removeAllViews()
        strip.setPadding(dp(4), 0, dp(4), 0)
        strip.gravity = Gravity.CENTER_VERTICAL
        val left = if (policy.clipboard) SymbolButton(context, Icon.CLIP, "Clipboard", colours,
            click = events::clipboard) else SymbolButton(context, Icon.GEAR, "Settings", colours, click = events::settings)
        left.setOnLongClickListener { events.settings(); true }
        strip.addView(left, dp(44), dp(44))
        repeat(3) { i ->
            val label = context.textButton("", colours) {
                val text = labels[i].text.toString()
                if (text.isNotEmpty()) events.choose(text)
            }
            label.setOnLongClickListener {
                val text = label.text.toString()
                if (text.isNotEmpty() && policy.personal) events.dictionary(text)
                true
            }
            label.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP)
            label.setPadding(dp(3), 0, dp(3), 0)
            label.typeface = if (i == 1) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
            labels += label
            if (i > 0) suggestions.addView(View(context).apply { setBackgroundColor(colours.line) }, dp(1), dp(20))
            suggestions.addView(label, LinearLayout.LayoutParams(0, -1, if (i == 1) 1.14f else 1f))
        }
        suggestions.gravity = Gravity.CENTER_VERTICAL
        centre.addView(suggestions, -1, -1)
        strip.addView(centre, LinearLayout.LayoutParams(0, -1, 1f))
        val right = if (policy.voice) SymbolButton(context, Icon.MIC, "Dictate", colours, click = events::microphone)
            else if (policy.clipboard) SymbolButton(context, Icon.GEAR, "Settings", colours, click = events::settings)
            else Space(context)
        strip.addView(right, dp(44), dp(44))
    }

    fun render(session: Typing) {
        keys.case(session.upper, session.locked)
        val words = session.choices
        suggestions.visibility = if (words.isEmpty()) INVISIBLE else VISIBLE
        labels.forEachIndexed { i, label ->
            val word = if (words.size == 1 && i == 1) words.first()
                else if (words.size == 1) "" else words.getOrNull(i).orEmpty()
            if (label.text != word) label.text = word
            label.isEnabled = word.isNotEmpty()
        }
    }

    fun message(text: String, action: (() -> Unit)? = null) {
        clearNotice()
        val item = context.textButton(text, colours) {
            clearNotice()
            action?.invoke()
        }
        item.setBackgroundColor(colours.board)
        item.setTextColor(colours.accent)
        item.setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, TypedValue.COMPLEX_UNIT_SP)
        centre.addView(item, -1, -1)
        notice = item
        postDelayed(dismiss, if (action == null) 2600 else 5400)
    }

    fun clearNotice() {
        removeCallbacks(dismiss)
        notice?.let { centre.removeView(it) }
        notice = null
    }

    fun endSession() {
        keys.cancelTouch()
        closePanel()
        clearNotice()
        labels.forEach { it.text = "" }
        suggestions.visibility = INVISIBLE
    }

    fun show(view: View) {
        closePanel()
        keys.cancelTouch()
        panel = view
        getChildAt(0).visibility = INVISIBLE
        addView(view, -1, -1)
    }

    fun closePanel() {
        panel?.let { removeView(it) }
        getChildAt(0).visibility = VISIBLE
        panel = null
    }
}
