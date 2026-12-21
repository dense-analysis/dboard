// SPDX-License-Identifier: GPL-3.0-only
package org.dboard.models

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URI

class ModelHttpTest {
    @get:Rule val tmp = TemporaryFolder()
    private val catalog = Catalog(File("src/main/assets/catalog.tsv").inputStream())

    @Test fun onlyFeaturedModelsHavePinnedUrls() {
        val register = File("docs/technical/dependency-licences.md").readText()
        assertEquals(Pack.featured, HuggingFace.revisions.keys.toList())
        assertEquals(13, Pack.featured.sumOf { catalog[it].size })
        for (pack in Pack.featured) {
            val revision = HuggingFace.revisions.getValue(pack)
            assertTrue(revision.substringAfterLast('/').matches(Regex("[0-9a-f]{40}")))
            assertTrue(register.contains(revision.substringAfterLast('/')))
            for (part in catalog[pack]) {
                val uri = HuggingFace.address(pack, part)
                assertTrue(HuggingFace.allowed(uri))
                assertTrue(uri.path.startsWith("/$revision/"))
                assertTrue(uri.path.endsWith("/${part.path}"))
                assertEquals(pack == Pack.ULTRA && "int8" in part.path, "/int8/" in uri.path)
            }
        }
    }

    @Test fun rejectRedirectsOffHostAndDowngrades() {
        for (bad in listOf("http://huggingface.co", "https://huggingface.co.evil.test",
            "https://evil.test@huggingface.co", "https://huggingface.co:80", "file:///usr",
            "https://localhost", "https://notcdn.hf.co", "https://cdn.hf.co.example")) {
            assertFalse(bad, HuggingFace.allowed(URI(bad)))
        }
        assertTrue(HuggingFace.allowed(URI("https://us.aws.cdn.hf.co/weights")))
    }

    @Test fun verifyContentRangeBeforeAppending() {
        assertEquals(2L, HuggingFace.start(206, "bytes 2-8/9", 7, 2, 9))
        assertEquals(0L, HuggingFace.start(200, null, 9, 2, 9))
        for (range in listOf(null, "bytes 1-8/9", "bytes 2-7/9", "bytes 2-8/99")) {
            assertThrows(IOException::class.java) { HuggingFace.start(206, range, 7, 2, 9) }
        }
        assertThrows(IOException::class.java) { HuggingFace.start(404, null, 9, 0, 9) }
        assertThrows(IOException::class.java) { HuggingFace.start(200, null, 8, 0, 9) }
    }

    @Test fun messagesDoNotDiscloseRemoteOrLocalPaths() {
        val url = "https://example.invalid/model?signature=secret"
        val errors = listOf(java.net.UnknownHostException(url), javax.net.ssl.SSLException(url),
            java.net.SocketTimeoutException(url), IOException(url))
        for (error in errors) assertFalse(HuggingFace.failure(error).contains("secret"))
        assertEquals(errors.size, errors.map { HuggingFace.failure(it) }.distinct().size)
    }

    @Test fun downloadPinnedPacks() {
        val choice = System.getProperty("dboard.verifyDownloads").orEmpty()
        assumeTrue(choice.isNotBlank())
        val store = ModelStore(tmp.root, catalog)
        for (pack in Pack.featured.filter { choice == "all" || it.name == choice }) {
            if (pack == Pack.SWIPE) {
                var paused = false
                assertThrows(java.io.InterruptedIOException::class.java) {
                    store.download(pack, HuggingFace, { paused }) { bytes, _ -> paused = bytes >= 131072L }
                }
                assertFalse(store.installed(pack))
                assertTrue(store.downloaded(pack) in 131072L until catalog[pack].first().bytes)
            }
            val offsets = mutableListOf<Long>()
            store.download(pack, { id, part, offset ->
                HuggingFace.open(id, part, offset).also { offsets.add(it.offset) }
            })
            if (pack == Pack.SWIPE) println("Resumed at ${offsets.first()} bytes")
            assertTrue(store.installed(pack))
            store.open(pack) { assertEquals(catalog.size(pack), store.usage(pack)) }
            println("Verified ${pack.name} · ${catalog.size(pack)} bytes")
            store.remove(pack)
        }
        assertTrue(choice == "all" || Pack.featured.any { it.name == choice })
    }
}
