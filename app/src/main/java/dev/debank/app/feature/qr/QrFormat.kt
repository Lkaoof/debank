package dev.debank.app.feature.qr

import dev.debank.core.api.LEGAL_PROVIDER
import dev.debank.core.api.payFields
import dev.debank.core.api.validateFields
import dev.debank.core.protocol.PaymentQr
import dev.debank.core.model.Money
import dev.debank.core.model.Provider
import dev.debank.core.model.ProviderField
import java.math.BigDecimal

const val UNSET_NDS = "322"
const val INCLUDED_NDS = "323"
const val COMMENT_HINT = "Укажите назначение платежа"
const val UNSUPPORTED_QR_MESSAGE = "Этот QR пока не поддерживается"

/** One editable payment field shown on the QR form. */
data class QrFieldState(
    val id: String,
    val label: String,
    val value: String,
    val required: Boolean,
    val hint: String,
    val regexp: String,
    val numeric: Boolean,
)

private val NUMERIC_FIELD_IDS = setOf(
    "bankAcnt",
    "bankBik",
    "inn",
    "kpp",
    "account",
    "nds",
)

/** Heuristic for a numeric keyboard: known banking ids, `\d` regexes or numeric hints/types. */
fun isQrNumericField(field: ProviderField): Boolean {
    val id = field.id
    val regexp = field.regexp
    val type = field.type.lowercase()
    val hint = field.hint.lowercase()
    return id in NUMERIC_FIELD_IDS ||
        regexp.contains("\\d") ||
        regexp.contains("0-9") ||
        regexp.contains("[0-9]") ||
        type.contains("number") ||
        type.contains("numeric") ||
        type.contains("digit") ||
        hint.contains("цифр") ||
        hint.contains("бик") ||
        hint.contains("инн") ||
        hint.contains("кпп") ||
        hint.contains("счёт") ||
        hint.contains("счет")
}

fun qrFieldHint(field: ProviderField): String {
    val base = field.hint.trim()
    if (field.id == "comment") {
        return if (base.isEmpty() || base == COMMENT_HINT) COMMENT_HINT else "$COMMENT_HINT. $base"
    }
    return base
}

/**
 * Builds visible edit fields from the provider schema. For legal transfers NDS is
 * rendered as a selector (`state.nds`), so the schema field `nds` is omitted here.
 */
fun buildQrFields(
    provider: Provider,
    qr: PaymentQr?,
    isLegal: Boolean,
): List<QrFieldState> {
    val requisites = qr?.requisites.orEmpty()
    val result = ArrayList<QrFieldState>()
    for (field in payFields(provider)) {
        if (!field.visible) continue
        if (isLegal && field.id == "nds") continue
        val initial = if (requisites[field.id]?.isNotBlank() == true) {
            requisites.getValue(field.id).trim()
        } else {
            field.defaultValue
        }
        result += QrFieldState(
            id = field.id,
            label = field.name.ifBlank { field.id },
            value = initial,
            required = field.required,
            hint = qrFieldHint(field),
            regexp = field.regexp,
            numeric = isQrNumericField(field),
        )
    }
    return result
}

/** Provider schema fields hidden from the form but sent with their defaultValue (e.g. `qr-pay` qrId). */
fun hiddenQrFieldDefaults(provider: Provider): Map<String, String> {
    val values = LinkedHashMap<String, String>()
    for (field in payFields(provider)) {
        if (field.visible) continue
        val value = field.defaultValue.trim()
        if (value.isNotEmpty()) values[field.id] = value
    }
    return values
}

/** Collects non-empty trimmed values from the form and hidden schema defaults; legal transfers always carry NDS. */
fun qrFieldValues(
    fields: List<QrFieldState>,
    isLegal: Boolean,
    nds: String,
    hiddenDefaults: Map<String, String> = emptyMap(),
): LinkedHashMap<String, String> {
    val values = LinkedHashMap<String, String>()
    for ((id, value) in hiddenDefaults) {
        val trimmed = value.trim()
        if (trimmed.isNotEmpty()) values[id] = trimmed
    }
    for (field in fields) {
        val value = field.value.trim()
        if (value.isNotEmpty()) values[field.id] = value
    }
    if (isLegal) values["nds"] = nds
    return values
}

/** User-facing validation messages; empty when the order can be prepared. */
fun validateQrValues(
    provider: Provider,
    fields: List<QrFieldState>,
    values: Map<String, String>,
): List<String> {
    val schema = payFields(provider)
    val problems = ArrayList<String>()
    for (field in schema) {
        val state = fields.firstOrNull { it.id == field.id }
        val value = values[field.id].orEmpty()
        val label = state?.label ?: field.name.ifBlank { field.id }.let { raw ->
            if (field.id == "nds") "НДС" else raw
        }
        val required = state?.required ?: field.required
        val hint = state?.hint ?: qrFieldHint(field)
        if (value.isEmpty()) {
            if (required) problems += "$label: обязательное поле"
            continue
        }
        val regexp = state?.regexp ?: field.regexp
        if (regexp.isNotEmpty()) {
            val matches = try {
                Regex(regexp).matches(value)
            } catch (_: Exception) {
                problems += "$label: проверьте поле вручную"
                continue
            }
            if (!matches) {
                val suffix = if (hint.isNotEmpty()) " ($hint)" else ""
                problems += "$label: неверный формат$suffix"
            }
        }
    }
    val coreProblems = validateFields(provider, values)
    if (coreProblems.isNotEmpty() && problems.isEmpty()) {
        problems += "Проверьте заполненные поля"
    }
    return problems
}

fun isLegalProvider(provider: Provider?): Boolean = provider?.id == LEGAL_PROVIDER

/** Prefill for the QR amount: GOST QR sum first, otherwise the bank's resolved amount. */
fun qrAmountInput(qrAmount: BigDecimal?, resolvedAmount: Money?): String =
    (qrAmount ?: resolvedAmount?.value)?.stripTrailingZeros()?.toPlainString()?.replace('.', ',')
        .orEmpty()

/** Label shown in the confirm summary for the QR payment method/provider. */
fun qrProviderSummary(provider: String, providerName: String): String = when {
    provider.isBlank() -> "QR"
    provider == LEGAL_PROVIDER -> "QR · перевод юридическому лицу"
    providerName.isNotBlank() -> "QR · $providerName"
    else -> "QR · $provider"
}

/** Legal transfer label: addressee — bankName, with sensible fallbacks. */
fun buildLegalOrderLabel(
    addressee: String,
    bankName: String,
    fallbackName: String,
): String {
    val name = addressee.trim().ifBlank {
        fallbackName.trim().ifBlank { "Юридическому лицу" }
    }
    val bank = bankName.trim()
    return if (bank.isNotEmpty()) "$name — $bank" else name
}
