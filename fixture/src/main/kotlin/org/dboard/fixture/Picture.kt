// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.fixture

import android.content.*
import android.database.Cursor
import android.graphics.*
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

/** Only the test editor can publish a grant to this one generated picture. */
class Picture : ContentProvider() {
    companion object {
        val uri: Uri = Uri.parse("content://org.dboard.fixture.picture/landscape")
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = if (uri == Picture.uri) "image/png" else null

    @Synchronized override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri != Picture.uri || mode != "r") throw FileNotFoundException()
        val file = checkNotNull(context).cacheDir.resolve("landscape.png")
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(400, 320, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(0xff9aceff.toInt())
            val pen = Paint(Paint.ANTI_ALIAS_FLAG)
            pen.color = 0xffffe298.toInt()
            canvas.drawCircle(297f, 102f, 55f, pen)
            pen.color = 0xff386085.toInt()
            canvas.drawCircle(96f, 384f, 260f, pen)
            pen.color = 0xff27675e.toInt()
            canvas.drawCircle(342f, 390f, 220f, pen)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, fields: Array<out String>?, filter: String?, args: Array<out String>?,
                       order: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, filter: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, filter: String?, args: Array<out String>?) = 0
}
