// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.keyboard

import java.io.InputStream

data class Emoji(val text: String, val name: String)
data class EmojiGroup(val title: String, val items: List<List<Emoji>>)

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
