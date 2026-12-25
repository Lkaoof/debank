package dev.debank.app.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

class MoneyFormatTest {
    private val nbsp = "\u00A0"

    @Test
    fun `formats rubles with grouping and kopecks`() {
        assertThat(MoneyFormat.formatMinor(123456))
            .isEqualTo("1${nbsp}234,56${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(0)).isEqualTo("0,00${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(5)).isEqualTo("0,05${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(123456789)).isEqualTo("1${nbsp}234${nbsp}567,89${nbsp}₽")
    }

    @Test
    fun `formats negative and signed amounts`() {
        assertThat(MoneyFormat.formatMinor(-123456)).isEqualTo("-1${nbsp}234,56${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(123456, signed = true)).isEqualTo("+1${nbsp}234,56${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(-123456, signed = true)).isEqualTo("-1${nbsp}234,56${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(0, signed = true)).isEqualTo("0,00${nbsp}₽")
        assertThat(MoneyFormat.formatMinor(-5)).isEqualTo("-0,05${nbsp}₽")
    }

    @Test
    fun `handles Long MIN_VALUE without overflow`() {
        assertThat(MoneyFormat.formatMinor(Long.MIN_VALUE))
            .isEqualTo("-92${nbsp}233${nbsp}720${nbsp}368${nbsp}547${nbsp}758,08${nbsp}₽")
    }

    @Test
    fun `formats non-ruble currencies with ISO code`() {
        assertThat(MoneyFormat.formatMinor(123456, "USD")).isEqualTo("1${nbsp}234,56${nbsp}USD")
        assertThat(MoneyFormat.formatMinor(123456, "usd")).isEqualTo("1${nbsp}234,56${nbsp}USD")
        assertThat(MoneyFormat.formatMinor(100, "EUR", signed = true)).isEqualTo("+1,00${nbsp}EUR")
    }

    @Test
    fun `formats BigDecimal amounts`() {
        assertThat(MoneyFormat.formatMoney(BigDecimal("1234.56"))).isEqualTo("1${nbsp}234,56${nbsp}₽")
        assertThat(MoneyFormat.formatMoney(BigDecimal("1234.565"))).isEqualTo("1${nbsp}234,57${nbsp}₽")
        assertThat(MoneyFormat.formatMoney(BigDecimal("-0.01"))).isEqualTo("-0,01${nbsp}₽")
    }

    @Test
    fun `formats operation time in Moscow`() {
        val ms = Instant.parse("2026-12-25T09:34:00Z").toEpochMilli()
        assertThat(MoneyFormat.formatOperationTime(ms)).isEqualTo("25.12.2026 12:34")
        val late = Instant.parse("2026-12-25T22:30:00Z").toEpochMilli()
        assertThat(MoneyFormat.formatOperationTime(late)).isEqualTo("26.12.2026 01:30")
    }

    @Test
    fun `formats null operation time as dash`() {
        assertThat(MoneyFormat.formatOperationTime(null)).isEqualTo("—")
    }

    @Test
    fun `formats Russian day header in Moscow`() {
        assertThat(MoneyFormat.formatDayHeader(Instant.parse("2026-12-25T09:34:00Z").toEpochMilli()))
            .isEqualTo("25 декабря 2026")
        assertThat(MoneyFormat.formatDayHeader(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()))
            .isEqualTo("01 января 2026")
        assertThat(MoneyFormat.formatDayHeader(Instant.parse("2026-05-31T22:00:00Z").toEpochMilli()))
            .isEqualTo("01 июня 2026")
        assertThat(MoneyFormat.formatDayHeader(Instant.parse("2026-03-08T12:00:00Z").toEpochMilli()))
            .isEqualTo("08 марта 2026")
    }

    @Test
    fun `masks card numbers`() {
        assertThat(MoneyFormat.maskCardNumber("4276 1234 5678 9012")).isEqualTo("**** 9012")
        assertThat(MoneyFormat.maskCardNumber("1234")).isEqualTo("**** 1234")
        assertThat(MoneyFormat.maskCardNumber("123")).isEqualTo("****")
        assertThat(MoneyFormat.maskCardNumber("")).isEqualTo("—")
        assertThat(MoneyFormat.maskCardNumber("  -  ")).isEqualTo("—")
    }
}
