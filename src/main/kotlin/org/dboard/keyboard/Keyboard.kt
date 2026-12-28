// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.*
import org.dboard.R
import org.dboard.editor.Field
import org.dboard.editor.Typing
import org.dboard.settings.Options

interface BoardActions : KeyActions {
    fun settings()
    fun choose(word: String)
    fun removeSuggestion(word: String)
    fun microphone()
    fun clipboard()
}

/** The grid determines the height, including while the voice controls replace suggestions. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class Keyboard(context: Context, private val events: BoardActions) : FrameLayout(context) {
    val keys = KeyGrid(context, events)
    private val toolbar = FrameLayout(context)
    private val strip = LinearLayout(context)
    private val centre = FrameLayout(context)
    private val suggestions = LinearLayout(context)
    private val labels = mutableListOf<TextView>()
    private val main = Handler(Looper.getMainLooper())
    private val updates = SuggestionUpdates(
        { task, delay -> main.postDelayed(task, delay) }, main::removeCallbacks, ::renderSuggestions,
    )
    private var displayedSession: Typing? = null
    private var drag: SuggestionDrag? = null
    private var singleTouch = false
    private var panel: View? = null
    private var notice: View? = null
    private var preview: View? = null
    private val dismiss = Runnable { clearNotice() }
    val colours get() = keys.colours
    val showingPanel get() = panel != null

    init {
        clipChildren = false
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            toolbar.addView(strip, -1, -1)
            addView(toolbar, -1, dp(44))
            addView(keys, -1, -2)
        }
        addView(body, -1, -2)
    }

    // Android 15 can draw the IME behind the navigation bar. Measure the
    // gap outside this bottom-aligned view after the IME parent lays it out.
    private val origin = IntArray(2)
    private val navigation = ViewTreeObserver.OnGlobalLayoutListener {
        if (Build.VERSION.SDK_INT >= 35 && isLaidOut) {
            val bar = rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())
                ?: return@OnGlobalLayoutListener
            getLocationInWindow(origin)
            fitNavigation(bar.bottom, rootView.height - origin[1] - height)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= 35) viewTreeObserver.addOnGlobalLayoutListener(navigation)
    }

    internal fun fitNavigation(bottom: Int, below: Int) {
        val space = (bottom - below.coerceAtLeast(0)).coerceAtLeast(0)
        if (paddingBottom != space) setPadding(0, 0, 0, space)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val body = getChildAt(0)
        val room = (MeasureSpec.getSize(heightMeasureSpec) - paddingBottom).coerceAtLeast(0)
        body.measure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(room, MeasureSpec.getMode(heightMeasureSpec)))
        val w = body.measuredWidth
        val h = body.measuredHeight
        panel?.takeIf { it.parent === this }?.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, resolveSize(h + paddingBottom, heightMeasureSpec))
    }

    fun configure(policy: Field, options: Options) {
        clearSuggestions()
        closePanel()
        clearNotice()
        clearPreview()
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
            lateinit var label: TextView
            label = context.textButton("", colours) {
                if (label.isEnabled) events.choose(label.text.toString())
            }
            label.isEnabled = false
            if (policy.personal) enableRemoval(label)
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
        val right = if (policy.recognition) SymbolButton(context, Icon.MIC, "Dictate", colours, click = events::microphone)
            else if (policy.clipboard) SymbolButton(context, Icon.GEAR, "Settings", colours, click = events::settings)
            else Space(context)
        strip.addView(right, dp(44), dp(44))
    }

    private fun enableRemoval(label: TextView) {
        label.setOnLongClickListener {
            if (!singleTouch || !label.isPressed || !label.isEnabled || drag != null) {
                return@setOnLongClickListener false
            }
            label.isPressed = false
            drag = SuggestionDrag(this, label)
            true
        }
        label.accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.removeAction(AccessibilityAction.ACTION_LONG_CLICK)
                if (label.isEnabled) info.addAction(AccessibilityAction(R.id.remove_suggestion,
                    context.getString(R.string.word_remove, label.text)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action != R.id.remove_suggestion) return super.performAccessibilityAction(host, action, args)
                if (!label.isEnabled || !label.isShown || label !in labels) return false
                events.removeSuggestion(label.text.toString())
                return true
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // The original button owns the gesture even above the keyboard.
        // Its consumed long click suppresses the normal tap on release.
        if (event.actionMasked != MotionEvent.ACTION_MOVE) {
            singleTouch = event.actionMasked == MotionEvent.ACTION_DOWN
        }
        val held = drag
        if (held != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> held.move(event.x, event.y)
                MotionEvent.ACTION_UP -> {
                    val drop = held.move(event.x, event.y)
                    cancelDrag()
                    if (drop && held.label.isEnabled && held.label.text == held.word) {
                        events.removeSuggestion(held.word)
                    }
                }
                else -> cancelDrag()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    fun cancelDrag(): Boolean {
        val held = drag ?: return false
        drag = null
        held.dismiss()
        return true
    }

    fun render(session: Typing) {
        keys.case(session.upper, session.locked)
        if (displayedSession !== session) {
            updates.clear()
            displayedSession = session
        }
        if (!session.hasWordInput || session.doc.selection) {
            updates.clear()
            return
        }
        val words = if (session.choices.isEmpty()) emptyList() else List(3, session::suggestionAt)
        val immediate = session.showingSwipeAlternatives || updates.visible.any(session::blocked)
        updates.offer(words, immediate)
    }

    private fun renderSuggestions(visible: List<String>, latest: List<String>) {
        labels.forEachIndexed { i, label ->
            val word = visible.getOrNull(i).orEmpty()
            val enabled = word.isNotEmpty() && latest.getOrNull(i) == word
            if (label.isEnabled && (!enabled || label.text != word)) {
                // A held finger or a posted click must never select the replacement.
                if (drag?.label === label) cancelDrag()
                label.cancelLongPress()
                label.cancelPendingInputEvents()
                label.isPressed = false
            }
            if (label.text != word) label.text = word
            label.isEnabled = enabled
        }
        updateStrip()
    }

    private fun clearSuggestions() {
        singleTouch = false
        cancelDrag()
        displayedSession = null
        updates.clear()
        suggestions.visibility = INVISIBLE
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= 35) viewTreeObserver.removeOnGlobalLayoutListener(navigation)
        clearSuggestions()
        super.onDetachedFromWindow()
    }

    private fun updateStrip() {
        suggestions.visibility = if (notice == null && preview == null && labels.any { it.text.isNotEmpty() })
            VISIBLE else INVISIBLE
        if (suggestions.visibility != VISIBLE) cancelDrag()
        preview?.visibility = if (notice == null) VISIBLE else INVISIBLE
    }

    private fun clearPreview() {
        preview?.let { centre.removeView(it) }
        preview = null
        updateStrip()
    }

    fun imagePreview(bitmap: Bitmap?, dismiss: () -> Unit, paste: () -> Unit) {
        clearPreview()
        if (bitmap == null) return
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = context.round(colours.modifier, 22)
        }
        val pasteButton = object : LinearLayout(context) {
            override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
        }.apply {
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = context.getString(R.string.paste_image)
            isFocusable = true
            setPadding(dp(5), 0, dp(4), 0)
            background = context.ripple(colours, radius = 22)
            setOnClickListener { paste() }
        }
        pasteButton.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = context.round(colours.key, 13)
            clipToOutline = true
            setImageBitmap(bitmap)
        }, dp(40), dp(30))
        pasteButton.addView(TextView(context).apply {
            setText(R.string.paste_image)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            setTextColor(colours.ink)
            setPadding(dp(9), 0, dp(2), 0)
            isSingleLine = true
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -1, 1f))
        row.addView(pasteButton, LinearLayout.LayoutParams(0, -1, 1f))
        row.addView(SymbolButton(context, Icon.CLOSE, context.getString(R.string.dismiss_image), colours,
            size = 17, click = dismiss), dp(40), -1)
        preview = row
        updateStrip()
        centre.addView(row, 1, LayoutParams(dp(176), dp(40), Gravity.CENTER))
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
        updateStrip()
        postDelayed(dismiss, if (action == null) 2600 else 5400)
    }

    fun clearNotice() {
        val item = notice ?: return
        removeCallbacks(dismiss)
        centre.removeView(item)
        notice = null
        updateStrip()
    }

    fun endSession() {
        keys.cancelTouch()
        clearSuggestions()
        closePanel()
        clearNotice()
        clearPreview()
    }

    fun show(view: View, inStrip: Boolean = false) {
        cancelDrag()
        clearNotice()
        closePanel()
        keys.cancelTouch()
        panel = view
        if (inStrip) {
            strip.visibility = INVISIBLE
            toolbar.addView(view, -1, -1)
        } else {
            getChildAt(0).visibility = INVISIBLE
            addView(view, -1, -1)
        }
    }

    fun backInEmoji() = (panel as? EmojiPanel)?.goBack() == true

    fun closePanel() {
        panel?.let { (it.parent as? ViewGroup)?.removeView(it) }
        strip.visibility = VISIBLE
        getChildAt(0).visibility = VISIBLE
        panel = null
    }
}
