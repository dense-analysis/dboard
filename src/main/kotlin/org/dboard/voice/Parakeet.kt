// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** CPU NeMo TDT, one worker. Only cancellation may race with decode. */
internal class Parakeet(folder: File, threads: Int) : Decoder {
    override val reusablePreview = true
    private val env = OrtEnvironment.getEnvironment(OrtLoggingLevel.ORT_LOGGING_LEVEL_FATAL)
    private val tokens = File(folder, "vocab.txt").readLines().mapIndexed { index, line ->
        check(line.substringAfterLast(' ').toInt() == index)
        line.substringBeforeLast(' ').replace('▁', ' ')
    }
    private val handles = mutableListOf<AutoCloseable>()
    private fun <T : AutoCloseable> T.own() = also { handles += it }

    private val runOptions = OrtSession.RunOptions().own()
    private val previewOptions = OrtSession.RunOptions().own()
    private val preprocessor: OrtSession
    private val encoder: OrtSession
    private val joint: OrtSession
    private val decoder: JointBuffers
    private var previous = State()

    init {
        try {
            check(tokens.size == BLANK + 1 && tokens.last() == "<blk>")
            env.setTelemetry(false)
            fun session(name: String, workers: Int): OrtSession {
                val opts = OrtSession.SessionOptions().own().apply {
                    setIntraOpNumThreads(workers)
                    setInterOpNumThreads(1)
                    setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_FATAL)
                    setMemoryPatternOptimization(false)
                    setCPUArenaAllocator(false)
                    addConfigEntry("session.intra_op.allow_spinning", "0")
                }
                return env.createSession(File(folder, name).absolutePath, opts).own()
            }
            preprocessor = session("nemo128.onnx", 1)
            encoder = session("encoder-model.int8.onnx", threads)
            joint = session("decoder_joint-model.int8.onnx", 1)
            decoder = JointBuffers()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun reset() {
        runOptions.setTerminate(false)
        previewOptions.setTerminate(false)
        previous = State()
    }

    @Synchronized override fun interruptPreview() {
        if (handles.isNotEmpty()) previewOptions.setTerminate(true)
    }

    @Synchronized override fun cancel() {
        interruptPreview()
        if (handles.isNotEmpty()) runOptions.setTerminate(true)
    }

    @Synchronized override fun close() {
        handles.asReversed().forEach { it.close() }
        handles.clear()
        previous = State()
    }

    override fun decode(audio: FloatArray, finalSegment: Boolean): String {
        require(audio.size in 1..480000)
        val options = if (finalSegment) runOptions else previewOptions
        val size = audio.size.toLong()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(audio), longArrayOf(1, size)).use { waveform ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(size)), longArrayOf(1)).use { length ->
                val input = mapOf("waveforms" to waveform, "waveforms_lens" to length)
                preprocessor.run(input, options).use { features ->
                    val signal = mapOf(
                        "audio_signal" to features.tensor("features"),
                        "length" to features.tensor("features_lens")
                    )
                    encoder.run(signal, options).use { encoded ->
                        val frames = encoded.tensor("encoded_lengths").longBuffer[0].toInt()
                        return decoder.read(encoded.tensor("outputs"), frames, finalSegment, options)
                    }
                }
            }
        }
    }

    private fun OrtSession.Result.tensor(name: String) = get(name).get() as OnnxTensor

    private class State(
        val token: Int = BLANK,
        val hidden: FloatArray = FloatArray(STATE),
        val cell: FloatArray = FloatArray(STATE),
        val skip: Int = 0,
    )

    // All fixed-shape joint inputs and outputs are backed by reusable direct buffers.
    private inner class JointBuffers {
        private val frame = floats(CHANNELS)
        private val target = bytes(4).asIntBuffer()
        private val h = floats(STATE)
        private val c = floats(STATE)
        private val nextH = floats(STATE)
        private val nextC = floats(STATE)
        private val logits = floats(BLANK + 6)
        private val stateShape = longArrayOf(2, 1, 640)
        private val inputs = mapOf(
            "encoder_outputs" to OnnxTensor.createTensor(env, frame, longArrayOf(1, 1024, 1)).own(),
            "targets" to OnnxTensor.createTensor(env, target, longArrayOf(1, 1)).own(),
            "target_length" to OnnxTensor.createTensor(env, bytes(4).asIntBuffer().put(0, 1), longArrayOf(1)).own(),
            "input_states_1" to OnnxTensor.createTensor(env, h, stateShape).own(),
            "input_states_2" to OnnxTensor.createTensor(env, c, stateShape).own(),
        )
        private val outputs = mapOf(
            "outputs" to OnnxTensor.createTensor(env, logits, longArrayOf(1, 1, 1, 8198)).own(),
            "output_states_1" to OnnxTensor.createTensor(env, nextH, stateShape).own(),
            "output_states_2" to OnnxTensor.createTensor(env, nextC, stateShape).own(),
        )

        fun read(encoded: OnnxTensor, count: Int, finalSegment: Boolean, options: OrtSession.RunOptions): String {
            val stride = encoded.info.shape.last().toInt()
            check(count in 1..stride)
            val channels = encoded.floatBuffer
            var position = previous.skip
            var token = previous.token
            h.rewind()
            c.rewind()
            h.put(previous.hidden)
            c.put(previous.cell)
            val text = StringBuilder()
            var emissions = 0
            while (position < count) {
                for (i in 0 until CHANNELS) frame.put(i, channels[i * stride + position])
                target.put(0, token)
                joint.run(inputs, emptySet(), outputs, options).close()
                val label = argmax(0, BLANK + 1)
                val duration = argmax(BLANK + 1, logits.capacity()) - BLANK - 1
                if (label != BLANK) {
                    token = label
                    val piece = tokens[label]
                    if (!piece.startsWith('<')) text.append(piece)
                    copy(nextH, h)
                    copy(nextC, c)
                    emissions++
                }
                // A zero duration permits another token on this frame. Blanks must advance.
                if (duration > 0 || label == BLANK || emissions >= 10) {
                    position += maxOf(1, duration)
                    emissions = 0
                }
            }
            if (finalSegment) {
                previous = State(token, snapshot(h), snapshot(c), position - count)
            }
            return text.toString().trim()
        }

        private fun argmax(start: Int, end: Int): Int {
            var best = start
            for (i in start + 1 until end) if (logits[i] > logits[best]) best = i
            return best
        }

        private fun copy(src: FloatBuffer, dest: FloatBuffer) {
            src.rewind()
            dest.rewind()
            dest.put(src)
        }

        private fun snapshot(source: FloatBuffer): FloatArray {
            source.rewind()
            return FloatArray(STATE).also { source.get(it) }
        }
    }

    companion object {
        private const val BLANK = 8192
        private const val CHANNELS = 1024
        private const val STATE = 2 * 640
        private fun bytes(n: Int) = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
        private fun floats(n: Int) = bytes(4 * n).asFloatBuffer()
    }
}
