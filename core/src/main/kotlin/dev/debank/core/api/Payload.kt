package dev.debank.core.api

import dev.debank.core.model.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun payloadShape(data: JsonElement?): String = when {
    data is JsonObject -> excerpt(data.keys.sorted().joinToString(", "))
    data is JsonArray -> "list"
    data is JsonNull || data == null -> "NoneType"
    data is JsonPrimitive -> when {
        data.isString -> "str"
        data.content == "true" || data.content == "false" -> "bool"
        data.content.contains('.') || data.content.contains('e', ignoreCase = true) -> "float"
        else -> "int"
    }
    else -> data.toString()
}

private fun excerpt(text: String, limit: Int = 200): String =
    if (text.length <= limit) text else "${text.take(limit)}… (+${text.length - limit} chars)"

internal fun asList(data: JsonElement?, vararg keys: String): List<JsonObject> {
    val items: JsonElement? = when (data) {
        is JsonObject -> keys.firstNotNullOfOrNull { key ->
            data[key]?.takeIf { it is JsonArray }
        } ?: JsonArray(emptyList())
        else -> data
    }
    return (items as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
}

internal fun requireList(data: JsonElement?, path: String, vararg keys: String): List<JsonObject> {
    val items: JsonElement? = if (data is JsonObject) {
        keys.firstNotNullOfOrNull { key ->
            data[key]?.takeIf { it is JsonArray }
        } ?: data
    } else {
        data
    }
    val array = items as? JsonArray
    if (array == null || array.any { it !is JsonObject }) {
        throw UnexpectedResponseException(path, payloadShape(data))
    }
    return array.mapNotNull { it as? JsonObject }
}
