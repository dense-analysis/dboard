// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import org.dboard.DBoardApp
import java.io.IOException
import java.util.concurrent.Executors

data class Storage(val bytes: Long, val expected: Long, val installed: Boolean, val downloaded: Long)

/** A build that supports downloads supplies these four operations. */
internal interface Downloads {
    val source: ModelSource
    fun failure(error: Exception): String
    fun notificationsEnabled(context: Context): Boolean
    fun start(context: Context, id: Long): Boolean
}

enum class VerificationState { CHECKING, VERIFIED, FAILED }
data class Verification(val pack: Pack, val state: VerificationState)

private enum class Operation(val progress: String, val success: String) {
    DOWNLOAD("Connecting for", "Ready offline"),
    DISCARD("Discarding", "Download discarded"),
    REMOVE("Removing", "Removed"),
    VERIFY("Checking", "Verified"),
    SAVE("Saving", "Offline copy saved"),
    RESTORE("Opening", "Model restored"),
}

/** Process-scoped work survives activity recreation. */
class ModelJobs(private val app: DBoardApp) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    // A transfer must not delay the IME's emoji or dictionary work.
    private val transfers = Executors.newSingleThreadExecutor()
    var running: Pack? = null
        private set
    var copying = false
        private set
    val busy get() = running != null || copying
    var verification: Verification? = null
        private set
    var message = ""
        private set
    var percent: Int? = null
        private set
    @Volatile private var cancelled = false
    var canPause = false
        private set
    internal var downloadId: Long? = null
        private set
    private var pendingDownload: Runnable? = null

    fun pause() {
        if (!canPause) return
        cancelled = true
        canPause = false
        message = "Pausing download…"
        changed()
    }

    fun observe(listener: () -> Unit) { listeners.add(listener) }
    fun removeObserver(listener: () -> Unit) { listeners.remove(listener) }
    private fun changed() { listeners.toList().forEach { it() } }

    private fun report(progress: Int, label: String) {
        main.post {
            if (!cancelled) {
                percent = progress
                message = label
                changed()
            }
        }
    }

    fun download(pack: Pack) {
        if (!app.downloadsAllowed || pack !in Pack.featured) return
        val transfer = modelDownloads ?: return
        run(pack, Operation.DOWNLOAD, transfer) {
            val total = app.models.catalog.size(pack)
            val size = Formatter.formatShortFileSize(app, total)
            var last = -1
            var checking = false
            app.models.download(pack, transfer.source, { cancelled }) { saved, verifying ->
                val progress = (saved * 100 / total).toInt()
                if (last != progress || checking != verifying) {
                    last = progress
                    checking = verifying
                    val label = if (checking) "Checking SHA-256" else "Downloading"
                    val done = Formatter.formatShortFileSize(app, saved)
                    report(progress, "$label · ${pack.title}\n$done of $size · $progress%")
                }
            }
        }
    }

    fun saveCopy(pack: Pack, uri: Uri) = run(pack, Operation.SAVE) {
        val progress = copyProgress("Saving")
        val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        out.use { app.models.saveCopy(pack, it) { bytes -> progress(pack, bytes) } }
    }

    fun restoreCopy(uri: Uri) = run(null, Operation.RESTORE) {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
        val pack = input.use { app.models.restoreCopy(it, copyProgress("Restoring")) }
        main.post { running = pack }
    }

    private fun copyProgress(label: String): (Pack, Long) -> Unit {
        var previous = -1
        return { pack, bytes ->
            val value = (bytes * 100 / app.models.catalog.size(pack)).toInt()
            if (value != previous) {
                previous = value
                val step = if (value == 100) "Finishing" else label
                report(value, "$step · ${pack.title} · $value%")
            }
        }
    }

    fun discard(pack: Pack) = run(pack, Operation.DISCARD) { app.models.discard(pack) }
    fun remove(pack: Pack) = run(pack, Operation.REMOVE) { app.models.remove(pack) }
    fun verify(pack: Pack) = run(pack, Operation.VERIFY) { app.models.open(pack) {} }

    private fun run(pack: Pack?, operation: Operation, download: Downloads? = null, work: () -> Unit) {
        if (busy) return
        copying = operation == Operation.SAVE || operation == Operation.RESTORE
        val verify = operation == Operation.VERIFY
        verification = if (verify) Verification(checkNotNull(pack), VerificationState.CHECKING) else null
        running = pack
        canPause = download != null
        cancelled = false
        val title = pack?.title ?: "offline copy"
        message = "${operation.progress} $title…"
        changed()
        val task = Runnable {
            val failure = try {
                work()
                null
            } catch (_: NoSpace) {
                "Not enough storage. Free space and try again."
            } catch (_: BadModel) {
                when {
                    operation == Operation.RESTORE -> "This copy is damaged or does not match this version of DBoard."
                    !verify -> "Verification failed for $title. The file was rejected. Try again."
                    !app.downloadsAllowed -> "$title has missing or damaged files. Restore a local copy."
                    pack !in Pack.featured -> "$title has missing or damaged files. Choose another model."
                    else -> "$title has missing or damaged files. Download it again."
                }
            } catch (_: OutOfMemoryError) {
                "Not enough memory. Close other apps and try again."
            } catch (error: Exception) {
                when {
                    cancelled -> "Download paused · $title. Resume when ready."
                    download != null -> download.failure(error)
                    else -> "File operation failed. Check the file and free space, then try again."
                }
            }
            app.inspectModels {
                if (verify) {
                    val state = if (failure == null) VerificationState.VERIFIED else VerificationState.FAILED
                    verification = Verification(checkNotNull(pack), state)
                }
                finish(failure ?: "${operation.success} · ${running?.title ?: title}")
            }
        }
        if (download == null) return transfers.execute(task)

        // Reserve the job on the main thread before starting the service.
        // Network work only begins after Android accepts foreground status.
        pendingDownload = task
        val id = SystemClock.elapsedRealtimeNanos()
        downloadId = id
        try {
            if (!download.start(app, id)) foregroundUnavailable()
        } catch (_: RuntimeException) {
            foregroundUnavailable()
        }
    }

    internal fun foregroundReady() {
        val task = pendingDownload ?: return
        pendingDownload = null
        transfers.execute(task)
    }

    internal fun foregroundUnavailable() {
        pendingDownload = null
        finish("Android couldn’t start the download. Reopen Local models and try again.")
    }

    private fun finish(result: String) {
        downloadId = null
        running = null
        copying = false
        canPause = false
        percent = null
        message = result
        changed()
    }
}
