package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PdfTest {
    private val header = "%PDF-1.7".toByteArray()

    @Test
    fun `accepts pdf header at start`() {
        assertThat(Pdf.isPdf(header)).isTrue()
        assertThat(Pdf.describe(header)).isEqualTo("pdf")
    }

    @Test
    fun `accepts pdf header later in first 1024 bytes`() {
        val padded = ByteArray(1018) { ' '.code.toByte() } + header
        assertThat(Pdf.isPdf(padded)).isTrue()

        val tooLate = ByteArray(1020) { ' '.code.toByte() } + header
        assertThat(Pdf.isPdf(tooLate)).isFalse()
    }

    @Test
    fun `describes non pdf bodies without exposing content`() {
        assertThat(Pdf.describe(ByteArray(0))).isEqualTo("empty")
        assertThat(Pdf.describe("  <html>secret</html>".toByteArray())).isEqualTo("html")
        assertThat(Pdf.describe("""{"token":"secret"}""".toByteArray())).isEqualTo("json")
        assertThat(Pdf.describe("JVBERi0xLjQ=".toByteArray())).isEqualTo("text")
        assertThat(Pdf.describe(byteArrayOf(0, 1, 2, 3))).isEqualTo("binary")
        assertThat(Pdf.describe("  <html>secret</html>".toByteArray())).doesNotContain("secret")
    }
}
