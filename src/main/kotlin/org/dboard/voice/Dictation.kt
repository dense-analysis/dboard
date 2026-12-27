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
    fun draft(text: String, final: Boolean)
    fun transcribing()
    fun complete(text: String)
    fun problem(message: String)
}

internal class MemoryShortage : Exception()

/** The capture thread never waits for inference. Final windows cannot overtake each other. */
internal class Dictation(
    private val open: (Pack) -> Decoder,
    private val stream: () -> AudioStream,
    private val dispatch: (() -> Unit) -> Unit,
) : AutoCloseable {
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
        val previews: Boolean,
    ) {
        @Volatile var stopped = false
        @Volatile private var input: AudioStream? = null
        @Volatile private var engine: Decoder? = null
        @Volatile private var pack = models.first()
        @Volatile private var tryPreview = previews
        private val pending = AtomicInteger()
        private val failed = AtomicBoolean()
        private val confirmed = StringBuilder()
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
            try {
                if (stopped) { finish(); return@protect }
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
                            if (segment != null) enqueue(segment, true, parts.atPause)
                            if (parts.shouldStop) break
                            if (tryPreview && engine != null && pending.get() == 0) {
                                parts.preview(fast = !pack.isWhisper)?.let { enqueue(it, false) }
                            }
                        }
                    }
                }
                if (live && !failed.get()) {
                    parts.finish()?.let { enqueue(it, true) }
                    finish()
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
            confirmed.clear()
        }

        private fun enqueue(audio: FloatArray, final: Boolean, atPause: Boolean? = null) {
            if (!live || pending.incrementAndGet() > 16) {
                audio.fill(0f)
                if (live) fail("Speech is falling behind. Try a smaller model.")
                return
            }
            inference.execute {
                try {
                    protect("Transcription failed. Try again.") {
                        if (!final && (stopped || pending.get() > 1)) return@protect
                        val decoder = checkNotNull(engine)
                        val text = try {
                            decoder.decode(audio, final).trim()
                        } catch (error: Exception) {
                            if (final) throw error
                            // Speculative decoding never advances engine state.
                            // Keep recording if a short window was rejected.
                            tryPreview = false
                            return@protect
                        }
                        // A cut can be queued before the chosen model opens.
                        if (atPause != null && (atPause || pack.resetOnCut) && live) decoder.reset()
                        val gap = if (confirmed.isEmpty() || text.isEmpty() || text.first() in punctuation) "" else " "
                        val part = gap + text
                        if (final) confirmed.append(part)
                        // Send only the new window. No truncated transcript
                        // is ever treated as the start of a new recording.
                        if (previews) emit { draft(part, final) }
                    }
                } finally {
                    audio.fill(0f)
                    pending.decrementAndGet()
                }
            }
        }

        private fun finish() {
            stopped = true
            emit { transcribing() }
            inference.execute {
                protect("Could not finish dictation.") {
                    val text = confirmed.toString().trim()
                    engine?.reset()
                    forget()
                    if (keepSeconds == 0) unload() else {
                        expiry = inference.schedule({ unload() }, keepSeconds.toLong(), TimeUnit.SECONDS)
                    }
                    dispatch {
                        if (!live || failed.get()) return@dispatch
                        current = null
                        if (text.isEmpty()) events.problem("No speech detected.") else events.complete(text)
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
