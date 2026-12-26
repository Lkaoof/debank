package dev.debank.app.data.documents

import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.protocol.Pdf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A fetched PDF exceeded the configured single-response size limit. */
class PdfTooLargeException(
    val actualBytes: Long,
    val maxBytes: Long,
) : IOException("PDF too large: $actualBytes bytes (limit $maxBytes bytes)")

/**
 * Caches downloaded PDF documents under [cacheDir]. Keys are hashed/sanitized by the
 * caller; only `[A-Za-z0-9_-]` is accepted so a key can never escape the directory.
 *
 * The cache is bounded by total bytes and file age (LRU by lastModified) and prunes
 * only during reads/writes — never on a background timer. Concurrent requests for
 * the same key share one fetch.
 */
class PdfFileCache(
    private val cacheDir: File,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
    private val maxPdfBytes: Int = DEFAULT_MAX_PDF_BYTES,
) {
    private val inFlightLock = Any()
    private val inFlight = mutableMapOf<String, CompletableDeferred<File>>()
    private val pruneLock = Any()

    suspend fun cachedFile(key: String): File? = withContext(Dispatchers.IO) {
        validateKey(key)
        val file = cacheFile(key)
        if (cachedHit(file)) {
            file
        } else {
            prune(keep = null)
            null
        }
    }

    suspend fun file(key: String, fetch: suspend () -> ByteArray): File =
        withContext(Dispatchers.IO) {
            validateKey(key)
            val target = cacheFile(key)
            if (cachedHit(target)) {
                return@withContext target
            }
            prune(keep = null)
            shareFetch(key) { load(target, fetch) }
        }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(pruneLock) {
            if (!cacheDir.isDirectory) return@withContext
            cacheDir.listFiles().orEmpty().forEach { file ->
                val name = file.name
                val ours = name.startsWith(PREFIX) &&
                    (name.endsWith(".pdf") || name.endsWith(".tmp"))
                if (file.isFile && ours) {
                    file.delete()
                } else if (file.isDirectory && name == SHARED_ALIAS_DIR) {
                    file.deleteRecursively()
                }
            }
        }
    }

    private suspend fun load(target: File, fetch: suspend () -> ByteArray): File {
        // Another caller may have populated the cache just before we became leader.
        if (cachedHit(target)) {
            return target
        }
        val bytes = fetch()
        if (bytes.size.toLong() > maxPdfBytes.toLong()) {
            throw PdfTooLargeException(bytes.size.toLong(), maxPdfBytes.toLong())
        }
        val shape = Pdf.describe(bytes)
        if (shape != "pdf") {
            throw InvalidPdfException(shape)
        }
        writeAtomically(target, bytes)
        prune(keep = target)
        return target
    }

    private suspend fun shareFetch(key: String, block: suspend () -> File): File {
        while (true) {
            val (result, leader) = synchronized(inFlightLock) {
                val existing = inFlight[key]
                if (existing != null) {
                    existing to false
                } else {
                    val created = CompletableDeferred<File>()
                    inFlight[key] = created
                    created to true
                }
            }
            if (leader) {
                try {
                    val value = block()
                    result.complete(value)
                    return value
                } catch (e: Throwable) {
                    result.completeExceptionally(e)
                    throw e
                } finally {
                    synchronized(inFlightLock) {
                        if (inFlight[key] === result) inFlight.remove(key)
                    }
                }
            }
            try {
                return result.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                // The leader was cancelled before completing; retry and possibly lead.
            }
        }
    }

    private fun validateKey(key: String) {
        if (!KEY.matches(key)) {
            throw IllegalArgumentException("invalid pdf key")
        }
    }

    private fun cacheFile(key: String): File = File(cacheDir, "$PREFIX$key.pdf")

    private fun isNonEmptyFile(file: File): Boolean = file.isFile && file.length() > 0

    private fun cachedHit(file: File): Boolean {
        if (!isNonEmptyFile(file)) return false
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > maxAgeMs) {
            file.delete()
            return false
        }
        file.setLastModified(now)
        prune(keep = file)
        return true
    }

    private fun isCacheFile(file: File): Boolean =
        file.name.startsWith(PREFIX) && file.name.endsWith(".pdf")

    private fun prune(keep: File?) {
        synchronized(pruneLock) {
            if (!cacheDir.isDirectory) return
            val now = System.currentTimeMillis()
            val files = cacheDir.listFiles { file ->
                file.isFile && isCacheFile(file)
            }?.toMutableList() ?: return
            var total = 0L
            val live = ArrayList<File>(files.size)
            for (file in files) {
                val expired = now - file.lastModified() > maxAgeMs
                if (expired && file != keep) {
                    file.delete()
                } else {
                    live += file
                    total += file.length()
                }
            }
            if (total <= maxTotalBytes) return
            live.sortBy { it.lastModified() }
            for (file in live) {
                if (total <= maxTotalBytes) break
                if (file == keep) continue
                val size = file.length()
                if (file.delete()) total -= size
            }
        }
    }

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
        const val PREFIX = "doc-"
        const val DEFAULT_MAX_PDF_BYTES = 32 * 1024 * 1024
        const val DEFAULT_MAX_TOTAL_BYTES = 64L * 1024 * 1024
        const val DEFAULT_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        const val SHARED_ALIAS_DIR = "shared"
    }
}
