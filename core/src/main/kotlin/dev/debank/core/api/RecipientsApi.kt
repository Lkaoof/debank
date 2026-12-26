package dev.debank.core.api

import dev.debank.core.model.Recipient
import dev.debank.core.model.str
import dev.debank.core.protocol.Constants
import dev.debank.core.protocol.Endpoints
import dev.debank.core.protocol.Formats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

class RecipientsApi(private val caller: ApiCaller) {
    suspend fun resolve(phone: String): List<Recipient> {
        val pointer = Formats.normalizePhone(phone)
        val internal = lookup(pointer, "internal")
        val external = lookup(pointer, "external")
        return internal + external
    }

    fun pick(phone: String, candidates: List<Recipient>): Recipient =
        pickRecipient(phone, candidates)

    private suspend fun lookup(pointer: String, source: String): List<Recipient> {
        val query = linkedMapOf(
            "pointerType" to "phone",
            "pointer" to pointer,
            "pointerSource" to source,
        )
        if (source == "external") {
            query["withTinkoff"] = "true"
            query["gapBanks"] = "true"
        }
        val data = caller.getJson(Endpoints.RECIPIENT_REQUISITES, query = query)
        return caller.offMain {
            val items = requireList(data, Endpoints.RECIPIENT_REQUISITES.path)
            parseRecipients(items, pointer)
        }
    }

    companion object {
        fun parseRecipients(items: List<JsonObject>, phone: String): List<Recipient> =
            items.map { item ->
                val display = mutableMapOf<String, String>()
                val displayFields = item["displayFields"] as? JsonArray
                if (displayFields != null) {
                    for (field in displayFields) {
                        val obj = field as? JsonObject ?: continue
                        val name = obj.str("name") ?: continue
                        display[name] = obj["value"]?.let { modelText(it) } ?: ""
                    }
                }
                val brand = item["brand"] as? JsonObject ?: JsonObject(emptyMap())
                val workflow = item.str("workflowType", "workflow_type") ?: ""
                val memberId = display["bankMemberId"]?.takeIf { it.isNotEmpty() }
                Recipient(
                    phone = phone,
                    maskedName = display["maskedFIO"] ?: "",
                    bankName = brand.str("name")
                        ?: item.str("bankName", "bank_name")
                        ?: "",
                    bankId = brand.str("id") ?: "",
                    bankMemberId = memberId,
                    pointerLinkId = item.str("pointerLinkId", "pointer_link_id") ?: "",
                    workflowType = workflow,
                    isDefaultBank = item["isDefaultBank"]?.let { modelBool(it) }
                        ?: item["is_default_bank"]?.let { modelBool(it) }
                        ?: false,
                    isTbank = workflow == Constants.TBANK_INNER_WORKFLOW,
                )
            }

        fun pickRecipient(phone: String, candidates: List<Recipient>): Recipient {
            if (candidates.isEmpty()) {
                throw RecipientNotFoundException(
                    "$phone is neither a T-Bank client nor registered in SBP"
                )
            }
            candidates.firstOrNull { it.isDefaultBank }?.let { return it }
            if (candidates.size == 1) return candidates[0]
            throw AmbiguousRecipientException(phone, candidates)
        }
    }
}

private fun modelText(element: kotlinx.serialization.json.JsonElement): String? =
    when (element) {
        is kotlinx.serialization.json.JsonNull -> null
        is kotlinx.serialization.json.JsonPrimitive -> element.content
        else -> null
    }

private fun modelBool(element: kotlinx.serialization.json.JsonElement): Boolean? =
    when (element) {
        is kotlinx.serialization.json.JsonNull -> null
        is kotlinx.serialization.json.JsonPrimitive -> when (element.content.trim().lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        else -> null
    }
