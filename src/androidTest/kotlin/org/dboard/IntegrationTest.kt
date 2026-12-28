// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.content.*
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock.elapsedRealtimeNanos
import android.text.*
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextAttribute
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.clipboard.plain
import org.dboard.editor.*
import org.dboard.language.*
import org.dboard.models.Body
import org.dboard.models.Catalog
import org.dboard.models.ModelStore
import org.dboard.models.Pack
import org.dboard.voice.VoiceDetector
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class IntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as DBoardApp
    private fun data(name: String) = app.assets.open("dictionaries/$name.gzip").use { it.readBytes() }

    @Test fun repairReusesVerifiedFilesInPrivateAndroidStorage() {
        val root = Files.createTempDirectory(app.noBackupFilesDir.toPath(), "repair-test").toFile()
        try {
            val sha = "e3e4aec3737242616e0b3dd3a6c7eaaf3fe42746de7209e880dae8db335799cd"
            val catalog = Catalog("SWIPE\tmodel\t9\t$sha\nSWIPE\tmeta\t9\t$sha".byteInputStream())
            val existing = root.resolve("SWIPE/model")
            existing.parentFile!!.mkdirs()
            existing.writeText("validated")
            val inode = android.system.Os.stat(existing.path).st_ino
            val store = ModelStore(root, catalog) { 16L * 1024 * 1024 + 9 }
            store.download(Pack.SWIPE, { _, part, offset ->
                assertEquals("meta", part.path)
                assertEquals(0L, offset)
                assertEquals("validated", existing.readText())
                assertFalse(root.resolve(".download-SWIPE/model").exists())
                Body(0, "validated".byteInputStream())
            })
            store.open(Pack.SWIPE) { assertEquals("validated", it.resolve("model").readText()) }
            assertEquals(inode, android.system.Os.stat(existing.path).st_ino)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun clipboardFormatAndSensitivity() {
        val uri = "https://youtu.be/a?si=1"
        val clip = ClipData.newPlainText(null, uri)
        assertEquals(uri, plain(clip)?.text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        assertNull(plain(clip))
        val styled = SpannableString(uri).apply { setSpan(StyleSpan(Typeface.BOLD), 0, 5, 0) }
        assertNull(plain(ClipData.newPlainText(null, styled)))
        assertNull(plain(ClipData.newHtmlText(null, uri, "<b>link</b>")))
        assertNull(plain(ClipData.newIntent(null, Intent(Intent.ACTION_VIEW))))
        assertNull(plain(ClipData.newRawUri(null, Uri.parse("content://test/1"))))
        val multiple = ClipData.newPlainText(null, uri)
        multiple.addItem(ClipData.Item("two"))
        assertNull(plain(multiple))
    }

    @Test fun packagedPermissions() {
        val pkg = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val offline = InstrumentationRegistry.getArguments().getString("offline") == "true"
        val expected = if (offline) setOf(android.Manifest.permission.RECORD_AUDIO) else setOf(
            android.Manifest.permission.FOREGROUND_SERVICE,
            android.Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC,
            android.Manifest.permission.INTERNET,
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.RECORD_AUDIO,
        )
        assertEquals(expected, pkg.requestedPermissions.orEmpty().toSet())
        assertEquals(!offline, app.downloadsAllowed)
        assertEquals(0, app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test fun actualInputConnection() {
        instrumentation.runOnMainSync {
            val connection = BaseInputConnection(View(app), true)
            var active = true
            val editor = AndroidEditor(connection) { active }
            val doc = Document(editor, Field(), 0, 0)
            assertTrue(doc.put("Tea "))
            assertTrue(doc.matches())
            assertTrue(doc.put("Teh"))
            assertTrue(doc.put("The ", "Teh"))
            assertEquals("Tea The ", connection.editable.toString())
            assertTrue(doc.put("👩🏽‍🔬"))
            assertTrue(doc.erase())
            assertEquals("Tea The ", connection.editable.toString())
            assertTrue(doc.move(-4, true))
            assertTrue(doc.put("room"))
            assertEquals("Tea room", connection.editable.toString())
            assertTrue(doc.move(-2, false))
            assertTrue(doc.put("house", "ro", "om"))
            assertEquals("Tea house", connection.editable.toString())
            assertTrue(doc.matches())
            active = false
            assertFalse(doc.put("stale"))
            assertFalse(doc.matches())
            assertEquals("Tea house", connection.editable.toString())
        }
    }

    @Test fun keyOnlyAndFailedInputConnections() {
        instrumentation.runOnMainSync {
            val keys = mutableListOf<KeyEvent>()
            val connection = object : BaseInputConnection(View(app), true) {
                override fun sendKeyEvent(event: KeyEvent): Boolean = keys.add(event)
                override fun commitText(text: CharSequence?, position: Int): Boolean {
                    if (text == "replacement") return false
                    if (text == "error") throw IllegalStateException()
                    return super.commitText(text, position)
                }
            }
            val raw = AndroidEditor(connection, true) { true }
            assertTrue(raw.write("a"))
            assertTrue(raw.enter(1))
            assertTrue(raw.backspace())
            assertEquals(listOf(KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL),
                keys.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.keyCode })
            assertEquals(6, keys.size)
            val editor = AndroidEditor(connection) { true }
            assertTrue(editor.write("original"))
            assertFalse(editor.replace("original", "replacement"))
            assertEquals("original", connection.editable.toString())
            assertFalse(editor.write("error"))
        }
    }

    @Test fun directSpeechEditsAndTerminalCommits() {
        instrumentation.runOnMainSync {
            val connection = BaseInputConnection(View(app), true)
            val editor = AndroidEditor(connection) { true }
            val doc = Document(editor, Field(), 0, 0)
            assertTrue(doc.put("Keep"))
            fun recording() = SpeechInput(doc, Field(), " ", false, { true }) {}
            val speech = recording()
            assertTrue(speech.segment("tea", false))
            val editable = checkNotNull(connection.editable)
            assertEquals("Keep tea", editable.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editable))
            connection.finishComposingText()
            assertTrue(speech.segment("typing", true))
            assertTrue(speech.segment(" now", false))
            assertTrue(speech.segment(" now.", true))
            assertTrue(speech.finish())
            assertEquals("Keep typing now.", editable.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editable))
            val cancel = recording()
            assertTrue(cancel.segment("extra", false))
            cancel.cancel()
            assertEquals("Keep typing now.", editable.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editable))

            assertTrue(doc.put(" Teh"))
            val correction = SpeechInput(doc, Field(), " ", false, { true }, SpellingChange("Teh", "The")) {}
            assertTrue(correction.segment("cot", false))
            assertEquals("Keep typing now. Teh cot", editable.toString())
            assertTrue(correction.segment("cat", true))
            assertTrue(correction.finish())
            assertEquals("Keep typing now. The cat", editable.toString())
            assertEquals(-1, BaseInputConnection.getComposingSpanStart(editable))

            val limited = object : BaseInputConnection(View(app), true) {
                override fun setComposingRegion(start: Int, end: Int) = false
            }
            val other = Document(AndroidEditor(limited) { true }, Field(), 0, 0)
            val draft = SpeechInput(other, Field(), "", false, { true }) {}
            assertTrue(draft.segment("their", false))
            assertTrue(draft.segment("there", false))
            assertTrue(draft.live)
            assertEquals("there", limited.editable.toString())
            assertTrue(draft.segment("they're here", true))
            assertTrue(draft.finish())
            assertEquals("they're here", limited.editable.toString())

            val writes = mutableListOf<String>()
            val terminal = object : BaseInputConnection(View(app), true) {
                override fun sendKeyEvent(event: KeyEvent): Boolean = error("No synthetic key events")
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    writes.add(text.toString())
                    editable?.clear()
                    return true
                }
            }
            val raw = AndroidEditor(terminal, true) { true }
            val field = Field.of(InputType.TYPE_NULL, 0, "nm", "com.termux")
            val terminalInput = SpeechInput(Document(raw, field, -1, -1), field, "", false, { true }) {}
            val text = "A long line with punctuation, café and Unicode 🦉"
            assertTrue(terminalInput.segment("do not send", false))
            assertTrue(terminalInput.segment(text, true))
            assertTrue(writes.isEmpty())
            assertTrue(terminalInput.finish())
            assertEquals(listOf(text), writes)
        }
    }

    @android.annotation.TargetApi(34)
    @Test fun speechUsesAnAbsoluteRangeOnlyWhenTheEditorReportsOne() {
        assumeTrue(Build.VERSION.SDK_INT >= 34)
        instrumentation.runOnMainSync {
            val prefix = "Earlier ".repeat(80)
            val connection = object : BaseInputConnection(View(app), true) {
                var offsetKnown = true
                val ranges = mutableListOf<Triple<Int, Int, String>>()
                var deletes = 0
                override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText {
                    val content = checkNotNull(editable)
                    val cursor = Selection.getSelectionEnd(content)
                    val start = (cursor - beforeLength).coerceAtLeast(0)
                    val end = (cursor + afterLength).coerceAtMost(content.length)
                    return SurroundingText(content.subSequence(start, end), cursor - start,
                        cursor - start, if (offsetKnown) start else -1)
                }
                override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int,
                                         textAttribute: TextAttribute?): Boolean {
                    ranges += Triple(start, end, text.toString())
                    return super.replaceText(start, end, text, newCursorPosition, textAttribute)
                }
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    deletes++
                    return super.deleteSurroundingText(beforeLength, afterLength)
                }
            }
            assertTrue(connection.commitText(prefix + "end", 1))
            assertTrue(connection.setSelection(prefix.length, prefix.length))
            val field = Field()
            val doc = Document(AndroidEditor(connection) { true }, field, prefix.length, prefix.length)
            val speech = SpeechInput(doc, field, "", false, { true }) {}
            assertTrue(speech.segment("their", false))
            assertTrue(speech.segment("there", false))
            assertEquals(listOf(Triple(prefix.length + 3, prefix.length + 6, "re ")), connection.ranges)
            assertEquals(0, connection.deletes)
            assertEquals(prefix + "there end", connection.editable.toString())
            connection.offsetKnown = false
            assertTrue(speech.segment("they", true))
            assertTrue(speech.finish())
            assertEquals(1, connection.ranges.size)
            assertEquals(1, connection.deletes)
            assertEquals(prefix + "they end", connection.editable.toString())
            assertEquals(prefix.length + 4, Selection.getSelectionEnd(connection.editable))
        }
    }

    @Test fun storageAndInstalledNativeLibraries() {
        assertTrue(app.models.catalog.size(Pack.SWIPE) > 0)
        VoiceDetector().use { assertFalse(it.speech(ShortArray(320))) }
        Lexicon(data("en_GB_wordlist.combined"), data("context.tsv")).use { words ->
            assertEquals("the", words.suggest("teh", emptyList(), floatArrayOf(), false).replacement)
            assertEquals("you", words.suggest("", listOf("thank"), floatArrayOf(), false).words.first())
        }
    }

    @Test fun realSwipePack() {
        val requested = InstrumentationRegistry.getArguments().getString("swipe") == "required"
        val installed = app.models.installed(Pack.SWIPE)
        if (requested) assertTrue("Install the SWIPE pack first", installed)
        assumeTrue(installed)
        val samples = instrumentation.context.assets.open("gestures.tsv").bufferedReader().use { it.readLines() }
        var first = 0
        var top4 = 0
        val start = elapsedRealtimeNanos()
        val timings = mutableListOf<Long>()
        var dictionaryMs = 0L
        var modelMs = 0L
        Lexicon(data("en_GB_wordlist.combined"), data("context.tsv")).use { words ->
            dictionaryMs = (elapsedRealtimeNanos() - start) / 1_000_000L
            app.models.open(Pack.SWIPE, ::Swipe).use { engine ->
                modelMs = (elapsedRealtimeNanos() - start) / 1_000_000L - dictionaryMs
                val next = engine.predict(listOf("thank"))
                assertTrue(next.words.isNotEmpty())
                assertTrue(next.logits!!.all { it.isFinite() })
                assertTrue("you" in words.suggest("", listOf("thank"), floatArrayOf(), false, next).words)
                for (line in samples) {
                    val parts = line.split('\t')
                    val points = parts.drop(1).map { p -> p.split(',').map(String::toFloat) }
                    fun axis(i: Int) = FloatArray(points.size) { points[it][i] }
                    val trace = Gesture(axis(0), axis(1), axis(2))
                    val begin = elapsedRealtimeNanos()
                    val results = engine.recognize(words, false, trace, emptyList())
                    timings.add(elapsedRealtimeNanos() - begin)
                    if (results.firstOrNull()?.word.equals(parts[0], true)) first++
                    if (results.take(4).any { it.word.equals(parts[0], true) }) top4++
                }
                words.personal(listOf("DBoard", "Swanland"))
                val test = samples.first().split('\t').drop(1).map { it.split(',').map(String::toFloat) }
                fun axis(i: Int) = FloatArray(test.size) { test[it][i] }
                val path = Gesture(axis(0), axis(1), axis(2))
                assertTrue(engine.recognize(words, true, path, listOf("for")).isNotEmpty())
                assertTrue(engine.recognize(words, false, path, emptyList()).isNotEmpty())
            }
        }
        assertEquals(32, samples.size)
        timings.sort()
        val peak = File("/proc/self/status").useLines { lines -> lines.firstOrNull { it.startsWith("VmHWM:") } }
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "Swipe n=${samples.size} top1=$first top4=$top4 dictionaryMs=$dictionaryMs " +
                "modelWithVerifyMs=$modelMs medianMs=${timings[16] / 1e6} p95Ms=${timings[30] / 1e6} $peak\n")
        })
        assertTrue("Top 1 $first and top 4 $top4 out of 32", first >= 22 && top4 >= 24)
    }
}
