// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.app.Application
import android.os.Handler
import android.os.Looper
import org.dboard.clipboard.History
import org.dboard.keyboard.RecentEmoji
import org.dboard.language.Vocabulary
import org.dboard.models.Catalog
import org.dboard.models.ModelJobs
import org.dboard.models.Storage
import org.dboard.models.ModelStore
import org.dboard.models.Pack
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
    val modelWorker = Executors.newSingleThreadExecutor()
    val jobs = ModelJobs(this)
    var storage = emptyMap<Pack, Storage>()
        private set
    var installed = emptySet<Pack>()
        private set
    var options = Options()
        private set
    var ready = false
        private set
    var microphoneResult: Boolean? = null
    internal val recentEmoji = RecentEmoji { value ->
        preferences.execute { disk.edit().putString("emojiHistory", value).apply() }
    }
    val vocabulary = Vocabulary { words ->
        preferences.execute { disk.edit().putStringSet("words", words).apply() }
        changed()
    }

    override fun onCreate() {
        super.onCreate()
        preferences.execute {
            val saved = disk.all
            val current = Options.read(saved)
            val words = (saved["words"] as? Set<*>)?.filterIsInstance<String>().orEmpty().toSet()
            main.post {
                options = current
                if (current.recentEmoji) recentEmoji.restore(saved["emojiHistory"] as? String)
                vocabulary.restore(words)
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
            }.getOrDefault(emptyMap())
            main.post {
                storage = inventory
                installed = inventory.filterValues { it.installed }.keys
                complete()
                changed()
            }
        }
    }

    fun configure(value: Options) {
        if (!ready || options == value) return
        if (!value.learn && options.learn) vocabulary.forgetEvidence()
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
