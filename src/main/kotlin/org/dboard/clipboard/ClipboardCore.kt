// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.clipboard

import org.dboard.Links

data class PlainClip(val text: String, val timestamp: Long)
data class ClipOptions(val clean: Boolean, val save: Boolean, val minutes: Int)

interface ClipAccess {
    fun read(): PlainClip?

    /** False if the source changed. Throw SecurityException if writing is disallowed. */
    fun replace(source: PlainClip, value: String, live: () -> Boolean): Boolean
}

class History(private val now: () -> Long = System::currentTimeMillis) {
    private data class Item(val text: String, val at: Long)
    private val items = ArrayDeque<Item>()
    private var ignoreThrough = 0L
    private var publication = -1L

    // Android assigns a fresh timestamp when the IME publishes a cleaned copy.
    // A later callback must never make that copy look like a new user action.
    @Synchronized fun published(stamp: Long?) {
        publication = stamp ?: now()
    }

    @Synchronized fun remember(text: String, timestamp: Long, minutes: Int) {
        if (timestamp <= 0 || timestamp == publication) return
        val at = minOf(timestamp, now())
        if (text.isBlank() || text.length > 32_768 || at <= ignoreThrough || at <= cutoff(minutes)) return
        if (items.firstOrNull()?.text == text && items.first().at == at) return
        items.removeAll { it.text == text }
        items.addFirst(Item(text, at))
        while (items.size > 24) items.removeLast()
    }

    @Synchronized fun clear() {
        ignoreThrough = now()
        items.clear()
    }

    @Synchronized fun pause() { ignoreThrough = now() }

    @Synchronized fun entries(minutes: Int): List<String> {
        expire(minutes)
        return items.map { it.text }
    }

    @Synchronized fun contains(text: String, minutes: Int): Boolean {
        expire(minutes)
        return items.any { it.text == text }
    }

    @Synchronized fun expire(minutes: Int): Long? {
        val oldest = cutoff(minutes)
        items.removeAll { it.at <= oldest || it.at > now() }
        return items.minOfOrNull { it.at - oldest }
    }

    private fun cutoff(minutes: Int) = now() - minutes * 60_000L
}

/** Called on one worker. No input text is retained after processing except opted-in history. */
class ClipboardCore(private val access: ClipAccess, private val history: History) {
    private var busy = false

    fun collect(settings: ClipOptions, explicit: Boolean = false, live: () -> Boolean = { true }): String? {
        if (busy || (!explicit && !settings.clean && !settings.save) || !live()) return null
        busy = true
        return try {
            val source = access.read() ?: return null
            val text = if (settings.clean) Links.clean(source.text) else source.text
            if (!live()) return null
            var replaced = false
            if (text != source.text) {
                try {
                    if (!access.replace(source, text, live)) return null
                    replaced = true
                } catch (_: SecurityException) {
                    // Some systems allow the IME to read but deny a background write.
                }
            }
            if (settings.save && live()) history.remember(text, source.timestamp, settings.minutes)
            if (replaced) {
                val latest = try { access.read() } catch (_: RuntimeException) { null }
                history.published(latest?.takeIf { it.text == text }?.timestamp)
            }
            text
        } catch (_: RuntimeException) {
            // The OS can revoke clipboard access or reject a malformed parcel at any time.
            null
        } finally {
            busy = false
        }
    }

    fun paste(entry: String, settings: ClipOptions, live: () -> Boolean): String? {
        if (!live()) return null
        val latest = collect(settings, explicit = true, live)
        if (!live()) return null
        val value = if (settings.clean) Links.clean(entry) else entry
        if (value == latest) return value
        return value.takeIf { settings.save && history.contains(entry, settings.minutes) }
    }
}
