package dev.debank.app.data.documents

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.InvalidPdfException
import java.io.File
import kotlinx.coroutines.test.runTest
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
}
