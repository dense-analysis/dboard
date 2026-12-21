// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.w3c.dom.Element

/** AMI ES2004a, channels 0..3, with optional DEMAND PCAFETER noise. Host benchmark only. */
internal class Meeting(private val directory: File) {
    data class Clip(val text: String, val audio: FloatArray)
    private data class Word(val start: Double, val end: Double, val token: String)
    private val noise by lazy { wav("PCAFETER/ch01.wav") }

    fun clips(perSpeaker: Int): List<Clip> = (0..3).flatMap { channel ->
        val samples = wav("ES2004a.Headset-$channel.wav")
        val turns = turns('A' + channel)
        require(perSpeaker in 1..turns.size) { "Only ${turns.size} usable turns on channel $channel" }
        List(perSpeaker) { i ->
            val turn = turns[i * turns.size / perSpeaker]
            val start = ((turn.first().start - 0.3) * 16000).roundToInt().coerceAtLeast(0)
            val end = ((turn.last().end + 0.4) * 16000).roundToInt().coerceAtMost(samples.size)
            Clip(turn.joinToString(" ") { it.token }, samples.copyOfRange(start, end))
        }
    }

    private fun turns(speaker: Char): List<List<Word>> {
        val xml = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(directory.resolve("words/ES2004a.$speaker.words.xml"))
        val elements = xml.getElementsByTagName("w")
        val turns = mutableListOf<List<Word>>()
        var phrase = mutableListOf<Word>()
        fun end() {
            if (phrase.size >= 6 && phrase.last().end - phrase.first().start in 3.0..11.0) turns.add(phrase)
            phrase = mutableListOf()
        }
        for (i in 0 until elements.length) {
            val w = elements.item(i) as Element
            if (w.getAttribute("punc") == "true") continue
            val start = w.getAttribute("starttime").toDoubleOrNull() ?: continue
            val finish = w.getAttribute("endtime").toDoubleOrNull() ?: continue
            if (phrase.isNotEmpty() && (start - phrase.last().end > 0.85 || finish - phrase.first().start > 11)) end()
            phrase.add(Word(start, finish, w.textContent))
        }
        end()
        return turns
    }

    // Both corpus releases use a canonical 44-byte mono PCM header.
    private fun wav(path: String): FloatArray {
        val file = directory.resolve(path)
        require(file.length() in 44..64 * 1024 * 1024L)
        val bytes = file.readBytes()
        fun tag(i: Int) = String(bytes, i, 4, Charsets.US_ASCII)
        val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(tag(0) == "RIFF" && tag(8) == "WAVE" && tag(12) == "fmt " && tag(36) == "data")
        require(pcm.getShort(20).toInt() == 1 && pcm.getShort(22).toInt() == 1 && pcm.getInt(24) == 16000)
        require(pcm.getShort(34).toInt() == 16 && pcm.getInt(40) == bytes.size - 44)
        pcm.position(44)
        val data = pcm.asShortBuffer()
        return FloatArray(data.remaining()) { data.get() / 32768f }
    }

    fun mix(input: FloatArray, index: Int): FloatArray {
        val room = noise
        val start = (index * 11 * 16000) % (room.size - input.size)
        val cafe = room.copyOfRange(start, start + input.size)
        val dc = cafe.average().toFloat()
        for (i in cafe.indices) cafe[i] -= dc
        fun energy(audio: FloatArray) = audio.sumOf { it.toDouble() * it }
        val scale = sqrt(energy(input) / (energy(cafe) * 31.6227766017)).toFloat()
        return FloatArray(input.size) { (input[it] + scale * cafe[it]).coerceIn(-1f, 1f) }
    }
}
