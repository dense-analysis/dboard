// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.editor.Document
import org.dboard.editor.Field
import org.dboard.editor.SpeechInput
import org.dboard.models.*
import org.dboard.voice.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.math.sqrt
import kotlin.system.measureNanoTime

class SpeechBenchmark {
    private val data = File(System.getProperty("dboard.speech").orEmpty())
    private val models = File(System.getProperty("dboard.models").orEmpty())
    private val limit = System.getProperty("dboard.limit")?.toIntOrNull() ?: 40
    private val selected = System.getProperty("dboard.engine").orEmpty()

    private data class Stats(var errors: Int = 0, var words: Int = 0, var seconds: Double = 0.0) {
        val first = mutableListOf<Double>()
        val final = mutableListOf<Double>()
        fun print(label: String) {
            fun median(values: List<Double>) = values.sorted()[values.size / 2]
            println("$label n=${final.size} errors=$errors words=$words WER=${100.0 * errors / words} " +
                "seconds=$seconds RTF=${final.sum() / seconds / 1000} " +
                "firstMs=${median(first)} finalMs=${median(final)}")
        }
    }

    @Test fun realAudio() {
        assumeTrue(selected.isNotEmpty())
        val pack = Pack.valueOf(selected)
        val catalog = Catalog(File("src/main/assets/catalog.tsv").inputStream())
        val dir = models.resolve(if (pack.isWhisper) "whisper" else pack.name.lowercase())
        for (part in catalog[pack]) {
            val file = dir.resolve(part.path)
            assertEquals(part.path, part.bytes, file.length())
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val bytes = ByteArray(128 * 1024)
                while (true) {
                    val n = stream.read(bytes)
                    if (n < 0) break
                    digest.update(bytes, 0, n)
                }
            }
            assertEquals(part.path, part.hash, digest.digest().joinToString("") { b -> "%02x".format(b) })
        }
        val decoder: Decoder
        val load = measureNanoTime {
            decoder = if (pack.isWhisper) Whisper(dir.resolve(catalog[pack].single().path), 3)
                      else loadDecoder(pack, dir)
        }
        println("model=$pack loadMs=${load / 1e6} bytes=${catalog.size(pack)}")
        decoder.use {
            val meeting = System.getProperty("dboard.meeting").orEmpty()
            if (meeting.isNotEmpty()) {
                conversation(it, Meeting(File(meeting)))
                return@use
            }
            val labels = data.resolve("labels.tsv").readLines().map { it.split('\t') }.groupBy { it.first() }
            val probe = System.getProperty("dboard.probe").orEmpty()
            if ("chapters" in labels) {
                assertTrue(probe == "windows" || probe == "live")
                assertEquals(setOf("chapters"), labels.keys)
            } else assertEquals(3, labels.size)
            if (probe == "context") {
                check(it is Whisper)
                context(it, labels.values.flatMap { set -> set.take(limit) })
                return@use
            }
            if (probe == "windows") {
                windows(it, labels.values.flatMap { group -> group.take(limit) })
                return@use
            }
            if (probe == "live") {
                live(pack, it, labels.values.flatMap { group -> group.take(limit) })
                return@use
            }
            if (probe.isNotEmpty()) {
                for (group in probe.split(',')) probe(it, labels.getValue(group))
                return@use
            }
            for ((group, clips) in labels) {
                for (noise in listOf(false, true)) {
                    val stats = Stats()
                    for ((_, id, text) in clips.take(limit)) {
                        val input = audio(id)
                        if (noise) addNoise(input)
                        it.reset()
                        val result = transcribe(it, listOf(input), stats)
                        val reference = words(text)
                        stats.errors += distance(reference, words(result))
                        stats.words += reference.size
                        stats.seconds += input.size / 16000.0
                    }
                    stats.print("$group noise=$noise")
                    assertTrue("No recognisable words", stats.errors < stats.words)
                }
            }
            it.reset()
            val stats = Stats()
            val clips = labels.values.flatMap { group -> group.take(minOf(6, limit)) }
            val chunks = clips.flatMap { (_, id) -> listOf(audio(id), FloatArray(16000)) }
            val result = transcribe(it, chunks, stats)
            val reference = words(clips.joinToString(" ") { row -> row[2] })
            stats.errors = distance(reference, words(result))
            stats.words = reference.size
            stats.seconds = chunks.sumOf { a -> a.size } / 16000.0
            stats.print("long")
            println(File("/proc/self/status").readLines().first { row -> row.startsWith("VmHWM:") })
        }
    }

    // Unit tests compile against Android stubs. Look up the optional
    // OpenJDK process counter on the host to include native workers.
    private fun cpuNanos() = runCatching {
        val os = Class.forName("java.lang.management.ManagementFactory")
            .getMethod("getOperatingSystemMXBean").invoke(null)
        Class.forName("com.sun.management.OperatingSystemMXBean")
            .getMethod("getProcessCpuTime").invoke(os) as Long
    }.getOrDefault(-1L)

    /** Compare the production scheduler at microphone speed with the
     * same recording decoded once, without provisional passes. */
    private fun live(pack: Pack, decoder: Decoder, clips: List<List<String>>) {
        val borrowed = object : Decoder by decoder { override fun close() = Unit }
        fun run(samples: FloatArray, paced: Boolean): Replay {
            val replay = Replay(samples, paced)
            Dictation({ borrowed }, { replay }, { it() }).use {
                it.start(pack, 0, 0, replay, previews = paced)
                check(replay.done.await(120, TimeUnit.SECONDS))
                check(replay.problem == null) { replay.problem.orEmpty() }
            }
            return replay
        }
        for ((index, clip) in clips.withIndex()) {
            val samples = audio(clip[1])
            val expected = run(samples, false).text
            val start = cpuNanos()
            val actual = run(samples, true)
            val end = cpuNanos()
            val cpuMs = if (start >= 0 && end >= start) (end - start) / 1_000_000 else null
            check(expected == actual.text) { "Final text changed on clip $index" }
            actual.checkEditor(index)
            val live = actual.changes.filter { it < actual.end }
            val gaps = live.zipWithNext { a, b -> b - a }
            val finalWords = words(actual.text)
            val remaining = distance(words(actual.beforeStop), finalWords)
            println("clip=$index end=${actual.end} first=${actual.changes.firstOrNull()} " +
                "visible=${live.size} stop=${actual.finish - actual.end} " +
                "samples=${samples.size} cpuMs=$cpuMs " +
                "words=${finalWords.size} remaining=$remaining gaps=${gaps.joinToString(",")}")
        }
    }

    private class Replay(val samples: FloatArray, val paced: Boolean) : AudioStream, VoiceEvents {
        private val editor = MemoryEditor()
        private val field = Field(multiline = true)
        private val input = SpeechInput(Document(editor, field, 0, 0), field, "", false, { true }) {}
        private val edits get() = editor.speechWrites.size + editor.replacements.size
        private val start = System.nanoTime()
        private fun elapsed() = (System.nanoTime() - start) / 1_000_000
        private var index = 0
        val done = CountDownLatch(1)
        val changes = mutableListOf<Long>()
        var text = ""
        var problem: String? = null
        @Volatile var end = 0L
        var beforeStop = ""
        var finish = 0L

        override fun read(frame: ShortArray): Boolean {
            if (index >= samples.size) {
                end = elapsed()
                return false
            }
            for (i in frame.indices) frame[i] = ((samples.getOrNull(index++) ?: 0f) * 32767).toInt().toShort()
            if (paced) {
                val deadline = start + index * 1_000_000_000L / 16_000
                while (System.nanoTime() < deadline) LockSupport.parkNanos(deadline - System.nanoTime())
            }
            return true
        }
        override fun segment(text: String, final: Boolean, following: String) {
            if (final) this.text += text
            if (!paced) return
            val before = editor.text
            check(input.segment(text, final, following))
            if (end == 0L) beforeStop = editor.text
            if (editor.text != before && editor.text.isNotBlank()) changes.add(elapsed())
        }
        fun checkEditor(clip: Int) {
            val before = edits
            check(input.finish() && edits == before && editor.text == text) {
                "Editor diverged or Stop repeated a write on clip $clip"
            }
        }
        override fun complete() {
            finish = elapsed()
            done.countDown()
        }
        override fun problem(message: String) {
            problem = message
            done.countDown()
        }
        override fun stop() = Unit
        override fun close() = Unit
        override fun listening() = Unit
        override fun transcribing() = Unit
        override fun level(volume: Float) = Unit
    }

    private fun windows(decoder: Decoder, clips: List<List<String>>) {
        val trials = listOf(12 to false, 12 to true, 18 to false, 24 to false, 24 to true)
        val results = List(trials.size) { Stats() }
        for ((_, id, text) in clips) {
            val input = audio(id)
            if (input.size < 12 * 16000) continue
            val reference = words(text)
            for ((i, trial) in trials.withIndex()) {
                decoder.reset()
                val stats = results[i]
                val result = transcribe(decoder, listOf(input), stats, trial.first, trial.second, false)
                stats.errors += distance(reference, words(result))
                stats.words += reference.size
                stats.seconds += input.size / 16000.0
            }
        }
        trials.forEachIndexed { i, (size, reset) -> results[i].print("seconds=$size reset=$reset") }
        println(File("/proc/self/status").readLines().first { it.startsWith("VmHWM:") })
    }

    private fun context(decoder: Whisper, clips: List<List<String>>) {
        // One Whisper audio position covers 20 ms. Keep the context a multiple of 64.
        for (pad in listOf(0, 100, 300, 600)) {
            val stats = Stats()
            var empty = 0
            for ((_, id, text) in clips) {
                decoder.reset()
                val samples = audio(id)
                val frames = (samples.size + 319) / 320
                val budget = if (pad == 0) 0 else minOf(1500, (frames + pad + 63) / 64 * 64)
                val result: String
                val time = measureNanoTime { result = decoder.transcribe(samples, budget) }
                val reference = words(text)
                if (result.isBlank()) empty++
                stats.first += time / 1e6
                stats.final += time / 1e6
                stats.seconds += samples.size / 16000.0
                stats.errors += distance(reference, words(result))
                stats.words += reference.size
            }
            stats.print("pad=$pad empty=$empty")
            assertTrue(stats.errors < stats.words)
        }
    }

    /** Measure the effect of preprocessing separately from windowing. Never print transcripts. */
    private fun probe(decoder: Decoder, labels: List<List<String>>) {
        val errors = IntArray(5)
        var total = 0
        var count = 0
        for ((group, id, text) in labels.take(limit)) {
            val input = audio(id)
            if (input.size > 30 * 16000) continue
            count++
            val reference = words(text)
            val trial = IntArray(errors.size)
            for (i in errors.indices) {
                decoder.reset()
                val result = if (i == 0) {
                    transcribe(decoder, listOf(input), Stats())
                } else {
                    val source = input.clone()
                    if (i >= 2) addNoise(source, listOf(60.0, 40.0, 25.0)[i - 2])
                    decoder.decode(source)
                }
                trial[i] = distance(reference, words(result))
                errors[i] += trial[i]
            }
            total += reference.size
            println("$group $id words=${reference.size} errors=${trial.joinToString()}")
        }
        println("Probe n=$count words=$total (windowed, full, 60, 40, 25 dB) " +
            "errors=${errors.joinToString()}")
    }

    private fun conversation(decoder: Decoder, meeting: Meeting) {
        val clips = meeting.clips(System.getProperty("dboard.limit")?.toIntOrNull() ?: 6)
        for (cafe in listOf(false, true)) {
            val stats = Stats()
            for ((i, clip) in clips.withIndex()) {
                val input = if (cafe) meeting.mix(clip.audio, i) else clip.audio
                decoder.reset()
                val result = transcribe(decoder, listOf(input), stats)
                val reference = words(clip.text)
                stats.errors += distance(reference, words(result))
                stats.words += reference.size
                stats.seconds += input.size / 16000.0
            }
            stats.print("AMI cafe=$cafe")
            assertTrue("No recognisable words", stats.errors < stats.words)
        }
        println(File("/proc/self/status").readLines().first { it.startsWith("VmHWM:") })
    }

    private fun audio(id: String): FloatArray {
        val buf = ByteBuffer.wrap(data.resolve("$id.f32").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(buf.remaining()).also { buf.get(it) }
    }

    private fun addNoise(audio: FloatArray, db: Double = 15.0) {
        val random = Random(42)
        val sigma = sqrt(audio.sumOf { it.toDouble() * it } / audio.size / Math.pow(10.0, db / 10))
        for (i in audio.indices) audio[i] = (audio[i] + sigma * random.nextGaussian()).toFloat().coerceIn(-1f, 1f)
    }

    private fun transcribe(
        decoder: Decoder, chunks: List<FloatArray>, stats: Stats,
        windowSeconds: Int = 12, reset: Boolean = Pack.valueOf(selected).resetOnCut, previews: Boolean = true,
    ): String {
        val start = System.nanoTime()
        var first = -1.0
        val text = StringBuilder()
        fun emit(audio: FloatArray, final: Boolean) {
            val phrase = decoder.decode(audio, final)
            if (phrase.isNotBlank() && first < 0) first = (System.nanoTime() - start) / 1e6
            if (final) text.append(' ').append(phrase)
        }
        val fast = !Pack.valueOf(selected).isWhisper
        val windows = Segments(0, windowSeconds)
        VoiceDetector().use { vad ->
            val frame = ShortArray(Segments.FRAME)
            for (clip in chunks) {
                for (base in clip.indices step frame.size) {
                    for (i in frame.indices) frame[i] = ((clip.getOrNull(base + i) ?: 0f) * 32767).toInt().toShort()
                    windows.append(frame, vad.speech(frame))?.let {
                        emit(it, true)
                        if (reset || windows.atPause) decoder.reset()
                    }
                    if (previews && first < 0) windows.preview(fast)?.let { emit(it, false) }
                }
            }
            windows.finish()?.let { emit(it, true) }
        }
        val time = (System.nanoTime() - start) / 1e6
        stats.first += if (first < 0) time else first
        stats.final += time
        return text.toString()
    }

    private fun words(text: String) = Regex("[a-z0-9]+").findAll(text.lowercase().replace("'", "").replace("’", ""))
        .map { it.value }.toList()

    private fun distance(a: List<String>, b: List<String>): Int {
        var previous = IntArray(b.size + 1) { it }
        for (i in a.indices) {
            val row = IntArray(b.size + 1)
            row[0] = i + 1
            for (j in b.indices) {
                row[j + 1] = minOf(row[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            }
            previous = row
        }
        return previous.last()
    }
}
