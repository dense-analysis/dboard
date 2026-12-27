// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import org.dboard.clipboard.History
import org.dboard.keyboard.RecentEmoji
import org.dboard.language.Vocabulary
import org.dboard.language.WordPreferences
import org.dboard.models.Catalog
import org.dboard.models.ModelJobs
import org.dboard.models.Storage
import org.dboard.models.ModelStore
import org.dboard.models.Pack
import org.dboard.models.modelDownloads
import org.dboard.settings.Options
import java.util.concurrent.Executors

class DBoardApp : Application() {
    private val main = Handler(Looper.getMainLooper())
    val history = History().apply { pause() }
    private val expire = Runnable { scheduleExpiry() }

    fun scheduleExpiry() {
        main.removeCallbacks(expire)
        history.expire(options.expiryMinutes)?.let { main.postDelayed(expire, it + 1) }
    }
    private val preferences = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<() -> Unit>()
    private val disk by lazy { getSharedPreferences("board", MODE_PRIVATE) }
    val models by lazy { ModelStore(noBackupFilesDir.resolve("models"), Catalog(assets.open("catalog.tsv"))) }
    val downloadsAllowed by lazy {
        modelDownloads != null && checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
    }
    val modelWorker = Executors.newSingleThreadExecutor()
    val jobs = ModelJobs(this)
    var storage = emptyMap<Pack, Storage>()
        private set
    var installed = emptySet<Pack>()
        private set
    var storageError = false
        private set
    var options = Options()
        private set
    var ready = false
        private set
    var microphoneResult: Boolean? = null
    internal val recentEmoji = RecentEmoji { value ->
        preferences.execute { disk.edit().putString("emojiHistory", value).apply() }
    }
    var vocabulary = Vocabulary {}
        private set
    private var scheduled = false
    private val flushLearning = Runnable { persistLearning() }

    private fun scheduleLearning() {
        if (scheduled) return
        scheduled = main.postDelayed(flushLearning, 3000)
    }

    internal fun savePendingChoices() {
        if (scheduled) persistLearning()
    }

    // Save explicit additions and removals with their learning in a single
    // edit. Continuous typing must not postpone the next flush indefinitely.
    private fun persistLearning(words: Set<String>? = null) {
        scheduled = false
        main.removeCallbacks(flushLearning)
        val snapshot = vocabulary.preferences.snapshot()
        preferences.execute {
            val edit = disk.edit().putString("successors", snapshot.encode())
            if (words != null) edit.putStringSet("words", words)
            edit.apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences.execute {
            val saved = disk.all
            val current = Options.read(saved)
            val words = (saved["words"] as? Set<*>)?.filterIsInstance<String>().orEmpty().toSet()
            val learning = WordPreferences.load(saved["successors"] as? String, ::scheduleLearning)
            val restored = Vocabulary(learning) {
                persistLearning(it)
                changed()
            }.apply { restore(words) }
            main.post {
                options = current
                if (current.recentEmoji) recentEmoji.restore(saved["emojiHistory"] as? String)
                vocabulary = restored
                ready = true
                changed()
            }
        }
        inspectModels()
    }

    fun inspectModels(complete: () -> Unit = {}) {
        modelWorker.execute {
            val inventory = runCatching {
                Pack.entries.associateWith {
                    Storage(models.usage(it), models.catalog.size(it), models.installed(it), models.downloaded(it))
                }
            }.getOrNull()
            main.post {
                storageError = inventory == null
                if (inventory != null) {
                    storage = inventory
                    installed = inventory.filterValues { it.installed }.keys
                }
                complete()
                changed()
            }
        }
    }

    fun configure(value: Options) {
        if (!ready || options == value) return
        if (!value.learn && options.learn) {
            vocabulary.forgetEvidence()
            persistLearning()
        }
        if (!value.recentEmoji && options.recentEmoji) recentEmoji.clear()
        if (value.history && !options.history) history.pause()
        if (options.history && (!value.history || value.clean && !options.clean)) history.clear()
        val expiryChanged = value.expiryMinutes != options.expiryMinutes
        options = value
        if (expiryChanged) scheduleExpiry()
        preferences.execute {
            with(disk.edit()) {
                value.values().forEach { (key, item) ->
                    when (item) {
                        is Boolean -> putBoolean(key, item)
                        is Int -> putInt(key, item)
                        is String -> putString(key, item)
                    }
                }
                apply()
            }
        }
        changed()
    }

    fun observe(listener: () -> Unit) { listeners.add(listener) }
    fun removeObserver(listener: () -> Unit) { listeners.remove(listener) }
    private fun changed() { listeners.toList().forEach { it() } }
}
