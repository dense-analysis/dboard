// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.dboard.DBoardApp
import java.io.IOException
import java.io.InterruptedIOException
import java.util.zip.ZipException

data class Storage(val bytes: Long, val expected: Long, val installed: Boolean)

/** Process-scoped work survives activity recreation. Results never include provider paths. */
class ModelJobs(private val app: DBoardApp) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    var running: Pack? = null
        private set
    var message = ""
        private set
    @Volatile private var cancelled = false
    var canCancel = false
        private set

    fun cancel() { if (canCancel) cancelled = true }

    fun observe(listener: () -> Unit) { listeners.add(listener) }
    fun removeObserver(listener: () -> Unit) { listeners.remove(listener) }
    private fun changed() { listeners.toList().forEach { it() } }

    fun install(pack: Pack, source: Uri) = run(pack, "Importing", "Installed") {
        if (source.scheme != "content") throw BadModel()
        val stream = app.contentResolver.openInputStream(source) ?: throw IOException()
        stream.use {
            app.models.install(pack, it) { percent ->
                if (cancelled) throw InterruptedIOException()
                main.post {
                    message = "Verifying ${pack.title} · $percent%"
                    changed()
                }
            }
        }
    }

    fun remove(pack: Pack) = run(pack, "Removing", "Removed") { app.models.remove(pack) }
    fun verify(pack: Pack) = run(pack, "Checking", "Verified") { app.models.open(pack) {} }

    private fun run(pack: Pack, status: String, success: String, work: () -> Unit) {
        if (running != null) return
        running = pack
        canCancel = status == "Importing"
        cancelled = false
        message = "$status ${pack.title}…"
        changed()
        app.modelWorker.execute {
            val result = try {
                work()
                "$success · ${pack.title}"
            } catch (_: NoSpace) {
                "Not enough storage. Free space and try again."
            } catch (_: BadModel) {
                "Files do not match ${pack.title}. Check the version and import again."
            } catch (_: ZipException) {
                "Invalid or damaged archive."
            } catch (_: InterruptedIOException) {
                "Import cancelled."
            } catch (_: SecurityException) {
                "File unavailable. Select a local copy."
            } catch (_: OutOfMemoryError) {
                "Not enough memory to import."
            } catch (_: Exception) {
                "File operation failed. Check free space and try again."
            }
            app.inspectModels()
            main.post {
                running = null
                canCancel = false
                message = result
                changed()
            }
        }
    }
}
