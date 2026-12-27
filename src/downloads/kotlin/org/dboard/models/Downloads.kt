// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import android.content.Context

internal val modelDownloads: Downloads? = object : Downloads {
    override val source = HuggingFace
    override fun failure(error: Exception) = HuggingFace.failure(error)
    override fun notificationsEnabled(context: Context) = DownloadService.notificationsEnabled(context)
    override fun start(context: Context, id: Long) =
        context.startForegroundService(DownloadService.request(context, id)) != null
}
