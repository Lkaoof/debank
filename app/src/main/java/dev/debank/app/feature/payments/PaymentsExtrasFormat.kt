package dev.debank.app.feature.payments

import dev.debank.app.data.OperationView
import dev.debank.app.util.MoneyFormat
import dev.debank.core.model.AccountStatement
import java.security.MessageDigest
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Best-effort selector for outgoing transfer operations shown in the Payments tab. */
fun isTransferOperation(operation: OperationView): Boolean {
    if (!operation.isDebit) return false
    val text = listOf(
        operation.description,
        operation.categoryName,
        operation.merchant,
    ).joinToString(" ").lowercase(Locale.ROOT)
    if (listOf("перевод", "сбп", "p2p").any { text.contains(it) }) return true
    val raw = operation.rawJson.lowercase(Locale.ROOT)
    return listOf(
        "\"workflowtype\"",
        "\"pointertype\"",
        "\"p2p-anybank\"",
        "\"tinkoffinner\"",
    ).any { raw.contains(it) }
}

fun statementPeriodLabel(statement: AccountStatement): String {
    val start = statement.periodStartMs?.let(MoneyFormat::formatDayHeader)
        ?: statement.periodStartText.trim()
    val end = statement.periodEndMs?.let(MoneyFormat::formatDayHeader)
        ?: statement.periodEndText.trim()
    return when {
        start.isNotEmpty() && end.isNotEmpty() -> "$start — $end"
        start.isNotEmpty() -> "с $start"
        end.isNotEmpty() -> "по $end"
        else -> ""
    }
}

fun bankDocumentDateLabel(creationDateMs: Long?): String =
    creationDateMs?.let(MoneyFormat::formatDayHeader) ?: ""

/**
 * Payment id accepted by `/v1/payment_receipt_pdf?paymentId=` (raw `payment.paymentId`).
 * The official app builds `GalleryDocument.Receipt` only from the operation's payment,
 * including old transfers that carry a `payment` block in `/v1/operations`.
 */
fun operationPaymentId(operation: OperationView): String {
    val raw = runCatching { Json.parseToJsonElement(operation.rawJson) as? JsonObject }.getOrNull()
    val payment = raw?.get("payment") as? JsonObject
    return (payment?.get("paymentId") as? JsonPrimitive)
        ?.takeUnless { it is JsonNull }
        ?.content
        ?.trim()
        .orEmpty()
}

/** Stable, filesystem-safe cache key for a downloaded PDF. */
fun pdfCacheKey(kind: String, vararg parts: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (part in parts) {
        digest.update(part.toByteArray(Charsets.UTF_8))
        digest.update(0)
    }
    val hash = digest.digest().take(10).joinToString("") { "%02x".format(it) }
    val prefix = kind.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        .ifBlank { "pdf" }
        .take(20)
    return "$prefix-$hash"
}

fun bankDocumentStatusLabel(raw: String): String = when (raw.trim().uppercase(Locale.ROOT)) {
    "" -> ""
    "READY", "DONE" -> "Готова"
    "IN_PROGRESS", "PENDING", "PROCESSING" -> "Формируется"
    "ERROR", "FAILED" -> "Ошибка"
    else -> raw.trim()
}

fun statementStatusLabel(raw: String): String = when (raw.trim().uppercase(Locale.ROOT)) {
    "" -> ""
    "READY", "DONE", "COMPLETED" -> "Готова"
    "PENDING", "PROCESSING", "IN_PROGRESS" -> "Формируется"
    "FAILED", "ERROR" -> "Ошибка"
    else -> raw.trim()
}
