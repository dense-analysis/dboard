// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import android.view.inputmethod.EditorInfo
import org.dboard.editor.Field
import org.dboard.editor.Kind
import org.dboard.settings.English
import org.dboard.settings.Options

enum class Page { ABC, SYMBOLS, MORE, KEYPAD }
enum class Action { TYPE, SHIFT, DELETE, ENTER, SPACE, ABC, SYMBOLS, MORE, NONE }
enum class Icon {
    SHIFT, LOCK, BIN, DELETE, ENTER, SEARCH, GO, NEXT, DONE, EMOJI, CLIP, MIC, GEAR, LEFT, CLOSE, STOP, CLOCK,
}

data class Key(
    val label: String,
    val width: Float = 1f,
    val action: Action = Action.TYPE,
    val icon: Icon? = null,
    val alternatives: String = "",
    val twoRows: Boolean = false,
) {
    val letter = action == Action.TYPE && label.length == 1 && label.first() in 'a'..'z'
    // Two-row menus reserve the last cell for a short slide to the right.
    val defaultIndex get() = if (twoRows) alternatives.lastIndex - 1 else 0
    val hint = alternatives.getOrNull(defaultIndex)?.toString().orEmpty()
    val opensEmoji get() = icon == Icon.EMOJI
    val upper = if (letter) label.uppercase() else label
    val special get() = action != Action.TYPE && action != Action.SPACE
    fun display(shift: Boolean) = if (shift) upper else label
}

data class Row(val keys: List<Key>, val inset: Float = 0f, val height: Float = 1f)

object Keys {
    private val accents = mapOf(
        'a' to "áàâäãåæā", 'c' to "çćč", 'd' to "ďð", 'e' to "éèêëēėę",
        'g' to "ğ", 'i' to "íìîïīį", 'l' to "ł", 'n' to "ñń",
        'o' to "óòôöõøœō", 's' to "ßśš", 't' to "þť", 'u' to "úùûüū",
        'y' to "ýÿ", 'z' to "žźż",
    )
    private const val digits = "1234567890"
    private val shift = Key("Shift", 1.5f, Action.SHIFT, Icon.SHIFT)
    private val delete = Key("Backspace", 1.5f, Action.DELETE, Icon.DELETE)
    private val abc = Key("ABC", 1.5f, Action.ABC)
    private val symbols = Key("?123", 1.5f, Action.SYMBOLS)
    private val more = Key("=\\<", 1.5f, Action.MORE)

    fun rows(page: Page, field: Field, options: Options): List<Row> {
        if (page == Page.KEYPAD) return pad(field)
        val uk = options.language == English.GB
        val rows = when (page) {
            Page.ABC -> letters(uk, options.numbers)
            Page.SYMBOLS -> listOf(
                Row(characters(digits)),
                Row(characters(if (uk) "@#£_&-+()/" else "@#\$_&-+()/")),
                Row(listOf(more) + characters("*\"':;!?") + delete),
            )
            Page.MORE -> listOf(
                Row(characters("~`|•√π÷×¶∆")),
                Row(characters(if (uk) "€¥\$¢^°={}\\" else "€¥£¢^°={}\\")),
                Row(listOf(symbols) + characters("%©®™✓[]") + delete),
            )
            else -> error("Numeric layout handled separately")
        }
        return rows + bottom(field, page == Page.ABC, uk)
    }

    private fun twoRowKey(label: String, top: String, bottom: String): Key {
        require(top.length == bottom.length && bottom.length >= 2)
        return Key(label, alternatives = top + bottom, twoRows = true)
    }

    private fun characters(letters: String) = letters.map { c ->
        if (c == '£') return@map twoRowKey("£", "₹¥₩", "¢€$")
        Key(c.toString(), alternatives = when (c) {
            '0' -> "⁰∅"
            '1' -> "¹½⅓¼⅛"
            '2' -> "²⅔"
            '3' -> "³¾⅜"
            '5' -> "⅝"
            '7' -> "⅞"
            '$' -> "€¥₹₩¢"
            '(' -> "<[{"
            ')' -> ">]}"
            '-' -> "–—·"
            '+' -> "±"
            '=' -> "≠≈∞"
            '"' -> "“”„«»"
            '\'' -> "‘’‹›"
            '!' -> "¡"
            '?' -> "¿"
            '/' -> "\\"
            else -> ""
        })
    }

    private fun letters(uk: Boolean, numbers: Boolean): List<Row> {
        fun row(text: String, symbols: String) = text.mapIndexed { i, c ->
            val variants = symbols.getOrNull(i)?.toString().orEmpty() + accents[c].orEmpty()
            Key(c.toString(), alternatives = variants)
        }
        return buildList {
            if (numbers) add(Row(characters(digits), height = .84f))
            add(Row(row("qwertyuiop", if (numbers) "" else digits)))
            add(Row(row("asdfghjkl", if (uk) "@#£_&-+()" else "@#\$_&-+()"), inset = .5f))
            add(Row(listOf(shift) + row("zxcvbnm", "*\"':;!?") + delete))
        }
    }

    private fun bottom(field: Field, letters: Boolean, uk: Boolean): Row {
        val url = field.kind == Kind.URL
        val address = field.kind == Kind.EMAIL
        val comma = when {
            address && letters -> Key("@", alternatives = "_,")
            url && letters -> Key("/", alternatives = ":_")
            field.sensitive -> Key(",")
            else -> Key(",", icon = Icon.EMOJI)
        }
        val middle = when {
            address || url -> Key(".com")
            field.sensitive -> Key("'")
            letters -> null
            else -> Key("<", alternatives = ">{[")
        }
        val period = twoRowKey(".", "@#…:;", if (letters) "/>!,?" else "/,!>?")
        val space = Key(if (uk) "English (UK)" else "English (US)", if (middle == null) 5f else 4f, Action.SPACE)
        return Row(listOfNotNull(if (letters) symbols else abc, comma, middle, space, period, enter(field)))
    }

    private fun enter(field: Field): Key {
        val icon = when (field.action) {
            EditorInfo.IME_ACTION_SEARCH -> Icon.SEARCH
            EditorInfo.IME_ACTION_DONE -> Icon.DONE
            EditorInfo.IME_ACTION_NEXT -> Icon.NEXT
            EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_GO -> Icon.GO
            else -> Icon.ENTER
        }
        val label = when (field.action) {
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_PREVIOUS -> "Previous"
            else -> "Enter"
        }
        return Key(label, 1.5f, Action.ENTER, icon)
    }

    private fun pad(field: Field): List<Row> {
        val blank = Key("", action = Action.NONE)
        val phone = field.kind == Kind.PHONE
        val date = field.kind == Kind.DATE
        val extras = when {
            phone -> listOf(Key("+"), Key("*"), Key("#"), Key("Space", action = Action.SPACE))
            date -> listOf(Key("/"), Key("-"), Key(":"), Key("Space", action = Action.SPACE))
            else -> listOf(
                if (field.decimal) Key(".", alternatives = ",") else blank,
                if (field.signed) Key("-", alternatives = "+") else blank,
                blank, blank,
            )
        }
        fun row(vararg keys: Key) = Row(keys.map { it.copy(width = 2.5f) })
        return listOf(
            row(Key("1"), Key("2"), Key("3"), delete),
            row(Key("4"), Key("5"), Key("6"), extras[0]),
            row(Key("7"), Key("8"), Key("9"), extras[1]),
            row(extras[2], Key("0"), extras[3], enter(field)),
        )
    }
}
