package dev.debank.app.feature.qr

import com.google.common.truth.Truth.assertThat
import dev.debank.core.api.LEGAL_PROVIDER
import dev.debank.core.protocol.PaymentQr
import dev.debank.core.model.Money
import dev.debank.core.model.Provider
import dev.debank.core.model.ProviderField
import java.math.BigDecimal
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Test

class QrFormatTest {

    private fun schemaField(
        id: String,
        name: String,
        required: Boolean = false,
        regexp: String = "",
        hint: String = "",
        type: String = "",
        defaultValue: String = "",
        visible: Boolean = true,
    ): JsonObject = buildJsonObject {
        put("id", id)
        put("name", name)
        if (regexp.isNotEmpty()) put("regexp", regexp)
        if (hint.isNotEmpty()) put("hint", hint)
        if (type.isNotEmpty()) put("type", type)
        if (defaultValue.isNotEmpty()) put("defaultValue", defaultValue)
        putJsonArray("usageTypes") {
            addJsonObject {
                put("code", "Pay")
                put("visible", visible)
                put("required", required)
                put("editable", true)
                put("order", 1)
            }
        }
    }

    private fun legalProvider(): Provider = Provider(
        id = LEGAL_PROVIDER,
        name = "Юридическому лицу",
        fields = listOf(
            schemaField("addressee", "Получатель", required = true),
            schemaField("bankName", "Банк"),
            schemaField("bankAcnt", "Счёт получателя", required = true, regexp = "^\\d{20}$"),
            schemaField("bankBik", "БИК", required = true, regexp = "^[012]\\d{8}$"),
            schemaField("inn", "ИНН", regexp = "^(\\d{10}|\\d{12})$"),
            schemaField("kpp", "КПП", regexp = "^\\d{9}$"),
            schemaField("comment", "Назначение платежа", required = true),
            schemaField("nds", "НДС", required = true, regexp = "^(322|323)$"),
        ),
    )

    private fun billProvider(): Provider = Provider(
        id = "provider-1",
        name = "Провайдер",
        fields = listOf(
            schemaField("account", "Лицевой счёт", required = true, regexp = "^\\d+$", defaultValue = "000"),
            schemaField("comment", "Комментарий"),
            schemaField("customField", "Доп. поле", defaultValue = "по умолчанию"),
        ),
    )

    @Test
    fun `legal fields drop nds selector prefill requisites and add comment hint`() {
        val qr = PaymentQr(
            format = "ST00012",
            fields = emptyMap(),
            requisites = linkedMapOf(
                "addressee" to "ООО Ромашка",
                "bankName" to "Тест Банк",
                "bankAcnt" to "40702810000000000001",
                "bankBik" to "044525000",
                "comment" to "Оплата по счёту",
                "nds" to "323",
            ),
            amount = BigDecimal("123.45"),
            hash = "hash",
        )

        val fields = buildQrFields(legalProvider(), qr, isLegal = true)
        val byId = fields.associateBy { it.id }

        assertThat(byId.keys).doesNotContain("nds")
        assertThat(byId.getValue("addressee").value).isEqualTo("ООО Ромашка")
        assertThat(byId.getValue("comment").value).isEqualTo("Оплата по счёту")
        assertThat(byId.getValue("comment").required).isTrue()
        assertThat(byId.getValue("comment").hint).isEqualTo(COMMENT_HINT)
        assertThat(byId.getValue("bankAcnt").numeric).isTrue()
        assertThat(byId.getValue("bankBik").numeric).isTrue()
        assertThat(byId.getValue("inn").numeric).isTrue()
        assertThat(byId.getValue("kpp").numeric).isTrue()
        assertThat(byId.getValue("bankName").numeric).isFalse()
        assertThat(byId.getValue("addressee").numeric).isFalse()
    }

    @Test
    fun `legal fields keep comment empty when qr has none`() {
        val qr = PaymentQr(
            format = "ST00012",
            fields = emptyMap(),
            requisites = mapOf("addressee" to "ООО Ромашка"),
            amount = null,
            hash = "hash",
        )

        val fields = buildQrFields(legalProvider(), qr, isLegal = true)
        val comment = fields.first { it.id == "comment" }

        assertThat(comment.value).isEmpty()
        assertThat(comment.required).isTrue()
        assertThat(comment.hint).isEqualTo(COMMENT_HINT)
        assertThat(fields.first { it.id == "bankAcnt" }.value).isEmpty()
    }

    @Test
    fun `bill fields apply defaults overlay known qr requisites and ignore unknown`() {
        val qr = PaymentQr(
            format = "ST00012",
            fields = emptyMap(),
            requisites = linkedMapOf(
                "account" to "999",
                "unknownField" to "ignored",
            ),
            amount = BigDecimal("50.00"),
            hash = "hash",
        )

        val fields = buildQrFields(billProvider(), qr, isLegal = false)
        val byId = fields.associateBy { it.id }

        assertThat(byId.keys).containsExactly("account", "comment", "customField")
        assertThat(byId.getValue("account").value).isEqualTo("999")
        assertThat(byId.getValue("account").numeric).isTrue()
        assertThat(byId.getValue("comment").value).isEmpty()
        assertThat(byId.getValue("customField").value).isEqualTo("по умолчанию")

        val defaultsOnly = buildQrFields(billProvider(), null, isLegal = false)
            .associateBy { it.id }
        assertThat(defaultsOnly.getValue("account").value).isEqualTo("000")
    }

    @Test
    fun `hidden provider defaults are not rendered but sent as field values`() {
        val provider = Provider(
            id = "qr-pay",
            name = "Оплата по QR",
            fields = listOf(
                schemaField("description", "Описание", defaultValue = "Invoice 73.5 RUR"),
                schemaField("qrId", "QR", required = true, defaultValue = "q123456789", visible = false),
                schemaField("mcc", "MCC", required = true, defaultValue = "5812", visible = false),
            ),
        )

        val fields = buildQrFields(provider, null, isLegal = false)
        assertThat(fields.map { it.id }).containsExactly("description")

        val values = qrFieldValues(
            fields,
            isLegal = false,
            nds = UNSET_NDS,
            hiddenDefaults = hiddenQrFieldDefaults(provider),
        )
        assertThat(values).containsExactly(
            "qrId", "q123456789",
            "mcc", "5812",
            "description", "Invoice 73.5 RUR",
        )
        assertThat(validateQrValues(provider, fields, values)).isEmpty()
    }

    @Test
    fun `qr amount prefers gost sum then resolved amount`() {
        assertThat(qrAmountInput(BigDecimal("123.40"), Money(BigDecimal("73.5"), "RUB")))
            .isEqualTo("123,4")
        assertThat(qrAmountInput(null, Money(BigDecimal("73.50"), "RUB")))
            .isEqualTo("73,5")
        assertThat(qrAmountInput(null, null)).isEmpty()
    }

    @Test
    fun `field values omit blanks and include nds only for legal`() {
        val fields = listOf(
            QrFieldState("addressee", "Получатель", "  ООО Ромашка ", true, "", "", false),
            QrFieldState("comment", "Назначение платежа", "Оплата", true, "", "", false),
            QrFieldState("inn", "ИНН", "   ", false, "", "", true),
        )

        val legal = qrFieldValues(fields, isLegal = true, nds = INCLUDED_NDS)
        assertThat(legal.entries.map { it.key to it.value }).containsExactly(
            "addressee" to "ООО Ромашка",
            "comment" to "Оплата",
            "nds" to "323",
        ).inOrder()

        val bill = qrFieldValues(fields, isLegal = false, nds = INCLUDED_NDS)
        assertThat(bill.entries.map { it.key to it.value }).containsExactly(
            "addressee" to "ООО Ромашка",
            "comment" to "Оплата",
        ).inOrder()
    }

    @Test
    fun `validation reports russian required and format problems`() {
        val provider = legalProvider()
        val fields = buildQrFields(provider, null, isLegal = true)
        val emptyComment = qrFieldValues(fields, isLegal = true, nds = UNSET_NDS)
        val missing = validateQrValues(provider, fields, emptyComment)
        assertThat(missing).isNotEmpty()
        assertThat(missing.any { it.contains("обязательное поле") && it.contains("Назначение платежа") })
            .isTrue()

        val badFields = fields.map { field ->
            when (field.id) {
                "addressee" -> field.copy(value = "ООО Ромашка")
                "bankAcnt" -> field.copy(value = "123")
                "bankBik" -> field.copy(value = "044525000")
                "comment" -> field.copy(value = "Оплата")
                else -> field
            }
        }
        val badValues = qrFieldValues(badFields, isLegal = true, nds = "999")
        val problems = validateQrValues(provider, badFields, badValues)
        assertThat(problems.any { it.contains("Счёт получателя") && it.contains("неверный формат") })
            .isTrue()
        assertThat(problems.any { it.contains("НДС") && it.contains("неверный формат") }).isTrue()

        val validFields = badFields.map { field ->
            if (field.id == "bankAcnt") field.copy(value = "40702810000000000001") else field
        }
        val validValues = qrFieldValues(validFields, isLegal = true, nds = UNSET_NDS)
        assertThat(validateQrValues(provider, validFields, validValues)).isEmpty()
    }

    @Test
    fun `numeric heuristic uses field id regexp type and hint`() {
        assertThat(isQrNumericField(ProviderField(id = "bankAcnt"))).isTrue()
        assertThat(isQrNumericField(ProviderField(id = "custom", regexp = "^\\d+$"))).isTrue()
        assertThat(isQrNumericField(ProviderField(id = "custom", type = "number"))).isTrue()
        assertThat(isQrNumericField(ProviderField(id = "custom", hint = "9 цифр"))).isTrue()
        assertThat(isQrNumericField(ProviderField(id = "comment", hint = "Назначение"))).isFalse()
    }

    @Test
    fun `legal label falls back to provider name then generic addressee`() {
        assertThat(buildLegalOrderLabel("ООО Ромашка", "Тест Банк", "Юрлицо"))
            .isEqualTo("ООО Ромашка — Тест Банк")
        assertThat(buildLegalOrderLabel("ООО Ромашка", "", "Юрлицо"))
            .isEqualTo("ООО Ромашка")
        assertThat(buildLegalOrderLabel("  ", "", "Юрлицо"))
            .isEqualTo("Юрлицо")
        assertThat(buildLegalOrderLabel("", "", ""))
            .isEqualTo("Юридическому лицу")
    }

    @Test
    fun `provider summary shows method and provider name`() {
        assertThat(qrProviderSummary("", "")).isEqualTo("QR")
        assertThat(qrProviderSummary(LEGAL_PROVIDER, "Юрлицо"))
            .isEqualTo("QR · перевод юридическому лицу")
        assertThat(qrProviderSummary("provider-1", "Провайдер"))
            .isEqualTo("QR · Провайдер")
        assertThat(qrProviderSummary("provider-1", ""))
            .isEqualTo("QR · provider-1")
    }
}
