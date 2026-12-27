// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.settings

import org.dboard.models.Pack

enum class Theme(val label: String) { SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark") }
enum class Feedback { SYSTEM, SOFT, FIRM, OFF }
enum class English { GB, US }

data class Options(
    val language: English = English.GB,
    val theme: Theme = Theme.DARK,
    val height: Int = 100,
    val numbers: Boolean = false,
    val feedback: Feedback = Feedback.SYSTEM,
    val capitalise: Boolean = true,
    val fullStop: Boolean = true,
    val correct: Boolean = true,
    val predict: Boolean = true,
    val learn: Boolean = true,
    val swipe: Boolean = true,
    val clean: Boolean = true,
    val history: Boolean = false,
    val expiryMinutes: Int = 60,
    val speech: Pack? = null,
    val silenceSeconds: Int = 4,
    val keepSeconds: Int = 60,
    val imagePreviews: Boolean = true,
    val recentEmoji: Boolean = true,
) {
    fun engine(installed: Set<Pack>): Pack? = voiceModels(installed).firstOrNull()

    internal fun voiceModels(installed: Set<Pack>): List<Pack> = buildList {
        if (speech != null && speech.isSpeech && speech in installed) add(speech)
        engines.filterTo(this) { it != speech && it in installed }
    }

    fun values() = mapOf(
        "language" to language.name,
        "theme" to theme.name,
        "height" to height,
        "numbers" to numbers,
        "feedback" to feedback.name,
        "capitalise" to capitalise,
        "fullStop" to fullStop,
        "correct" to correct,
        "predict" to predict,
        "learn" to learn,
        "swipe" to swipe,
        "clean" to clean,
        "history" to history,
        "imagePreviews" to imagePreviews,
        "recentEmoji" to recentEmoji,
        "expiry" to expiryMinutes,
        "speech" to speech?.name.orEmpty(),
        "silence" to silenceSeconds,
        "keep" to keepSeconds,
    )

    companion object {
        private val engines = listOf(Pack.ULTRA, Pack.PARAKEET, Pack.SMALL, Pack.BASE, Pack.TINY)
        val heights = listOf(80, 90, 100, 110, 120, 130)
        val expiry = listOf(5, 15, 60, 240, 1440)
        val silence = listOf(0, 2, 4, 8, 15)
        val retention = listOf(0, 30, 60, 300, 900)

        fun read(data: Map<String, *>): Options {
            val defaults = Options()
            fun bool(key: String, fallback: Boolean) = data[key] as? Boolean ?: fallback
            fun number(key: String, items: List<Int>, fallback: Int) =
                (data[key] as? Int)?.takeIf { it in items } ?: fallback
            return Options(
                language = English.entries.find { it.name == data["language"] } ?: defaults.language,
                theme = Theme.entries.find { it.name == data["theme"] } ?: defaults.theme,
                height = number("height", heights, defaults.height),
                numbers = bool("numbers", defaults.numbers),
                feedback = Feedback.entries.find { it.name == data["feedback"] } ?: defaults.feedback,
                capitalise = bool("capitalise", defaults.capitalise),
                fullStop = bool("fullStop", defaults.fullStop),
                correct = bool("correct", defaults.correct),
                predict = bool("predict", defaults.predict),
                learn = bool("learn", defaults.learn),
                swipe = bool("swipe", defaults.swipe),
                clean = bool("clean", defaults.clean),
                history = bool("history", defaults.history),
                imagePreviews = bool("imagePreviews", defaults.imagePreviews),
                recentEmoji = bool("recentEmoji", defaults.recentEmoji),
                expiryMinutes = number("expiry", expiry, defaults.expiryMinutes),
                speech = Pack.entries.find { it.isSpeech && it.name == data["speech"] },
                silenceSeconds = number("silence", silence, defaults.silenceSeconds),
                keepSeconds = number("keep", retention, defaults.keepSeconds),
            )
        }
    }
}
