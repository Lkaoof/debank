package dev.debank.app.data.documents

import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.protocol.Pdf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Caches downloaded PDF documents under [cacheDir]. Keys are hashed/sanitized by the
 * caller; only `[A-Za-z0-9_-]` is accepted so a key can never escape the directory.
 */
class PdfFileCache(private val cacheDir: File) {
    suspend fun cachedFile(key: String): File? = withContext(Dispatchers.IO) {
        validateKey(key)
        val file = cacheFile(key)
        if (file.isFile && file.length() > 0) file else null
    }

    suspend fun file(key: String, fetch: suspend () -> ByteArray): File =
        withContext(Dispatchers.IO) {
            validateKey(key)
            val target = cacheFile(key)
            if (target.isFile && target.length() > 0) return@withContext target

            val bytes = fetch()
            if (!Pdf.isPdf(bytes)) {
                throw InvalidPdfException(Pdf.describe(bytes))
            }
            writeAtomically(target, bytes)
            target
        }

    private fun validateKey(key: String) {
        if (!KEY.matches(key)) {
            throw IllegalArgumentException("invalid pdf key")
        }
    }

    private fun cacheFile(key: String): File = File(cacheDir, "doc-$key.pdf")

    private fun writeAtomically(target: File, bytes: ByteArray) {
        cacheDir.mkdirs()
        val temp = try {
            File.createTempFile("${target.name}.", ".tmp", cacheDir)
        } catch (e: IOException) {
            throw e
        }
        try {
            temp.outputStream().use { it.write(bytes) }
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (e: IOException) {
            temp.delete()
            throw e
        } catch (e: RuntimeException) {
            temp.delete()
            throw e
        }
    }

    private companion object {
        val KEY = Regex("^[A-Za-z0-9_-]{1,80}$")
    }
}
