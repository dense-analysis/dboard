// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.clipboard

import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.provider.Settings
import android.text.Spanned
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.dboard.DBoardApp
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

internal fun ClipDescription.sensitive(): Boolean {
    val key = "android.content.extra.IS_SENSITIVE"
    return extras?.let { it.containsKey(key) && it[key] != false } == true
}

internal fun plain(clip: ClipData): PlainClip? {
    val description = clip.description
    if (clip.itemCount != 1 || description.mimeTypeCount != 1 ||
        description.getMimeType(0) != ClipDescription.MIMETYPE_TEXT_PLAIN) return null
    if (description.sensitive()) return null
    if (Build.VERSION.SDK_INT >= 31 && description.isStyledText) return null
    val item = clip.getItemAt(0)
    if (item.intent != null || item.uri != null || item.htmlText != null) return null
    val text = item.text ?: return null
    if (text !is String && (text !is Spanned || text.getSpans(0, text.length, Any::class.java).isNotEmpty())) return null
    if (text.length !in 1..131072) return null
    return PlainClip(text.toString(), description.timestamp)
}

class SystemClipboard(private val app: DBoardApp) : AutoCloseable, ClipboardManager.OnPrimaryClipChangedListener {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val epoch = AtomicLong()
    private val changes = AtomicLong()
    private val manager = app.getSystemService(ClipboardManager::class.java)!!
    private val images = ClipboardImages(manager, app.contentResolver, main, ::defaultIme)
    private var registered = false
    private var private = false
    private var current = ClipOptions(false, false, 60)
    private var panel: ((List<String>) -> Unit)? = null
    private val refresh = Runnable { if (panel != null) collect(true) }
    private val core = ClipboardCore(object : ClipAccess {
        override fun read(): PlainClip? {
            // Avoid acquiring URI grants when only text processing is active.
            val description = manager.primaryClipDescription ?: return null
            if (!description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || description.sensitive()) return null
            return manager.primaryClip?.let(::plain)
        }
        override fun replace(source: PlainClip, value: String, live: () -> Boolean): Boolean {
            val latest = manager.primaryClip ?: return false
            if (plain(latest) != source) return false
            val copy = ClipDescription(latest.description)
            latest.description.extras?.let { copy.extras = PersistableBundle(it) }
            if (!live()) return false
            manager.setPrimaryClip(ClipData(copy, ClipData.Item(value)))
            return true
        }
    }, app.history)

    fun configure(privateMode: Boolean) {
        if (private && !privateMode) app.history.pause()
        val options = app.options
        val next = ClipOptions(options.clean, options.history && !privateMode, options.expiryMinutes)
        if (next == current && private == privateMode && registered == shouldListen()) return
        epoch.incrementAndGet()
        private = privateMode
        current = next
        if (privateMode) images.stop()
        listen()
        if (registered) onPrimaryClipChanged()
    }

    private fun shouldListen() = app.ready && !private && (current.clean || current.save || images.watching)

    private fun listen() {
        val enabled = shouldListen()
        if (enabled != registered) {
            if (enabled) manager.addPrimaryClipChangedListener(this)
            else manager.removePrimaryClipChangedListener(this)
            registered = enabled
        }
    }

    override fun onPrimaryClipChanged() {
        if (!registered || private) return
        if (current.clean || current.save || panel != null) collect(panel != null)
        images.refresh()
    }

    fun watchImages(info: EditorInfo, show: (Bitmap?) -> Unit) {
        if (private || !app.ready) return
        images.watch(info.contentMimeTypes, show)
        listen()
        images.refresh()
    }

    fun stopImages() {
        images.stop()
        listen()
    }

    fun dismissImage() = images.dismiss()

    fun pasteImage(bitmap: Bitmap, connection: InputConnection, live: () -> Boolean, done: (Boolean) -> Unit) {
        if (!private) images.paste(bitmap, connection, live, done)
    }

    private fun defaultIme(): Boolean {
        val selected = Settings.Secure.getString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        return selected?.let(ComponentName::unflattenFromString)?.packageName == app.packageName
    }

    fun panel(done: (List<String>) -> Unit) {
        if (private || !app.ready) return
        panel = done
        collect(true)
    }

    fun dismiss() {
        main.removeCallbacks(refresh)
        panel = null
    }

    private fun collect(explicit: Boolean) {
        val token = epoch.get()
        val seq = changes.incrementAndGet()
        val options = current
        val showing = panel != null
        worker.execute {
            fun valid() = token == epoch.get()
            if (!valid() || seq != changes.get()) return@execute
            val allowed = runCatching { defaultIme() }.getOrDefault(false)
            val text = if (allowed) core.collect(options, explicit, ::valid) else null
            val history = if (showing && allowed && options.save) app.history.entries(options.minutes) else emptyList()
            main.post {
                if (!valid()) return@post
                app.scheduleExpiry()
                if (showing && panel != null && seq == changes.get()) {
                    panel?.invoke((listOfNotNull(text) + history).distinct())
                    main.removeCallbacks(refresh)
                    app.history.expire(options.minutes)?.let { main.postDelayed(refresh, it + 1) }
                }
            }
        }
    }

    fun paste(entry: String, done: (String) -> Unit) {
        if (private) return
        val token = epoch.get()
        val options = current
        worker.execute {
            if (!runCatching { defaultIme() }.getOrDefault(false)) return@execute
            val value = core.paste(entry, options) { token == epoch.get() }
            main.post {
                if (token != epoch.get() || private) return@post
                app.scheduleExpiry()
                if (value != null) done(value) else if (panel != null) collect(true)
            }
        }
    }

    override fun close() {
        dismiss()
        images.close()
        epoch.incrementAndGet()
        if (registered) manager.removePrimaryClipChangedListener(this)
        registered = false
        worker.shutdown()
    }
}
