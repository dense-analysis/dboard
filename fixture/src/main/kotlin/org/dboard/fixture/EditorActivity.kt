// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.app.Activity
import android.content.*
import android.graphics.Color
import android.graphics.BitmapFactory
import android.os.*
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.*
import android.widget.*

/** An editor in the separate test APK. Does not access DBoard's application process. */
class EditorActivity : Activity() {
    lateinit var editor: EditText
        private set
    var receivedImages = 0
        private set

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        val dp = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        container.setPadding(12 * dp, 5 * dp, 12 * dp, 8 * dp)
        container.setBackgroundColor(Color.WHITE)
        var images = intent.getBooleanExtra("images", false)
        val voice = intent.getStringExtra("voice")
        var ignoreFirstCommit = voice == "reject"
        editor = object : EditText(this) {
            override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
                val target = super.onCreateInputConnection(info) ?: return null
                if (voice != null) info.fieldName = intent.getStringExtra("voiceField")
                // Keep a real editable connection while asking the IME for
                // raw key events, as terminal-style applications do.
                if (voice == "raw") info.inputType = InputType.TYPE_NULL
                if (voice == "ignore") return object : InputConnectionWrapper(target, false) {
                    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = true
                }
                if (voice == "reject") return object : InputConnectionWrapper(target, false) {
                    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                        if (!ignoreFirstCommit) return super.commitText(text, newCursorPosition)
                        ignoreFirstCommit = false
                        return true
                    }
                }
                if (!images) return target
                info.contentMimeTypes = arrayOf("image/*")
                return object : InputConnectionWrapper(target, false) {
                    override fun commitContent(content: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                        if (content.contentUri != Picture.uri || !content.description.hasMimeType("image/png") ||
                            flags != InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION) return false
                        content.requestPermission()
                        try {
                            val image = contentResolver.openInputStream(content.contentUri)?.use {
                                BitmapFactory.decodeStream(it)
                            } ?: return false
                            if (image.width != 400 || image.height != 320) return false
                            receivedImages++
                            hint = "Received picture"
                            return true
                        } finally {
                            content.releasePermission()
                        }
                    }
                }
            }
        }
        val ime = getSystemService(InputMethodManager::class.java)!!
        val manager = getSystemService(ClipboardManager::class.java)!!
        fun mode(type: Int, flags: Int = EditorInfo.IME_ACTION_NONE, hints: String? = null) {
            editor.privateImeOptions = hints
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
        fun copyImage(sensitive: Boolean) {
            val image = ClipData.newUri(contentResolver, "Landscape", Picture.uri)
            image.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", sensitive)
            }
            manager.setPrimaryClip(image)
        }
        bar("Copy" to { sample(false) }, "Sensitive" to { sample(true) },
            "Paste" to { editor.onTextContextMenuItem(android.R.id.paste); Unit },
            "Clear" to { editor.text.clear() })
        bar("Text" to { mode(normal) }, "Password" to {
            mode(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        }, "Private" to { mode(normal, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) },
            "Number" to { mode(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) },
            "Search" to {
                mode(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    EditorInfo.IME_ACTION_SEARCH, "nm,org.dboard.fixture.noMicrophoneKey")
            })
        if (images) bar("Copy image" to { copyImage(false) }, "Sensitive image" to { copyImage(true) },
            "Only text" to { images = false; mode(normal) },
            "Images" to { images = true; mode(normal) })
        editor.hint = "Write a note"
        editor.inputType = normal
        editor.importantForAutofill = EditText.IMPORTANT_FOR_AUTOFILL_NO
        editor.gravity = Gravity.TOP or Gravity.START
        editor.textSize = 19f
        editor.background = null
        editor.isSaveEnabled = false
        container.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        when (voice) {
            "search", "address" -> {
                val search = voice == "search"
                editor.inputType = InputType.TYPE_CLASS_TEXT or if (search) InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    else InputType.TYPE_TEXT_VARIATION_URI
                editor.privateImeOptions = "nm,org.dboard.fixture.noMicrophoneKey"
                editor.imeOptions = if (search) EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_GO
                editor.text.append("old query")
                editor.selectAll()
            }
            "raw" -> editor.privateImeOptions = "nm"
            "plain" -> editor.inputType = normal or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            "autocomplete" -> editor.inputType = normal or InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
            "private" -> editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            "number" -> editor.inputType = InputType.TYPE_CLASS_NUMBER
            "selection" -> {
                editor.text.append("old text")
                editor.setSelection(0, 3)
            }
            "spaced", "privateSpaced" -> {
                if (voice == "privateSpaced") editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                editor.text.append("keep old going")
                editor.setSelection(9, 4)
            }
            "middle" -> {
                editor.text.append("keep going")
                editor.setSelection(5)
            }
        }
        setContentView(container)
        editor.requestFocus()
    }
}
