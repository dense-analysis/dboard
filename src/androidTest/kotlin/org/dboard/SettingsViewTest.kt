// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.dboard.editor.AndroidEditor
import org.dboard.editor.Document
import org.dboard.editor.Field
import org.dboard.editor.Typing
import org.dboard.language.*
import org.dboard.language.WordPreferences.Signal
import org.dboard.models.Pack
import org.dboard.models.VerificationState
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.FutureTask

class SettingsViewTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val app = runner.targetContext.applicationContext as DBoardApp

    private fun <T> ui(block: () -> T): T {
        val result = FutureTask { block() }
        runner.runOnMainSync(result)
        return result.get()
    }

    private fun View.find(label: String): View? {
        if (contentDescription == label || this is TextView && text.toString() == label) return this
        if (this is ViewGroup) {
            for (i in 0 until childCount) getChildAt(i).find(label)?.let { return it }
        }
        return null
    }

    private fun View.tap(label: String) {
        var control = checkNotNull(find(label)) { "Missing $label" }
        while (!control.isClickable) control = control.parent as View
        assertTrue(control.performClick())
    }

    private fun withSettings(section: String, ready: String, check: View.() -> Unit) =
        withPage(section, ready) { ui { it.check() } }

    private fun withPage(section: String, ready: String, check: (View) -> Unit) {
        val intent = Intent(app, Settings::class.java).putExtra("section", section)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = runner.startActivitySync(intent) as Settings
        try {
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (ui { activity.window.decorView.find(ready) == null } && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50)
            }
            runner.waitForIdleSync()
            check(ui { activity.window.decorView })
        } finally {
            ui { activity.finish() }
        }
    }

    /** Supply a real pack, or a deliberately damaged copy on a disposable profile. */
    @Test fun verificationStaysOnModelDetails() {
        val args = InstrumentationRegistry.getArguments()
        val pack = Pack.entries.find { it.name == args.getString("verifyPack") }
        assumeTrue(pack != null)
        val title = requireNotNull(pack).title
        val damaged = args.getString("damaged") == "true"
        withPage("models", title) { root ->
            fun scroll(): ScrollView {
                var view = checkNotNull(root.find("Verify installation"))
                while (view !is ScrollView) view = view.parent as View
                return view
            }
            ui { root.tap(title) }
            runner.waitForIdleSync()
            repeat(2) {
                ui {
                    scroll().scrollTo(0, 10000)
                    root.tap("Verify installation")
                    assertNotNull(root.find("Model details"))
                    assertEquals(pack, app.jobs.running)
                    val label = checkNotNull(root.find("Checking files…"))
                    val row = label.parent.parent as ViewGroup
                    assertFalse(row.isEnabled)
                    assertTrue((row.getChildAt(1) as ProgressBar).isIndeterminate)
                }
                val deadline = SystemClock.elapsedRealtime() + 60_000
                while (ui { app.jobs.running != null } && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(50)
                }
                runner.waitForIdleSync()
                ui {
                    assertNull(app.jobs.running)
                    assertNotNull(root.find("Model details"))
                    assertNotNull(root.find(title))
                    assertNotNull(root.find(if (damaged) "✕" else "✓"))
                    val expected = if (damaged) VerificationState.FAILED else VerificationState.VERIFIED
                    assertEquals(expected, app.jobs.verification?.state)
                    if (damaged) assertTrue(app.jobs.message.contains("missing or damaged"))
                    else assertNotNull(root.find("Verified"))
                    assertTrue(root.find("Verify installation")!!.getGlobalVisibleRect(android.graphics.Rect()))
                }
            }
            ui {
                root.tap("Back")
                assertNotNull(root.find("Local models"))
            }
        }
    }

    /** On a disposable profile, round-trip a real model through the app's
     * own pending MediaStore item. Intercept only the document picker. */
    @Test fun modelCopyRoundTrip() {
        val name = InstrumentationRegistry.getArguments().getString("copyPack")
        assumeTrue(name != null && Build.VERSION.SDK_INT >= 29)
        val pack = Pack.valueOf(checkNotNull(name))
        assumeTrue(pack in Pack.featured)
        val resolver = app.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "DBoard-test-${SystemClock.uptimeMillis()}.dboard")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }))
        val requests = mutableListOf<String>()
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                val action = intent.action ?: return null
                if (action != Intent.ACTION_OPEN_DOCUMENT && action != Intent.ACTION_CREATE_DOCUMENT) return null
                assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
                assertTrue(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
                requests.add(action)
                return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
            }
        }
        fun waitFor(expected: String) {
            val until = SystemClock.elapsedRealtime() + 240_000
            while (SystemClock.elapsedRealtime() < until) {
                if (ui { !app.jobs.busy && app.jobs.message.startsWith(expected) }) return
                SystemClock.sleep(100)
            }
            fail(ui { app.jobs.message })
        }
        runner.addMonitor(picker)
        try {
            withPage("models", pack.title) { root ->
                ui {
                    root.tap(pack.title)
                    root.tap("Save offline copy")
                }
                waitFor("Offline copy saved")
                ui { root.tap("Restore offline copy") }
                waitFor("Model restored")
                assertEquals(listOf(Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT), requests)
                app.models.open(pack) {}
                assertTrue(ui { pack in app.installed })
            }
        } finally {
            runner.removeMonitor(picker)
            resolver.delete(uri, null, null)
        }
    }

    @Test fun offlineBuildOffersLocalModelSetupAndRejectsDownloadRequests() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offline") == "true")
        withSettings("models", "English swipe") {
            assertFalse(app.downloadsAllowed)
            assertNotNull(find("Restore offline copy"))
            assertNotNull(find("DBoard has no Internet permission. Restore a saved model from this device."))
            app.jobs.download(Pack.SWIPE)
            assertFalse(app.jobs.busy)
            val missing = Pack.featured.firstOrNull { it !in app.installed }
            if (missing != null) {
                tap(missing.title)
                assertNotNull(find("Restore offline copy"))
                assertNull(find("This download may use mobile data. DBoard checks every file before installation."))
            }
        }
    }

    @Test fun modelPageAndTermsNeverStartADownload() = withPage("models", "English swipe") { root ->
        // Give Android a chance to deliver focus and draw each screen.
        // Eight synchronous page changes in one callback can cause an ANR.
        fun visit(link: String, vararg labels: String) {
            ui { root.tap(link) }
            runner.waitForIdleSync()
            ui {
                assertNull(app.jobs.running)
                for (label in labels) assertNotNull(label, root.find(label))
            }
        }
        ui { assertNull(app.jobs.running) }
        visit("Parakeet Ultra", "Hugging Face", "CC BY 4.0", "Moondream · Olicorne")
        visit("Read model terms", "Speech models")
        visit("Back", "Read model terms")
        visit("Back", "English swipe")
        visit("English swipe", "Read model terms")
        visit("Read model terms", "Licence")
        visit("Back", "Read model terms")
        visit("Back", "Parakeet Ultra")
    }

    @Test fun aboutLinksDirectlyToTheLicence() = withSettings("about", "GNU General Public License v3") {
        tap("GNU General Public License v3")
        assertNotNull(find("GPL-3.0"))
        tap("Back")
        assertNotNull(find("Acknowledgements"))
    }

    @Test fun choiceAndBackStayInsideThePage() = withSettings("appearance", "Theme") {
        val theme = app.options.theme
        tap("Theme")
        val selected = if (theme.label == "Dark") "Light" else "Dark"
        assertTrue(find(selected) is RadioButton)
        tap("Back")
        assertNull(find(selected))
        assertNotNull(find("Theme"))
        assertEquals(theme, app.options.theme)
    }

    @Test fun emojiPreferenceIsIndependentOfWordLearning() =
        withSettings("typing", "Remember recent emoji") {
            val before = app.options
            try {
                tap("Remember recent emoji")
                assertEquals(before.copy(recentEmoji = !before.recentEmoji), app.options)
            } finally {
                app.configure(before)
            }
        }

    @Test fun imagePreviewsAreIndependentOfHistoryAndCleaning() =
        withSettings("clipboard", "Show copied image previews") {
            val before = app.options
            try {
                tap("Show copied image previews")
                assertEquals(before.copy(imagePreviews = !before.imagePreviews), app.options)
            } finally {
                app.configure(before)
            }
        }

    @Test fun dictionaryRemovalCanBeCancelledInline() = withSettings("words", "Clear words and learning") {
        val before = app.vocabulary.words.toList()
        tap("Clear words and learning")
        assertNotNull(find("Clear"))
        tap("Cancel")
        assertNull(find("Clear"))
        assertEquals(before, app.vocabulary.words)
    }

    // Keep the alternatives and gesture scores fixed across APKs. Only
    // the preferences written by the earlier process can break the tie.
    private fun exercisePick(before: String, choice: String, seed: Boolean, privateMode: Boolean = false) {
        val connection = BaseInputConnection(View(app), true)
        val field = Field(privateMode = privateMode)
        val doc = Document(AndroidEditor(connection) { true }, field, 0, 0)
        assertTrue(doc.put(before))
        val source = object : WordSource {
            override fun suggest(
                typed: String, history: List<String>, taps: FloatArray, personal: Boolean, done: (Candidates) -> Unit,
            ) = done(Candidates(words = listOf("town", "work", "home")))
            override fun lookup(word: String, done: (Membership) -> Unit) = done(Membership.INDEXED)
            override fun swipe(
                path: Gesture, history: List<String>, personal: Boolean, hint: String?,
                done: (List<SwipeCandidate>) -> Unit,
            ) {
                assertEquals(if (privateMode) null else choice, hint)
                done(listOf(SwipeCandidate("town", 4f, 1f, 3f),
                    SwipeCandidate("work", 2f, 2f, 1f), SwipeCandidate("home", 2f, 2f, 1f)))
            }
        }
        val session = Typing(doc, field, app.options, app.vocabulary, source) {}
        session.start()
        if (seed) {
            session.choose(choice)
        } else {
            val path = Gesture(floatArrayOf(.1f, .7f), floatArrayOf(.3f, .3f), floatArrayOf(0f, 70f))
            session.wordSwipe(path) { assertTrue(it) }
        }
        assertEquals(before + if (privateMode) "town" else choice, connection.editable.toString())
        session.close()
    }

    /** Run seed and verify as separate instrumentation processes on an empty profile. */
    @Test fun learningAcrossRestarts() {
        val mode = InstrumentationRegistry.getArguments().getString("learning")
        assumeTrue(mode == "seed" || mode == "verify")
        withSettings("typing", "Learn from typing") {
            assertTrue(app.options.learn)
            val vocabulary = app.vocabulary
            val memory = vocabulary.preferences
            assertTrue(vocabulary.words.isEmpty())
            val phrases = mapOf("walk back to " to "home", "drive back to " to "work")
            if (mode == "seed") {
                assertEquals("", memory.snapshot().encode())
                vocabulary.remove("Discarded")
                repeat(2) { vocabulary.observe("Swanland", memory.context("in")!!) }
                memory.record(memory.context("arrive in"), "London", Signal.CORRECTED, "Linden")
                for ((before, choice) in phrases) repeat(2) { exercisePick(before, choice, seed = true) }
                app.savePendingChoices()
            } else {
                for ((before, choice) in phrases) {
                    exercisePick(before, choice, seed = false)
                    exercisePick(before, choice, seed = false, privateMode = true)
                }
                assertTrue(memory.excludes("discarded"))
                assertEquals("London", memory.swipeHint(memory.context("arrive in")!!))
                assertEquals(listOf("London"), memory.rank(memory.context("arrive in"), emptyList(), ""))
                vocabulary.observe("Swanland", memory.context("near")!!)
                assertEquals(listOf("Swanland"), vocabulary.words)
                tap("Learn from typing")
                assertFalse(app.options.learn)
                assertTrue(vocabulary.contains("Swanland"))
                tap("Learn from typing")
                assertTrue(app.options.learn)
                vocabulary.remove("Swanland")
                vocabulary.remove("London")
            }
        }
        val disk = app.getSharedPreferences("board", android.content.Context.MODE_PRIVATE)
        val deadline = SystemClock.elapsedRealtime() + 20_000
        while (true) {
            val restored = WordPreferences.load(disk.getString("successors", null))
            val ranked = restored.rank(restored.context("arrive in"), emptyList(), "")
            if (mode == "seed" && ranked == listOf("London") &&
                restored.swipeHint(restored.context("walk back to")!!) == "home" &&
                restored.swipeHint(restored.context("drive back to")!!) == "work") break
            if (mode == "verify" && restored.excludes("Swanland") && ranked.isEmpty() &&
                disk.getStringSet("words", null)?.isEmpty() == true && disk.getBoolean("learn", false)) break
            assertTrue("Learning did not reach storage", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(100)
        }
    }
}
