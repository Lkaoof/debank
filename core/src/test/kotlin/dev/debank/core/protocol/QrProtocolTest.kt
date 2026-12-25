package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ValidationException
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.math.BigDecimal

class QrProtocolTest {
    @Test
    fun invoiceQrBecomesTransferLegalRequisites() {
        val capture = Fixtures.obj("transfer_legal")
        val raw = capture.getValue("qr").jsonPrimitive.content
        val qr = QrProtocol.parsePaymentQr(raw)
        assertThat(qr.format).isEqualTo(capture.getValue("qr_format").jsonPrimitive.content)
        assertThat(qr.amount!!.compareTo(BigDecimal("1234.56"))).isEqualTo(0)
        val expectedRequisites = capture.getValue("provider_defaults").jsonObject
            .mapValues { it.value.jsonPrimitive.content }
        assertThat(qr.requisites).isEqualTo(expectedRequisites)
        assertThat(qr.hash).isEqualTo(QrProtocol.qrHash(raw))
    }

    @Test
    fun rejectsNonPaymentQr() {
        val ex = expectThrows<ValidationException> {
            QrProtocol.parsePaymentQr("https://example.com")
        }
        assertThat(ex.code).isEqualTo("INVALID_QR")
    }

    @Test
    fun qrHashIsSha1Hex() {
        assertThat(QrProtocol.qrHash("ST0001")).isEqualTo("af1ab3a0f4b49cd2c1cf72d3539e08c872605b92")
    }

    @Test
    fun isGostPaymentQrChecksPrefixIgnoringCaseAndWhitespace() {
        assertThat(QrProtocol.isGostPaymentQr("ST00012|Name=Test")).isTrue()
        assertThat(QrProtocol.isGostPaymentQr("  st0001|Name=Test  ")).isTrue()
        assertThat(QrProtocol.isGostPaymentQr("https://example.com")).isFalse()
        assertThat(QrProtocol.isGostPaymentQr("ST0002|Name=Test")).isFalse()
        assertThat(QrProtocol.isGostPaymentQr("")).isFalse()
    }

    @Test
    fun looksResolvableQrAcceptsGostUrlsAndBase64ishText() {
        assertThat(QrProtocol.looksResolvableQr("ST00012|Name=Test")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("  st00012|Name=Test  ")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("https://qr.example/pay?x=1")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("HTTP://qr.example/pay")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("www.example.com/qr")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("AbCdEf0123456789+/=")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("A".repeat(16))).isTrue()

        assertThat(QrProtocol.looksResolvableQr("")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("   ")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("http://")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("https://   ")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("www. ")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("https://example.com/qr with space")).isTrue()
        assertThat(QrProtocol.looksResolvableQr("short123")).isFalse()
        assertThat(QrProtocol.looksResolvableQr("A".repeat(15))).isFalse()
        assertThat(QrProtocol.looksResolvableQr("not-base64-text-16")).isFalse()
    }
}
