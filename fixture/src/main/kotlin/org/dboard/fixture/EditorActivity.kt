// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.app.Activity
import android.content.*
import android.graphics.Color
import android.os.*
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.*
import android.widget.*

/** An editor in the separate test APK. Does not access DBoard's application process. */
class EditorActivity : Activity() {
    lateinit var editor: EditText
        private set

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        val dp = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        container.setPadding(12 * dp, 5 * dp, 12 * dp, 8 * dp)
        container.setBackgroundColor(Color.WHITE)
        editor = EditText(this)
        val ime = getSystemService(InputMethodManager::class.java)!!
        val manager = getSystemService(ClipboardManager::class.java)!!
        fun mode(type: Int, flags: Int = EditorInfo.IME_ACTION_NONE) {
            editor.inputType = type
            editor.imeOptions = flags
            editor.text.clear()
            editor.requestFocus()
            ime.restartInput(editor)
            ime.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
        }
        fun sample(sensitive: Boolean) {
            val clip = ClipData.newPlainText("Test clip", "https://youtu.be/abc?si=tracking&t=45")
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", sensitive)
                putInt("org.dboard.fixture", 73)
            }
            manager.setPrimaryClip(clip)
        }
        fun bar(vararg items: Pair<String, () -> Unit>) {
            val row = LinearLayout(this)
            for ((label, action) in items) {
                val item = Button(this).apply {
                    tag = label
                    text = label
                    isAllCaps = false
                    textSize = 13f
                    setPadding(0, 0, 0, 0)
                    setOnClickListener { action() }
                }
                row.addView(item, LinearLayout.LayoutParams(0, 45 * dp, 1f))
            }
            container.addView(row)
        }
        val normal = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        bar("Copy" to { sample(false) }, "Sensitive" to { sample(true) },
            "Paste" to { editor.onTextContextMenuItem(android.R.id.paste); Unit },
            "Clear" to { editor.text.clear() })
        bar("Text" to { mode(normal) }, "Password" to {
            mode(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        }, "Private" to { mode(normal, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) },
            "Number" to { mode(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) })
        editor.hint = "Write a note"
        editor.inputType = normal
        editor.importantForAutofill = EditText.IMPORTANT_FOR_AUTOFILL_NO
        editor.gravity = Gravity.TOP or Gravity.START
        editor.textSize = 19f
        editor.background = null
        editor.isSaveEnabled = false
        container.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(container)
        editor.requestFocus()
    }
}
