package dev.debank.core.model

import kotlinx.serialization.json.JsonObject

/**
 * A bank-issued certificate from `get-document-list` (or `get-document-list-v3`).
 * [id] is the bank's document identifier (`tecmId` / `tecmUuid` / `id`) accepted by
 * `/v1/cx-evolution-api/documents/get-document`.
 */
data class BankDocument(
    val id: String = "",
    val title: String = "",
    val subtitleTop: String = "",
    val subtitleBottom: String = "",
    val creationDateMs: Long? = null,
    val extensionId: String = "",
    val type: String = "",
    val language: String = "",
    val status: String = "",
    val raw: JsonObject = JsonObject(emptyMap()),
)

/**
 * An account statement entry from `/v1/statements?itemsOrder=asc`.
 * [id] is the statement identifier accepted by `/v1/statement_file`.
 * The bank's `StatementApi` carries the period/balance breakdown for credit accounts.
 */
data class AccountStatement(
    val id: String = "",
    val accountId: String = "",
    val title: String = "",
    val status: String = "",
    val periodStartMs: Long? = null,
    val periodEndMs: Long? = null,
    val periodStartText: String = "",
    val periodEndText: String = "",
    val noOverdue: Boolean? = null,
    val createdAtMs: Long? = null,
    val operationsCount: Int? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
)

fun parseBankDocument(obj: JsonObject): BankDocument = BankDocument(
    id = obj.str("tecmUuid", "tecmId", "documentId", "id") ?: "",
    title = obj.str("title", "name") ?: "",
    subtitleTop = obj.str("subtitleTop", "subtitle_top") ?: "",
    subtitleBottom = obj.str("subtitleBottom", "subtitle_bottom") ?: "",
    creationDateMs = parseBankTime(
        obj["creationDate"] ?: obj["creation_date"] ?: obj["createdAt"] ?: obj["date"],
    ),
    extensionId = obj.str("extensionId", "extension_id") ?: "",
    type = obj.str("type", "documentType", "document_type") ?: "",
    language = obj.str("language") ?: "",
    status = obj.str("status") ?: "",
    raw = obj,
)

fun parseAccountStatement(obj: JsonObject, accountId: String = ""): AccountStatement {
    val period = obj.obj("period")
    val startElement = period?.get("start") ?: firstPresent(
        obj,
        "dateFrom",
        "date_from",
        "periodStart",
        "period_start",
        "startDate",
        "start_date",
        "start",
        "from",
    )
    val endElement = period?.get("end") ?: firstPresent(
        obj,
        "dateTo",
        "date_to",
        "periodEnd",
        "period_end",
        "endDate",
        "end_date",
        "end",
        "to",
    )
    val count = obj["operationsCount"] ?: obj["operations_count"] ?: obj["operations"]
    return AccountStatement(
        id = obj.str("statementId", "statement_id", "id", "uuid") ?: "",
        accountId = accountId.ifBlank { obj.str("account", "accountId", "account_id") ?: "" },
        title = obj.str("title", "name", "type", "statementType", "statement_type") ?: "",
        status = obj.str("status", "state") ?: "",
        periodStartMs = parseBankTime(startElement),
        periodEndMs = parseBankTime(endElement),
        periodStartText = primitiveText(startElement),
        periodEndText = primitiveText(endElement),
        noOverdue = obj["noOverdue"]?.boolOrNull() ?: obj["no_overdue"]?.boolOrNull(),
        createdAtMs = parseBankTime(
            obj["date"] ?: obj["creationDate"] ?: obj["creation_date"] ?: obj["createdAt"],
        ),
        operationsCount = when (count) {
            null -> null
            else -> (count as? kotlinx.serialization.json.JsonArray)?.size
                ?: count.textOrNull()?.toIntOrNull()
        },
        raw = obj,
    )
}

private fun firstPresent(obj: JsonObject, vararg keys: String) =
    keys.firstNotNullOfOrNull { key -> obj[key] }

private fun primitiveText(element: kotlinx.serialization.json.JsonElement?): String =
    when (element) {
        null, is kotlinx.serialization.json.JsonNull -> ""
        is kotlinx.serialization.json.JsonPrimitive -> element.content
        else -> ""
    }
