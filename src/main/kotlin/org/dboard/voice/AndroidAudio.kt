// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.voice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.*
import org.dboard.DBoardApp
import org.dboard.models.BadModel

class MicrophonePermission : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (code == 1) {
            (application as DBoardApp).microphoneResult = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
        }
        finish()
    }
}

internal fun dictation(app: DBoardApp): Dictation {
    val ui = Handler(Looper.getMainLooper())
    return Dictation(
        open = { pack ->
            val memory = ActivityManager.MemoryInfo()
            app.getSystemService(ActivityManager::class.java)!!.getMemoryInfo(memory)
            val bytes = app.models.catalog.size(pack)
            if (memory.lowMemory || memory.availMem < memory.threshold + bytes + (192L shl 20)) {
                throw MemoryShortage()
            }
            try {
                app.models.open(pack) { loadDecoder(pack, it) }
            } catch (error: BadModel) {
                app.inspectModels()
                throw error
            }
        },
        stream = {
            check(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            try {
                Microphone(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            } catch (_: IllegalStateException) {
                // Some devices cannot start the voice processing preset.
                // Both sources require the same user-granted permission.
                Microphone(MediaRecorder.AudioSource.MIC)
            } catch (_: UnsupportedOperationException) {
                Microphone(MediaRecorder.AudioSource.MIC)
            }
        },
        dispatch = { ui.post(it) },
    )
}

@SuppressLint("MissingPermission")
private class Microphone(source: Int) : AudioStream {
    private val recorder: AudioRecord
    private var released = false

    init {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val min = AudioRecord.getMinBufferSize(16000, channel, encoding)
        check(min > 0)
        val builder = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(16000).setChannelMask(channel).build())
            .setBufferSizeInBytes(maxOf(min * 2, 16_000))
        if (Build.VERSION.SDK_INT >= 30) builder.setPrivacySensitive(true)
        recorder = builder.build()
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        } catch (error: Throwable) {
            recorder.release()
            throw error
        }
    }

    override fun read(frame: ShortArray): Boolean {
        var index = 0
        while (index < frame.size) {
            val count = recorder.read(frame, index, frame.size - index, AudioRecord.READ_BLOCKING)
            if (count <= 0) return false
            index += count
        }
        return true
    }

    @Synchronized override fun stop() {
        if (!released && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
    }

    @Synchronized override fun close() {
        if (released) return
        try {
            stop()
        } finally {
            released = true
            recorder.release()
        }
    }
}
