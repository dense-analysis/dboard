// SPDX-License-Identifier: GPL-3.0-only
package org.dboard

import org.dboard.models.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModelStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = tmp.root.resolve("models")
    private val good = "validated"
    private val sha = MessageDigest.getInstance("SHA-256").digest(good.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val catalog = Catalog(
        "SWIPE\ta/b\t9\t$sha\nSWIPE\tc\t9\t$sha\nTINY\tmodel.bin\t9\t$sha".byteInputStream()
    )

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { archive ->
            for ((name, value) in entries) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(value.toByteArray())
                archive.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test fun validInstallOpenAndRemove() {
        val store = ModelStore(root, catalog)
        store.install(Pack.SWIPE, zip("a/b" to good, "c" to good))
        assertTrue(store.installed(Pack.SWIPE))
        assertEquals(18, store.usage(Pack.SWIPE))
        assertEquals(good, store.open(Pack.SWIPE) { it.resolve("c").readText() })
        store.remove(Pack.SWIPE)
        assertFalse(store.installed(Pack.SWIPE))
    }

    @Test fun rejectUnexpectedOrMissingPartsAndKeepPrevious() {
        val store = ModelStore(root, catalog)
        store.install(Pack.SWIPE, zip("a/b" to good, "c" to good))
        for (bad in listOf(
            zip("../escape" to good), zip("/absolute" to good), zip("a/b" to good),
            zip("a/b" to "X".repeat(2000000)), zip("a/b" to good, "c" to "123456789"),
            zip("a/b" to good, "c" to good, "lib.so" to good), "not a zip".byteInputStream()
        )) {
            assertThrows(IOException::class.java) { store.install(Pack.SWIPE, bad) }
            assertEquals(good, store.open(Pack.SWIPE) { it.resolve("a/b").readText() })
            assertFalse(root.resolve("escape").exists())
            assertFalse(root.resolve(".install-SWIPE").exists())
        }
    }

    @Test fun insufficientSpaceAndCorruption() {
        assertThrows(NoSpace::class.java) {
            ModelStore(root, catalog) { 8 }.install(Pack.TINY, good.byteInputStream())
        }
        val store = ModelStore(root, catalog)
        store.install(Pack.TINY, good.byteInputStream())
        root.resolve("TINY/model.bin").writeText("123456789")
        assertThrows(BadModel::class.java) { store.open(Pack.TINY) { fail() } }
        assertFalse(store.installed(Pack.TINY))
        store.install(Pack.TINY, good.byteInputStream())
        assertTrue(store.installed(Pack.TINY))
    }

    @Test fun interruptedReplacementDoesNotAffectInstalledCopy() {
        val store = ModelStore(root, catalog)
        store.install(Pack.SWIPE, zip("a/b" to good, "c" to good))
        assertThrows(IOException::class.java) {
            store.install(Pack.SWIPE, zip("a/b" to good, "c" to good)) { throw IOException() }
        }
        assertTrue(store.installed(Pack.SWIPE))
        store.open(Pack.SWIPE) { assertTrue(it.isDirectory) }
        assertFalse(root.resolve(".install-SWIPE").exists())
    }

    @Test fun importingSpeechNeverBlocksOpeningSwipe() {
        val store = ModelStore(root, catalog)
        store.install(Pack.SWIPE, zip("a/b" to good, "c" to good))
        val pool = Executors.newFixedThreadPool(2)
        val installing = CountDownLatch(1)
        val resume = CountDownLatch(1)
        try {
            val speech = pool.submit {
                store.install(Pack.TINY, good.byteInputStream()) {
                    installing.countDown()
                    assertTrue(resume.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(installing.await(2, TimeUnit.SECONDS))
            val swipe = pool.submit<String> { store.open(Pack.SWIPE) { it.resolve("c").readText() } }
            assertEquals(good, swipe.get(2, TimeUnit.SECONDS))
            resume.countDown()
            speech.get(2, TimeUnit.SECONDS)
            assertTrue(store.installed(Pack.TINY))
        } finally {
            resume.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun interruptedInstallRecoversOnRestart() {
        root.resolve(".install-TINY").mkdirs()
        root.resolve(".old-TINY").mkdirs()
        root.resolve(".old-TINY/model.bin").writeText(good)
        val store = ModelStore(root, catalog)
        assertTrue(store.installed(Pack.TINY))
        assertFalse(root.resolve(".install-TINY").exists())
    }

    @Test fun productionCatalogHasEveryPack() {
        val catalog = Catalog(File("src/main/assets/catalog.tsv").inputStream())
        Pack.entries.forEach { pack ->
            assertTrue(catalog.size(pack) > 0)
            assertEquals(catalog[pack].size, catalog[pack].distinctBy { it.path }.size)
        }
    }
}
