// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

import android.text.InputType.*
import android.view.inputmethod.EditorInfo

enum class Kind { TEXT, EMAIL, URL, NUMBER, PHONE, DATE, LITERAL, PASSWORD }
enum class Capitalisation { SENTENCES, WORDS, ALL, NONE }

data class Field(
    val kind: Kind = Kind.TEXT,
    val sensitive: Boolean = false,
    val privateMode: Boolean = false,
    val capitals: Capitalisation = Capitalisation.SENTENCES,
    val action: Int = EditorInfo.IME_ACTION_NONE,
    val signed: Boolean = false,
    val decimal: Boolean = false,
    val multiline: Boolean = false,
    val keyEvents: Boolean = false,
    val terminal: Boolean = false,
    private val noSuggestionsOnly: Boolean = false,
) {
    val words get() = kind == Kind.TEXT && !sensitive
    val personal get() = words && !privateMode
    // Some search apps own the suggestions but still accept a phrase.
    val literalSearch get() = kind == Kind.LITERAL && action == EditorInfo.IME_ACTION_SEARCH &&
        !terminal && !keyEvents && !sensitive
    val digits get() = kind == Kind.NUMBER || kind == Kind.DATE || kind == Kind.PHONE
    val recognition get() = !digits
    // An ordinary editor can turn off suggestions without asking for
    // words to run together. Keep search operators and terminals literal.
    private val ordinaryText get() = !sensitive && !keyEvents && !terminal && action != EditorInfo.IME_ACTION_SEARCH
    internal val wordSpacing get() = words || (noSuggestionsOnly && ordinaryText)
    val liveSpeech get() = ordinaryText && !privateMode && (words || noSuggestionsOnly)
    val canMove get() = !sensitive && !keyEvents
    val clipboard get() = !privateMode && !sensitive

    companion object {
        fun of(type: Int, flags: Int, privateOptions: String? = null, packageName: String? = null): Field {
            val category = type and TYPE_MASK_CLASS
            val variant = type and TYPE_MASK_VARIATION
            val terminal = packageName == "com.termux" || packageName?.startsWith("com.termux.") == true
            val kind = when (category) {
                TYPE_CLASS_NUMBER -> Kind.NUMBER
                TYPE_CLASS_DATETIME -> Kind.DATE
                TYPE_CLASS_PHONE -> Kind.PHONE
                TYPE_CLASS_TEXT -> textKind(type, variant).let {
                    if (terminal && it == Kind.TEXT) Kind.LITERAL else it
                }
                else -> Kind.LITERAL
            }
            val password = kind == Kind.PASSWORD ||
                (category == TYPE_CLASS_NUMBER && variant == TYPE_NUMBER_VARIATION_PASSWORD)
            val hints = privateOptions.orEmpty().split(',').map { it.trim().substringAfterLast('.') }
            val incognito = password || flags and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0 ||
                privateOptions?.contains("incognito", ignoreCase = true) == true ||
                hints.any { it.equals("noPersonalizedLearning", ignoreCase = true) }
            val case = when {
                kind != Kind.TEXT -> Capitalisation.NONE
                type and TYPE_TEXT_FLAG_CAP_CHARACTERS != 0 -> Capitalisation.ALL
                type and TYPE_TEXT_FLAG_CAP_WORDS != 0 -> Capitalisation.WORDS
                else -> Capitalisation.SENTENCES
            }
            val action = if (flags and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) EditorInfo.IME_ACTION_NONE
                else flags and EditorInfo.IME_MASK_ACTION
            return Field(kind, password, incognito, case, action,
                signed = kind == Kind.NUMBER && type and TYPE_NUMBER_FLAG_SIGNED != 0,
                decimal = kind == Kind.NUMBER && type and TYPE_NUMBER_FLAG_DECIMAL != 0,
                multiline = category == TYPE_CLASS_TEXT && type and TYPE_TEXT_FLAG_MULTI_LINE != 0,
                keyEvents = type == TYPE_NULL, terminal = terminal,
                noSuggestionsOnly = category == TYPE_CLASS_TEXT && type and TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 &&
                    textKind(type and TYPE_TEXT_FLAG_NO_SUGGESTIONS.inv(), variant) == Kind.TEXT)
        }

        private fun textKind(type: Int, variant: Int): Kind = when (variant) {
            TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_WEB_PASSWORD,
            TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> Kind.PASSWORD
            TYPE_TEXT_VARIATION_URI -> Kind.URL
            TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Kind.EMAIL
            TYPE_TEXT_VARIATION_FILTER, TYPE_TEXT_VARIATION_PHONETIC -> Kind.LITERAL
            else -> if (type and (TYPE_TEXT_FLAG_NO_SUGGESTIONS or TYPE_TEXT_FLAG_AUTO_COMPLETE) != 0)
                Kind.LITERAL else Kind.TEXT
        }
    }
}
