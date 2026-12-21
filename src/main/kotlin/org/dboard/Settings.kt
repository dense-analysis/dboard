// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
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
import org.dboard.models.Storage
import org.dboard.settings.*
import android.provider.Settings as SystemSettings

class Settings : Activity() {
    private val app get() = application as DBoardApp
    private val options get() = app.options
    private val ime by lazy { getSystemService(InputMethodManager::class.java)!! }
    private lateinit var ui: SettingsScreen
    private var page = "home"
    private var progress: TextView? = null
    private var meter: ProgressBar? = null
    private var working: Pack? = null
    private var showJob: () -> Unit = {
        if (page == "models") {
            if (working != app.jobs.running || !app.jobs.canPause) render(0) else updateProgress()
        }
    }
    private val observer: () -> Unit = { if (app.ready) render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getString("page") ?: intent.getStringExtra("section") ?: "home"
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
        if (!isChangingConfigurations) pauseTransfer()
        super.onStop()
    }

    private fun pauseTransfer() {
        if (page == "models") app.jobs.pause()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putString("page", page)
        super.onSaveInstanceState(state)
    }

    @Deprecated("Used through Android 12")
    override fun onBackPressed() = back()

    private fun back() {
        if (page == "home") finish() else navigate("home")
    }

    private fun navigate(section: String) {
        pauseTransfer()
        currentFocus?.let { ime.hideSoftInputFromWindow(it.windowToken, 0) }
        page = section
        render(0)
    }

    private fun render(offset: Int = if (::ui.isInitialized) ui.scroll.scrollY else 0) {
        progress = null
        meter = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
        section("Recognition")
        button("Local models", "Download swipe typing and offline dictation") { navigate("models") }
        button("Voice input", options.engine(app.installed)?.title ?: "No speech model installed") { navigate("voice") }
        section("Preferences")
        button("Keyboard", "Layout, height, theme and haptics") { navigate("appearance") }
        button("Typing", "Language, gestures and corrections") { navigate("typing") }
        button("Personal dictionary", "${app.vocabulary.words.size} saved words") { navigate("words") }
        button("Clipboard", "Link cleaning and history") { navigate("clipboard") }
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
        choice("Theme", options.theme, Theme.entries, Theme::label) {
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
        button("Local models", options.engine(app.installed)?.title ?: "Install a speech model to start") { navigate("models") }
        choice("Stop after silence", options.silenceSeconds, Options.silence,
            { if (it == 0) "Manual stop" else duration(it) }) { app.configure(options.copy(silenceSeconds = it)) }
        choice("Keep model in memory", options.keepSeconds, Options.retention,
            { if (it == 0) "Unload immediately" else duration(it) }) { app.configure(options.copy(keepSeconds = it)) }
        note("Tap the microphone on the keyboard to grant access. Recordings are never saved. " +
            "Keeping a model loaded can speed up the next recording but uses more memory.")
    }

    private fun models() = with(ui) {
        working = app.jobs.running
        if (app.jobs.message.isNotEmpty()) progress = note(app.jobs.message)
        if (working != null) {
            if (app.jobs.canPause) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                meter = progressBar()
                updateProgress()
                note("Keep this screen open. You can pause and resume later.")
                button("Pause download") { app.jobs.pause() }
            }
            return@with
        }
        if (app.storage.isEmpty()) {
            note("Checking device storage…")
            return@with
        }
        val total = app.storage.values.sumOf { it.bytes + it.downloaded }
        note("Download once from Hugging Face. Swipe and voice recognition run on this device.")
        section("Swipe typing")
        modelCard(Pack.SWIPE)
        note("Powered by FUTO Swipe technology")
        section("Voice input · choose one")
        modelCard(Pack.ULTRA)
        modelCard(Pack.SMALL)
        val legacy = Pack.entries.filter { it !in Pack.featured && app.storage.getValue(it).bytes > 0 }
        if (legacy.isNotEmpty()) section("Previously installed")
        legacy.forEach(::modelCard)
        note("Storage used · ${size(total)}\nTap an installed model to manage it.")
    }

    private fun updateProgress() {
        progress?.text = app.jobs.message
        val value = app.jobs.percent
        meter?.isIndeterminate = value == null
        if (value != null) meter?.progress = value
    }

    private fun modelCard(pack: Pack) = with(ui) {
        val storage = app.storage.getValue(pack)
        val active = options.engine(app.installed) == pack
        if (storage.installed) {
            val status = when {
                active -> "Active for voice"
                pack.isSpeech -> "Installed"
                options.swipe -> "Swipe enabled"
                else -> "Swipe off"
            }
            button(pack.title, "$status · ${size(storage.bytes)} · Manage") {
                manage(pack, active)
            }
        } else {
            if (storage.bytes > 0) button("Remove damaged ${pack.title}", size(storage.bytes)) { confirmRemoval(pack) }
            if (pack in Pack.featured) {
                val action = if (storage.downloaded > 0) "Resume" else "Download"
                val detail = when (pack) {
                    Pack.ULTRA -> " · Recommended"
                    Pack.SMALL -> " · Slower on CPU"
                    else -> ""
                }
                button("$action ${pack.title}", size(storage.expected) + detail, pack == Pack.SWIPE) {
                    confirmDownload(pack, storage)
                }
            }
        }
        if (storage.downloaded > 0) discard(pack, storage)
    }

    private fun confirmDownload(pack: Pack, storage: Storage) {
        val terms = when (pack) {
            Pack.SWIPE -> "FUTO Model Weights License 1.0 applies. Powered by FUTO Swipe technology."
            Pack.ULTRA -> "NVIDIA Parakeet · Olicorne export · CC BY 4.0"
            else -> "OpenAI Whisper · ggerganov export · MIT"
        }
        val resume = storage.downloaded > 0
        val action = if (resume) "Resume" else "Download"
        val amount = if (resume) "${size(storage.downloaded)} saved of " else ""
        val detail = "$amount${size(storage.expected)} from Hugging Face. " +
            "Mobile data may be used. DBoard checks each file before installation.\n\n$terms"
        val dialog = android.app.AlertDialog.Builder(ui.scroll.context)
            .setTitle("$action ${pack.title}?").setMessage(detail)
            .setPositiveButton(action) { _, _ -> app.jobs.download(pack) }
            .setNegativeButton("Cancel", null)
        if (pack == Pack.SWIPE) dialog.setNeutralButton("Terms") { _, _ -> showNotice("FUTO Model Weights.txt") }
        dialog.show()
    }

    private fun discard(pack: Pack, storage: Storage) = with(ui) {
        button("Discard download", "${pack.title} · ${size(storage.downloaded)} saved") {
            confirm("Discard ${pack.title}?", "This removes the partial download.", "Discard") {
                app.jobs.discard(pack)
            }
        }
    }

    private fun manage(pack: Pack, active: Boolean) {
        val actions = buildList<Pair<String, () -> Unit>> {
            if (pack.isSpeech && !active) add("Use for voice input" to { app.configure(options.copy(speech = pack)) })
            if (!pack.isSpeech) add("Swipe typing settings" to { navigate("typing") })
            add("Verify installation" to { app.jobs.verify(pack) })
            add("Remove model" to { confirmRemoval(pack) })
        }
        android.app.AlertDialog.Builder(ui.scroll.context).setTitle(pack.title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun confirmRemoval(pack: Pack) {
        ui.confirm("Remove ${pack.title}?", "This deletes the model from this device.", "Remove") {
            app.jobs.remove(pack)
        }
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)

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
        note("DBoard 0.1.2 by Dense Analysis · GPLv3\n" +
            "Internet access is used only for downloads you request. " +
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
                    android.app.AlertDialog.Builder(ui.scroll.context).setTitle(name.removeSuffix(".txt")).setMessage(text)
                        .setPositiveButton("Close", null).show()
                }
            }
        }
    }
}
