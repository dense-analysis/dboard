// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import org.dboard.models.BadModel
import org.dboard.models.Pack
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

internal interface AudioStream : AutoCloseable {
    fun read(frame: ShortArray): Boolean
    fun stop()
}

internal interface VoiceEvents {
    fun using(pack: Pack) = Unit
    fun listening()
    fun level(volume: Float)
    /** A final closes this window. Words already seen beyond a continuous
     * cut can remain visible as the first partial of the next window. */
    fun segment(text: String, final: Boolean, following: String)
    fun transcribing()
    fun complete()
    fun problem(message: String)
}

internal class MemoryShortage : Exception()

/** The capture thread never waits for inference. Final windows cannot overtake each other. */
internal class Dictation(
    private val open: (Pack) -> Decoder,
    private val stream: () -> AudioStream,
    private val dispatch: (() -> Unit) -> Unit,
) : AutoCloseable {
    private enum class Pass { PREVIEW, PAUSE, CUT, STOP }
    private data class Preview(val samples: Int, val text: String)

    private val capture = Executors.newSingleThreadExecutor()
    private val inference = ScheduledThreadPoolExecutor(1).apply {
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
        removeOnCancelPolicy = true
    }
    private val stopping = Executors.newSingleThreadExecutor()
    @Volatile private var current: Recording? = null
    private var cached: Decoder? = null
    private var cachedPack: Pack? = null
    private var expiry: java.util.concurrent.ScheduledFuture<*>? = null

    val active get() = current != null

    fun start(
        pack: Pack, silence: Int, keepSeconds: Int, events: VoiceEvents, previews: Boolean = true,
        alternatives: List<Pack> = emptyList(),
    ) {
        require(pack.isSpeech)
        cancel()
        val models = (listOf(pack) + alternatives.filter { it.isSpeech }).distinct()
        val job = Recording(models, silence, keepSeconds, events, previews)
        current = job
        inference.execute { job.prepare() }
        capture.execute { job.listen() }
    }

    fun stop() {
        current?.let {
            if (it.stopped) return
            it.stopped = true
            it.events.transcribing()
            stopping.execute { it.stopInput() }
        }
    }

    fun stopPreviews() {
        current?.tryPreview = false
    }

    fun cancel() {
        val job = current ?: return
        current = null
        job.stopped = true
        stopping.execute { job.abort() }
        inference.execute {
            job.forget()
            unload()
        }
    }

    fun release() {
        cancel()
        inference.execute { unload() }
    }

    private fun unload() {
        expiry?.cancel(false)
        expiry = null
        cachedPack = null
        val old = cached
        cached = null
        old?.close()
    }

    override fun close() {
        release()
        capture.execute { inference.shutdown() }
        capture.shutdown()
        stopping.shutdown()
    }

    private inner class Recording(
        val models: List<Pack>, val silence: Int, val keepSeconds: Int, val events: VoiceEvents,
        previews: Boolean,
    ) {
        @Volatile var stopped = false
        @Volatile private var input: AudioStream? = null
        @Volatile private var engine: Decoder? = null
        @Volatile private var pack = models.first()
        @Volatile var tryPreview = previews
        private val pending = AtomicInteger()
        private val failed = AtomicBoolean()
        private var hasText = false
        @Volatile private var preview: Preview? = null
        private val live get() = current === this
        private fun emit(block: VoiceEvents.() -> Unit) = dispatch { if (live && !failed.get()) events.block() }

        fun prepare() = protect("Could not open model. Check the installation.") {
            expiry?.cancel(false)
            // Capture runs independently. Its queued windows can use the
            // next installed model without starting another recording.
            // Never switch decoders after a window has been consumed.
            for ((index, choice) in models.withIndex()) {
                if (!live || failed.get()) return@protect
                if (cachedPack != choice) unload()
                val decoder = try {
                    val candidate = cached ?: open(choice).also { cached = it; cachedPack = choice }
                    candidate.reset()
                    candidate
                } catch (error: Throwable) {
                    if (index == models.lastIndex || error is SecurityException || error is InterruptedException ||
                        error !is Exception && error !is LinkageError) throw error
                    unload()
                    continue
                }
                pack = choice
                engine = decoder
                emit { using(choice) }
                return@protect
            }
        }

        fun listen() = protect("Microphone unavailable. Check permission or other recorders.") {
            val parts = Segments(silence)
            val frame = ShortArray(Segments.FRAME)
            var lastPreviewSize = 0
            try {
                if (stopped) { finish(hasSpeech = false); return@protect }
                VoiceDetector().use { vad ->
                    stream().use { microphone ->
                        input = microphone
                        if (!stopped) emit { listening() }
                        var packets = 0
                        while (live && !stopped) {
                            if (!microphone.read(frame)) {
                                // A route change can end a recording mid-word.
                                // Finalise audio already spoken, without reopening
                                // a recorder behind the user's back.
                                if (stopped || !live || parts.hasSpeech) break
                                error("Audio input ended")
                            }
                            if (++packets % 4 == 0) {
                                val volume = frame.maxOf { abs(it.toInt()) } / 32768f
                                emit { level(volume) }
                            }
                            val segment = parts.append(frame, vad.speech(frame))
                            if (segment != null) {
                                lastPreviewSize = 0
                                enqueue(segment, if (parts.atPause) Pass.PAUSE else Pass.CUT)
                            }
                            if (parts.shouldStop) break
                            if (tryPreview && engine != null && pending.get() == 0) {
                                parts.preview(fast = !pack.isWhisper, retryBlank = preview?.text == "")?.let {
                                    lastPreviewSize = it.size
                                    enqueue(it, Pass.PREVIEW)
                                }
                            }
                        }
                    }
                }
                if (live && !failed.get()) {
                    parts.finish()?.let {
                        // Don't make Stop wait for an obsolete preview and
                        // then a second pass over the rest of the audio.
                        if (lastPreviewSize != 0 && lastPreviewSize != it.size && pending.get() > 0) {
                            runCatching { engine?.interruptPreview() }
                        }
                        enqueue(it, Pass.STOP)
                    }
                    finish(parts.hasSpeech)
                }
            } finally {
                input = null
                parts.clear()
                frame.fill(0)
            }
        }

        fun stopInput() {
            runCatching { input?.stop() }
        }

        fun abort() {
            stopInput()
            runCatching { engine?.cancel() }
        }

        fun forget() {
            engine = null
            preview = null
        }

        private fun enqueue(audio: FloatArray, pass: Pass) {
            if (!live || pending.incrementAndGet() > 16) {
                audio.fill(0f)
                if (live) fail("Speech is falling behind. Try a smaller model.")
                return
            }
            inference.execute {
                try {
                    protect("Recognition failed. Check the text.") {
                        val final = pass != Pass.PREVIEW
                        if (!final && (!tryPreview || stopped || pending.get() > 1)) return@protect
                        val decoder = checkNotNull(engine)
                        // Samples only append inside one window. A pause or
                        // Stop resets the engine, so an identical full pass
                        // needs no second decode to advance its state.
                        val prior = preview
                        val reuse = prior?.takeIf {
                            (pass == Pass.PAUSE || pass == Pass.STOP) && it.samples == audio.size
                        }
                        preview = null
                        val text = try {
                            reuse?.text ?: decoder.decode(audio, final).trim()
                        } catch (error: Exception) {
                            if (final) throw error
                            // Speculative decoding never advances engine state.
                            // Keep recording if a short window was rejected.
                            tryPreview = false
                            return@protect
                        }
                        // A cut can be queued before the chosen model opens.
                        if (live && (pass == Pass.PAUSE || pass == Pass.CUT && pack.resetOnCut)) decoder.reset()
                        if (!final && decoder.reusablePreview) preview = Preview(audio.size, text)
                        if (!final && (stopped || text.isEmpty() || !tryPreview)) return@protect
                        val part = if (hasText && text.isNotEmpty() && text.first() !in punctuation) " $text" else text
                        if (final && text.isNotEmpty()) hasText = true
                        val following = if (pass == Pass.CUT && prior != null && prior.samples > audio.size)
                            afterCut(prior.text, text) else ""
                        // Publish in decoder order. The editor owns the words
                        // already sent. Stop must never replay a transcript.
                        emit { segment(part, final, following) }
                    }
                } finally {
                    audio.fill(0f)
                    pending.decrementAndGet()
                }
            }
        }

        private fun finish(hasSpeech: Boolean) {
            // A tap immediately after the microphone may have interrupted
            // model loading before anyone spoke. Release queued keys now.
            if (!hasSpeech && engine == null) return fail("No speech detected.")
            if (!stopped) {
                stopped = true
                emit { transcribing() }
            }
            inference.execute {
                protect("Could not finish dictation.") {
                    engine?.reset()
                    forget()
                    if (keepSeconds == 0) unload() else {
                        expiry = inference.schedule({ unload() }, keepSeconds.toLong(), TimeUnit.SECONDS)
                    }
                    dispatch {
                        if (!live || failed.get()) return@dispatch
                        current = null
                        if (hasText) events.complete() else events.problem("No speech detected.")
                    }
                }
            }
        }

        private fun fail(message: String) {
            stopped = true
            // A recording error can coincide with a failed model load. The first
            // terminal callback owns cancellation, including while the UI is busy.
            if (!failed.compareAndSet(false, true)) return
            dispatch {
                if (live) {
                    cancel()
                    events.problem(message)
                }
            }
        }

        private inline fun protect(fallback: String, run: () -> Unit) {
            if (!live || failed.get()) return
            try {
                run()
            } catch (_: MemoryShortage) {
                fail("Not enough memory. Try a smaller model.")
            } catch (_: OutOfMemoryError) {
                fail("Not enough memory. Try a smaller model.")
            } catch (_: BadModel) {
                fail("Model damaged. Check Local models.")
            } catch (_: LinkageError) {
                fail("Recognition library unavailable.")
            } catch (_: Exception) {
                fail(fallback)
            }
        }
    }

    private val punctuation = setOf('.', ',', ':', ';', '!', '?', '’', '\'')
}

/** A quiet split can precede the end of the last preview by several
 * words. Keep them provisional only if the whole confirmed prefix agrees,
 * allowing changes in case and punctuation. Never guess at a repeated word. */
internal fun afterCut(preview: String, confirmed: String): String {
    val words = word.findAll(preview).iterator()
    var end = 0
    for (match in word.findAll(confirmed)) {
        if (!words.hasNext()) return ""
        val previous = words.next()
        if (!previous.value.equals(match.value, ignoreCase = true)) return ""
        end = previous.range.last + 1
    }
    if (end == 0 || !words.hasNext()) return ""
    // Never skip a word fragment to reach the next space, for example
    // if the decoder split "ice-cream" after "ice".
    val start = preview.indexOf(' ', end)
    return if (start in end until words.next().range.first) preview.substring(start) else ""
}

private val word = Regex("[\\p{L}\\p{M}\\p{N}'’]+")
