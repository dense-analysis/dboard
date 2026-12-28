// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import org.dboard.models.Pack
import java.io.File

internal interface Decoder : AutoCloseable {
    /** A complete preview can also supply the final text for identical
     * audio when the next operation resets the model's state. */
    val reusablePreview: Boolean get() = false
    /** May race with a speculative pass. Leave final inference intact. */
    fun interruptPreview() = Unit
    /** Clear the model's context without discarding the transcript. */
    fun reset()
    fun decode(audio: FloatArray, finalSegment: Boolean = true): String
    fun cancel()
}

// On the same disjoint 12 s windows, v3 made more errors
// with carried state. Ultra and Whisper retain context across cuts.
internal val Pack.resetOnCut get() = this == Pack.PARAKEET

internal fun loadDecoder(pack: Pack, folder: File, threads: Int = 3): Decoder = when (pack) {
    Pack.PARAKEET, Pack.ULTRA -> Parakeet(folder, threads)
    Pack.TINY, Pack.BASE, Pack.SMALL -> Whisper(folder.listFiles()!!.single(), threads)
    Pack.SWIPE -> error("Not a speech model")
}

internal object AudioNative {
    init { System.loadLibrary("dboard_audio") }
    external fun createVad(): Long
    external fun detect(handle: Long, frame: ShortArray): Int
    external fun freeVad(handle: Long)
    external fun loadWhisper(path: String): Long
    external fun transcribe(handle: Long, audio: FloatArray, threads: Int, prompt: ByteArray, frames: Int): ByteArray?
    external fun cancelWhisper(handle: Long, flag: Boolean)
    external fun freeWhisper(handle: Long)
}

internal class VoiceDetector : AutoCloseable {
    private var handle = AudioNative.createVad().also { check(it != 0L) }
    fun speech(frame: ShortArray): Boolean {
        require(frame.size == 320)
        return AudioNative.detect(handle, frame).also { check(it >= 0) } == 1
    }
    override fun close() {
        AudioNative.freeVad(handle)
        handle = 0
    }
}

internal class Whisper(file: File, private val threads: Int) : Decoder {
    private var handle = AudioNative.loadWhisper(file.absolutePath).also { check(it != 0L) }
    private var prompt = ""

    override fun reset() {
        prompt = ""
        AudioNative.cancelWhisper(handle, false)
    }

    override fun decode(audio: FloatArray, finalSegment: Boolean): String {
        val text = transcribe(audio, 0)
        if (finalSegment) prompt = "$prompt $text".takeLast(256)
        return text
    }

    internal fun transcribe(audio: FloatArray, frames: Int): String {
        val result = AudioNative.transcribe(handle, audio, threads, prompt.toByteArray(), frames)
            ?: error("Whisper stopped")
        return result.toString(Charsets.UTF_8).trim()
    }

    @Synchronized override fun cancel() = AudioNative.cancelWhisper(handle, true)
    @Synchronized override fun close() {
        AudioNative.freeWhisper(handle)
        handle = 0
        prompt = ""
    }
}
