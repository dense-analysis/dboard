// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import org.dboard.DBoardApp
import java.util.concurrent.Executors

data class Storage(val bytes: Long, val expected: Long, val installed: Boolean, val downloaded: Long)

enum class VerificationState { CHECKING, VERIFIED, FAILED }
data class Verification(val pack: Pack, val state: VerificationState)

private enum class Operation(val progress: String, val success: String) {
    DOWNLOAD("Connecting for", "Ready offline"),
    DISCARD("Discarding", "Download discarded"),
    REMOVE("Removing", "Removed"),
    VERIFY("Checking", "Verified"),
}

/** Process-scoped work survives activity recreation. */
class ModelJobs(private val app: DBoardApp) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    // A transfer must not delay the IME's emoji or dictionary work.
    private val transfers = Executors.newSingleThreadExecutor()
    var running: Pack? = null
        private set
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
        if (pack !in Pack.featured) return
        run(pack, Operation.DOWNLOAD) {
            val total = app.models.catalog.size(pack)
            val size = Formatter.formatShortFileSize(app, total)
            var last = -1
            var checking = false
            app.models.download(pack, HuggingFace, { cancelled }) { saved, verifying ->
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

    fun discard(pack: Pack) = run(pack, Operation.DISCARD) { app.models.discard(pack) }
    fun remove(pack: Pack) = run(pack, Operation.REMOVE) { app.models.remove(pack) }
    fun verify(pack: Pack) = run(pack, Operation.VERIFY) { app.models.open(pack) {} }

    private fun run(pack: Pack, operation: Operation, work: () -> Unit) {
        if (running != null) return
        val download = operation == Operation.DOWNLOAD
        val verify = operation == Operation.VERIFY
        verification = if (verify) Verification(pack, VerificationState.CHECKING) else null
        running = pack
        canPause = download
        cancelled = false
        message = "${operation.progress} ${pack.title}…"
        changed()
        val task = Runnable {
            val failure = try {
                work()
                null
            } catch (_: NoSpace) {
                "Not enough storage. Free space and try again."
            } catch (_: BadModel) {
                when {
                    !verify -> "Verification failed for ${pack.title}. The file was rejected. Try again."
                    pack !in Pack.featured -> "${pack.title} has missing or damaged files. Choose another model."
                    else -> "${pack.title} has missing or damaged files. Download it again."
                }
            } catch (_: OutOfMemoryError) {
                "Not enough memory. Close other apps and try again."
            } catch (error: Exception) {
                when {
                    cancelled -> "Download paused · ${pack.title}. Resume when ready."
                    download -> HuggingFace.failure(error)
                    else -> "File operation failed. Check the file and free space, then try again."
                }
            }
            app.inspectModels {
                if (verify) {
                    val state = if (failure == null) VerificationState.VERIFIED else VerificationState.FAILED
                    verification = Verification(pack, state)
                }
                finish(failure ?: "${operation.success} · ${pack.title}")
            }
        }
        if (!download) return transfers.execute(task)

        // Reserve the job on the main thread before starting the service.
        // Network work only begins after Android accepts foreground status.
        pendingDownload = task
        val id = SystemClock.elapsedRealtimeNanos()
        downloadId = id
        try {
            if (app.startForegroundService(DownloadService.request(app, id)) == null) foregroundUnavailable()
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
        canPause = false
        percent = null
        message = result
        changed()
    }
}
