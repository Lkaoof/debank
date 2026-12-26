package dev.debank.app.data.documents

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.InvalidPdfException
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfFileCacheTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pdfBytes = "%PDF-1.7\nfake".toByteArray()

    @Test
    fun `caches pdf and avoids second fetch`() = runTest {
        val cacheDir = File(tempFolder.root, "documents")
        var fetches = 0
        val cache = PdfFileCache(cacheDir)

        val first = cache.file("bankdoc-abc123") {
            fetches++
            pdfBytes
        }
        val second = cache.file("bankdoc-abc123") {
            fetches++
            pdfBytes
        }

        assertThat(fetches).isEqualTo(1)
        assertThat(second).isEqualTo(first)
        assertThat(first.name).isEqualTo("doc-bankdoc-abc123.pdf")
        assertThat(first.readBytes()).isEqualTo(pdfBytes)
        assertThat(cache.cachedFile("bankdoc-abc123")).isEqualTo(first)
    }

    @Test
    fun `rejects non pdf response and leaves no cache file`() = runTest {
        val cacheDir = File(tempFolder.root, "documents")
        val cache = PdfFileCache(cacheDir)

        val error = assertThrows(InvalidPdfException::class.java) {
            kotlinx.coroutines.runBlocking {
                cache.file("statement-abc") { "<html>not a pdf</html>".toByteArray() }
            }
        }
        assertThat(error.shape).isEqualTo("html")
        assertThat(File(cacheDir, "doc-statement-abc.pdf").exists()).isFalse()
    }

    @Test
    fun `rejects invalid keys`() = runTest {
        val cache = PdfFileCache(File(tempFolder.root, "documents"))
        val invalid = listOf("", "../x", "a/b", "a b", "a".repeat(81), "a.b")

        for (key in invalid) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { cache.cachedFile(key) }
            }
            assertThat(error).hasMessageThat().isEqualTo("invalid pdf key")
        }
    }

    @Test
    fun `concurrent requests for same key share one fetch`() = runTest {
        val cacheDir = File(tempFolder.root, "documents")
        val fetches = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val fetch: suspend () -> ByteArray = {
            fetches.incrementAndGet()
            started.complete(Unit)
            release.await()
            pdfBytes
        }
        val cache = PdfFileCache(cacheDir)

        val first = async { cache.file("shared-key", fetch) }
        started.await()
        val second = async { cache.file("shared-key", fetch) }
        yield()
        release.complete(Unit)

        val firstFile = first.await()
        val secondFile = second.await()
        assertThat(fetches.get()).isEqualTo(1)
        assertThat(firstFile).isEqualTo(secondFile)
        assertThat(firstFile.readBytes()).isEqualTo(pdfBytes)
    }

    @Test
    fun `rejects oversized pdf and leaves no cache file`() = runTest {
        val cacheDir = File(tempFolder.root, "documents")
        val cache = PdfFileCache(cacheDir, maxPdfBytes = pdfBytes.size - 1)

        val error = assertThrows(PdfTooLargeException::class.java) {
            kotlinx.coroutines.runBlocking {
                cache.file("too-big") { pdfBytes }
            }
        }
        assertThat(error.actualBytes).isEqualTo(pdfBytes.size.toLong())
        assertThat(error.maxBytes).isEqualTo((pdfBytes.size - 1).toLong())
        assertThat(cache.cachedFile("too-big")).isNull()
        if (cacheDir.exists()) {
            assertThat(cacheDir.listFiles().orEmpty()).isEmpty()
        }
    }

    @Test
    fun `evicts oldest files to stay within total size bound`() = runTest {
        val cacheDir = File(tempFolder.root, "documents").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val old = File(cacheDir, "doc-old.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(now - 60_000)
        }
        val newer = File(cacheDir, "doc-newer.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(now - 30_000)
        }
        val cache = PdfFileCache(cacheDir, maxTotalBytes = pdfBytes.size * 2L)

        val added = cache.file("added") { pdfBytes }

        assertThat(old.exists()).isFalse()
        assertThat(newer.exists()).isTrue()
        assertThat(added.exists()).isTrue()
        assertThat(cacheDir.listFiles().orEmpty().map { it.name })
            .containsExactly("doc-newer.pdf", "doc-added.pdf")
    }

    @Test
    fun `prunes expired files on access`() = runTest {
        val cacheDir = File(tempFolder.root, "documents").apply { mkdirs() }
        val stale = File(cacheDir, "doc-stale.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(System.currentTimeMillis() - 60_000)
        }
        val cache = PdfFileCache(cacheDir, maxAgeMs = 10_000)

        val fresh = cache.file("fresh") { pdfBytes }

        assertThat(stale.exists()).isFalse()
        assertThat(fresh.exists()).isTrue()
    }
}
