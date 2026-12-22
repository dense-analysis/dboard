// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.clipboard

import android.content.*
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.system.Os
import android.system.OsConstants
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

private const val LIFETIME = 120_000L
private const val MAX_EDGE = 160
private const val MAX_BYTES = 32 * 1024 * 1024
private val imageTypes = setOf(
    "image/png", "image/jpeg", "image/webp", "image/gif", "image/bmp", "image/heif", "image/heic", "image/avif",
)

internal fun acceptedImages(types: Array<out String?>?): Set<String> {
    if (types.isNullOrEmpty()) return emptySet()
    return imageTypes.filterTo(mutableSetOf()) { actual ->
        types.any { wanted -> wanted != null && ClipDescription.compareMimeTypes(actual, wanted) }
    }
}

internal data class ImageClip(val uri: Uri, val type: String, val timestamp: Long) {
    fun remaining(now: Long = System.currentTimeMillis()): Long {
        if (timestamp <= 0 || timestamp > now) return 0
        return (LIFETIME - (now - timestamp)).coerceAtLeast(0)
    }

    fun commit(connection: InputConnection): Boolean {
        // Pass only the image and a neutral label. Never forward extras or a link.
        return try {
            val content = InputContentInfo(uri, ClipDescription("Image", arrayOf(type)), null)
            connection.commitContent(content, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        } catch (_: RuntimeException) {
            false
        }
    }
}

internal fun imageClip(clip: ClipData, accepted: Set<String>): ImageClip? {
    val description = clip.description
    if (clip.itemCount != 1 || description.sensitive()) return null
    val item = clip.getItemAt(0)
    if (item.intent != null || item.text != null || item.htmlText != null) return null
    val uri = item.uri ?: return null
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) return null
    for (i in 0 until description.mimeTypeCount) {
        val type = description.getMimeType(i)
        if (type in accepted) return ImageClip(uri, type, description.timestamp)
    }
    return null
}

private fun imageSource(resolver: ContentResolver, uri: Uri): ImageDecoder.Source {
    fun open() = checkNotNull(resolver.openAssetFileDescriptor(uri, "r")).also { file ->
        try {
            // Do not let a streaming provider hold the decoder indefinitely.
            val stat = Os.fstat(file.fileDescriptor)
            require(OsConstants.S_ISREG(stat.st_mode) && file.length in 1L..MAX_BYTES)
        } catch (e: Exception) {
            file.close()
            throw e
        }
    }
    if (Build.VERSION.SDK_INT >= 29) return ImageDecoder.createSource { open() }

    // Android 9 lacks the descriptor callback. Limit the in-memory copy.
    val bytes = open().use { file ->
        require(file.length <= MAX_BYTES / 2)
        val data = ByteArray(file.length.toInt())
        DataInputStream(file.createInputStream()).use { it.readFully(data) }
        data
    }
    return ImageDecoder.createSource(ByteBuffer.wrap(bytes))
}

internal fun thumbnail(source: ImageDecoder.Source, type: String): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        require(info.mimeType == type || type == "image/heic" && info.mimeType == "image/heif")
        val w = info.size.width
        val h = info.size.height
        require(w in 1..16_384 && h in 1..16_384 && w.toLong() * h <= 64_000_000L)
        val edge = maxOf(w, h)
        if (edge > MAX_EDGE) {
            decoder.setTargetSize(maxOf(1, w * MAX_EDGE / edge), maxOf(1, h * MAX_EDGE / edge))
        }
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

/** Only the current editor and the current clipboard item may own a preview. */
internal class ClipboardImages(
    private val manager: ClipboardManager,
    private val resolver: ContentResolver,
    private val main: Handler,
    private val defaultIme: () -> Boolean,
) : AutoCloseable {
    private data class Preview(val clip: ImageClip, val bitmap: Bitmap)

    // A slow image provider must not stall text cleaning, history or paste.
    private val worker = Executors.newSingleThreadExecutor()
    private val revision = AtomicLong()
    private var types = emptySet<String>()
    private var show: ((Bitmap?) -> Unit)? = null
    private var preview: Preview? = null
    private var pending = false
    private var pastedAt = 0L
    private val expire = Runnable { clear() }
    val watching get() = show != null

    fun watch(mimeTypes: Array<String>?, update: (Bitmap?) -> Unit) {
        stop()
        types = acceptedImages(mimeTypes)
        if (types.isNotEmpty()) show = update
    }

    private fun clear() {
        revision.incrementAndGet()
        pending = false
        main.removeCallbacks(expire)
        if (preview == null) return
        preview = null
        show?.invoke(null)
    }

    fun dismiss() {
        // A tap already being validated belongs to the editor, not the chip.
        if (pending || preview != null) clear()
    }

    fun stop() {
        clear()
        show = null
        types = emptySet()
    }

    private fun current(accepted: Set<String>): ImageClip? {
        if (!defaultIme()) return null
        val description = manager.primaryClipDescription ?: return null
        if (description.sensitive() || accepted.none(description::hasMimeType)) return null
        val clip = imageClip(manager.primaryClip ?: return null, accepted) ?: return null
        return clip.takeIf { it.remaining() > 0 }
    }

    fun refresh() {
        if (!watching) return
        clear()
        pending = true
        val token = revision.get()
        val accepted = types
        val last = pastedAt
        worker.execute {
            if (token != revision.get()) return@execute
            val result = try {
                val clip = current(accepted) ?: return@execute
                if (clip.timestamp == last || token != revision.get()) return@execute
                val image = thumbnail(imageSource(resolver, clip.uri), clip.type)
                if (token != revision.get() || clip != current(accepted)) return@execute
                Preview(clip, image)
            } catch (_: Exception) {
                // Permission loss, corrupt images and unavailable providers are normal.
                return@execute
            } catch (_: OutOfMemoryError) {
                return@execute
            }
            main.post {
                val remaining = result.clip.remaining()
                if (token != revision.get() || remaining == 0L) return@post
                pending = false
                preview = result
                main.postDelayed(expire, remaining)
                show?.invoke(result.bitmap)
            }
        }
    }

    fun paste(bitmap: Bitmap, connection: InputConnection, live: () -> Boolean, done: (Boolean) -> Unit) {
        val selected = preview ?: return
        if (selected.bitmap !== bitmap || !live()) return
        clear()
        val token = revision.get()
        val accepted = types
        worker.execute {
            if (token != revision.get()) return@execute
            val matches = runCatching { selected.clip == current(accepted) }.getOrDefault(false)
            main.post {
                if (token != revision.get() || !live()) return@post
                val ok = matches && selected.clip.remaining() > 0 && selected.clip.commit(connection)
                if (ok) pastedAt = selected.clip.timestamp
                if (token == revision.get() && live()) done(ok)
            }
        }
    }

    override fun close() {
        stop()
        worker.shutdownNow()
    }
}
