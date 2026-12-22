// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.clipboard.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class ClipboardImageTest {
    private val uri = Uri.parse("content://media/external/images/media/17")
    private val accepted = acceptedImages(arrayOf("image/*"))
    private fun clip(item: ClipData.Item = ClipData.Item(uri)) =
        ClipData("Screenshot", arrayOf(ClipDescription.MIMETYPE_TEXT_URILIST, "image/png"), item)

    @Test fun requiresConcreteImageAndCompatibleEditor() {
        assertTrue(acceptedImages(null).isEmpty())
        assertTrue(acceptedImages(arrayOf("text/plain", null)).isEmpty())
        assertNull(imageClip(clip(), acceptedImages(arrayOf("image/jpeg"))))
        assertNull(imageClip(ClipData.newRawUri(null, uri), accepted))
        assertNull(imageClip(ClipData(null, arrayOf("image/*"), ClipData.Item(uri)), accepted))
        for (types in listOf("*/*", "image/*", "image/png")) {
            val actual = imageClip(clip(), acceptedImages(arrayOf(types)))
            assertEquals(ImageClip(uri, "image/png", 0), actual)
        }
        assertNull(plain(clip()))
    }

    @Test fun excludesSensitiveMixedAndNonContentClips() {
        val sensitive = clip()
        sensitive.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        assertNull(imageClip(sensitive, accepted))
        val multiple = clip().apply { addItem(ClipData.Item(uri)) }
        assertNull(imageClip(multiple, accepted))
        assertNull(imageClip(clip(ClipData.Item(null, Intent(Intent.ACTION_VIEW), uri)), accepted))
        assertNull(imageClip(clip(ClipData.Item("caption", null, uri)), accepted))
        for (url in listOf("file:///private/a.png", "https://example.org/a.png", "content:///a.png")) {
            assertNull(imageClip(clip(ClipData.Item(Uri.parse(url))), accepted))
        }
    }

    @Test fun previewCannotOutliveCopy() {
        val image = ImageClip(uri, "image/png", 1000)
        assertEquals(0L, image.remaining(999))
        assertEquals(120_000L, image.remaining(1000))
        assertEquals(1L, image.remaining(120_999))
        assertEquals(0L, image.remaining(121_000))
        assertEquals(0L, image.copy(timestamp = 0).remaining(500))
    }

    @Test fun actualDecoderScalesAndRejectsSpoofedOrDamagedImages() {
        val data = ByteArrayOutputStream()
        Bitmap.createBitmap(600, 1200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(0xffff8800.toInt())
            assertTrue(compress(Bitmap.CompressFormat.PNG, 100, data))
            recycle()
        }
        fun source(bytes: ByteArray = data.toByteArray()) = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        val bitmap = thumbnail(source(), "image/png")
        assertEquals(80, bitmap.width)
        assertEquals(160, bitmap.height)
        assertEquals(0xffff8800.toInt(), bitmap.getPixel(0, 0))
        assertTrue(runCatching { thumbnail(source(), "image/jpeg") }.isFailure)
        assertTrue(runCatching { thumbnail(source(ByteArray(10)), "image/png") }.isFailure)
    }

    @Test fun grantsReadOnlyAndNeverFallsBackToText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val image = ImageClip(uri, "image/png", System.currentTimeMillis())
            var calls = 0
            val editor = object : BaseInputConnection(View(instrumentation.targetContext), true) {
                override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                    assertEquals(uri, inputContentInfo.contentUri)
                    assertEquals(1, inputContentInfo.description.mimeTypeCount)
                    assertTrue(inputContentInfo.description.hasMimeType("image/png"))
                    assertNull(inputContentInfo.description.extras)
                    assertNull(inputContentInfo.linkUri)
                    assertNull(opts)
                    assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags)
                    calls++
                    if (calls == 3) throw SecurityException()
                    return calls == 1
                }
            }
            assertTrue(image.commit(editor))
            assertFalse(image.commit(editor))
            assertFalse(image.commit(editor))
            assertEquals(3, calls)
            assertTrue(editor.editable.isNullOrEmpty())
        }
    }
}
