// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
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

    private fun withSettings(section: String, ready: String, check: View.() -> Unit) {
        val intent = Intent(app, Settings::class.java).putExtra("section", section)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = runner.startActivitySync(intent) as Settings
        try {
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (ui { activity.window.decorView.find(ready) == null } && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50)
            }
            ui { activity.window.decorView.check() }
        } finally {
            ui { activity.finish() }
        }
    }

    @Test fun modelPageAndTermsNeverStartADownload() = withSettings("models", "English swipe") {
        assertNull(app.jobs.running)
        tap("Parakeet Ultra")
        assertNotNull(find("Hugging Face"))
        assertNotNull(find("CC BY 4.0"))
        assertNotNull(find("Moondream · Olicorne"))
        tap("Read model terms")
        assertNotNull(find("Speech models"))
        tap("Back")
        tap("Back")
        tap("English swipe")
        tap("Read model terms")
        assertNotNull(find("Licence"))
        tap("Back")
        assertNotNull(find("Read model terms"))
        tap("Back")
        assertNotNull(find("Parakeet Ultra"))
        assertNull(app.jobs.running)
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
}
