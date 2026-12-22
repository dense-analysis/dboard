// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.editor

import java.lang.Character.codePointAt
import java.lang.Character.codePointBefore
import java.lang.Character.charCount

private fun Int.trailing() = this in 0x1f3fb..0x1f3ff || this in 0xe0020..0xe007f ||
    this == 0xfe0f || this == 0xfe0e || Character.getType(this) == Character.NON_SPACING_MARK.toInt() ||
    Character.getType(this) == Character.ENCLOSING_MARK.toInt() ||
    Character.getType(this) == Character.COMBINING_SPACING_MARK.toInt()

/** Returns a UTF-16 boundary after one base, its marks and joined emoji. */
fun String.nextCluster(index: Int = 0): Int {
    if (index >= length) return length
    val first = codePointAt(this, index)
    var i = index + charCount(first)
    if (first in 0x1f1e6..0x1f1ff && i < length && codePointAt(this, i) in 0x1f1e6..0x1f1ff) i += 2
    while (i < length) {
        val next = codePointAt(this, i)
        when {
            next.trailing() -> i += charCount(next)
            next == 0x200d && i + 1 < length -> {
                i++
                i += charCount(codePointAt(this, i))
            }
            else -> return i
        }
    }
    return i
}

fun String.previousCluster(end: Int = length): Int {
    if (end == 0) return 0
    var i = end
    do {
        val cp = codePointBefore(this, i)
        i -= charCount(cp)
        if (cp in 0x1f1e6..0x1f1ff) {
            var j = i
            while (j >= 2 && codePointBefore(this, j) in 0x1f1e6..0x1f1ff) j -= 2
            if ((i - j) % 4 != 0) i -= 2
        }
        if (cp.trailing()) continue
        if (i < 2 || this[i - 1] != '\u200d') break
        i--
    } while (i > 0)
    return i
}

fun String.lastWords(count: Int): String {
    var i = length
    repeat(count.coerceIn(0, 24)) {
        while (i > 0 && this[i - 1].isWhitespace()) i--
        while (i > 0 && !this[i - 1].isWhitespace()) i--
    }
    return substring(i)
}

private val sentenceBreaks = charArrayOf('.', '!', '?', '\n', '…')
private fun Char.englishLetter() = this in 'a'..'z' || this in 'A'..'Z'

/** Walk backwards so long sessions never allocate matches for the whole window. */
fun String.history(): List<String> {
    val result = ArrayList<String>(8)
    var i = length
    while (i > 0 && result.size < 8) {
        val c = this[i - 1]
        if (c in sentenceBreaks) break
        if (!c.englishLetter()) {
            i--
            continue
        }
        val end = i
        do {
            while (i > 0 && this[i - 1].englishLetter()) i--
            if (i < 2 || this[i - 1] !in "'’" || !this[i - 2].englishLetter()) break
            i--
        } while (true)
        result.add(substring(i, end).replace('’', '\'').lowercase())
    }
    result.reverse()
    return result
}

fun String.needsCapital(mode: Capitalisation): Boolean {
    return when (mode) {
        Capitalisation.ALL -> true
        Capitalisation.NONE -> false
        Capitalisation.WORDS -> lastOrNull()?.isLetterOrDigit() != true
        Capitalisation.SENTENCES -> {
            val prior = trimEnd { it == ' ' || it == '\t' || it in "\"'‘’“”([])" }
            prior.isEmpty() || prior.endsWith('\n') ||
                (prior.length < length && prior.last() in sentenceBreaks)
        }
    }
}

fun String.formatted(upper: Boolean, lock: Boolean = false): String = when {
    lock -> uppercase()
    upper -> replaceFirstChar { it.uppercaseChar() }
    else -> this
}

fun Char.wordPart() = isLetter() || this in "'’-"
fun Char.joined() = isLetterOrDigit() || this in "_'’@/\\#-"

fun String.canStartWord(): Boolean {
    val last = lastOrNull() ?: return true
    if (last.isWhitespace()) return true
    if (last.joined() || last in ".?&=+%") return false
    // A name inside a URL, address or identifier is not independent vocabulary.
    return takeLastWhile { !it.isWhitespace() }.none { it in "@/\\#=_" }
}
