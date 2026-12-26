package dev.debank.app.feature.qr

import dev.debank.core.model.Provider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Only this legacy field falls back to multiline when the provider schema has no metadata. */
private val FALLBACK_MULTILINE_FIELD_IDS = setOf("comment")

/**
 * Resolves whether a QR form field should be rendered as a textarea.
 *
 * The provider schema metadata is authoritative (`multiline` flag or a
 * textarea/multiline field type); only when metadata is absent does the legacy
 * payment-purpose field id fall back to multiline. Other fields stay single-line.
 */
fun isQrMultilineField(field: QrFieldState, provider: Provider?): Boolean {
    if (field.numeric) return false
    val raw = provider
        ?.fields
        ?.firstOrNull { rawField -> rawField.stringOrNull("id") == field.id }
    val metadataFlag = (raw?.get("multiline") as? JsonPrimitive)?.booleanOrNull
        ?: (raw?.get("multiLine") as? JsonPrimitive)?.booleanOrNull
    if (metadataFlag != null) return metadataFlag
    val type = (
        raw?.stringOrNull("type")
            ?: raw?.stringOrNull("fieldType")
            ?: raw?.stringOrNull("field_type")
        ).orEmpty()
    val lowerType = type.lowercase()
    if (lowerType.contains("multiline") || lowerType.contains("textarea")) return true
    return field.id in FALLBACK_MULTILINE_FIELD_IDS
}

private fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] as? JsonPrimitive ?: return null
    return if (element.isString) element.content else null
}
