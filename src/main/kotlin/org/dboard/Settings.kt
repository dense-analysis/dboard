// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.format.Formatter
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.dboard.keyboard.*
import org.dboard.language.Vocabulary
import org.dboard.models.modelDownloads
import org.dboard.models.Pack
import org.dboard.models.Storage
import org.dboard.models.VerificationState
import org.dboard.settings.*
import android.provider.Settings as SystemSettings

private const val NOTIFICATION_REQUEST = 41
private const val RESTORE_MODEL = 42
private const val SAVE_MODEL = 43

class Settings : Activity() {
    private val app get() = application as DBoardApp
    private val options get() = app.options
    private val ime by lazy { getSystemService(InputMethodManager::class.java)!! }
    private lateinit var ui: SettingsScreen
    private var page = "home"
    private var model: Pack? = null
    private var awaitingPermission: Pack? = null
    private var saving: Pack? = null
    private var notice: String? = null
    private var listOffset = 0
    private var noticeOffset = 0
    private var requestedOffset = 0
    private var progress: TextView? = null
    private var meter: ProgressBar? = null
    private var working: Pack? = null
    private val showJob: () -> Unit = {
        val check = app.jobs.verification
        if (page == "models" && check != null) {
            // inspectModels refreshes the inventory and page on completion.
            if (check.state == VerificationState.CHECKING) render()
            if (check.state == VerificationState.FAILED && model == check.pack && notice == null) {
                Toast.makeText(this, app.jobs.message, Toast.LENGTH_LONG).show()
            }
        } else if (page == "models") {
            if (app.jobs.busy) {
                model = null
                notice = null
            }
            if (working != app.jobs.running || meter == null || !(app.jobs.canPause || app.jobs.copying)) {
                render(0)
            } else updateProgress()
        }
    }
    private val observer: () -> Unit = { if (app.ready) render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page = state?.getString("page") ?: intent.getStringExtra("section") ?: "home"
        model = Pack.entries.find { it.name == state?.getString("model") }
        saving = Pack.entries.find { it.name == state?.getString("saving") }
        awaitingPermission = Pack.featured.find { it.name == state?.getString("notificationFor") }
        notice = state?.getString("notice")
        listOffset = state?.getInt("listOffset") ?: 0
        noticeOffset = state?.getInt("noticeOffset") ?: 0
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra("section") == "models") {
            setIntent(intent)
            navigate("models")
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putString("page", page)
        state.putString("model", model?.name)
        state.putString("notificationFor", awaitingPermission?.name)
        state.putString("saving", saving?.name)
        state.putString("notice", notice)
        state.putInt("listOffset", listOffset)
        state.putInt("noticeOffset", noticeOffset)
        super.onSaveInstanceState(state)
    }

    @Deprecated("Used through Android 12")
    override fun onBackPressed() = back()

    private fun back() {
        when {
            ::ui.isInitialized && ui.collapse() -> return
            notice != null -> {
                notice = null
                render(noticeOffset)
            }
            model != null -> {
                model = null
                render(listOffset)
            }
            page == "home" -> finish()
            else -> navigate("home")
        }
    }

    private fun navigate(section: String) {
        currentFocus?.let { ime.hideSoftInputFromWindow(it.windowToken, 0) }
        model = null
        notice = null
        page = section
        if (app.ready) render(0)
    }

    // A small model may finish before the spinner's first layout. Keep the
    // requested position until the new scroll view has a position of its own.
    private fun render(
        offset: Int = if (::ui.isInitialized && ui.scroll.isLaidOut) ui.scroll.scrollY else requestedOffset,
    ) {
        requestedOffset = offset
        progress = null
        meter = null
        if (page == "words") window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val name = when {
            notice != null -> "Licence"
            model != null -> "Model details"
            else -> pageTitle()
        }
        ui = SettingsScreen(this, Colours.of(this, options.theme), name, if (page == "home") null else ::back)
        val currentNotice = notice
        if (currentNotice != null) {
            licence(currentNotice, offset)
            return
        }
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

    private fun pageTitle() = when (page) {
        "typing" -> "Typing"
        "appearance" -> "Keyboard"
        "models" -> "Local models"
        "voice" -> "Voice input"
        "words" -> "Personal dictionary"
        "clipboard" -> "Clipboard"
        "about" -> "About DBoard"
        else -> "DBoard"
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
        button("Local models", if (app.downloadsAllowed) "Download swipe typing and offline dictation"
            else "Manage swipe and voice models on this device") { navigate("models") }
        button("Voice input", voiceStatus("No speech model installed")) { navigate("voice") }
        section("Preferences")
        button("Keyboard", "Layout, height, theme and haptics") { navigate("appearance") }
        button("Typing", "Language, gestures and corrections") { navigate("typing") }
        button("Personal dictionary", "${app.vocabulary.words.size} saved words") { navigate("words") }
        button("Clipboard", "Image previews, link cleaning and history") { navigate("clipboard") }
        section("DBoard")
        button("About and licences", "Privacy, software and language data") { navigate("about") }
        if (selected) button("Choose keyboard") { ime.showInputMethodPicker() }
    }

    private fun typing() = with(ui) {
        choice("Language", options.language, English.entries,
            { if (it == English.GB) "English (UK)" else "English (US)" }) { app.configure(options.copy(language = it)) }
        toggle("Swipe typing", options.swipe, when {
            Pack.SWIPE in app.installed -> "Powered by FUTO Swipe technology"
            app.storage.isEmpty() -> storageStatus()
            else -> "Requires a local swipe model."
        }) { app.configure(options.copy(swipe = it)) }
        if (app.storage.isNotEmpty() && Pack.SWIPE !in app.installed) {
            button("Set up swipe typing") { navigate("models") }
        }
        section("Suggestions")
        toggle("Auto-correction", options.correct) { app.configure(options.copy(correct = it)) }
        toggle("Next-word suggestions", options.predict, if (Pack.SWIPE in app.installed)
            "Uses the offline English model even with Swipe typing off." else "") {
            app.configure(options.copy(predict = it))
        }
        toggle("Automatic capitalisation", options.capitalise) { app.configure(options.copy(capitalise = it)) }
        toggle("Double-space full stop", options.fullStop) { app.configure(options.copy(fullStop = it)) }
        toggle("Learn from typing", options.learn, "Learn names and word choices on this device. " +
            "Saved words stay available when off. Clear learning in Personal dictionary.") {
            app.configure(options.copy(learn = it))
        }
        note("Hold a suggestion and drag it to the bin to remove it. " +
            "Backspace edits swiped words one character at a time and undoes automatic corrections.")
        section("Emoji")
        toggle("Remember recent emoji", options.recentEmoji,
            "Keep up to 24 emoji on this device. Turning this off clears the list.") {
            app.configure(options.copy(recentEmoji = it))
        }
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
        toggle("Show copied image previews", options.imagePreviews,
            "Tap a preview to paste a recent image in a compatible app. Images stay out of history.") {
            app.configure(options.copy(imagePreviews = it))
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
        note("For a screenshot, copy it to the clipboard. DBoard skips sensitive clips and never scans your photos.")
    }

    private fun duration(seconds: Int) = when {
        seconds == 86400 -> "1 day"
        seconds == 3600 -> "1 hour"
        seconds == 60 -> "1 minute"
        seconds >= 3600 -> "${seconds / 3600} hours"
        seconds >= 60 -> "${seconds / 60} minutes"
        else -> "$seconds seconds"
    }

    private fun storageStatus() =
        if (app.storageError) "Couldn't check device storage" else "Checking device storage…"

    private fun voiceStatus(empty: String) =
        options.engine(app.installed)?.title ?: if (app.storage.isEmpty()) storageStatus() else empty

    private fun voice() = with(ui) {
        val available = listOf<Pack?>(null) + app.installed.filter { it.isSpeech }
        val chosen = options.speech?.takeIf { it in available }
        choice("Recognition engine", chosen, available, { it?.title ?: "Automatic · prefer Parakeet" }) {
            app.configure(options.copy(speech = it))
        }
        button("Local models", voiceStatus("Install a speech model to start")) { navigate("models") }
        choice("Stop after silence", options.silenceSeconds, Options.silence,
            { if (it == 0) "Manual stop" else duration(it) }) { app.configure(options.copy(silenceSeconds = it)) }
        choice("Keep model in memory", options.keepSeconds, Options.retention,
            { if (it == 0) "Unload immediately" else duration(it) }) { app.configure(options.copy(keepSeconds = it)) }
        note("Tap the microphone on the keyboard to grant access. Recordings are never saved. " +
            "Keeping a model loaded can speed up the next recording but uses more memory.")
    }

    private fun models() = with(ui) {
        working = app.jobs.running
        if (app.jobs.copying) {
            progress = note(app.jobs.message)
            meter = progressBar()
            updateProgress()
            note("Keep DBoard open until the copy finishes.")
            return@with
        }
        if (app.storageError && working == null) {
            note(storageStatus())
            primary("Check again") { app.inspectModels() }
            return@with
        }
        val selected = model
        if (selected != null && (working == null || selected == app.jobs.verification?.pack)) {
            val storage = app.storage[selected]
            if (storage == null) note("Checking device storage…") else modelDetails(selected, storage)
            return@with
        }
        if (app.jobs.message.isNotEmpty()) progress = note(app.jobs.message)
        if (working != null) {
            if (app.jobs.canPause) {
                meter = progressBar()
                updateProgress()
                val enabled = modelDownloads?.notificationsEnabled(this@Settings) == true
                note(if (enabled) "You can switch apps. Check progress or pause from the notification."
                    else "You can switch apps. Notifications are off, so return here to check progress.")
                primary("Pause download") { app.jobs.pause() }
            }
            return@with
        }
        if (app.storage.isEmpty()) {
            note("Checking device storage…")
            return@with
        }
        val total = app.storage.values.sumOf { it.bytes + it.downloaded }
        note(if (app.downloadsAllowed) "Download once from Hugging Face. Swipe and voice recognition run on this device."
            else "DBoard has no Internet permission. Restore a saved model from this device.")
        section("Swipe typing")
        modelCard(Pack.SWIPE)
        note("Powered by FUTO Swipe technology")
        section("Voice input · choose one")
        modelCard(Pack.ULTRA)
        modelCard(Pack.SMALL)
        val legacy = Pack.entries.filter { it !in Pack.featured && app.storage.getValue(it).bytes > 0 }
        if (legacy.isNotEmpty()) section("Previously installed")
        legacy.forEach(::modelCard)
        if (total > 0) note("Storage used · ${size(total)}")
        section("Offline copies")
        button("Restore offline copy", "Choose a saved DBoard model on this device") { pickCopy(null) }
    }

    private fun updateProgress() {
        progress?.text = app.jobs.message
        val value = app.jobs.percent
        meter?.isIndeterminate = value == null
        if (value != null) meter?.progress = value
    }

    private fun modelCard(pack: Pack) = with(ui) {
        val storage = app.storage.getValue(pack)
        val status = when {
            storage.installed && pack == options.engine(app.installed) -> "Active for voice"
            storage.installed && !pack.isSpeech -> if (options.swipe) "Swipe enabled" else "Swipe off"
            storage.installed -> "Installed"
            storage.downloaded > 0 && app.downloadsAllowed -> "Resume · ${size(storage.downloaded)} saved"
            storage.bytes > 0 -> "Needs repair"
            !app.downloadsAllowed -> "Restore from file"
            pack == Pack.ULTRA -> "Recommended"
            pack == Pack.SMALL -> "Slower on CPU"
            else -> "Swipe typing"
        }
        val size = size(if (storage.installed) storage.bytes else storage.expected)
        button(pack.title, "$status · $size") {
            listOffset = scroll.scrollY
            model = pack
            render(0)
        }
    }

    private fun modelDetails(pack: Pack, storage: Storage) = with(ui) {
        val active = options.engine(app.installed) == pack
        val summary = when {
            active -> "Active for voice input"
            storage.installed && pack.isSpeech -> "Installed on this device"
            !pack.isSpeech -> "Slide across letters to type words"
            pack == Pack.ULTRA -> "Recommended for English dictation"
            else -> "English dictation on this device"
        }
        val creator = when {
            !pack.isSpeech -> "FUTO"
            pack.isWhisper -> "OpenAI · ggerganov"
            pack == Pack.ULTRA -> "Moondream · Olicorne"
            else -> "NVIDIA · istupakov"
        }
        val terms = when {
            !pack.isSpeech -> "FUTO Model Weights 1.0"
            pack.isWhisper -> "MIT"
            else -> "CC BY 4.0"
        }
        modelIntro(if (pack.isSpeech) R.drawable.model_voice else R.drawable.model_swipe, pack.title, summary)
        details(
            (if (storage.installed) "On device" else "Model size") to size(storage.expected),
            "Source" to "Hugging Face",
            "Model" to creator,
            "Licence" to terms,
        )
        secondary("Read model terms") {
            showNotice(if (pack.isSpeech) "Speech models.txt" else "FUTO Model Weights.txt")
        }
        val verification = app.jobs.verification?.takeIf { it.pack == pack }?.state
        val checking = verification == VerificationState.CHECKING
        if (storage.installed || checking || verification == VerificationState.FAILED) {
            section("On this device")
            if (storage.installed && pack.isSpeech && !active) primary("Use for voice input") {
                app.configure(options.copy(speech = pack))
            }
            if (!pack.isSpeech) button("Swipe typing settings") { navigate("typing") }
            verifyButton(verification) { app.jobs.verify(pack) }
            if (storage.installed && !checking) {
                button("Save offline copy", "Save only this model to a local file · ${size(storage.expected)}") {
                    pickCopy(pack)
                }
                note("Choose device storage. The file remains there if you uninstall DBoard.")
            }
        }
        val needsDownload = !storage.installed && !checking
        if (needsDownload && !app.downloadsAllowed) {
            note("Choose a DBoard model copy on this device. The file determines which model is restored.")
            primary("Restore offline copy") { pickCopy(null) }
        } else if (needsDownload && pack in Pack.featured) {
            val resume = storage.downloaded > 0
            if (resume) note("${size(storage.downloaded)} saved on this device.")
            if (storage.bytes > 0) note("Some files need repair. DBoard reuses verified files on this device.")
            note("This download may use mobile data. DBoard checks every file before installation.")
            val action = if (resume) "Resume download" else "Download"
            primary("$action · ${size(storage.expected)}") { startDownload(pack) }
            secondary("Cancel") { back() }
        } else if (needsDownload) {
            note("This older model is damaged. Choose another model in Local models.")
        }
        if (storage.bytes > 0) {
            val warning = when {
                !app.downloadsAllowed -> "You will need an offline copy to restore it."
                pack in Pack.featured -> "You can download it again later."
                else -> "This older model is no longer available to download in DBoard."
            }
            confirmButton("Remove model", warning = "Remove ${pack.title}? $warning", actionLabel = "Remove",
                enabled = working == null) {
                app.jobs.remove(pack)
            }
        }
        if (storage.downloaded > 0) {
            confirmButton("Discard download", enabled = working == null,
                warning = "Delete ${size(storage.downloaded)} of saved progress?",
                actionLabel = "Discard") { app.jobs.discard(pack) }
        }
    }

    private fun pickCopy(pack: Pack?) {
        if (app.jobs.busy) return
        saving = pack
        val action = if (pack == null) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT
        val request = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).apply {
            type = if (pack == null) "*/*" else "application/octet-stream"
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            if (pack != null) putExtra(Intent.EXTRA_TITLE, "DBoard-${pack.name}.dboard")
        }
        try {
            startActivityForResult(request, if (pack == null) RESTORE_MODEL else SAVE_MODEL)
        } catch (_: android.content.ActivityNotFoundException) {
            saving = null
            Toast.makeText(this, "No local file picker available", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Uses the framework document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SAVE_MODEL && requestCode != RESTORE_MODEL) return
        val pack = saving
        saving = null
        if (resultCode != RESULT_OK || page != "models" || isFinishing || isDestroyed) return
        val uri = data?.data?.takeIf { it.scheme == "content" } ?: return
        if (requestCode == RESTORE_MODEL) app.jobs.restoreCopy(uri)
        else if (pack != null && model == pack) app.jobs.saveCopy(pack, uri)
    }

    private fun startDownload(pack: Pack) {
        if (awaitingPermission != null || app.jobs.busy) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            awaitingPermission = pack
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        } else app.jobs.download(pack)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != NOTIFICATION_REQUEST) return
        val pack = awaitingPermission ?: return
        awaitingPermission = null
        // This permission controls notification visibility, not the confirmed transfer.
        if (page == "models" && model == pack && !isFinishing && !isDestroyed) app.jobs.download(pack)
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
        confirmButton("Clear words and learning", "${vocabulary.words.size} of ${Vocabulary.MAX_WORDS} words",
            "Delete saved words and learning, including the list of hidden suggestions?", "Clear") {
            vocabulary.clear()
        }
        section("Saved words")
        val sorted = vocabulary.words.sortedBy { it.lowercase() }
        if (sorted.isEmpty()) note("No saved words yet.")
        var next = 0
        var showMore: View? = null
        fun more() {
            showMore?.let { (it.parent as? ViewGroup)?.removeView(it) }
            for (word in sorted.subList(next, minOf(next + 50, sorted.size))) {
                confirmButton(word, warning = "Remove “$word” and hide it from suggestions?", actionLabel = "Remove") {
                    vocabulary.remove(word)
                }
                next++
            }
            if (next < sorted.size) showMore = button("Show more") { more() }
        }
        more()
    }

    private fun about() = with(ui) {
        note("DBoard 0.4.0 · © 2026 Dense Analysis\n" +
            "You may modify and redistribute DBoard under GNU GPL version 3 only. " +
            "DBoard comes without warranty.")
        button("GNU General Public License v3") { showNotice("GPL-3.0.txt") }
        val network = if (app.downloadsAllowed) "Internet access is used only for downloads you request."
            else "This build has no Internet permission."
        note("$network Only dictation needs microphone access. No telemetry or backups.")
        section("Acknowledgements")
        note("Powered by FUTO Swipe technology. Swipe and speech model weights are independently licensed.")
        note("English data from Android Open Source Project, CSpell, Tatoeba CC0 and FUTO training prompts. " +
            "Emoji data from Unicode. Speech uses ONNX Runtime, whisper.cpp and WebRTC voice activity detection.")
        section("Included notices")
        app.modelWorker.execute {
            val names = assets.list("licenses").orEmpty().filterNot { it == "GPL-3.0.txt" }.sorted()
            runOnUiThread {
                if (page == "about" && this@with === ui && !isDestroyed) names.forEach { name ->
                    button(name.removeSuffix(".txt")) { showNotice(name) }
                }
            }
        }
    }

    private fun showNotice(name: String) {
        noticeOffset = ui.scroll.scrollY
        notice = name
        render(0)
    }

    private fun licence(name: String, offset: Int) = with(ui) {
        section(name.removeSuffix(".txt"))
        val content = note("Opening licence…")
        app.modelWorker.execute {
            val text = try {
                assets.open("licenses/$name").bufferedReader().use { it.readText() }
            } catch (_: java.io.IOException) {
                "This licence could not be opened."
            }
            runOnUiThread {
                if (this@with === ui && !isDestroyed && !isFinishing) {
                    content.text = text
                    scroll.post { scroll.scrollTo(0, offset) }
                }
            }
        }
    }
}
