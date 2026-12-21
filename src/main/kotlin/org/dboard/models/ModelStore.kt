// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import java.io.File
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

enum class Pack(val title: String) {
    SWIPE("English swipe"),
    PARAKEET("Parakeet-TDT 0.6B v3"),
    ULTRA("Parakeet Ultra"),
    TINY("Whisper tiny.en"),
    BASE("Whisper base.en"),
    SMALL("Whisper small.en");

    val isSpeech get() = this != SWIPE
    val isWhisper get() = this == TINY || this == BASE || this == SMALL
}

data class Part(val path: String, val bytes: Long, val hash: String)

class Catalog(input: InputStream) {
    private val parts = input.bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() }.map { row ->
            val (id, name, size, sha) = row.split('\t')
            require(name.matches(Regex("[a-zA-Z0-9._/-]+")) && !name.startsWith('/') && ".." !in name)
            require(size.toLong() > 0 && sha.matches(Regex("[0-9a-f]{64}")))
            Pack.valueOf(id) to Part(name, size.toLong(), sha)
        }.groupBy({ it.first }, { it.second })
    }

    operator fun get(pack: Pack) = parts.getValue(pack)
    fun size(pack: Pack) = get(pack).sumOf { it.bytes }
}

class BadModel : IOException("Wrong model, format or checksum")
class NoSpace : IOException("Insufficient storage")

// Bound both the compressed stream and the expanded file lengths. A DEFLATE
// stream can consume arbitrarily many empty blocks without producing a byte.
private class ArchiveInput(input: InputStream, limit: Long) : FilterInputStream(input) {
    private var remaining = limit
    override fun read(): Int {
        if (remaining <= 0) throw BadModel()
        return super.read().also { if (it >= 0) remaining-- }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining <= 0) throw BadModel()
        val allowed = minOf(remaining, length.toLong()).toInt()
        return super.read(buffer, offset, allowed).also { if (it > 0) remaining -= it }
    }
}

private fun InputStream.checkedCopy(part: Part, output: OutputStream? = null, progress: (Long) -> Unit = {}) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var count = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        count += n
        if (count > part.bytes || n == 0) throw BadModel()
        output?.write(buffer, 0, n)
        digest.update(buffer, 0, n)
        progress(count)
    }
    if (count != part.bytes || digest.digest().joinToString("") { "%02x".format(it) } != part.hash) {
        throw BadModel()
    }
}

/** One instance shared by the IME and settings. All operations run on workers. */
class ModelStore(
    private val root: File,
    val catalog: Catalog,
    private val available: () -> Long = { root.usableSpace },
) {
    // A long speech import or verification must not hold up the swipe engine.
    private class Slot {
        @Volatile var damaged = false
    }
    private val slots = Pack.entries.associateWith { Slot() }
    init {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Cannot create model directory")
        for (pack in Pack.entries) {
            stage(pack).deleteRecursively()
            val backup = backup(pack)
            if (!folder(pack).exists() && backup.exists()) move(backup, folder(pack))
            backup.deleteRecursively()
        }
    }

    private fun stage(pack: Pack) = File(root, ".install-${pack.name}")
    private fun backup(pack: Pack) = File(root, ".old-${pack.name}")
    private fun folder(pack: Pack) = File(root, pack.name)

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Cannot publish model")
    }

    fun installed(pack: Pack): Boolean = !slots.getValue(pack).damaged && catalog[pack].all { part ->
        File(folder(pack), part.path).let { it.isFile && it.length() == part.bytes }
    }

    fun usage(pack: Pack): Long = folder(pack).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun <T> open(pack: Pack, load: (File) -> T): T = synchronized(slots.getValue(pack)) {
        val dir = folder(pack)
        try {
            for (part in catalog[pack]) {
                File(dir, part.path).inputStream().use { it.checkedCopy(part) }
            }
        } catch (e: IOException) {
            slots.getValue(pack).damaged = true
            if (e is FileNotFoundException) throw BadModel()
            throw e
        }
        slots.getValue(pack).damaged = false
        load(dir)
    }

    fun remove(pack: Pack) = synchronized(slots.getValue(pack)) {
        if (!folder(pack).deleteRecursively()) throw IOException("Cannot remove model")
        slots.getValue(pack).damaged = false
    }

    fun install(pack: Pack, input: InputStream, progress: (Int) -> Unit = {}) =
        synchronized(slots.getValue(pack)) { publish(pack, input, progress) }

    private fun publish(pack: Pack, input: InputStream, progress: (Int) -> Unit) {
        val bytes = catalog.size(pack)
        if (available() < bytes + 16L * 1024 * 1024) throw NoSpace()
        val tmp = stage(pack)
        tmp.deleteRecursively()
        if (!tmp.mkdir()) throw IOException("Cannot create import directory")
        var done = 0L
        var last = -1
        fun write(part: Part, source: InputStream) {
            val file = File(tmp, part.path)
            file.parentFile!!.mkdirs()
            file.outputStream().use { output ->
                source.checkedCopy(part, output) {
                    val percent = ((done + it) * 100 / bytes).toInt()
                    if (percent != last) {
                        progress(percent)
                        last = percent
                    }
                }
                output.fd.sync()
            }
            done += part.bytes
        }
        try {
            if (pack.isWhisper) {
                write(catalog[pack].single(), input)
            } else {
                val pending = catalog[pack].associateBy { it.path }.toMutableMap()
                val dirs = pending.keys.filter { '/' in it }.map { it.substringBefore('/') + "/" }.toMutableSet()
                ZipInputStream(ArchiveInput(input, bytes + bytes / 50 + 1048576).buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory && dirs.remove(entry.name)) {
                            if (zip.read() != -1) throw BadModel()
                            continue
                        }
                        // Paths come exclusively from the trusted packaged catalogue.
                        val part = pending.remove(entry.name) ?: throw BadModel()
                        if (entry.size >= 0 && entry.size != part.bytes) throw BadModel()
                        write(part, zip)
                    }
                }
                if (pending.isNotEmpty()) throw BadModel()
            }
            val target = folder(pack)
            val old = backup(pack)
            if (target.exists()) move(target, old)
            try {
                move(tmp, target)
            } catch (e: IOException) {
                if (old.exists()) move(old, target)
                throw e
            }
            slots.getValue(pack).damaged = false
            old.deleteRecursively()
        } finally {
            tmp.deleteRecursively()
        }
    }
}
