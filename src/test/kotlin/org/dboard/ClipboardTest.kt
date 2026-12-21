// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.clipboard.*
import org.junit.Assert.*
import org.junit.Test

class ClipboardTest {
    private var time = 100_000_000L
    private val url = "https://youtu.be/video?si=id"
    private val result = "https://youtu.be/video"
    private val history = History { time }
    private val enabled = ClipOptions(clean = true, save = true, minutes = 60)
    private var reads = 0
    private var writes = 0
    private var changed: (() -> Unit)? = null
    private var between: (() -> Unit)? = null
    private var current: PlainClip? = PlainClip(url, time)
    private var writable = true
    private val core = ClipboardCore(object : ClipAccess {
        override fun read(): PlainClip? { reads++; return current }
        override fun replace(source: PlainClip, value: String, live: () -> Boolean): Boolean {
            between?.invoke()
            if (current != source || !live()) return false
            if (!writable) throw SecurityException()
            writes++
            current = PlainClip(value, ++time)
            changed?.invoke()
            return true
        }
    }, history)

    @Test fun recursiveListenerAndDelayedNotification() {
        changed = { core.collect(enabled) }
        assertEquals(result, core.collect(enabled))
        assertEquals(1, writes)
        assertEquals(2, reads)
        assertEquals(result, core.collect(enabled))
        assertEquals(1, writes)
        assertEquals(listOf(result), history.entries(60))
    }

    @Test fun echoCannotReintroducePrivateCopyOrExtendExpiry() {
        history.pause()
        time += 1000
        assertEquals(result, core.collect(enabled))
        assertEquals(result, core.collect(enabled))
        assertTrue(history.entries(60).isEmpty())
        val copied = ++time
        current = PlainClip(url, copied)
        time += 80
        core.collect(enabled)
        core.collect(enabled)
        assertEquals(listOf(result), history.entries(60))
        time = copied + 60 * 60_000
        core.collect(enabled)
        assertTrue(history.entries(60).isEmpty())
        current = PlainClip(result, ++time)
        core.collect(enabled)
        assertEquals(listOf(result), history.entries(60))
    }

    @Test fun cleaningAnExpiredOrClearedClipNeverAddsItBack() {
        history.clear()
        time++
        core.collect(enabled)
        core.collect(enabled)
        assertTrue(history.entries(60).isEmpty())
        current = PlainClip(url, time - 4_000_000)
        core.collect(enabled)
        core.collect(enabled)
        assertTrue(history.entries(60).isEmpty())
    }

    @Test fun neverOverwriteAnotherCopy() {
        between = { current = PlainClip("more recent", ++time) }
        assertNull(core.collect(enabled))
        assertEquals(0, writes)
        assertEquals("more recent", core.collect(enabled))
        assertEquals(listOf("more recent"), history.entries(60))
    }

    @Test fun disablingWhileCleaningCancelsTheWrite() {
        var valid = true
        between = { valid = false }
        assertNull(core.collect(enabled) { valid })
        assertTrue(history.entries(60).isEmpty())
        assertEquals(0, writes)
    }

    @Test fun pasteRechecksEligibilityExpiryAndCleaning() {
        val noHistory = enabled.copy(save = false)
        assertEquals(result, core.paste(url, noHistory) { true })
        assertEquals(result, current?.text)
        current = PlainClip("second", ++time)
        assertNull(core.paste(result, noHistory) { true })
        assertEquals("second", core.collect(enabled))
        current = null
        assertEquals("second", core.paste("second", enabled) { true })
        time += 60 * 60_000
        assertNull(core.paste("second", enabled) { true })
        current = PlainClip("private", time)
        assertNull(core.paste("private", enabled) { false })
        assertTrue(history.entries(60).isEmpty())
    }

    @Test fun undatedClipCanBeCleanedButCannotOutliveItsSource() {
        current = PlainClip(url, 0)
        assertEquals(result, core.collect(enabled))
        assertTrue(history.entries(60).isEmpty())
        assertEquals(result, core.collect(enabled))
        assertTrue(history.entries(60).isEmpty())
    }

    @Test fun disabledAndIndependentHistory() {
        val off = enabled.copy(save = false, clean = false)
        assertNull(core.collect(off))
        assertEquals(0, reads)
        assertEquals(url, core.collect(off, explicit = true))
        assertEquals(url, core.collect(enabled.copy(clean = false)))
        assertEquals(listOf(url), history.entries(60))
        assertEquals(0, writes)
        history.clear()
        current = PlainClip(url, ++time)
        assertEquals(result, core.collect(enabled.copy(save = false)))
        assertTrue(history.entries(60).isEmpty())
        assertEquals(1, writes)
    }

    @Test fun deniedWritesStaleRequestsAndUnsupportedItems() {
        writable = false
        assertNull(core.collect(enabled) { false })
        assertEquals(0, reads)
        assertEquals(result, core.collect(enabled, explicit = true))
        assertEquals(listOf(result), history.entries(60))
        current = null
        assertNull(core.collect(enabled))
        assertEquals(listOf(result), history.entries(60))
    }

    @Test fun expiryCapacityAndClear() {
        repeat(40) { history.remember("clip $it", ++time, 5) }
        assertEquals(24, history.entries(5).size)
        time += 299_999
        assertEquals(listOf("clip 39"), history.entries(5))
        time++
        assertTrue(history.entries(5).isEmpty())
        history.remember("old", time - 400_000, 5)
        assertTrue(history.entries(5).isEmpty())
        val stamp = ++time
        history.remember("secret", stamp, 5)
        history.clear()
        history.remember("secret", stamp, 5)
        assertTrue(history.entries(5).isEmpty())
    }
}
