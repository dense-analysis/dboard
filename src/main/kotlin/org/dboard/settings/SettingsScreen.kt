// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.view.*
import android.widget.*
import org.dboard.keyboard.*

/** Native controls and shared spacing for preference pages. */
internal class SettingsScreen(
    val activity: Activity,
    val colours: Colours,
    title: String,
    back: (() -> Unit)?,
) {
    private val context = ContextThemeWrapper(activity, if (colours.dark)
        android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
    private val body = LinearLayout(context)
    val scroll = ScrollView(context)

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

    fun button(label: String, detail: String = "", primary: Boolean = false, click: () -> Unit): View =
        row(label, detail, null, primary, click)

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
        val names = options.map(title).toTypedArray()
        button(label, title(selected)) {
            AlertDialog.Builder(context).setTitle(label)
                .setSingleChoiceItems(names, options.indexOf(selected)) { dialog, index ->
                    dialog.dismiss()
                    change(options[index])
                }
                .setNegativeButton("Cancel", null).show()
        }
    }

    fun confirm(title: String, detail: String, action: String, confirm: () -> Unit) {
        AlertDialog.Builder(context).setTitle(title).setMessage(detail)
            .setPositiveButton(action) { _, _ -> confirm() }
            .setNegativeButton("Cancel", null).show()
    }
}
