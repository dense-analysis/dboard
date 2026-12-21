// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.app.Notification
import android.content.ComponentName
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.models.DownloadService
import org.junit.Assert.*
import org.junit.Test

class DownloadServiceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun transferServiceIsPrivateAndOnlyHandlesData() {
        val name = ComponentName(context, DownloadService::class.java)
        val service = context.packageManager.getServiceInfo(name, 0)
        assertFalse(service.exported)
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, service.foregroundServiceType)
        }
    }

    @Test fun notificationTracksProgressAndTargetsOnlyThisTransfer() {
        val loading = DownloadService.notification(context, 1, "Connecting for English swipe…", null, true)
        assertTrue(loading.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(Notification.CATEGORY_PROGRESS, loading.category)
        assertTrue(loading.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(loading.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals("Pause", loading.actions.single().title.toString())
        assertEquals(context.packageName, loading.contentIntent.creatorPackage)

        val progress = DownloadService.notification(context, 1, "Downloading · English swipe\n2.6 MB of 10 MB · 25%", 25, true)
        assertEquals(100, progress.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(25, progress.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(progress.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals("25%", progress.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(loading.actions.single().actionIntent, progress.actions.single().actionIntent)

        val pausing = DownloadService.notification(context, 1, "Pausing download…", 25, false)
        assertTrue(pausing.actions.isNullOrEmpty())
        val next = DownloadService.notification(context, 2, "Connecting for Parakeet Ultra…", null, true)
        assertNotEquals(loading.actions.single().actionIntent, next.actions.single().actionIntent)
    }
}
