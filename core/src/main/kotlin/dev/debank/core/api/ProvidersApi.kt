package dev.debank.core.api

import dev.debank.core.errors.ApiException
import dev.debank.core.errors.TBankException
import dev.debank.core.errors.ValidationException
import dev.debank.core.model.Provider
import dev.debank.core.model.ProviderField
import dev.debank.core.model.QrResolution
import dev.debank.core.model.boolOrNull
import dev.debank.core.model.intOrNull
import dev.debank.core.model.parseMoneyOrNull
import dev.debank.core.model.parseProvider
import dev.debank.core.model.str
import dev.debank.core.protocol.Endpoints
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

private const val CACHE_TTL_MS = 60_000L
private val QR_OK_CODES = setOf("", "ok", "0", "success")

private val GROUP_ALIASES = mapOf(
    "ЖКХ" to "Коммунальные платежи",
    "Интернет, ТВ и телефония" to "Интернет ТВ и телефония",
)

class ProvidersApi(
    private val caller: ApiCaller,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val diagnostics: (String) -> Unit = {},
) {
    private val cache = mutableMapOf<Pair<String, String>, Pair<Long, Provider>>()

    suspend fun groups(): List<JsonObject> {
        val data = caller.getJson(Endpoints.PROVIDER_GROUPS)
        for (item in asList(data)) {
            if (item["groups"] is JsonArray) {
                return asList(item, "groups")
            }
        }
        return asList(data, "groups").filter {
            !it.str("name").isNullOrEmpty() || !it.str("id").isNullOrEmpty()
        }
    }

    suspend fun page(group: String = "", page: Int = 1, pageSize: Int = 100): JsonObject {
        val query = linkedMapOf(
            "page" to page.toString(),
            "pageSize" to pageSize.toString(),
        )
        val trimmed = group.trim()
        if (trimmed.isNotEmpty()) {
            query["groups"] = GROUP_ALIASES[trimmed] ?: trimmed
        }
        val data = caller.getJson(Endpoints.PROVIDERS_PAGE, query = query)
        if (data !is JsonObject) return JsonObject(emptyMap())
        return (data["providersPage"] as? JsonObject)?.takeIf { it.isNotEmpty() } ?: data
    }

    suspend fun find(providerId: String, group: String = "", maxPages: Int = 7): Provider {
        val key = group to providerId
        val cached = cache[key]
        if (cached != null && clock() - cached.first < CACHE_TTL_MS) {
            return cached.second
        }
        var provider = byId(providerId)
        if (provider == null) {
            provider = scan(providerId, group, maxPages)
        }
        if (provider == null) {
            throw ProviderNotFoundException("provider '$providerId' not found in group '$group'")
        }
        cache[key] = clock() to provider
        return provider
    }

    suspend fun resolveQr(qr: String): QrResolution {
        val data = try {
            caller.getJson(
                Endpoints.PAYMENT_QR_RESOLVE,
                body = linkedMapOf("qr" to qr),
            )
        } catch (e: Exception) {
            val details = if (e is TBankException) {
                " code=${e.code} status=${e.status}"
            } else {
                ""
            }
            diagnostics("qr/resolve error ${e::class.simpleName}$details")
            throw e
        }
        val root = data as? JsonObject ?: JsonObject(emptyMap())
        val providersElement = root["providersList"]
        val items: List<JsonObject> = when (providersElement) {
            is JsonArray -> providersElement.mapNotNull { it as? JsonObject }
            is JsonObject -> asList(providersElement, "providers")
            else -> emptyList()
        }
        val amountElement = when (providersElement) {
            is JsonObject -> providersElement["amount"] ?: root["amount"]
            else -> root["amount"]
        }
        val amount = parseMoneyOrNull(amountElement)
        val listShape = when (providersElement) {
            is JsonObject -> providersElement.keys.sorted().joinToString(",")
            is JsonArray -> "array"
            else -> "none"
        }
        val ids = items.joinToString(",") { it.str("id").orEmpty() }
        val responseCode = root.str("code").orEmpty()
        val responseMessage = root.str("message").orEmpty()
        val code = responseCode.replace('\n', ' ').replace('\r', ' ').take(80)
        val message = responseMessage
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(160)
        val providerShape = items.joinToString(";") { item ->
            val rawFields = (item["fields"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val fieldShape = rawFields.joinToString(",") { field ->
                val usages = (field["usageTypes"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }.orEmpty()
                val usage = usages.firstOrNull { usageCode(it) == "Pay" }
                val visible = if (usage?.containsKey("visible") == true) {
                    usage["visible"]?.boolOrNull() ?: false
                } else {
                    true
                }
                val required = usage?.get("required")?.boolOrNull() ?: false
                val default = field.str("defaultValue", "default_value").orEmpty()
                "${field.str("id").orEmpty()}" +
                    "(v=${visible},r=${required},def=${default.length})"
            }
            val extraKeys = (item["extraInfo"] as? JsonObject)?.keys?.sorted()?.joinToString(",").orEmpty()
            "${item.str("id").orEmpty()}" +
                "{keys=[${item.keys.sorted().joinToString(",")}]" +
                " fields=[$fieldShape] extra=[$extraKeys]}"
        }
        val subscription = root["sbpSubscriptionInfo"] as? JsonObject
        val subShape = if (subscription == null) {
            "none"
        } else {
            val qrData = subscription["qrData"] as? JsonObject
            val qrId = qrData?.str("qrId").orEmpty()
            "{keys=[${subscription.keys.sorted().joinToString(",")}] " +
                "qrDataKeys=[${qrData?.keys?.sorted()?.joinToString(",").orEmpty()}] " +
                "qrIdLen=${qrId.length} qrIdPresent=${qrId.isNotEmpty()}}"
        }
        diagnostics(
            "qr/resolve ok rootKeys=[${root.keys.sorted().joinToString(",")}] " +
                "code=[$code] message=[$message] " +
                "providersList=[$listShape] count=${items.size} ids=[$ids] " +
                "providers=$providerShape sub=$subShape " +
                "amount=${amount?.let { "${it.value.toPlainString()} ${it.currency}" } ?: "none"}",
        )
        if (
            responseCode.isNotBlank() &&
            responseCode.lowercase() !in QR_OK_CODES &&
            providersElement == null
        ) {
            throw ApiException(responseCode, responseMessage)
        }
        return QrResolution(
            providers = items.map(::parseProvider),
            amount = amount,
        )
    }

    suspend fun bankByBik(bik: String): JsonObject {
        val digits = bik.filter { it.isDigit() }
        if (digits.length != 9) {
            throw ValidationException("INVALID_BIK", "BIC must have 9 digits: '$bik'")
        }
        val data = caller.getJson(Endpoints.BANK_INFO, query = linkedMapOf("bik" to digits))
        return data as? JsonObject ?: JsonObject(emptyMap())
    }

    private suspend fun byId(providerId: String): Provider? {
        val data = try {
            caller.getJson(Endpoints.PROVIDERS_BY_IDS, query = linkedMapOf("ids" to providerId))
        } catch (_: ApiException) {
            return null
        }
        return match(asList(data, "providers"), providerId)
    }

    private suspend fun scan(providerId: String, group: String, maxPages: Int): Provider? {
        for (number in 1..maxOf(1, maxPages)) {
            val page = page(group, number)
            match(asList(page, "providers"), providerId)?.let { return it }
            val totalPages = page["totalPages"]?.intOrNull() ?: 1
            if (number >= totalPages) break
        }
        return null
    }

    private fun match(items: List<JsonObject>, providerId: String): Provider? {
        val item = items.firstOrNull { it.str("id") == providerId } ?: return null
        return parseProvider(item)
    }
}

/** List the fields a payment to [provider] takes, including hidden defaults, in display order. */
fun payFields(provider: Provider): List<ProviderField> {
    val fields = mutableListOf<ProviderField>()
    for (field in provider.fields) {
        val usages = (field["usageTypes"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: emptyList()
        val usage = usages.firstOrNull { usageCode(it) == "Pay" } ?: continue
        val visible = if (usage.containsKey("visible")) {
            usage["visible"]?.boolOrNull() ?: false
        } else {
            true
        }
        val orderElement = if (usage.containsKey("order")) usage["order"] else usage["orderId"]
        val required = usage["required"]?.boolOrNull() ?: false
        val editable = if (usage.containsKey("editable")) {
            usage["editable"]?.boolOrNull() ?: false
        } else {
            true
        }
        val type = field.str("type")?.takeIf { it.isNotEmpty() }
            ?: field.str("fieldType", "field_type")
            ?: ""
        fields.add(
            ProviderField(
                id = field.str("id") ?: "",
                name = field.str("name") ?: "",
                regexp = field.str("regexp") ?: "",
                hint = field.str("hint") ?: "",
                type = type,
                required = required,
                editable = editable,
                order = orderElement?.intOrNull() ?: 0,
                defaultValue = field.str("defaultValue", "default_value") ?: "",
                visible = visible,
            )
        )
    }
    return fields.sortedWith(compareBy<ProviderField> { it.order }.thenBy { it.id })
}

/** Check payment fields against the provider's schema. Returns no problems when valid. */
fun validateFields(provider: Provider, values: Map<String, String>): List<String> {
    val schema = payFields(provider)
    val known = schema.map { it.id }.toSet()
    val problems = mutableListOf<String>()
    for (field in schema) {
        val value = values[field.id]
        if (value.isNullOrEmpty()) {
            if (field.required) {
                problems.add("missing required field ${field.id} (${field.name})")
            }
            continue
        }
        if (field.regexp.isNotEmpty()) {
            val matches = try {
                Regex(field.regexp).matches(value)
            } catch (_: Exception) {
                problems.add("${field.id}: provider regexp is not parseable; check manually")
                continue
            }
            if (!matches) {
                val hint = if (field.hint.isNotEmpty()) " — ${field.hint}" else ""
                problems.add("${field.id} (${field.name}) does not match ${field.regexp}$hint")
            }
        }
    }
    val allowed = known.sorted().joinToString(", ")
    for (name in values.keys) {
        if (name !in known) {
            problems.add("field '$name' is not accepted; allowed: $allowed")
        }
    }
    return problems
}

private fun usageCode(usage: JsonObject): String? {
    val code = usage["code"]?.let { elementText(it) }?.takeIf { it.isNotEmpty() }
    val typeCode = usage["usageTypeCode"]?.let { elementText(it) }?.takeIf { it.isNotEmpty() }
    return code ?: typeCode
}

private fun elementText(element: kotlinx.serialization.json.JsonElement): String? =
    when (element) {
        is kotlinx.serialization.json.JsonNull -> null
        is kotlinx.serialization.json.JsonPrimitive -> element.content
        else -> null
    }
