package dev.debank.app.feature.operations

import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.OperationView
import dev.debank.app.util.MoneyFormat
import java.time.Instant
import java.time.LocalDate
import org.junit.Test

class OperationUiFormatTest {
    @Test
    fun `formats signed amounts by operation type`() {
        val debit = operation(id = "1", type = "Debit", amountMinor = 123_456L, currency = "RUB")
        val credit = operation(id = "2", type = "Credit", amountMinor = 500L, currency = "USD")
        assertThat(signedOperationAmount(debit))
            .isEqualTo("-${MoneyFormat.formatMinor(123_456L, "RUB")}")
        assertThat(signedOperationAmount(credit))
            .isEqualTo("+${MoneyFormat.formatMinor(500L, "USD")}")
        assertThat(signedOperationAmount(debit)).startsWith("-")
        assertThat(signedOperationAmount(credit)).startsWith("+")
    }

    @Test
    fun `maps statuses and types to russian labels`() {
        assertThat(operationStatusLabel("COMPLETED")).isEqualTo("Исполнена")
        assertThat(operationStatusLabel("PENDING")).isEqualTo("В обработке")
        assertThat(operationStatusLabel("CANCELED")).isEqualTo("Отменена")
        assertThat(operationStatusLabel("CANCELLED")).isEqualTo("Отменена")
        assertThat(operationStatusLabel("WEIRD")).isEqualTo("WEIRD")
        assertThat(operationStatusLabel("")).isEqualTo("—")

        assertThat(operationTypeLabel("Debit")).isEqualTo("Списание")
        assertThat(operationTypeLabel("Credit")).isEqualTo("Поступление")
        assertThat(operationTypeLabel("Refund")).isEqualTo("Refund")
        assertThat(operationTypeLabel("")).isEqualTo("—")
    }

    @Test
    fun `formats time only in Moscow`() {
        val ms = Instant.parse("2026-12-25T09:34:00Z").toEpochMilli()
        assertThat(operationTimeOnlyMoscow(ms)).isEqualTo("12:34")
        val late = Instant.parse("2026-12-25T22:30:00Z").toEpochMilli()
        assertThat(operationTimeOnlyMoscow(late)).isEqualTo("01:30")
        assertThat(operationTimeOnlyMoscow(null)).isEqualTo("—")
    }

    @Test
    fun `computes Moscow day epoch`() {
        val late = Instant.parse("2026-12-25T22:30:00Z").toEpochMilli()
        assertThat(operationDayEpochMoscow(late))
            .isEqualTo(LocalDate.of(2026, 12, 26).toEpochDay())
        val early = Instant.parse("2026-12-25T09:34:00Z").toEpochMilli()
        assertThat(operationDayEpochMoscow(early))
            .isEqualTo(LocalDate.of(2026, 12, 25).toEpochDay())
        assertThat(operationDayEpochMoscow(null)).isNull()
    }

    @Test
    fun `groups operations by Moscow day and keeps undated last`() {
        val day1a = operation(
            id = "a",
            timeMs = Instant.parse("2026-12-25T09:00:00Z").toEpochMilli(),
        )
        val day1b = operation(
            id = "b",
            timeMs = Instant.parse("2026-12-25T08:00:00Z").toEpochMilli(),
        )
        val day2 = operation(
            id = "c",
            timeMs = Instant.parse("2026-12-25T22:30:00Z").toEpochMilli(),
        )
        val undated = operation(id = "d", timeMs = null)

        val groups = groupOperationsByDayMoscow(listOf(day1a, day1b, day2, undated))

        assertThat(groups).hasSize(3)
        assertThat(groups[0].header).isEqualTo("25 декабря 2026")
        assertThat(groups[0].operations.map { it.id })
            .containsExactly("a", "b")
            .inOrder()
        assertThat(groups[1].header).isEqualTo("26 декабря 2026")
        assertThat(groups[1].operations.map { it.id }).containsExactly("c")
        assertThat(groups[2].dayEpoch).isNull()
        assertThat(groups[2].header).isEqualTo("Без даты")
        assertThat(groups[2].operations.map { it.id }).containsExactly("d")
    }

    private fun operation(
        id: String,
        type: String = "Debit",
        amountMinor: Long = 100L,
        currency: String = "RUB",
        timeMs: Long? = 1_700_000_000_000L,
    ): OperationView = OperationView(
        id = id,
        accountId = "acc",
        type = type,
        status = "COMPLETED",
        amountMinor = amountMinor,
        currency = currency,
        description = "Desc $id",
        categoryName = "Категория",
        merchant = "Магазин",
        mcc = "5411",
        cardMasked = "**** 1234",
        operationTimeMs = timeMs,
        debitingTimeMs = null,
        hasReceipt = false,
        rawJson = "{}",
    )
}
