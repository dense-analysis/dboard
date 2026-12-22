// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import org.dboard.editor.Field
import org.dboard.settings.Options
import java.io.InputStream
import java.text.Normalizer

data class Emoji(val text: String, val name: String)
data class EmojiGroup(val title: String, val items: List<List<Emoji>>) {
    // Build once on the same worker as the Unicode parser. A leading space
    // lets a search term match the start of any word without retokenising.
    internal val keywords = items.map { family ->
        val base = family.first()
        " " + normalise(base.name) + " " + aliases[base.text].orEmpty()
    }
}

private val aliases = mapOf(
    "😀" to "happy smile", "😄" to "happy smile", "😊" to "smile blush",
    "😂" to "lol laugh laughing", "🤣" to "lol rofl", "😢" to "sad",
    "😭" to "sad sob", "😎" to "cool", "😍" to "love", "🥳" to "party",
    "❤️" to "love", "👍" to "like yes", "👎" to "dislike no",
    "🙏" to "thanks thank pray please", "👋" to "wave hello bye",
    "🤗" to "hug", "💪" to "strong muscle", "💩" to "poop",
    "🎉" to "celebrate congratulations", "🎂" to "birthday",
    "🇬🇧" to "uk britain british", "🇺🇸" to "us usa america",
)
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^a-z0-9]+")
private fun normalise(text: String): String {
    val plain = marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
    return separators.replace(plain, " ").trim()
}

internal fun searchEmoji(groups: List<EmojiGroup>, query: String): List<List<Emoji>> {
    val name = normalise(query)
    if (name.isEmpty()) return emptyList()
    val words = name.split(' ').map { " $it" }
    val first = mutableListOf<List<Emoji>>()
    val matches = mutableListOf<List<Emoji>>()
    for (group in groups) {
        group.keywords.forEachIndexed { i, keywords ->
            if (words.all { it in keywords }) {
                val family = group.items[i]
                if (family.first().name.equals(name, ignoreCase = true)) first += family
                else matches += family
            }
        }
    }
    return first + matches
}

internal class RecentEmoji(private val save: (String?) -> Unit) {
    private var entries = emptyList<String>()

    fun forField(field: Field, options: Options) = takeIf { options.recentEmoji && field.personal }

    fun restore(saved: String?) {
        entries = saved.orEmpty().lineSequence().filter { it.isNotBlank() }.distinct().take(24).toList()
    }

    fun record(value: String) {
        if (entries.firstOrNull() == value) return
        entries = (listOf(value) + (entries - value)).take(24)
        save(entries.joinToString("\n"))
    }

    fun clear() {
        entries = emptyList()
        save(null)
    }

    fun cells(groups: List<EmojiGroup>): List<List<Emoji>> {
        if (entries.isEmpty()) return emptyList()
        val wanted = entries.toHashSet()
        val supported = mutableMapOf<String, List<Emoji>>()
        for (group in groups) for (family in group.items) for (choice in family) {
            if (choice.text in wanted) supported[choice.text] = listOf(choice) + (family - choice)
        }
        return entries.mapNotNull(supported::get)
    }
}

fun readEmoji(data: InputStream, supported: (String) -> Boolean): List<EmojiGroup> {
    val groups = linkedMapOf<String, MutableMap<String, MutableList<Emoji>>>()
    var name = ""
    val tone = Regex("🏻|🏼|🏽|🏾|🏿")
    data.bufferedReader().useLines { rows ->
        for (line in rows) {
            if (line.startsWith("# group: ")) name = line.substring(9)
            if (!line.contains("; fully-qualified") || name.isEmpty()) continue
            val description = line.substringAfter("# ")
            val emoji = description.substringBefore(' ')
            if (!supported(emoji)) continue
            val items = groups.getOrPut(name) { linkedMapOf() }
            val variants = items.getOrPut(tone.replace(emoji, "").replace("\ufe0f", "")) { mutableListOf() }
            variants += Emoji(emoji, description.substringAfter(' ').substringAfter(' '))
        }
    }
    return groups.map { (title, entries) -> EmojiGroup(title, entries.values.toList()) }
}
