package dev.debank.core.api

import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument
import dev.debank.core.model.parseAccountStatement
import dev.debank.core.model.parseBankDocument
import dev.debank.core.protocol.Endpoints
import dev.debank.core.protocol.Pdf
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

class DocumentsApi(private val caller: ApiCaller) {
    suspend fun receiptPdf(paymentId: String): ByteArray {
        val query = linkedMapOf("paymentId" to paymentId)
        return caller.getPdf(Endpoints.PAYMENT_RECEIPT_PDF, query = query)
    }

    /**
     * Payment order PDF for an operation without `paymentId`:
     * `GET /v1/download_receipt?operationId=&accountId=`.
     * Official `GalleryDocument.PaymentOrder.WithOperationId` path; receipts use [receiptPdf].
     */
    suspend fun paymentOrderPdf(operationId: String, accountId: String): ByteArray {
        val query = linkedMapOf(
            "operationId" to operationId,
            "accountId" to accountId,
        )
        return caller.getPdf(Endpoints.DOWNLOAD_RECEIPT, query = query)
    }

    /** Bank-issued certificates from `cx-evolution-api`; the endpoint answers with a bare list. */
    suspend fun bankDocuments(): List<BankDocument> {
        val data = caller.getJson(Endpoints.BANK_DOCUMENTS)
        return caller.offMain {
            asList(data, "documents", "items", "content").map(::parseBankDocument)
        }
    }

    /**
     * Downloads a bank-issued certificate from
     * `GET /v1/cx-evolution-api/documents/get-document?documentId=`.
     * The bank returns the PDF bytes as a base64 string (raw PDF bytes are accepted too).
     */
    suspend fun bankDocumentPdf(documentId: String): ByteArray {
        val query = linkedMapOf("documentId" to documentId)
        val response = caller.getBytesResponse(Endpoints.BANK_DOCUMENT, query = query)
        return decodePdfPayload(response)
    }

    /** Statements issued for [accountId] since [dateFromMs], oldest first. */
    suspend fun statements(accountId: String, dateFromMs: Long): List<AccountStatement> {
        val query = linkedMapOf(
            "itemsOrder" to "asc",
            "account" to accountId,
            "dateFrom" to isoDateFrom(dateFromMs),
        )
        val data = caller.getJson(Endpoints.STATEMENTS, query = query)
        return caller.offMain {
            val items = requireList(data, Endpoints.STATEMENTS.path, "statements", "items")
            items.map { parseAccountStatement(it, accountId) }
        }
    }

    /** Downloads a statement PDF: `GET /v1/statement_file?account=&statementId=`. */
    suspend fun statementPdf(accountId: String, statementId: String): ByteArray {
        val query = linkedMapOf(
            "account" to accountId,
            "statementId" to statementId,
        )
        return caller.getPdf(Endpoints.STATEMENT_FILE, query = query)
    }

    private fun decodePdfPayload(response: BytesResponse): ByteArray {
        if (Pdf.isPdf(response.body)) return response.body

        val text = response.body.toString(Charsets.UTF_8).trim()
        val raw = if (text.startsWith("\"") && text.endsWith("\"")) {
            try {
                Json.parseToJsonElement(text).jsonPrimitive.content
            } catch (_: RuntimeException) {
                text
            }
        } else {
            text
        }
        val cleaned = raw.filterNot { it.isWhitespace() }
        val pdf = try {
            Base64.getDecoder().decode(cleaned)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.getUrlDecoder().decode(cleaned)
            } catch (_: IllegalArgumentException) {
                throw UnexpectedResponseException(
                    Endpoints.BANK_DOCUMENT.path,
                    "invalid base64 (HTTP ${response.status}, " +
                        "${response.contentType ?: "no content-type"}, ${Pdf.describe(response.body)})",
                )
            }
        }
        if (!Pdf.isPdf(pdf)) {
            throw InvalidPdfException(
                shape = Pdf.describe(pdf),
                httpStatus = response.status,
                contentType = response.contentType,
            )
        }
        return pdf
    }

    private fun isoDateFrom(dateFromMs: Long): String =
        Instant.ofEpochMilli(dateFromMs)
            .atOffset(ZoneOffset.ofHours(3))
            .format(DATE_FROM_FORMAT)

    private companion object {
        val DATE_FROM_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.ROOT)
    }
}
