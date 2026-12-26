package dev.debank.app.data.receipts

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.documents.PdfTooLargeException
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

class ReceiptStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val pdfBytes = "%PDF-1.7\nfake".toByteArray()

    @Test
    fun `caches pdf and avoids second fetch`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts")
        var fetches = 0
        val store = ReceiptStore(cacheDir) {
            fetches++
            pdfBytes
        }

        val first = store.pdfFile("pay_123")
        val second = store.pdfFile("pay_123")

        assertThat(fetches).isEqualTo(1)
        assertThat(first).isEqualTo(second)
        assertThat(first.exists()).isTrue()
        assertThat(first.readBytes()).isEqualTo(pdfBytes)
        assertThat(first.name).isEqualTo("receipt-pay_123.pdf")
    }

    @Test
    fun `rejects invalid payment ids`() = runTest {
        val store = ReceiptStore(File(tempFolder.root, "receipts")) { pdfBytes }
        val invalid = listOf("", "../pay", "a/b", "pay 1", "a".repeat(65), "pay.1")

        for (id in invalid) {
            val cachedError = assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { store.cachedFile(id) }
            }
            assertThat(cachedError).hasMessageThat().isEqualTo("invalid payment id")

            val pdfError = assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { store.pdfFile(id) }
            }
            assertThat(pdfError).hasMessageThat().isEqualTo("invalid payment id")
        }
    }

    @Test
    fun `rejects non pdf response and leaves no cache file`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts")
        val store = ReceiptStore(cacheDir) { "<html>not a pdf</html>".toByteArray() }

        val error = assertThrows(InvalidPdfException::class.java) {
            kotlinx.coroutines.runBlocking { store.pdfFile("pay_1") }
        }
        assertThat(error.shape).isEqualTo("html")
        assertThat(File(cacheDir, "receipt-pay_1.pdf").exists()).isFalse()
        assertThat(store.cachedFile("pay_1")).isNull()
        if (cacheDir.exists()) {
            assertThat(cacheDir.listFiles().orEmpty()).isEmpty()
        }
    }

    @Test
    fun `returns existing non-empty cache without fetching`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts").apply { mkdirs() }
        val cached = File(cacheDir, "receipt-pay_9.pdf")
        cached.writeBytes(pdfBytes)
        var fetches = 0
        val store = ReceiptStore(cacheDir) {
            fetches++
            throw AssertionError("should not fetch cached receipt")
        }

        assertThat(store.cachedFile("pay_9")).isEqualTo(cached)
        assertThat(store.pdfFile("pay_9")).isEqualTo(cached)
        assertThat(fetches).isEqualTo(0)
    }

    @Test
    fun `ignores empty cached file`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts").apply { mkdirs() }
        File(cacheDir, "receipt-pay_empty.pdf").writeBytes(ByteArray(0))
        val store = ReceiptStore(cacheDir) { pdfBytes }

        assertThat(store.cachedFile("pay_empty")).isNull()
        val file = store.pdfFile("pay_empty")
        assertThat(file.readBytes()).isEqualTo(pdfBytes)
    }

    @Test
    fun `writes atomically leaving no temp file`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts")
        val store = ReceiptStore(cacheDir) { pdfBytes }

        val file = store.pdfFile("pay_atomic")

        assertThat(file.exists()).isTrue()
        assertThat(file.readBytes()).isEqualTo(pdfBytes)
        assertThat(cacheDir.listFiles().orEmpty().map { it.name })
            .containsExactly("receipt-pay_atomic.pdf")
    }

    @Test
    fun `fetch failure is propagated and not cached`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts")
        var calls = 0
        val store = ReceiptStore(cacheDir) {
            calls++
            if (calls == 1) throw RuntimeException("network down")
            pdfBytes
        }

        val error = assertThrows(RuntimeException::class.java) {
            kotlinx.coroutines.runBlocking { store.pdfFile("pay_fail") }
        }
        assertThat(error).hasMessageThat().isEqualTo("network down")
        assertThat(store.cachedFile("pay_fail")).isNull()

        val file = store.pdfFile("pay_fail")
        assertThat(calls).isEqualTo(2)
        assertThat(file.readBytes()).isEqualTo(pdfBytes)
    }

    @Test
    fun `concurrent requests for same payment share one fetch`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts")
        val fetches = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val store = ReceiptStore(cacheDir) {
            fetches.incrementAndGet()
            started.complete(Unit)
            release.await()
            pdfBytes
        }

        val first = async { store.pdfFile("pay_shared") }
        started.await()
        val second = async { store.pdfFile("pay_shared") }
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
        val cacheDir = File(tempFolder.root, "receipts")
        val store = ReceiptStore(cacheDir, maxPdfBytes = pdfBytes.size - 1) { pdfBytes }

        val error = assertThrows(PdfTooLargeException::class.java) {
            kotlinx.coroutines.runBlocking { store.pdfFile("pay_too_big") }
        }
        assertThat(error.actualBytes).isEqualTo(pdfBytes.size.toLong())
        assertThat(error.maxBytes).isEqualTo((pdfBytes.size - 1).toLong())
        assertThat(store.cachedFile("pay_too_big")).isNull()
        if (cacheDir.exists()) {
            assertThat(cacheDir.listFiles().orEmpty()).isEmpty()
        }
    }

    @Test
    fun `evicts oldest files to stay within total size bound`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val old = File(cacheDir, "receipt-old.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(now - 60_000)
        }
        val newer = File(cacheDir, "receipt-newer.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(now - 30_000)
        }
        val store = ReceiptStore(cacheDir, maxTotalBytes = pdfBytes.size * 2L) { pdfBytes }

        val added = store.pdfFile("added")

        assertThat(old.exists()).isFalse()
        assertThat(newer.exists()).isTrue()
        assertThat(added.exists()).isTrue()
        assertThat(cacheDir.listFiles().orEmpty().map { it.name })
            .containsExactly("receipt-newer.pdf", "receipt-added.pdf")
    }

    @Test
    fun `prunes expired files on access`() = runTest {
        val cacheDir = File(tempFolder.root, "receipts").apply { mkdirs() }
        val stale = File(cacheDir, "receipt-stale.pdf").apply {
            writeBytes(pdfBytes)
            setLastModified(System.currentTimeMillis() - 60_000)
        }
        val store = ReceiptStore(cacheDir, maxAgeMs = 10_000) { pdfBytes }

        val fresh = store.pdfFile("fresh")

        assertThat(stale.exists()).isFalse()
        assertThat(fresh.exists()).isTrue()
    }
}
