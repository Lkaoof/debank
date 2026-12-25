package dev.debank.app.data.receipts

import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.protocol.Pdf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ReceiptStore(
    private val cacheDir: File,
    private val fetch: suspend (String) -> ByteArray,
) {
    suspend fun cachedFile(paymentId: String): File? = withContext(Dispatchers.IO) {
        validatePaymentId(paymentId)
        val file = cacheFile(paymentId)
        if (file.isFile && file.length() > 0) file else null
    }

    suspend fun pdfFile(paymentId: String): File = withContext(Dispatchers.IO) {
        validatePaymentId(paymentId)
        val file = cacheFile(paymentId)
        if (file.isFile && file.length() > 0) return@withContext file

        val bytes = fetch(paymentId)
        if (!Pdf.isPdf(bytes)) {
            throw InvalidPdfException(Pdf.describe(bytes))
        }
        writeAtomically(file, bytes)
        file
    }

    private fun validatePaymentId(paymentId: String) {
        if (!PAYMENT_ID.matches(paymentId)) {
            throw IllegalArgumentException("invalid payment id")
        }
    }

    private fun cacheFile(paymentId: String): File =
        File(cacheDir, "receipt-$paymentId.pdf")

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
        val PAYMENT_ID = Regex("^[A-Za-z0-9_-]{1,64}$")
    }
}
