// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.clipboard.ProtectedLinks
import org.dboard.clipboard.TrackingRules
import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** The parser validates a candidate. Output slices always come from the original string. */
object Links {
    private val bare = TrackingRules.bareSites.joinToString("|") { Regex.escape(it) }
    private val urls = Regex(
        """(?i)(?<![\p{L}\p{N}_@%+/.\\-])(?:https?://|(?<![:=])(?:www\.|(?:$bare)(?=[/?#:])))""" +
            """[^\s\p{Z}\p{Cc}<>"“”«»]+""",
    )
    private val boundary = Regex("""(?i)[,;](?=https?://)""")
    private val unsafe = Regex("""[\u0000-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069]""")
    private const val punctuation = ".,!?;:'’。！？、，"

    fun clean(text: String): String {
        if ('?' !in text || '.' !in text && !text.contains("://")) return text
        return urls.replace(text) { match ->
            val value = match.value
            var start = 0
            buildString {
                for (separator in boundary.findAll(value)) {
                    append(candidate(value.substring(start, separator.range.first)))
                    append(separator.value)
                    start = separator.range.last + 1
                }
                append(candidate(value.substring(start)))
            }
        }
    }

    private fun candidate(value: String): String {
        if (value.length > 16384 || '?' !in value || unsafe.containsMatchIn(value)) return value
        val token = withoutPunctuation(value)
        val addedScheme = !token.startsWith("https://", true) && !token.startsWith("http://", true)
        val raw = if (addedScheme) "https://$token" else token
        return try {
            val first = rewrite(raw)
            if (first == raw) value else {
                val result = first + value.substring(token.length)
                // Reject ambiguous boundaries that would expose another removable parameter.
                val again = withoutPunctuation(result)
                if (rewrite(again) != again) value else if (addedScheme) result.removePrefix("https://") else result
            }
        } catch (_: IllegalArgumentException) {
            value
        }
    }

    private fun withoutPunctuation(value: String): String {
        var end = value.length
        var round = value.count { it == ')' } - value.count { it == '(' }
        var square = value.count { it == ']' } - value.count { it == '[' }
        while (end > 0) {
            when (value[end - 1]) {
                in punctuation, '}' -> end--
                ')' -> if (round-- > 0) end-- else break
                ']' -> if (square-- > 0) end-- else break
                else -> break
            }
        }
        return value.substring(0, end)
    }

    private fun host(uri: URI): String? {
        val authority = uri.rawAuthority ?: return null
        if (authority.isBlank() || authority.endsWith(':') || '@' in authority || '%' in authority) return null
        val port = authority.substringAfterLast(':')
        if (':' in authority && !authority.endsWith(']') && port.toIntOrNull() !in 1..65535) return null
        val host = uri.host ?: run {
            val raw = authority.substringBefore(':')
            if (raw.all { it.code < 128 }) return null
            val ascii = IDN.toASCII(raw, IDN.USE_STD3_ASCII_RULES)
            if (ascii.length > 253 || '.' !in ascii) return null
            // Do not grant service-specific matches based on Unicode compatibility folding.
            return raw.lowercase(Locale.ROOT)
        }
        if (host.endsWith('.') || host.length > 253 || '.' !in host && ':' !in host) return null
        return host.lowercase(Locale.ROOT)
    }

    private fun rewrite(raw: String): String {
        val uri = URI.create(raw)
        val query = uri.rawQuery ?: return raw
        if (query.isEmpty() || ';' in query || "://" in query) return raw
        val host = host(uri) ?: return raw
        val path = uri.path ?: return raw
        val fragment = uri.fragment.orEmpty()
        if (unsafe.containsMatchIn(uri.toString()) || unsafe.containsMatchIn(path) ||
            unsafe.containsMatchIn(fragment) || '\ufffd' in fragment || '\ufffd' in path ||
            '\\' in path || '\ufffd' in uri.query || '%' in path) return raw
        val parts = query.split('&')
        if (parts.size > 256) return raw
        val names = ArrayList<String>(parts.size)
        val values = ArrayList<String>(parts.size)
        val params = mutableMapOf<String, String>()
        for (part in parts) {
            val name = decode(part.substringBefore('='))
            if (name.isBlank() || name.any { it in "&#=?;%" } || unsafe.containsMatchIn(name)) return raw
            val value = decode(part.substringAfter('=', ""))
            if (unsafe.containsMatchIn(value) || "://" in value && name != "ref_url") return raw
            if (name in params && name == "ref_src") return raw
            names += name
            values += value
            params[name] = value
        }
        if (ProtectedLinks.protected(host, path.lowercase(), fragment.lowercase(), params.keys)) return raw
        val kept = parts.filterIndexed { index, _ ->
            !TrackingRules.drop(host, uri.rawPath, names[index], values[index], params)
        }
        if (kept.size == parts.size) return raw
        val prefix = raw.substringBefore('?')
        val suffix = uri.rawFragment?.let { "#$it" }.orEmpty()
        return prefix + (if (kept.isEmpty()) "" else kept.joinToString("&", "?")) + suffix
    }

    private fun decode(value: String) = URLDecoder.decode(value, "UTF-8").lowercase(Locale.ROOT)
}
