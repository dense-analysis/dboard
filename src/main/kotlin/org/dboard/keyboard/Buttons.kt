// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.TextView

fun Context.round(fill: Int, radius: Int) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
}

fun Context.ripple(colours: Colours, fill: Int = 0, radius: Int = 14): RippleDrawable {
    return RippleDrawable(ColorStateList.valueOf(colours.pressed), round(fill, radius), round(-1, radius))
}

@android.annotation.SuppressLint("ViewConstructor") // Constructed in code with required event handlers.
class SymbolButton(
    context: Context, private val icon: Icon, label: String, private val colours: Colours,
    filled: Boolean = false, private val size: Int = 22, click: () -> Unit,
) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val ink = if (filled) colours.onAccent else colours.ink

    init {
        contentDescription = label
        isFocusable = true
        background = context.ripple(colours, if (filled) colours.accent else 0, 80)
        setOnClickListener { click() }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.icon(icon, pen, path, width / 2f, height / 2f, dp(size).toFloat(), ink)
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
}

fun Context.textButton(label: String, colours: Colours, click: () -> Unit): TextView =
    object : TextView(this) {
        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    }.apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(colours.ink)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        background = ripple(colours)
        isFocusable = true
        setOnClickListener { click() }
    }
