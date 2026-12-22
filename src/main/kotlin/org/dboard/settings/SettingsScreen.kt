// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.settings

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.view.*
import android.widget.*
import org.dboard.R
import org.dboard.keyboard.*
import org.dboard.models.VerificationState

/** Native controls and shared spacing for preference pages. */
internal class SettingsScreen(
    val activity: Activity,
    val colours: Colours,
    title: String,
    back: (() -> Unit)?,
) {
    private val context = ContextThemeWrapper(activity, if (colours.dark) R.style.AppTheme else R.style.LightSettings)
    private val body = LinearLayout(context)
    val scroll = ScrollView(context)
    private var expanded: View? = null
    private var panel: View? = null
    private var arrow: View? = null

    init {
        val root = LinearLayout(context)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(colours.board)
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                    or WindowInsets.Type.ime())
                view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
                insets
            }
        }
        @Suppress("DEPRECATION")
        activity.window.run {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(colours.board))
            statusBarColor = colours.board
            navigationBarColor = colours.board
            navigationBarDividerColor = colours.board
            if (Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            decorView.systemUiVisibility = if (colours.dark) 0 else
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(16), dp(5))
        }
        if (back != null) header.addView(SymbolButton(context, Icon.LEFT, "Back", colours, click = back),
            context.dp(48), context.dp(48))
        header.addView(text(title, if (back == null) 30 else 23, colours.ink, medium = true).apply {
            setPadding(dp(if (back == null) 14 else 4), dp(6), 0, dp(6))
            isAccessibilityHeading = true
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        root.addView(header, -1, -2)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(context.dp(14), 0, context.dp(14), context.dp(24))
        body.isFocusableInTouchMode = true
        scroll.addView(body, -1, -2)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        activity.setContentView(root)
        body.requestFocus()
    }

    private fun text(value: String, size: Int, ink: Int, medium: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(ink)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun note(value: String): TextView {
        val item = text(value, 14, colours.muted).apply {
            setPadding(dp(8), dp(7), dp(8), dp(13))
        }
        body.addView(item)
        return item
    }

    fun section(value: String) {
        body.addView(text(value, 14, colours.accent, true).apply {
            setPadding(dp(8), dp(15), dp(8), dp(8))
            isAccessibilityHeading = true
        })
    }

    fun progressBar() = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(colours.accent)
        indeterminateTintList = progressTintList
        add(this)
    }

    fun add(view: View) {
        body.addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(5) })
    }

    fun modelIntro(icon: Int, name: String, summary: String) {
        body.addView(ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(colours.accent)
            background = context.round(colours.modifier, 36)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(context.dp(72), context.dp(72)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = context.dp(12)
        })
        add(text(name, 25, colours.ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
            isAccessibilityHeading = true
        })
        add(text(summary, 15, colours.muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), dp(16))
        })
    }

    fun details(vararg items: Pair<String, String>) {
        val card = group()
        val stack = context.resources.configuration.run { screenWidthDp < 345 || fontScale > 1.25f }
        items.forEachIndexed { index, (key, value) ->
            if (index > 0) card.addView(View(context).apply { setBackgroundColor(colours.line) },
                LinearLayout.LayoutParams(-1, context.dp(1)).apply {
                    marginStart = context.dp(16)
                    marginEnd = marginStart
                })
            val line = LinearLayout(context).apply {
                orientation = if (stack) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                gravity = Gravity.CENTER_VERTICAL
                isScreenReaderFocusable = true
            }
            line.addView(text(key, 14, colours.muted))
            val result = text(value, 14, colours.ink, true)
            if (stack) line.addView(result) else {
                result.gravity = Gravity.END
                result.setPadding(context.dp(12), 0, 0, 0)
                line.addView(result, LinearLayout.LayoutParams(0, -2, 1f))
            }
            card.addView(line, -1, -2)
        }
        add(card)
    }

    private fun group() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = context.round(colours.key, 18)
    }

    private fun action(label: String, fill: Int, ink: Int, click: () -> Unit) =
        context.textButton(label, colours, click).apply {
            isSingleLine = false
            ellipsize = null
            setTextColor(ink)
            background = context.ripple(colours, fill, 28)
            minimumHeight = dp(50)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

    fun primary(label: String, click: () -> Unit) {
        add(action(label, colours.accent, colours.onAccent, click))
    }

    fun secondary(label: String, click: () -> Unit) {
        add(action(label, 0, colours.accent, click))
    }

    fun button(label: String, detail: String = "", primary: Boolean = false, click: () -> Unit): View =
        row(label, detail, null, primary, click)

    fun verifyButton(state: VerificationState?, click: () -> Unit) {
        val detail = when (state) {
            null -> "Check all files against their saved hashes"
            VerificationState.CHECKING -> "Checking files…"
            VerificationState.VERIFIED -> "Verified"
            VerificationState.FAILED -> "Verification failed · Tap to retry"
        }
        val indicator = when (state) {
            null -> null
            VerificationState.CHECKING -> ProgressBar(context).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(colours.accent)
            }
            VerificationState.VERIFIED -> text("✓", 20, colours.accent, true)
            VerificationState.FAILED -> text("✕", 20, danger, true)
        }
        indicator?.apply {
            if (this is ProgressBar) layoutParams = LinearLayout.LayoutParams(context.dp(24), context.dp(24))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row("Verify installation", detail, indicator, false, click).apply {
            isEnabled = state != VerificationState.CHECKING
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    }

    private fun row(label: String, detail: String, trailing: View?, primary: Boolean, click: () -> Unit): View {
        val line = LinearLayout(context)
        line.apply {
            setPadding(dp(15), dp(12), dp(14), dp(12))
            minimumHeight = dp(54)
            gravity = Gravity.CENTER_VERTICAL
            background = context.ripple(colours, if (primary) colours.accent else colours.key, 15)
            setOnClickListener { click() }
            isFocusable = true
        }
        val labels = LinearLayout(context)
        labels.orientation = LinearLayout.VERTICAL
        val ink = if (primary) colours.onAccent else colours.ink
        labels.addView(text(label, 16, ink, medium = primary))
        if (detail.isNotBlank()) labels.addView(text(detail, 13, if (primary) ink else colours.muted).apply {
            setPadding(0, dp(3), dp(4), 0)
        })
        line.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) line.addView(trailing)
        else line.addView(text("›", 25, if (primary) ink else colours.muted))
        add(line)
        return line
    }

    fun toggle(label: String, checked: Boolean, detail: String = "", change: (Boolean) -> Unit) {
        val control = Switch(context).apply {
            isChecked = checked
            isClickable = false
            isFocusable = false
            contentDescription = label
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(colours.accent, colours.muted),
            )
            trackTintList = ColorStateList.valueOf(colours.modifier)
        }
        row(label, detail, control, false) { change(!control.isChecked) }
    }

    fun <T> choice(label: String, selected: T, options: List<T>, title: (T) -> String, change: (T) -> Unit) {
        val indicator = text("›", 25, colours.muted).apply {
            minimumWidth = dp(32)
            gravity = Gravity.CENTER
            rotation = 90f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        lateinit var anchor: View
        anchor = row(label, title(selected), indicator, false) {
            if (expanded === anchor) {
                collapse()
            } else {
                val choices = group()
                for (option in options) {
                    choices.addView(RadioButton(context).apply {
                        text = title(option)
                        isChecked = option == selected
                        textSize = 16f
                        setTextColor(if (isChecked) colours.accent else colours.ink)
                        buttonTintList = ColorStateList.valueOf(if (isChecked) colours.accent else colours.muted)
                        background = context.ripple(colours)
                        minimumHeight = dp(50)
                        setPadding(dp(8), dp(8), dp(12), dp(8))
                        setOnClickListener {
                            collapse()
                            if (option != selected) change(option)
                        }
                    }, -1, -2)
                }
                choices.setPadding(context.dp(10), 0, 0, 0)
                expand(anchor, choices)
                arrow = indicator
                indicator.rotation = -90f
            }
        }
    }

    private val danger get() = if (colours.dark) 0xffffb4ab.toInt() else 0xffad2922.toInt()

    fun confirmButton(
        label: String, detail: String = "", warning: String, actionLabel: String,
        enabled: Boolean = true, confirm: () -> Unit,
    ) {
        lateinit var anchor: View
        anchor = button(label, detail) {
            if (expanded === anchor) {
                collapse()
                return@button
            }
            val card = group()
            card.addView(text(warning, 15, colours.ink).apply {
                setPadding(dp(16), dp(16), dp(16), dp(10))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            val actions = LinearLayout(context).apply {
                setPadding(dp(8), dp(4), dp(8), dp(8))
                gravity = Gravity.CENTER_VERTICAL
            }
            actions.addView(action("Cancel", 0, colours.ink) { collapse() }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(action(actionLabel, danger, colours.board) {
                collapse()
                confirm()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(actions, -1, -2)
            expand(anchor, card)
        }
        anchor.isEnabled = enabled
        if (!enabled) anchor.alpha = 0.5f
    }

    private fun expand(anchor: View, content: View) {
        collapse()
        expanded = anchor
        panel = content
        body.addView(content, body.indexOfChild(anchor) + 1, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = context.dp(6)
        })
        scroll.post {
            if (panel === content && content.bottom > scroll.scrollY + scroll.height) {
                scroll.smoothScrollTo(0, minOf(anchor.top, content.bottom - scroll.height + context.dp(8)))
            }
        }
    }

    fun collapse(): Boolean {
        val current = panel ?: return false
        body.removeView(current)
        arrow?.rotation = 90f
        arrow = null
        expanded = null
        panel = null
        return true
    }
}
