// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * One offline copy contains a version, the pack ID and the pinned parts
 * in catalogue order. Paths and lengths never come from the document.
 * No directory enumeration, preferences, recordings or arbitrary files.
 */
internal object ModelCopy {
    private const val FORMAT = "DBoard model 1"

    fun write(
        pack: Pack, parts: List<Part>, dir: File, out: OutputStream, progress: (Long) -> Unit,
    ) {
        val stream = DataOutputStream(out)
        stream.writeUTF(FORMAT)
        stream.writeUTF(pack.name)
        val buffer = ByteArray(128 * 1024)
        var saved = 0L
        for (part in parts) {
            stream.writeUTF(part.hash)
            File(dir, part.path).inputStream().use { file ->
                copy(file, stream, part.bytes, buffer) { saved += it; progress(saved) }
                if (file.read() != -1) throw BadModel()
            }
        }
        stream.flush()
    }

    fun identify(input: DataInputStream, catalog: Catalog): Pack {
        if (input.readUTF() != FORMAT) throw BadModel()
        val name = input.readUTF()
        return catalog.packs.firstOrNull { it.name == name } ?: throw BadModel()
    }

    fun read(
        input: DataInputStream, parts: List<Part>, dir: File, progress: (Long) -> Unit,
    ) {
        val buffer = ByteArray(128 * 1024)
        var saved = 0L
        for (part in parts) {
            if (input.readUTF() != part.hash) throw BadModel()
            val file = File(dir, part.path)
            file.parentFile!!.mkdirs()
            FileOutputStream(file).use { out ->
                copy(input, out, part.bytes, buffer) { saved += it; progress(saved) }
                out.fd.sync()
            }
        }
        if (input.read() != -1) throw BadModel()
    }

    private inline fun copy(
        input: InputStream, out: OutputStream, size: Long, buffer: ByteArray, progress: (Int) -> Unit,
    ) {
        var remaining = size
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) throw BadModel()
            out.write(buffer, 0, read)
            remaining -= read
            progress(read)
        }
    }
}
