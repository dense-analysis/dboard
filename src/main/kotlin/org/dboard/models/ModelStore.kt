// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import java.io.DataInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.security.MessageDigest

enum class Pack(val title: String) {
    SWIPE("English swipe"),
    PARAKEET("Parakeet-TDT 0.6B v3"),
    ULTRA("Parakeet Ultra"),
    TINY("Whisper tiny.en"),
    BASE("Whisper base.en"),
    SMALL("Whisper small.en");

    val isSpeech get() = this != SWIPE
    val isWhisper get() = this == TINY || this == BASE || this == SMALL

    companion object {
        val featured = listOf(SWIPE, ULTRA, SMALL)
    }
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
    internal val packs get() = parts.keys
    fun size(pack: Pack) = get(pack).sumOf { it.bytes }
}

class BadModel : IOException("Wrong model, format or checksum")
class NoSpace : IOException("Insufficient storage")

/** The server may ignore a Range request and return the whole file. */
internal data class Body(val offset: Long, val input: InputStream)

internal fun interface ModelSource {
    fun open(pack: Pack, part: Part, offset: Long): Body
}

private fun savePart(
    body: Body, file: File, part: Part, offset: Long,
    checkActive: () -> Unit, progress: (Long) -> Unit,
) {
    body.input.use { input ->
        checkActive()
        if (body.offset != offset && body.offset != 0L) throw BadModel()
        FileOutputStream(file, body.offset > 0).use { output ->
            val block = ByteArray(128 * 1024)
            var written = body.offset
            while (true) {
                checkActive()
                val n = input.read(block)
                if (n < 0) break
                if (n == 0 || n > part.bytes - written) throw BadModel()
                output.write(block, 0, n)
                written += n
                progress(written)
            }
            if (written != part.bytes) throw IOException("Incomplete transfer")
            output.fd.sync()
        }
    }
}

private fun InputStream.verify(part: Part, checkActive: () -> Unit = {}) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var count = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        count += n
        if (count > part.bytes || n == 0) throw BadModel()
        digest.update(buffer, 0, n)
        checkActive()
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
    // A long speech download or verification must not hold up the swipe engine.
    private class Slot {
        @Volatile var damaged = false
    }
    private val slots = Pack.entries.associateWith { Slot() }
    init {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Cannot create model directory")
        for (pack in catalog.packs) {
            try {
                recover(pack)
                // Offline copies are all-or-nothing. A killed import can
                // always be retried from the original user-selected file.
                restoring(pack).deleteRecursively()
            } catch (_: IOException) {
                // Leave both copies for the next launch. One unreadable pack
                // must not hide the other models from the IME.
            }
        }
    }

    private fun restoring(pack: Pack) = File(root, ".restore-${pack.name}")
    private fun partial(pack: Pack) = File(root, ".download-${pack.name}")
    private fun backup(pack: Pack) = File(root, ".old-${pack.name}")
    private fun folder(pack: Pack) = File(root, pack.name)
    private fun staging(pack: Pack) = File(root, ".install-${pack.name}")

    // A repair can be interrupted while moving verified components
    // from the damaged generation into the completed download.
    private fun component(dir: File, part: Part, reuse: File?): File {
        val file = File(dir, part.path)
        return if (reuse != null && !file.exists()) File(reuse, part.path) else file
    }

    private fun complete(pack: Pack, dir: File, reuse: File? = null) = catalog[pack].all { part ->
        component(dir, part, reuse).let { it.isFile && it.length() == part.bytes }
    }

    private fun verify(pack: Pack, dir: File, reuse: File? = null) {
        for (part in catalog[pack]) {
            component(dir, part, reuse).inputStream().use { it.verify(part) }
        }
    }

    private fun valid(pack: Pack, dir: File, reuse: File? = null): Boolean {
        if (!complete(pack, dir, reuse)) return false
        val allowed = catalog[pack].map { it.path }.toSet()
        if (dir.walkTopDown().any { it.isFile && it.relativeTo(dir).invariantSeparatorsPath !in allowed }) {
            return false
        }
        return try {
            verify(pack, dir, reuse)
            true
        } catch (_: BadModel) {
            false
        }
    }

    // A package replacement can stop the process between either rename or
    // after the last download write. Keep the fast size-only path on a normal
    // launch. Never prefer an unverified replacement over the rollback copy.
    private fun recover(pack: Pack) {
        val target = folder(pack)
        val old = backup(pack)
        val legacy = staging(pack)
        val saved = partial(pack)
        val assembled = saved.isDirectory && catalog[pack].any { File(saved, it.path).isFile } &&
            complete(pack, saved, target)
        if (!old.exists() && !legacy.exists() && !assembled) return
        if (!valid(pack, target)) {
            val replacement = listOf(old, legacy).firstOrNull { valid(pack, it) }
            if (replacement != null) {
                if (target.exists() && !target.deleteRecursively()) throw IOException("Cannot recover model")
                move(replacement, target)
            } else if (assembled && valid(pack, saved, target)) {
                val reuse = catalog[pack].filterNot { File(saved, it.path).exists() }
                activate(pack, saved, reuse)
            } else return
        }
        old.deleteRecursively()
        legacy.deleteRecursively()
        // A verified active pack makes a whole transfer or a completed
        // sidecar repair redundant. Avoid rehashing both on every launch.
        if (assembled) saved.deleteRecursively()
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Cannot publish model")
    }

    fun installed(pack: Pack) = !slots.getValue(pack).damaged && complete(pack, folder(pack))

    fun usage(pack: Pack): Long = folder(pack).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun downloaded(pack: Pack) = catalog[pack].sumOf { part ->
        File(partial(pack), part.path).length().coerceAtMost(part.bytes)
    }

    fun discard(pack: Pack) {
        if (!partial(pack).deleteRecursively()) throw IOException("Cannot remove download")
    }

    fun <T> open(pack: Pack, load: (File) -> T): T = synchronized(slots.getValue(pack)) {
        val dir = folder(pack)
        try {
            verify(pack, dir)
        } catch (e: IOException) {
            if (e is BadModel || e is FileNotFoundException && !complete(pack, dir)) {
                slots.getValue(pack).damaged = true
                throw BadModel()
            }
            throw e
        }
        slots.getValue(pack).damaged = false
        load(dir)
    }

    fun remove(pack: Pack) = synchronized(slots.getValue(pack)) {
        // A complete but unpublished replacement must not resurrect a
        // deliberately removed pack. Preserve genuinely partial transfers.
        if (complete(pack, partial(pack))) discard(pack)
        for (dir in listOf(backup(pack), staging(pack), folder(pack))) {
            if (!dir.deleteRecursively()) throw IOException("Cannot remove model")
        }
        slots.getValue(pack).damaged = false
    }

    internal fun saveCopy(pack: Pack, out: OutputStream, progress: (Long) -> Unit = {}) {
        open(pack) { dir -> ModelCopy.write(pack, catalog[pack], dir, out, progress) }
    }

    internal fun restoreCopy(input: InputStream, progress: (Pack, Long) -> Unit = { _, _ -> }): Pack {
        val stream = DataInputStream(input)
        val pack = ModelCopy.identify(stream, catalog)
        val tmp = restoring(pack)
        if (!tmp.deleteRecursively()) throw IOException("Cannot prepare model storage")
        if (available() < catalog.size(pack) + 16L * 1024 * 1024) throw NoSpace()
        try {
            progress(pack, 0)
            ModelCopy.read(stream, catalog[pack], tmp) { progress(pack, it) }
            verify(pack, tmp)
            synchronized(slots.getValue(pack)) { activate(pack, tmp) }
            return pack
        } finally {
            tmp.deleteRecursively()
        }
    }

    // Only ModelJobs writes the private partial folder. Existing models can
    // still be opened while the network is slow or an update is paused.
    internal fun download(
        pack: Pack,
        source: ModelSource,
        cancelled: () -> Boolean = { false },
        progress: (bytes: Long, verifying: Boolean) -> Unit = { _, _ -> },
    ) {
        require(pack in Pack.featured)
        val tmp = partial(pack)
        val parts = catalog[pack].associateBy { it.path }
        for (file in tmp.walkTopDown().filter { it.isFile }) {
            val part = parts[file.relativeTo(tmp).invariantSeparatorsPath]
            if (part == null || file.length() > part.bytes) {
                if (!file.delete()) throw BadModel()
            }
        }
        val total = catalog.size(pack)
        val margin = 16L * 1024 * 1024
        var saved = downloaded(pack)
        fun checkActive() {
            if (cancelled()) throw InterruptedIOException()
        }
        // Android may disallow hard links even within one private folder.
        // Leave verified components where they are until all other files
        // have passed verification. Never take parts from a working pack.
        val reuse = mutableSetOf<Part>()
        if (!installed(pack)) {
            for (part in parts.values) {
                checkActive()
                val file = File(tmp, part.path)
                val local = File(folder(pack), part.path)
                if (file.length() == part.bytes || local.length() != part.bytes) continue
                progress(saved, true)
                try {
                    local.inputStream().use { it.verify(part, ::checkActive) }
                } catch (_: BadModel) {
                    continue
                }
                val oldSize = file.length()
                if (file.exists() && !file.delete()) throw IOException("Cannot replace partial component")
                reuse.add(part)
                saved += part.bytes - oldSize
            }
        }
        if (available() < total - saved + margin) throw NoSpace()
        for (part in parts.values) {
            checkActive()
            if (part in reuse) continue
            val file = File(tmp, part.path)
            val offset = file.length()
            try {
                if (offset < part.bytes) {
                    file.parentFile!!.mkdirs()
                    progress(saved, false)
                    val before = saved - offset
                    savePart(source.open(pack, part, offset), file, part, offset, ::checkActive) {
                        saved = before + it
                        progress(saved, false)
                    }
                }
                checkActive()
                progress(saved, true)
                file.inputStream().use { it.verify(part, ::checkActive) }
            } catch (e: BadModel) {
                file.delete()
                throw e
            }
        }
        for (part in reuse) {
            checkActive()
            progress(saved, true)
            File(folder(pack), part.path).inputStream().use { it.verify(part, ::checkActive) }
        }
        synchronized(slots.getValue(pack)) {
            checkActive()
            activate(pack, tmp, reuse)
        }
    }

    private fun activate(pack: Pack, tmp: File, reuse: Collection<Part> = emptyList()) {
        val target = folder(pack)
        val old = backup(pack)
        if (old.exists() && !old.deleteRecursively()) throw IOException("Cannot replace model")
        for (part in reuse) {
            val file = File(tmp, part.path)
            file.parentFile!!.mkdirs()
            move(File(target, part.path), file)
        }
        if (target.exists()) move(target, old)
        try {
            move(tmp, target)
        } catch (e: IOException) {
            if (old.exists()) move(old, target)
            throw e
        }
        slots.getValue(pack).damaged = false
        old.deleteRecursively()
    }
}
