package dev.debank.app.util

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Pure JVM formatting helpers for money, dates and card masks (no Android imports). */
object MoneyFormat {
    /** Non-breaking space used for digit grouping and before the currency. */
    private const val NBSP = '\u00A0'
    private val HUNDRED = BigInteger.valueOf(100)

    private val MOSCOW: ZoneId = ZoneId.of("Europe/Moscow")

    private val MONTHS_GENITIVE = arrayOf(
        "января",
        "февраля",
        "марта",
        "апреля",
        "мая",
        "июня",
        "июля",
        "августа",
        "сентября",
        "октября",
        "ноября",
        "декабря",
    )

    /**
     * Formats integer minor units (kopecks) as `"1 234,56 ₽"`.
     * Negative values get a leading `-`; `signed = true` also adds `+` for positive values.
     * Non-RUB currencies are shown with their ISO code instead of `₽`.
     */
    fun formatMinor(minor: Long, currency: String = "RUB", signed: Boolean = false): String =
        formatMinorValue(BigInteger.valueOf(minor), currency, signed)

    /** Formats a decimal amount (e.g. 1234.56) rounded half-up to 2 fraction digits. */
    fun formatMoney(value: BigDecimal, currency: String = "RUB", signed: Boolean = false): String {
        val minor = value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).toBigInteger()
        return formatMinorValue(minor, currency, signed)
    }

    private fun formatMinorValue(minor: BigInteger, currency: String, signed: Boolean): String {
        val negative = minor.signum() < 0
        val abs = minor.abs()
        val rubles = abs.divide(HUNDRED)
        val kopecks = abs.mod(HUNDRED).toInt()
        val amount = groupDigits(rubles.toString()) +
            "," +
            kopecks.toString().padStart(2, '0')
        val sign = when {
            negative -> "-"
            signed && minor.signum() > 0 -> "+"
            else -> ""
        }
        return sign + amount + NBSP + currencySuffix(currency)
    }

    private fun groupDigits(digits: String): String {
        if (digits.length <= 3) return digits
        val out = StringBuilder(digits.length + digits.length / 3)
        val firstGroup = digits.length % 3
        if (firstGroup > 0) {
            out.append(digits, 0, firstGroup)
        }
        var index = firstGroup
        while (index < digits.length) {
            if (out.isNotEmpty()) out.append(NBSP)
            out.append(digits, index, index + 3)
            index += 3
        }
        return out.toString()
    }

    private fun currencySuffix(currency: String): String {
        val code = currency.trim().uppercase(Locale.ROOT)
        return if (code.isEmpty() || code == "RUB" || code == "RUR") "₽" else code
    }

    /** `"dd.MM.yyyy HH:mm"` in Europe/Moscow, or `"—"` when [ms] is null. */
    fun formatOperationTime(ms: Long?): String {
        if (ms == null) return "—"
        val time = Instant.ofEpochMilli(ms).atZone(MOSCOW)
        return String.format(
            Locale.ROOT,
            "%02d.%02d.%04d %02d:%02d",
            time.dayOfMonth,
            time.monthValue,
            time.year,
            time.hour,
            time.minute,
        )
    }

    /** `"dd MMMM yyyy"` in Europe/Moscow with Russian genitive month names. */
    fun formatDayHeader(ms: Long): String {
        val date = Instant.ofEpochMilli(ms).atZone(MOSCOW).toLocalDate()
        return String.format(
            Locale.ROOT,
            "%02d %s %04d",
            date.dayOfMonth,
            MONTHS_GENITIVE[date.monthValue - 1],
            date.year,
        )
    }

    /** Masks a card number: `"**** 1234"` for 4+ digits, `"****"` for 1–3, `"—"` for none. */
    fun maskCardNumber(number: String): String {
        val digits = number.filter { it.isDigit() }
        return when {
            digits.isEmpty() -> "—"
            digits.length >= 4 -> "**** " + digits.takeLast(4)
            else -> "****"
        }
    }
}

fun formatMinor(minor: Long, currency: String = "RUB", signed: Boolean = false): String =
    MoneyFormat.formatMinor(minor, currency, signed)

fun formatMoney(value: BigDecimal, currency: String = "RUB", signed: Boolean = false): String =
    MoneyFormat.formatMoney(value, currency, signed)

fun formatOperationTime(ms: Long?): String = MoneyFormat.formatOperationTime(ms)

fun formatDayHeader(ms: Long): String = MoneyFormat.formatDayHeader(ms)

fun maskCardNumber(number: String): String = MoneyFormat.maskCardNumber(number)
