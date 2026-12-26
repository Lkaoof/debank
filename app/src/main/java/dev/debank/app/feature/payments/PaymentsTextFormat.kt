package dev.debank.app.feature.payments

import dev.debank.app.data.OperationView
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.util.formatOperationTime
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument

/**
 * Provisions a human-friendly, filesystem-safe PDF name:
 * `Справка_25-12-2026_a1b2c3d4.pdf`. Only Cyrillic/Latin letters, digits,
 * `_` and `-` survive sanitization; no raw identifiers or secrets are added.
 */
fun friendlyPdfName(title: String, dateMs: Long?, shortKey: String): String {
    val rawTitle = title.trim().let { value ->
        if (value.endsWith(".pdf", ignoreCase = true)) value.dropLast(4) else value
    }
    val cleanTitle = rawTitle
        .replace(Regex("[^A-Za-zА-Яа-яЁё0-9_-]+"), "_")
        .trim('_', '-')
        .take(MAX_TITLE_LENGTH)
        .trim('_', '-')
        .ifBlank { "Документ" }
    val datePart = dateMs
        ?.let { formatOperationTime(it) }
        ?.take(10)
        ?.replace('.', '-')
        .orEmpty()
        .takeIf { it.length == 10 && it != "—" }
    val cleanKey = shortKey
        .replace(Regex("[^A-Za-zА-Яа-яЁё0-9_-]"), "")
        .take(MAX_KEY_LENGTH)
    return listOfNotNull(
        cleanTitle,
        datePart,
        cleanKey.takeIf { it.isNotEmpty() },
    ).joinToString("_") + ".pdf"
}

/** Short stable suffix derived from the cache key hash part. */
fun shortPdfKey(cacheKey: String): String {
    val hash = cacheKey.substringAfterLast('-', cacheKey)
    return hash.filter { it.isLetterOrDigit() }
        .take(8)
        .ifBlank { "pdf" }
}

/** Download-indicator key / cache key for a bank document; empty when not downloadable. */
fun bankDocumentCacheKey(document: BankDocument): String {
    val id = document.id.trim()
    return if (id.isEmpty()) "" else pdfCacheKey("bankdoc", id)
}

/** Download-indicator key / cache key for an account statement; empty when not downloadable. */
fun statementCacheKey(statement: AccountStatement): String {
    val accountId = statement.accountId.trim()
    val statementId = statement.id.trim()
    return if (accountId.isEmpty() || statementId.isEmpty()) {
        ""
    } else {
        pdfCacheKey("statement", accountId, statementId)
    }
}

/** Download-indicator key / cache key for an operation receipt; empty when unavailable. */
fun operationReceiptCacheKey(operation: OperationView): String {
    val paymentId = operationPaymentId(operation)
    return if (paymentId.isEmpty()) "" else pdfCacheKey("receipt", paymentId)
}

/** Statuses that mean an attempt may still need confirmation or status reconciliation. */
fun isActiveAttemptStatus(status: PaymentAttemptStatus): Boolean = when (status) {
    PaymentAttemptStatus.EXECUTING,
    PaymentAttemptStatus.AWAITING_CONFIRMATION,
    PaymentAttemptStatus.UNKNOWN,
    -> true

    PaymentAttemptStatus.COMPLETED,
    PaymentAttemptStatus.FAILED,
    -> false
}

private const val MAX_TITLE_LENGTH = 48
private const val MAX_KEY_LENGTH = 12
