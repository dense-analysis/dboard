// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.format.Formatter
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.dboard.keyboard.*
import org.dboard.language.Vocabulary
import org.dboard.models.Pack
import org.dboard.settings.*
import android.provider.Settings as SystemSettings

class Settings : Activity() {
    private val app get() = application as DBoardApp
    private val options get() = app.options
    private val ime by lazy { getSystemService(InputMethodManager::class.java)!! }
    private lateinit var ui: SettingsScreen
    private var page = "home"
    private var pending: Pack? = null
    private var progress: TextView? = null
    private var working: Pack? = null
    private var showJob: () -> Unit = {
        if (page == "models") {
            if (working != app.jobs.running) render() else progress?.text = app.jobs.message
        }
    }
    private val observer: () -> Unit = { if (app.ready) render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getString("page") ?: intent.getStringExtra("section") ?: "home"
        pending = Pack.entries.find { it.name == state?.getString("import") }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::back)
        }
    }

    override fun onStart() {
        super.onStart()
        app.observe(observer)
        app.jobs.observe(showJob)
        if (app.ready) render()
    }

    override fun onResume() {
        super.onResume()
        if (app.ready && page == "home") render()
    }

    override fun onStop() {
        app.removeObserver(observer)
        app.jobs.removeObserver(showJob)
        super.onStop()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putString("page", page)
        state.putString("import", pending?.name)
        super.onSaveInstanceState(state)
    }

    @Deprecated("Used through Android 12")
    override fun onBackPressed() = back()

    private fun back() {
        if (page == "home") finish() else navigate("home")
    }

    private fun navigate(section: String) {
        currentFocus?.let { ime.hideSoftInputFromWindow(it.windowToken, 0) }
        page = section
        render(0)
    }

    private fun render(offset: Int = if (::ui.isInitialized) ui.scroll.scrollY else 0) {
        progress = null
        if (page == "words") window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val name = when (page) {
            "typing" -> "Typing"
            "appearance" -> "Keyboard"
            "models" -> "Local models"
            "voice" -> "Voice input"
            "words" -> "Personal dictionary"
            "clipboard" -> "Clipboard"
            "about" -> "About DBoard"
            else -> "DBoard"
        }
        ui = SettingsScreen(this, Colours.of(this, options.theme), name, if (page == "home") null else ::back)
        when (page) {
            "typing" -> typing()
            "appearance" -> appearance()
            "models" -> models()
            "voice" -> voice()
            "words" -> words()
            "clipboard" -> clipboard()
            "about" -> about()
            else -> home()
        }
        val scroll = ui.scroll
        scroll.post { scroll.scrollTo(0, offset) }
    }

    private fun isDefault(): Boolean {
        val selected = SystemSettings.Secure.getString(contentResolver, SystemSettings.Secure.DEFAULT_INPUT_METHOD)
        return selected?.let(ComponentName::unflattenFromString)?.packageName == packageName
    }

    private fun home() = with(ui) {
        val enabled = ime.enabledInputMethodList.any { it.packageName == packageName }
        val selected = isDefault()
        note(if (selected) "Your default keyboard · Works offline" else "An offline English keyboard")
        if (!enabled) button("Enable DBoard", "Turn on DBoard in Android keyboard settings.", true) {
            startActivity(Intent(SystemSettings.ACTION_INPUT_METHOD_SETTINGS))
        }
        if (!selected) button("Choose keyboard", "Select DBoard as your input method.", enabled) {
            ime.showInputMethodPicker()
        }
        section("Preferences")
        button("Keyboard", "Layout, height, theme and haptics") { navigate("appearance") }
        button("Typing", "Language, gestures and corrections") { navigate("typing") }
        button("Personal dictionary", "${app.vocabulary.words.size} saved words") { navigate("words") }
        button("Clipboard", "Link cleaning and history") { navigate("clipboard") }
        section("Recognition")
        button("Local models", "Import swipe and speech files") { navigate("models") }
        button("Voice input", options.engine(app.installed)?.title ?: "No speech model installed") { navigate("voice") }
        section("DBoard")
        button("About and licences", "Privacy, software and language data") { navigate("about") }
        if (selected) button("Choose keyboard") { ime.showInputMethodPicker() }
    }

    private fun typing() = with(ui) {
        choice("Language", options.language, English.entries,
            { if (it == English.GB) "English (UK)" else "English (US)" }) { app.configure(options.copy(language = it)) }
        toggle("Swipe typing", options.swipe, if (Pack.SWIPE in app.installed) "Powered by FUTO Swipe technology"
            else "Requires a local swipe model.") { app.configure(options.copy(swipe = it)) }
        if (Pack.SWIPE !in app.installed) button("Set up swipe typing") { navigate("models") }
        section("Suggestions")
        toggle("Auto-correction", options.correct) { app.configure(options.copy(correct = it)) }
        toggle("Next-word suggestions", options.predict) { app.configure(options.copy(predict = it)) }
        toggle("Automatic capitalisation", options.capitalise) { app.configure(options.copy(capitalise = it)) }
        toggle("Double-space full stop", options.fullStop) { app.configure(options.copy(fullStop = it)) }
        toggle("Learn new words", options.learn, "Save unfamiliar words used repeatedly on this device.") {
            app.configure(options.copy(learn = it))
        }
        note("Hold a suggested word to save or remove it. Backspace undoes the last automatic correction.")
    }

    private fun appearance() = with(ui) {
        choice("Theme", options.theme, Theme.entries, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
            app.configure(options.copy(theme = it))
        }
        choice("Keyboard height", options.height, Options.heights, { "$it%" }) { app.configure(options.copy(height = it)) }
        toggle("Number row", options.numbers) { app.configure(options.copy(numbers = it)) }
        choice("Keypress feedback", options.feedback, Feedback.entries,
            { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { app.configure(options.copy(feedback = it)) }
        note("Feedback follows Android's touch vibration setting. Strength varies by device.")
    }

    private fun clipboard() = with(ui) {
        toggle("Remove tracking parameters from copied links", options.clean,
            "Clean supported links on the system clipboard, including when history is off.") {
            app.configure(options.copy(clean = it))
        }
        toggle("Clipboard history", options.history, "Keep up to 24 plain-text clips in memory.") {
            app.configure(options.copy(history = it))
        }
        choice("Keep clips for", options.expiryMinutes, Options.expiry, { duration(it * 60) }) {
            app.configure(options.copy(expiryMinutes = it))
        }
        button("Clear history", "The current system clipboard will stay available.") {
            app.history.clear()
            render()
        }
        note("Android may delay clipboard access. Files, rich text and sensitive entries are skipped.")
    }

    private fun duration(seconds: Int) = when {
        seconds == 86400 -> "1 day"
        seconds == 3600 -> "1 hour"
        seconds == 60 -> "1 minute"
        seconds >= 3600 -> "${seconds / 3600} hours"
        seconds >= 60 -> "${seconds / 60} minutes"
        else -> "$seconds seconds"
    }

    private fun voice() = with(ui) {
        val available = listOf<Pack?>(null) + app.installed.filter { it.isSpeech }
        val chosen = options.speech?.takeIf { it in available }
        choice("Recognition engine", chosen, available, { it?.title ?: "Automatic · prefer Parakeet" }) {
            app.configure(options.copy(speech = it))
        }
        button("Local models", options.engine(app.installed)?.title ?: "Import a speech model to start") { navigate("models") }
        choice("Stop after silence", options.silenceSeconds, Options.silence,
            { if (it == 0) "Manual stop" else duration(it) }) { app.configure(options.copy(silenceSeconds = it)) }
        choice("Keep model in memory", options.keepSeconds, Options.retention,
            { if (it == 0) "Unload immediately" else duration(it) }) { app.configure(options.copy(keepSeconds = it)) }
        note("Tap the microphone on the keyboard to grant access. Recordings are never saved. " +
            "Keeping a model loaded can speed up the next recording but uses more memory.")
    }

    private fun models() = with(ui) {
        working = app.jobs.running
        val total = app.storage.values.sumOf { it.bytes }
        note("Installed · ${size(total)}\nChoose a verified pack prepared on your computer. Files stay on this device.")
        if (app.jobs.message.isNotEmpty()) progress = note(app.jobs.message)
        if (app.jobs.canCancel) button("Cancel import") { app.jobs.cancel() }
        if (working != null) return@with
        for (pack in Pack.entries) {
            val storage = app.storage[pack] ?: continue
            section(pack.title)
            val active = if (pack == options.engine(app.installed)) " · Active" else ""
            if (storage.bytes > 0) {
                if (storage.installed) {
                    button("Verify installation", "${size(storage.bytes)}$active") { app.jobs.verify(pack) }
                    if (pack.isSpeech && active.isEmpty()) button("Use for voice input") {
                        app.configure(options.copy(speech = pack))
                    }
                } else note("Incomplete installation · ${size(storage.bytes)}")
                button("Remove model") {
                    confirm("Remove ${pack.title}?", "You can import the files again later.", "Remove") {
                        app.jobs.remove(pack)
                    }
                }
            }
            val format = if (pack.isWhisper) "GGML .bin" else "ZIP"
            val sizeHint = "$format · Needs ${size(storage.expected)} of storage"
            button(if (storage.installed) "Replace model" else "Import model", sizeHint) {
                pick(pack)
            }
            if (pack == Pack.SWIPE) note("Powered by FUTO Swipe technology. The FUTO Swipe Model has separate terms.")
        }
        note("Use the prepareModel task in the source distribution. See the model guide for exact file versions and licences.")
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)

    @Suppress("DEPRECATION")
    private fun pick(pack: Pack) {
        pending = pack
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        try {
            startActivityForResult(picker, 30)
        } catch (_: android.content.ActivityNotFoundException) {
            pending = null
            ui.note("Android's document picker is unavailable.")
        }
    }

    @Deprecated("Native Storage Access Framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 30) return
        val pack = pending ?: return
        pending = null
        val uri = data?.data ?: return
        if (resultCode == RESULT_OK) app.jobs.install(pack, uri)
    }

    private fun words() = with(ui) {
        val vocabulary = app.vocabulary
        val edit = EditText(this@Settings).apply {
            hint = "New word"
            isSingleLine = true
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setTextColor(colours.ink)
            setHintTextColor(colours.muted)
            background = ripple(colours, colours.key)
            setPadding(dp(15), dp(10), dp(15), dp(10))
        }
        add(edit)
        button("Add word", primary = true) {
            if (!vocabulary.add(edit.text.toString())) {
                edit.error = "Use 1–32 characters. English letters can be joined by apostrophes or hyphens."
            }
        }
        button("Clear words and learning", "${vocabulary.words.size} of ${Vocabulary.MAX_WORDS} words") {
            confirm("Clear personal dictionary?", "This will remove added words and local learning.", "Clear") {
                vocabulary.clear()
            }
        }
        section("Saved words")
        val sorted = vocabulary.words.sortedBy { it.lowercase() }
        if (sorted.isEmpty()) note("Hold a suggestion while typing to save a word.")
        var next = 0
        var showMore: View? = null
        fun more() {
            showMore?.let { (it.parent as? ViewGroup)?.removeView(it) }
            for (word in sorted.subList(next, minOf(next + 50, sorted.size))) {
                button(word) {
                    confirm("Remove word?", word, "Remove") { vocabulary.remove(word) }
                }
                next++
            }
            if (next < sorted.size) showMore = button("Show more") { more() }
        }
        more()
    }

    private fun about() = with(ui) {
        note("DBoard 0.1.0 by Dense Analysis · GPLv3\nAn offline keyboard with no network permission. " +
            "Only dictation needs microphone access. No telemetry or backups.")
        section("Acknowledgements")
        note("Powered by FUTO Swipe technology. Swipe and speech model weights are independently licensed.")
        note("English data from Android Open Source Project, Tatoeba CC0 and FUTO Swipe training prompts. " +
            "Emoji data from Unicode. Speech uses ONNX Runtime, whisper.cpp and WebRTC voice activity detection.")
        section("Included notices")
        app.modelWorker.execute {
            val names = assets.list("licenses").orEmpty().sorted()
            runOnUiThread {
                if (page == "about" && this@with === ui && !isDestroyed) names.forEach { name ->
                    button(name.removeSuffix(".txt")) { showNotice(name) }
                }
            }
        }
    }

    private fun showNotice(name: String) {
        app.modelWorker.execute {
            val text = assets.open("licenses/$name").bufferedReader().use { it.readText() }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    android.app.AlertDialog.Builder(this).setTitle(name.removeSuffix(".txt")).setMessage(text)
                        .setPositiveButton("Close", null).show()
                }
            }
        }
    }
}
