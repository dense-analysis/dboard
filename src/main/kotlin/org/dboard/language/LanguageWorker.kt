// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.language

import android.os.Handler
import android.os.Looper
import org.dboard.DBoardApp
import org.dboard.models.BadModel
import org.dboard.models.Pack
import org.dboard.settings.English
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface WordSource {
    fun suggest(
        typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
    )
    fun swipe(
        path: Gesture, history: List<String>, personal: Boolean, hint: String?,
        done: (List<SwipeCandidate>) -> Unit,
    )
    fun lookup(word: String, done: (Membership) -> Unit)
    fun acceptTaps(typed: String, chosen: String, taps: FloatArray) = Unit
    fun acceptSwipe(verticalError: Float) = Unit
}

/**
 * The serial queue owns both native handles. Never mutate a trie while the swipe
 * engine is using it. Only the latest ordinary suggestion can still be useful.
 */
class LanguageWorker(private val app: DBoardApp) : WordSource, AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val loader = Executors.newSingleThreadExecutor()
    private val request = AtomicLong()
    private val session = AtomicLong()
    private var desired: English? = null
    private var words = -1L
    private var enabled = false
    private var learning = false
    private var lexicon: Lexicon? = null
    @Volatile private var decoder: CompletableFuture<Swipe?>? = null
    private val reopenDecoder = AtomicBoolean()
    private val rebuildDictionary = AtomicBoolean()
    val openingSwipe get() = reopenDecoder.get() || rebuildDictionary.get() || decoder?.isDone != true
    private var misses = 0
    private var previousContext: List<String> = emptyList()
    private var predictions: NextWords? = null

    fun prepare(language: English, personal: Boolean) {
        val refresh = rebuildDictionary.getAndSet(false) || language != desired
        val vocabulary = if (personal) app.vocabulary.version else -1L
        val useModel = app.ready && (app.options.swipe || app.options.predict) && Pack.SWIPE in app.installed
        val reload = reopenDecoder.getAndSet(false) || refresh || useModel != enabled
        // Updating the personal trie forgets the tap and swipe offsets.
        val learn = personal && app.ready && app.options.learn
        val update = refresh || words != vocabulary || learning != learn
        if (!reload && !update) return
        learning = learn
        val additions = if (personal) app.vocabulary.words else emptyList()
        words = vocabulary
        enabled = useModel
        desired = language
        worker.execute {
            if (reload) releaseDecoder()
            if (refresh) releaseDictionary()
            if (useModel && decoder == null) {
                decoder = CompletableFuture.supplyAsync({
                    safely { app.models.open(Pack.SWIPE, ::Swipe) }.also { if (it == null) reopenDecoder.set(true) }
                }, loader)
            }
            if (lexicon == null) {
                lexicon = safely {
                    fun data(name: String) = app.assets.open("dictionaries/$name.gzip").use { it.readBytes() }
                    Lexicon(data("en_${language.name}_wordlist.combined"), data("context.tsv"))
                }
            }
            if (update && safely { lexicon?.personal(additions) } == null) rebuildDictionary.set(true)
        }
    }

    override fun suggest(
        typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
    ) {
        val id = request.incrementAndGet()
        val predict = app.options.predict && history.isNotEmpty()
        worker.execute {
            if (id != request.get()) return@execute
            val neural = if (predict) predictOnce(history) else null
            if (id != request.get()) return@execute
            val result = safely { lexicon?.suggest(typed, history, taps, personal, neural) } ?: return@execute
            main.post { if (id == request.get()) done(result) }
        }
    }

    override fun acceptTaps(typed: String, chosen: String, taps: FloatArray) {
        if (!learning || !app.options.learn) return
        worker.execute { safely { lexicon?.acceptTaps(typed, chosen, taps) } }
    }

    override fun acceptSwipe(verticalError: Float) {
        if (!learning || !app.options.learn) return
        worker.execute { lexicon?.swipeAim?.add(verticalError) }
    }

    private fun predictOnce(history: List<String>): NextWords? {
        if (previousContext == history) return predictions
        // A model still opening must never hold up ordinary suggestions.
        val result = safely { decoder?.getNow(null)?.predict(history) } ?: return null
        previousContext = history
        predictions = result
        return result
    }

    private fun forgetContext() {
        previousContext = emptyList()
        predictions = null
    }

    // A separator can beat the suggestions for the final letter. Checking
    // the exact spelling must neither cancel a newer request nor edit text.
    override fun lookup(word: String, done: (Membership) -> Unit) {
        val id = session.get()
        worker.execute {
            if (id != session.get()) return@execute
            val status = safely { lexicon?.membership(word) } ?: return@execute
            main.post { if (id == session.get()) done(status) }
        }
    }

    override fun swipe(
        path: Gesture, history: List<String>, personal: Boolean, hint: String?,
        done: (List<SwipeCandidate>) -> Unit,
    ) {
        val id = session.get()
        fun complete(words: List<SwipeCandidate>) {
            main.post { if (id == session.get()) done(words) }
        }
        worker.execute {
            if (id != session.get()) return@execute
            val opening = decoder ?: return@execute complete(emptyList())
            // Free the dictionary queue until the pack is ready. A deferred
            // callback may run after releaseDecoder has closed this handle.
            opening.whenCompleteAsync({ engine, _ ->
                if (id != session.get()) return@whenCompleteAsync
                if (opening !== decoder || engine == null) {
                    complete(emptyList())
                } else {
                    val result = safely { lexicon?.let { engine.recognize(it, personal, path, history, hint) } }
                    misses = if (result.isNullOrEmpty()) misses + 1 else 0
                    // A single unrecognised stroke is normal. A failed decoder
                    // or repeated empty results should not poison the session.
                    if (result == null || misses >= 3) reopenDecoder.set(true)
                    complete(result.orEmpty())
                }
            }, worker)
        }
    }

    fun cancelSwipe(reopen: Boolean = false) {
        session.incrementAndGet()
        if (reopen) reopenDecoder.set(true)
    }

    fun cancel() {
        request.incrementAndGet()
        cancelSwipe()
        worker.execute(::forgetContext)
    }

    fun release() {
        cancel()
        desired = null
        worker.execute {
            releaseDecoder()
            releaseDictionary()
        }
    }

    private fun releaseDecoder() {
        misses = 0
        forgetContext()
        decoder?.thenAccept { it?.close() }
        decoder = null
    }

    private fun releaseDictionary() {
        lexicon?.close()
        lexicon = null
    }

    override fun close() {
        release()
        worker.execute { loader.shutdown() }
        worker.shutdown()
    }

    private inline fun <T> safely(run: () -> T): T? = try {
        run()
    } catch (_: BadModel) {
        app.inspectModels()
        null
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    } catch (_: OutOfMemoryError) {
        rebuildDictionary.set(true)
        null
    }
}
