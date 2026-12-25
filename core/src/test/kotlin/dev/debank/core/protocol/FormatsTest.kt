package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ValidationException
import org.junit.Test
import java.math.BigDecimal

class FormatsTest {
    @Test
    fun russianMobilePhones() {
        val cases = listOf(
            "+7 999 123-45-67" to "+79991234567",
            "89991234567" to "+79991234567",
            "9991234567" to "+79991234567",
        )
        for ((raw, expected) in cases) {
            assertThat(Formats.normalizePhone(raw)).isEqualTo(expected)
        }
    }

    @Test
    fun badPhone() {
        val ex = expectThrows<ValidationException> { Formats.normalizePhone("12345") }
        assertThat(ex.code).isEqualTo("INVALID_PHONE")
    }

    @Test
    fun amountRoundsHalfUpOnDecimalValue() {
        assertThat(Formats.normalizeAmount("100.005")).isEqualTo(BigDecimal("100.01"))
        assertThat(Formats.normalizeAmount("100.004")).isEqualTo(BigDecimal("100.00"))
        assertThat(Formats.normalizeAmount(10)).isEqualTo(BigDecimal("10.00"))
    }

    @Test
    fun amountRejectsNonPositiveAndNonFinite() {
        for (value in listOf("0", "-1", "NaN", "Infinity", "abc")) {
            val ex = expectThrows<ValidationException> {
                Formats.normalizeAmount(value)
            }
            assertThat(ex.code).isEqualTo("INVALID_AMOUNT")
        }
    }

    @Test
    fun wholeAmountsGoOutAsIntegers() {
        val whole = Formats.wireAmount(BigDecimal("1000.00"))
        assertThat(whole).isEqualTo(1000L)
        assertThat(whole is Long).isTrue()
        val fractional = Formats.wireAmount(BigDecimal("12.5"))
        assertThat(fractional).isEqualTo(12.5)
        assertThat(fractional is Double).isTrue()
    }
}
