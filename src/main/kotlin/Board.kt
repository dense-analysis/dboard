// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.*
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import org.dboard.clipboard.ClipboardPanel
import org.dboard.clipboard.SystemClipboard
import org.dboard.editor.*
import org.dboard.keyboard.*
import org.dboard.language.*
import org.dboard.models.Pack
import org.dboard.settings.Options
import org.dboard.voice.*

class Board : InputMethodService(), BoardActions {
    private val app get() = application as DBoardApp
    private lateinit var language: LanguageWorker
    private lateinit var clips: SystemClipboard
    private lateinit var voice: Dictation
    private val main = Handler(Looper.getMainLooper())
    private var timer: Runnable? = null
    private val order = InputOrder(
        setTimeout = { time, action ->
            timer?.let { main.removeCallbacks(it) }
            timer = Runnable(action).also { main.postDelayed(it, time) }
        },
        stopTimer = { timer?.let { main.removeCallbacks(it) }; timer = null },
    )
    private val observe: () -> Unit = { preferencesChanged() }
    private var configuration: Options? = null
    private var speechPack: Pack? = null
    private var speechInput: SpeechInput? = null
    private var microphoneRequested = false
    private var keyboard: Keyboard? = null
    private var typing: Typing? = null
    private var field = Field()
    private var start = -1
    private var end = -1
    private var generation = 0L
    private var panelVersion = 0L
    private var emojis: List<EmojiGroup>? = null
    private val release = Runnable { if (typing == null) language.release() }

    override fun onCreate() {
        super.onCreate()
        language = LanguageWorker(app)
        clips = SystemClipboard(app)
        voice = dictation(app)
        app.observe(observe)
        preferencesChanged()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        // SoftInputWindow clamps touches to its bounds. Give the drag room
        // above the keys, keeping the input frame (and its insets) at the bottom.
        val input = win.findViewById<View>(android.R.id.inputArea) ?: return
        val panel = input.parent as? LinearLayout ?: return
        panel.gravity = Gravity.BOTTOM
        panel.layoutParams = panel.layoutParams.apply { height = WindowManager.LayoutParams.MATCH_PARENT }
        win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    }

    override fun onCreateInputView(): View {
        keyboard?.keys?.cancelTouch()
        return Keyboard(this, this).also {
            it.configure(field, app.options)
            navigation(it.colours)
            keyboard = it
        }
    }

    @Suppress("DEPRECATION")
    private fun navigation(colours: Colours) {
        val bar = window.window ?: return
        bar.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        bar.navigationBarColor = colours.board
        bar.navigationBarDividerColor = colours.board
        if (Build.VERSION.SDK_INT >= 29) bar.isNavigationBarContrastEnforced = false
        val decor = bar.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            bar.insetsController?.setSystemBarsAppearance(if (colours.dark) 0 else light, light)
        } else {
            val light = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val flags = decor.systemUiVisibility
            decor.systemUiVisibility = if (colours.dark) flags and light.inv() else flags or light
        }
        if (Build.VERSION.SDK_INT >= 35) {
            // Edge-to-edge can force a transparent bar. Keep the area above the IME transparent.
            bar.setBackgroundDrawable(object : ColorDrawable(colours.board) {
                override fun getOpacity() = PixelFormat.TRANSLUCENT
                override fun draw(canvas: Canvas) {
                    val bottom = decor.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: return
                    if (bottom == 0) return
                    canvas.save()
                    canvas.clipRect(0, bounds.bottom - bottom, bounds.right, bounds.bottom)
                    super.draw(canvas)
                    canvas.restore()
                }
            })
        }
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        stopSession(detached = true)
        field = Field.of(info.inputType, info.imeOptions, info.privateImeOptions, info.packageName)
        start = info.initialSelStart
        end = info.initialSelEnd
        clips.configure(field.privateMode)
        prepareLanguage()
    }

    private fun prepareLanguage() {
        if (field.words || (field.recognition && app.options.swipe && Pack.SWIPE in app.installed)) {
            language.prepare(app.options.language, field.personal)
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        begin(info)
    }

    private fun begin(info: EditorInfo) {
        stopSession()
        main.removeCallbacks(release)
        field = Field.of(info.inputType, info.imeOptions, info.privateImeOptions, info.packageName)
        configuration = app.options.takeIf { app.ready }
        val view = keyboard ?: return
        view.configure(field, app.options)
        navigation(view.colours)
        clips.configure(field.privateMode)
        clips.onPrimaryClipChanged()
        val connection = currentInputConnection ?: return
        val token = generation
        val editor = AndroidEditor(connection, field.keyEvents) {
            generation == token && currentInputConnection === connection
        }
        val doc = Document(editor, field, start, end)
        prepareLanguage()
        val options = configuration ?: app.options.copy(learn = false)
        val session = Typing(doc, field, options, app.vocabulary, language) {
            typing?.let { view.render(it) }
        }
        typing = session
        session.start()
        view.render(session)
        if (field.clipboard && app.options.imagePreviews) offerImages(info, connection, session, view)
        val granted = app.microphoneResult
        app.microphoneResult = null
        if (field.recognition && granted != null) {
            if (granted) view.message("Tap the microphone to start")
            else view.message("Microphone off · App permissions") {
                val details = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(details)
                } catch (_: android.content.ActivityNotFoundException) {
                    view.message("Check microphone access in Settings")
                }
            }
        }
    }

    private fun offerImages(info: EditorInfo, connection: InputConnection, session: Typing, view: Keyboard) {
        fun live() = typing === session && currentInputConnection === connection &&
            keyboard === view && !view.showingPanel

        clips.watchImages(info) { bitmap ->
            if (typing !== session) return@watchImages
            view.imagePreview(bitmap, dismiss = clips::dismissImage) {
                if (bitmap == null) return@imagePreview
                order.tap {
                    if (!live()) return@tap
                    session.cancelPending()
                    clips.pasteImage(bitmap, connection, ::live) { ok ->
                        if (!ok) view.message("Image couldn’t be pasted")
                    }
                }
            }
        }
    }

    private fun preferencesChanged() {
        if (!app.ready) return
        clips.configure(field.privateMode)
        val pack = speechPack
        if (pack != null && (pack !in app.installed || configuration?.speech != app.options.speech ||
            configuration?.keepSeconds != app.options.keepSeconds)) {
            speechPack = null
            if (voice.active) {
                closePanel(discardSpeech = false)
                keyboard?.message("Check voice model") { open("models") }
            }
            voice.release()
        }
        if (typing == null) return
        val requested = microphoneRequested
        if (configuration != app.options) {
            currentInputEditorInfo?.let { begin(it) }
        } else prepareLanguage()
        if (requested) microphone()
    }

    private fun stopSession(detached: Boolean = false) {
        microphoneRequested = false
        // Leaving a field ends capture without undoing words already
        // entered or consulting a possibly different input connection.
        typing?.close(keepChoice = !detached && speechInput == null && app.options.learn)
        speechInput = null
        typing = null
        app.savePendingChoices()
        generation++
        panelVersion++
        clips.stopImages()
        clips.dismiss()
        order.clear()
        language.cancel()
        voice.cancel()
        keyboard?.endSession()
        main.removeCallbacks(release)
        main.postDelayed(release, 120_000)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopSession()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        stopSession()
        field = Field()
        clips.configure(false)
        super.onFinishInput()
    }

    override fun onWindowHidden() {
        stopSession()
        super.onWindowHidden()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (typing == null) currentInputEditorInfo?.let { begin(it) }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        start = newSelStart
        end = newSelEnd
        if (typing?.selectionChanged(newSelStart, newSelEnd) == true) {
            microphoneRequested = false
            keyboard?.clearNotice()
            order.clear()
            language.cancelSwipe()
            if (voice.active) closePanel()
            typing?.let { keyboard?.render(it) }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            clips.dismissImage()
            if (voice.active && level == TRIM_MEMORY_RUNNING_CRITICAL) {
                closePanel(discardSpeech = false)
                keyboard?.message("Not enough memory for dictation")
            }
            if (!voice.active) voice.release()
            if (typing == null) language.release()
            emojis = null
        }
    }

    override fun onDestroy() {
        app.removeObserver(observe)
        // Android can synchronously finish the view and input here. Their
        // callbacks still need the clipboard, language and voice workers.
        super.onDestroy()
        stopSession()
        main.removeCallbacksAndMessages(null)
        keyboard = null
        language.close()
        voice.close()
        clips.close()
    }

    // Show Shift immediately. Capture its state with each edit, since a
    // pending swipe can delay the edit until after the finger lifts.
    override fun holdShift(held: Boolean) {
        typing?.holdShift(held)
    }

    override fun key(key: Key, x: Float, y: Float, time: Long) {
        microphoneRequested = false
        val view = keyboard ?: return
        val held = typing?.shiftHeld == true
        clips.dismissImage()
        view.clearNotice()
        when (key.action) {
            Action.ABC -> view.keys.show(Page.ABC)
            Action.SYMBOLS -> view.keys.show(Page.SYMBOLS)
            Action.MORE -> view.keys.show(Page.MORE)
            Action.NONE -> Unit
            else -> order.tap {
                val session = typing ?: return@tap
                when (key.action) {
                    Action.SHIFT -> session.shift(time)
                    Action.SPACE -> {
                        session.type(" ", time, held = held)
                        if (view.keys.page == Page.SYMBOLS || view.keys.page == Page.MORE) view.keys.show(Page.ABC)
                    }
                    Action.DELETE -> session.backspace()
                    Action.ENTER -> session.enter(time)
                    else -> session.type(key.label, time, x, y, held)
                }
            }
        }
    }

    override fun alternate(text: String) {
        keyboard?.clearNotice()
        clips.dismissImage()
        val held = typing?.shiftHeld == true
        order.tap { typing?.type(text, SystemClock.uptimeMillis(), held = held) }
    }
    override fun caps() = order.tap { typing?.caps() }
    override fun choose(word: String) = order.tap { typing?.choose(word) }
    override fun move(steps: Int, selecting: Boolean) {
        keyboard?.clearNotice()
        order.tap { typing?.move(steps, selecting) }
    }
    override fun delete(count: Int) {
        keyboard?.clearNotice()
        order.tap { typing?.deleteWords(count) }
    }

    override fun gesture(path: Gesture) {
        microphoneRequested = false
        val view = keyboard ?: return
        val held = typing?.shiftHeld == true
        view.clearNotice()
        clips.dismissImage()
        if (Pack.SWIPE !in app.installed) {
            if (app.storage.isEmpty()) view.message("Checking local models…") { open("models") }
            else view.message("Set up swipe typing") { open("models") }
            return
        }
        order.swipe(loading = { language.openingSwipe }, start = { done ->
            val session = typing
            if (session == null) {
                done()
            } else {
                val loading = language.openingSwipe
                language.prepare(app.options.language, session.field.personal)
                if (loading) view.message("Opening swipe model…")
                session.wordSwipe(path, held) { ok ->
                    if (loading && typing === session) view.clearNotice()
                    if (!ok && typing === session) view.message("Try again or check swipe model") { open("models") }
                    done()
                }
            }
        }, timedOut = { modelDeadline ->
            language.cancelSwipe(reopen = modelDeadline)
            typing?.cancelPending()
            view.message("Swipe took too long")
        })
    }

    override fun removeSuggestion(word: String) {
        val session = typing ?: return
        if (app.ready && session.field.personal && word in session.choices) session.forget(word)
    }

    override fun settings() = open("home")

    private fun open(page: String) {
        startActivity(Intent(this, Settings::class.java).putExtra("section", page)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    private fun closePanel(discardSpeech: Boolean = true) {
        panelVersion++
        microphoneRequested = false
        clips.dismiss()
        voice.cancel()
        val resume = speechInput?.cancel(discardSpeech)
        speechInput = null
        keyboard?.closePanel()
        if (resume == true) order.finishSpeech() else if (resume == false) order.clear()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && keyboard?.cancelDrag() == true) return true
        if (keyCode == KeyEvent.KEYCODE_BACK && keyboard?.showingPanel == true) {
            if (keyboard?.backInEmoji() == true) return true
            closePanel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun emoji() {
        if (speechInput != null) {
            order.tap { emoji() }
            return
        }
        val view = keyboard ?: return
        val session = typing ?: return
        if (session.field.sensitive) return
        clips.dismissImage()
        val recent = if (app.ready) app.recentEmoji.forField(session.field, app.options) else null
        val id = ++panelVersion
        val panel = EmojiPanel(this, view.colours, app.options.feedback, recent,
            type = { value -> order.tap {
                if (typing === session && session.insert(value)) recent?.record(value)
            } }, back = ::closePanel, delete = { order.tap { session.backspace() } })
        view.show(panel)
        emojis?.let { panel.load(it); return }
        app.modelWorker.execute {
            val paint = Paint()
            val groups = assets.open("emoji-test.txt").use { readEmoji(it, paint::hasGlyph) }
            main.post {
                if (id == panelVersion) {
                    emojis = groups
                    panel.load(groups)
                }
            }
        }
    }

    override fun clipboard() {
        val view = keyboard ?: return
        val session = typing ?: return
        if (!session.field.clipboard) return
        val id = ++panelVersion
        val panel = ClipboardPanel(this, view.colours, app.options.history,
            back = ::closePanel, settings = { open("clipboard") },
            clear = { app.history.clear(); clipboard() },
            paste = { entry ->
                clips.paste(entry) { text ->
                    if (typing === session && panelVersion == id) {
                        closePanel()
                        order.tap { session.insert(text) }
                    }
                }
            })
        view.show(panel)
        clips.panel { entries -> if (id == panelVersion) panel.show(entries) }
    }

    override fun microphone() {
        val view = keyboard ?: return
        val session = typing ?: return
        if (!session.field.recognition || view.showingPanel) return
        microphoneRequested = !app.ready || (app.storage.isEmpty() && !app.storageError)
        if (microphoneRequested) {
            view.message("Checking local models…")
            return
        }
        val pack = app.options.engine(app.installed)
        if (pack == null) {
            view.message(if (app.storageError) "Check local models" else "Install a voice model") { open("models") }
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, MicrophonePermission::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        // Do not throw away a swipe that is still ahead of this tap.
        order.tap {
            if (typing === session && keyboard === view && !view.showingPanel) record(view, session, pack)
        }
    }

    private fun record(view: Keyboard, session: Typing, pack: Pack) {
        clips.dismissImage()
        val input = session.beginSpeech()
        speechInput = input
        val stop = { if (speechInput === input) voice.stop() }
        val panel = VoiceStrip(this, view.colours, pack.title,
            cancel = { if (speechInput === input) closePanel() }, stop = stop)
        panel.mode(input.live)
        view.show(panel, inStrip = true)
        // The inventory may flag a damaged first choice while the
        // inference worker is opening a different local pack.
        speechPack = null
        voice.start(pack, app.options.silenceSeconds, app.options.keepSeconds, object : VoiceEvents {
            override fun using(pack: Pack) {
                speechPack = pack
                panel.using(pack.title)
            }
            override fun listening() = panel.listen()
            override fun transcribing() = panel.working()
            override fun level(volume: Float) = panel.meter(volume)
            override fun segment(text: String, final: Boolean, following: String) {
                if (!input.segment(text, final, following)) return problem("Dictation stopped. Check the text.")
                if (input.live) view.keys.case(session.upper, session.locked)
                else if (!final) {
                    voice.stopPreviews()
                    panel.mode(false)
                }
            }
            override fun complete() {
                if (typing !== session || speechInput !== input) return
                if (!input.finish()) return problem("Check the text and cursor.")
                speechInput = null
                view.closePanel()
                order.finishSpeech()
            }
            override fun problem(message: String) {
                if (speechInput !== input) return
                closePanel(discardSpeech = false)
                view.message(message)
            }
        }, previews = input.live, alternatives = app.options.voiceModels(app.installed))
        order.speech(stop)
    }
}
