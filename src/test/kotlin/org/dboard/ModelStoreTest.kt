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

class ModelStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = tmp.root.resolve("models")
    private val good = "validated"
    private val sha = MessageDigest.getInstance("SHA-256").digest(good.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val catalog = Catalog(
        "SWIPE\ta/b\t9\t$sha\nSWIPE\tc\t9\t$sha\nSMALL\tmodel.bin\t9\t$sha".byteInputStream()
    )

    private val source = ModelSource { _, _, offset -> Body(offset, good.drop(offset.toInt()).byteInputStream()) }

    @Test fun validInstallOpenAndRemove() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        assertTrue(store.installed(Pack.SWIPE))
        assertEquals(18, store.usage(Pack.SWIPE))
        assertEquals(good, store.open(Pack.SWIPE) { it.resolve("c").readText() })
        store.remove(Pack.SWIPE)
        assertFalse(store.installed(Pack.SWIPE))
    }

    private fun ModelStore.savedCopy(pack: Pack = Pack.SWIPE): ByteArray {
        val bytes = ByteArrayOutputStream()
        saveCopy(pack, bytes)
        return bytes.toByteArray()
    }

    @Test fun localCopyRestoresAcrossFreshStorageAndContainsOnlyTheSelectedPack() {
        val original = ModelStore(root, catalog)
        original.download(Pack.SWIPE, source)
        val copy = original.savedCopy()
        original.download(Pack.SMALL, source)
        root.resolve("SWIPE/secret.txt").writeText("unrelated data")
        root.resolve("user-preferences").writeText("private words")
        assertArrayEquals(copy, original.savedCopy())
        val destination = ModelStore(tmp.newFolder("new-app"), catalog)
        val progress = mutableListOf<Long>()
        assertEquals(Pack.SWIPE, destination.restoreCopy(copy.inputStream()) { pack, done ->
            assertEquals(Pack.SWIPE, pack)
            progress += done
        })
        assertEquals(listOf(0L, 9L, 18L), progress)
        assertEquals(18L, destination.usage(Pack.SWIPE))
        destination.open(Pack.SWIPE) { folder ->
            assertEquals(good, folder.resolve("a/b").readText())
            assertEquals(good, folder.resolve("c").readText())
            assertFalse(folder.resolve("secret.txt").exists())
        }
        assertFalse(destination.installed(Pack.SMALL))
    }

    @Test fun localCopiesRejectExtraCorruptTruncatedAndIncompatibleDataWithoutReplacingFiles() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        val copy = store.savedCopy()
        val corrupt = copy.clone().apply { this[lastIndex] = 0 }
        val wrongHash = copy.clone().apply { this[lastIndex - 15] = 0 }
        val wrongPack = copy.clone().apply { this[copy.decodeToString().indexOf("SWIPE")] = 'x'.code.toByte() }
        val previous = root.resolve("SWIPE/marker").apply { writeText("keep") }
        val partial = root.resolve(".download-SWIPE/c").apply { parentFile!!.mkdirs(); writeText("val") }
        for (invalid in listOf(byteArrayOf(), corrupt, wrongHash, wrongPack, copy.copyOf(2),
            copy.copyOf(copy.lastIndex), copy + byteArrayOf(42))) {
            assertThrows(IOException::class.java) { store.restoreCopy(invalid.inputStream()) }
            assertTrue(previous.isFile)
            assertEquals("val", partial.readText())
            assertFalse(root.resolve(".restore-SWIPE").exists())
            store.open(Pack.SWIPE) {}
        }
        assertThrows(NoSpace::class.java) { ModelStore(root, catalog) { 9 }.restoreCopy(copy.inputStream()) }
        assertTrue(previous.isFile)
        assertEquals("val", partial.readText())
    }

    @Test fun interruptedCopyCannotResurrectAnUnverifiedModelOrDamageTheSource() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        val copy = store.savedCopy()
        assertThrows(IOException::class.java) {
            store.restoreCopy(copy.inputStream()) { _, count -> if (count > 0L) throw IOException() }
        }
        assertArrayEquals(copy, store.savedCopy())
        store.remove(Pack.SWIPE)
        val incomplete = root.resolve(".restore-SWIPE/a/b").apply {
            parentFile!!.mkdirs()
            writeText(good)
        }
        val resumed = ModelStore(root, catalog)
        assertFalse(incomplete.exists())
        assertFalse(resumed.installed(Pack.SWIPE))
        resumed.restoreCopy(copy.inputStream())
        root.resolve("SWIPE/c").writeText("incorrect")
        assertThrows(BadModel::class.java) { resumed.savedCopy() }
        resumed.restoreCopy(copy.inputStream())
        assertArrayEquals(copy, resumed.savedCopy())
    }

    @Test fun staleFilesCannotBePublishedWithAResume() {
        val store = ModelStore(root, catalog)
        val temp = root.resolve(".download-SWIPE").apply { mkdirs() }
        temp.resolve("lib.so").writeText(good)
        temp.resolve("c").writeText("stale, too large")
        store.download(Pack.SWIPE, source)
        assertEquals(18L, store.usage(Pack.SWIPE))
        store.open(Pack.SWIPE) { assertFalse(it.resolve("lib.so").exists()) }
    }

    @Test fun insufficientSpaceAndCorruption() {
        assertThrows(NoSpace::class.java) {
            ModelStore(root, catalog) { 8 }.download(Pack.SMALL, source)
        }
        val store = ModelStore(root, catalog)
        store.download(Pack.SMALL, source)
        root.resolve("SMALL/model.bin").writeText("123456789")
        assertThrows(BadModel::class.java) { store.open(Pack.SMALL) { fail() } }
        assertFalse(store.installed(Pack.SMALL))
        store.download(Pack.SMALL, source)
        assertTrue(store.installed(Pack.SMALL))
    }

    @Test fun interruptedReplacementDoesNotAffectInstalledCopy() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        assertThrows(IOException::class.java) {
            store.download(Pack.SWIPE, source) { _, _ -> throw IOException() }
        }
        assertTrue(store.installed(Pack.SWIPE))
        store.open(Pack.SWIPE) { assertTrue(it.isDirectory) }
        assertEquals(0L, store.downloaded(Pack.SWIPE))
    }

    @Test fun downloadingSpeechNeverBlocksOpeningSwipe() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        val pool = Executors.newFixedThreadPool(2)
        val installing = CountDownLatch(1)
        val resume = CountDownLatch(1)
        try {
            val speech = pool.submit {
                store.download(Pack.SMALL, source) { _, _ ->
                    installing.countDown()
                    assertTrue(resume.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(installing.await(2, TimeUnit.SECONDS))
            val swipe = pool.submit<String> { store.open(Pack.SWIPE) { it.resolve("c").readText() } }
            assertEquals(good, swipe.get(2, TimeUnit.SECONDS))
            resume.countDown()
            speech.get(2, TimeUnit.SECONDS)
            assertTrue(store.installed(Pack.SMALL))
        } finally {
            resume.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun interruptedInstallRecoversOnRestart() {
        root.resolve(".install-TINY").apply { mkdirs() }.resolve("model.bin").writeText("stale")
        root.resolve(".old-TINY").mkdirs()
        root.resolve(".old-TINY/model.bin").writeText(good)
        val previous = Catalog("TINY\tmodel.bin\t9\t$sha".byteInputStream())
        val store = ModelStore(root, previous)
        assertTrue(store.installed(Pack.TINY))
        store.open(Pack.TINY) { assertEquals(good, it.resolve("model.bin").readText()) }
        assertFalse(root.resolve(".install-TINY").exists())
    }

    @Test fun upgradeRecoversVerifiedPacksAndPreservesOtherDownloads() {
        val original = ModelStore(root, catalog)
        original.download(Pack.SWIPE, source)
        original.download(Pack.SMALL, source)
        val saved = root.resolve(".download-SMALL/model.bin")
        saved.parentFile!!.mkdirs()
        saved.writeText("val")
        val swipe = root.resolve("SWIPE")
        assertTrue(swipe.renameTo(root.resolve(".old-SWIPE")))
        // The new files have the right lengths but one failed verification.
        swipe.resolve("a").mkdirs()
        swipe.resolve("a/b").writeText("tampering")
        swipe.resolve("c").writeText(good)
        val updated = ModelStore(root, catalog)
        updated.open(Pack.SWIPE) { assertEquals(good, it.resolve("a/b").readText()) }
        assertTrue(updated.installed(Pack.SMALL))
        assertEquals(3L, updated.downloaded(Pack.SMALL))
        assertFalse(root.resolve(".old-SWIPE").exists())
    }

    @Test fun restartChecksFinishedDownloadsAndAlphaStagingBeforePublication() {
        for (prefix in listOf(".install-", ".download-")) {
            val dir = root.resolve("${prefix}SMALL").apply { mkdirs() }
            val part = dir.resolve("model.bin")
            part.writeText("tampering")
            assertFalse(ModelStore(root, catalog).installed(Pack.SMALL))
            part.writeText(good)
            val extra = dir.resolve("unknown")
            extra.writeText("stale")
            assertFalse(ModelStore(root, catalog).installed(Pack.SMALL))
            extra.delete()
            val restored = ModelStore(root, catalog)
            restored.open(Pack.SMALL) { assertEquals(good, it.resolve("model.bin").readText()) }
            assertFalse(dir.exists())
            restored.remove(Pack.SMALL)
        }
    }

    @Test fun completeDownloadCanRepairACorruptInstallationOfTheSameSize() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        val saved = root.resolve(".download-SWIPE")
        val active = root.resolve("SWIPE")
        active.copyRecursively(saved)
        active.resolve("c").writeText("incorrect")
        ModelStore(root, catalog).open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(saved.exists())
        active.copyRecursively(saved)
        saved.resolve("c").writeText("incorrect")
        ModelStore(root, catalog).open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(saved.exists())
    }

    @Test fun repairFetchesOnlyTheChangedComponentAndHonoursRemoval() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        root.resolve("SWIPE/c").writeText("tampering")
        assertThrows(BadModel::class.java) { store.open(Pack.SWIPE) { fail() } }
        val requested = mutableListOf<String>()
        store.download(Pack.SWIPE, { pack, part, offset ->
            requested.add(part.path)
            source.open(pack, part, offset)
        })
        assertEquals(listOf("c"), requested)
        store.open(Pack.SWIPE) {}
        root.resolve("SWIPE").copyRecursively(root.resolve(".download-SWIPE"))
        store.remove(Pack.SWIPE)
        assertFalse(ModelStore(root, catalog).installed(Pack.SWIPE))
    }

    @Test fun aMissingSidecarNeedsSpaceOnlyForItsOwnBytes() {
        val margin = 16L * 1024 * 1024
        ModelStore(root, catalog).download(Pack.SWIPE, source)
        val local = root.resolve("SWIPE/a/b")
        val pending = root.resolve(".download-SWIPE/a/b")
        assertTrue(root.resolve("SWIPE/c").delete())
        val tight = ModelStore(root, catalog) { margin + 8 }
        assertThrows(NoSpace::class.java) {
            tight.download(Pack.SWIPE, { _, _, _ -> error("No room for a download") })
        }
        assertFalse(pending.exists())
        tight.discard(Pack.SWIPE)
        assertEquals(good, local.readText())
        val repaired = ModelStore(root, catalog) { margin + 9 }
        repaired.download(Pack.SWIPE, { pack, part, offset ->
            assertEquals("c", part.path)
            assertEquals(good, local.readText())
            assertFalse(pending.exists())
            source.open(pack, part, offset)
        })
        repaired.open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(pending.exists())
        assertEquals(good, local.readText())
    }

    @Test fun aLongerComponentAfterAPausedRepairNeverAppendsToTheInstalledFile() {
        ModelStore(root, catalog).download(Pack.SWIPE, source)
        assertTrue(root.resolve("SWIPE/c").delete())
        assertThrows(IOException::class.java) {
            ModelStore(root, catalog).download(Pack.SWIPE, { _, _, _ -> throw IOException() })
        }
        val local = root.resolve("SWIPE/a/b")
        val saved = root.resolve(".download-SWIPE/a/b")
        assertFalse(saved.exists())
        val next = Catalog("SWIPE\ta/b\t13\t$sha".byteInputStream())
        val updated = ModelStore(root, next)
        assertThrows(IOException::class.java) {
            updated.download(Pack.SWIPE, { _, _, offset ->
                assertEquals(0, offset)
                Body(0, "new".byteInputStream())
            })
        }
        assertEquals(good, local.readText())
        assertEquals("new", saved.readText())
        updated.remove(Pack.SWIPE)
        assertEquals("new", saved.readText())
    }

    @Test fun removalDuringAPausedRepairAlsoReleasesReusedFiles() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        assertTrue(root.resolve("SWIPE/c").delete())
        assertThrows(IOException::class.java) {
            store.download(Pack.SWIPE, { _, _, offset -> Body(offset, "val".byteInputStream()) })
        }
        store.remove(Pack.SWIPE)
        assertFalse(root.resolve(".download-SWIPE/a/b").exists())
        assertEquals("val", root.resolve(".download-SWIPE/c").readText())
        assertEquals(3L, store.downloaded(Pack.SWIPE))
    }

    @Test fun interruptedRepairResumesOnlyWhenBothFoldersVerify() {
        val next = Catalog(
            "SWIPE\ta/b\t9\t$sha\nSWIPE\tc\t9\t$sha\nSWIPE\td\t9\t$sha".byteInputStream()
        )
        // Metadata d arrived and a/b moved. The process died before moving c.
        val pending = root.resolve(".download-SWIPE")
        pending.resolve("a").mkdirs()
        pending.resolve("a/b").writeText(good)
        pending.resolve("d").writeText(good)
        val last = root.resolve("SWIPE/c")
        last.parentFile!!.mkdirs()
        last.writeText("tampering")
        assertFalse(ModelStore(root, next).installed(Pack.SWIPE))
        assertEquals(good, pending.resolve("a/b").readText())
        last.writeText(good)
        pending.resolve("d").writeText("tampering")
        assertFalse(ModelStore(root, next).installed(Pack.SWIPE))
        assertEquals(good, last.readText())
        pending.resolve("d").writeText(good)
        val restored = ModelStore(root, next)
        assertTrue(restored.installed(Pack.SWIPE))
        restored.open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(pending.exists())
    }

    @Test fun aFileChangedDuringRepairCannotBePublished() {
        val store = ModelStore(root, catalog)
        store.download(Pack.SWIPE, source)
        val original = root.resolve("SWIPE/a/b")
        assertTrue(root.resolve("SWIPE/c").delete())
        assertThrows(BadModel::class.java) {
            store.download(Pack.SWIPE, { pack, part, offset ->
                original.writeText("tampering")
                source.open(pack, part, offset)
            })
        }
        assertFalse(ModelStore(root, catalog).installed(Pack.SWIPE))
        assertEquals(good, root.resolve(".download-SWIPE/c").readText())
        original.writeText(good)
        ModelStore(root, catalog).open(Pack.SWIPE) {}
    }

    @Test fun aFinishedSidecarRepairsSameSizeDamageOnRestart() {
        ModelStore(root, catalog).download(Pack.SWIPE, source)
        val pending = root.resolve(".download-SWIPE").apply { mkdirs() }
        root.resolve("SWIPE/c").writeText("tampering")
        pending.resolve("c").writeText(good)
        val stale = pending.resolve("other").apply { writeText("old") }
        assertThrows(BadModel::class.java) {
            ModelStore(root, catalog).open(Pack.SWIPE) { fail() }
        }
        assertTrue(stale.delete())
        ModelStore(root, catalog).open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(pending.exists())
    }

    @Test fun anIntactPackMakesCompletedRepairFilesRedundant() {
        ModelStore(root, catalog).download(Pack.SWIPE, source)
        val pending = root.resolve(".download-SWIPE").apply { mkdirs() }
        pending.resolve("c").writeText("tampering")
        ModelStore(root, catalog).open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
        assertFalse(pending.exists())
    }

    @Test fun replacingOnlyTheCatalogueReusesTheLargeUnchangedPart() {
        ModelStore(root, catalog).download(Pack.SWIPE, source)
        val next = Catalog("SWIPE\ta/b\t9\t$sha\nSWIPE\tmetadata\t9\t$sha".byteInputStream())
        val store = ModelStore(root, next)
        assertFalse(store.installed(Pack.SWIPE))
        store.download(Pack.SWIPE, { pack, part, offset ->
            assertEquals("metadata", part.path)
            source.open(pack, part, offset)
        })
        ModelStore(root, next).open(Pack.SWIPE) { assertFalse(it.resolve("c").exists()) }
    }

    @Test fun productionCatalogHasEveryPack() {
        val catalog = Catalog(File("src/main/assets/catalog.tsv").inputStream())
        Pack.entries.forEach { pack ->
            assertTrue(catalog.size(pack) > 0)
            assertEquals(catalog[pack].size, catalog[pack].distinctBy { it.path }.size)
        }
    }

    @Test fun partialFilesSurviveRestartAndFullResponsesRestartCleanly() {
        for (range in listOf(false, true)) {
            val store = ModelStore(root, catalog)
            assertThrows(IOException::class.java) {
                store.download(Pack.SWIPE, { _, _, _ -> Body(0, good.take(3).byteInputStream()) })
            }
            assertFalse(store.installed(Pack.SWIPE))
            assertEquals(3L, store.downloaded(Pack.SWIPE))
            val next = ModelStore(root, catalog)
            next.download(Pack.SWIPE, { _, part, offset ->
                assertEquals(if (part.path == "c") 0L else 3L, offset)
                val from = if (range) offset else 0L
                Body(from, good.drop(from.toInt()).byteInputStream())
            })
            assertEquals(0L, next.downloaded(Pack.SWIPE))
            next.open(Pack.SWIPE) { assertEquals(good, it.resolve("a/b").readText()) }
            next.remove(Pack.SWIPE)
        }
    }

    @Test fun damagedOrOversizedDownloadKeepsPreviousAndDropsOnlyBadFile() {
        val store = ModelStore(root, catalog)
        for (wrong in listOf("tampering", "way too many bytes")) {
            store.download(Pack.SWIPE, source)
            assertThrows(BadModel::class.java) {
                store.download(Pack.SWIPE, { _, part, _ ->
                    Body(0, (if (part.path == "c") wrong else good).byteInputStream())
                })
            }
            assertEquals(9L, store.downloaded(Pack.SWIPE))
            store.open(Pack.SWIPE) { assertEquals(good, it.resolve("c").readText()) }
            store.download(Pack.SWIPE, { _, part, _ ->
                assertEquals("c", part.path)
                Body(0, good.byteInputStream())
            })
            assertTrue(store.installed(Pack.SWIPE))
        }
    }

    @Test fun stopBeforePublishRechecksSavedPartsAndAllowsDiscard() {
        val store = ModelStore(root, catalog)
        var stop = false
        assertThrows(java.io.InterruptedIOException::class.java) {
            store.download(Pack.SWIPE, source, { stop }) { bytes, verifying ->
                stop = bytes == 18L && verifying
            }
        }
        assertEquals(18L, store.downloaded(Pack.SWIPE))
        assertFalse(store.installed(Pack.SWIPE))
        root.resolve(".download-SWIPE/a/b").writeText("tampering")
        assertThrows(BadModel::class.java) { store.download(Pack.SWIPE, source) }
        assertFalse(store.installed(Pack.SWIPE))
        store.discard(Pack.SWIPE)
        assertEquals(0L, store.downloaded(Pack.SWIPE))
        assertThrows(NoSpace::class.java) {
            ModelStore(root, catalog) { 1 }.download(Pack.SWIPE, source)
        }
        assertThrows(IllegalArgumentException::class.java) { store.download(Pack.TINY, source) }
    }
}
