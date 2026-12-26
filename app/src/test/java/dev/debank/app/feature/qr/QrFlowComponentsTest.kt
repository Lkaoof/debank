package dev.debank.app.feature.qr

import com.google.common.truth.Truth.assertThat
import dev.debank.core.model.Provider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test

class QrFlowComponentsTest {

    private fun field(id: String, numeric: Boolean = false): QrFieldState =
        QrFieldState(
            id = id,
            label = id,
            value = "",
            required = false,
            hint = "",
            regexp = "",
            numeric = numeric,
        )

    private fun provider(vararg fields: JsonObject): Provider =
        Provider(id = "provider", name = "Провайдер", fields = fields.toList())

    private fun rawField(id: String, vararg entries: Pair<String, String>): JsonObject =
        buildJsonObject {
            put("id", id)
            for ((key, value) in entries) put(key, value)
        }

    @Test
    fun `metadata multiline flag wins for any field`() {
        val provider = provider(
            rawField("details", "multiline" to "true"),
            rawField("note", "multiline" to "false"),
        )

        assertThat(isQrMultilineField(field("details"), provider)).isTrue()
        assertThat(isQrMultilineField(field("note"), provider)).isFalse()
    }

    @Test
    fun `textarea field type is treated as multiline`() {
        val provider = provider(
            rawField("details", "fieldType" to "Textarea"),
            rawField("other", "type" to "MultilineText"),
        )

        assertThat(isQrMultilineField(field("details"), provider)).isTrue()
        assertThat(isQrMultilineField(field("other"), provider)).isTrue()
    }

    @Test
    fun `comment falls back to multiline only when metadata lacks multiline`() {
        val plain = provider(rawField("comment", "type" to "Text"))
        val explicit = provider(rawField("comment", "type" to "Text", "multiline" to "false"))

        assertThat(isQrMultilineField(field("comment"), plain)).isTrue()
        assertThat(isQrMultilineField(field("comment"), explicit)).isFalse()
        assertThat(isQrMultilineField(field("customField"), plain)).isFalse()
        assertThat(isQrMultilineField(field("comment", numeric = true), plain)).isFalse()
    }
}
