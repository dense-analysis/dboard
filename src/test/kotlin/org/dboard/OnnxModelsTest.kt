// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import ai.onnxruntime.*
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class OnnxModelsTest {
    private fun Map<String, NodeInfo>.expect(name: String, type: OnnxJavaType, vararg shape: Long) {
        val tensor = getValue(name).info as TensorInfo
        assertEquals(name, type, tensor.type)
        assertArrayEquals(name, shape, tensor.shape)
    }

    @Test fun graphsMatchSpeechDecoder() {
        val root = System.getProperty("dboard.models").orEmpty()
        assumeTrue(root.isNotEmpty())
        val env = OrtEnvironment.getEnvironment(OrtLoggingLevel.ORT_LOGGING_LEVEL_FATAL)
        env.setTelemetry(false)
        val float = OnnxJavaType.FLOAT
        val int = OnnxJavaType.INT32
        val long = OnnxJavaType.INT64
        for (pack in listOf("parakeet", "ultra")) {
            val directory = File(root, pack)
            fun inspect(file: String, check: OrtSession.() -> Unit) {
                OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(3)
                    options.setCPUArenaAllocator(false)
                    env.createSession(directory.resolve(file).absolutePath, options).use(check)
                }
            }
            inspect("nemo128.onnx") {
                inputInfo.expect("waveforms", float, -1, -1)
                inputInfo.expect("waveforms_lens", long, -1)
                outputInfo.expect("features", float, -1, 128, -1)
                outputInfo.expect("features_lens", long, -1)
            }
            inspect("encoder-model.int8.onnx") {
                inputInfo.expect("audio_signal", float, -1, 128, -1)
                inputInfo.expect("length", long, -1)
                outputInfo.expect("outputs", float, -1, 1024, -1)
                outputInfo.expect("encoded_lengths", long, -1)
            }
            inspect("decoder_joint-model.int8.onnx") {
                inputInfo.expect("encoder_outputs", float, -1, 1024, -1)
                inputInfo.expect("targets", int, -1, -1)
                inputInfo.expect("target_length", int, -1)
                for (i in 1..2) {
                    inputInfo.expect("input_states_$i", float, 2, -1, 640)
                    outputInfo.expect("output_states_$i", float, 2, -1, 640)
                }
                outputInfo.expect("outputs", float, -1, -1, -1, 8198)
                if (pack == "ultra") assertTrue("topk_logits" in outputNames)
            }
            val vocab = directory.resolve("vocab.txt").readLines()
            assertEquals(8193, vocab.size)
            assertEquals("<blk> 8192", vocab.last())
        }
    }
}
