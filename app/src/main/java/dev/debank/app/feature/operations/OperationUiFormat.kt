package dev.debank.app.feature.operations

import androidx.compose.runtime.Immutable
import dev.debank.app.data.OperationView
import dev.debank.app.util.MoneyFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val MOSCOW_ZONE: ZoneId = ZoneId.of("Europe/Moscow")
private val TIME_ONLY_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Immutable
data class OperationDayGroup(
    val dayEpoch: Long?,
    val header: String,
    val operations: List<OperationView>,
)

fun signedOperationAmount(operation: OperationView): String {
    val sign = if (operation.isDebit) "-" else "+"
    return sign + MoneyFormat.formatMinor(abs(operation.amountMinor), operation.currency)
}

fun operationStatusLabel(raw: String): String = when (raw.trim().uppercase(Locale.ROOT)) {
    "" -> "—"
    "COMPLETED" -> "Исполнена"
    "PENDING" -> "В обработке"
    "CANCELED", "CANCELLED" -> "Отменена"
    else -> raw.trim()
}

fun operationTypeLabel(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
    "" -> "—"
    "debit" -> "Списание"
    "credit" -> "Поступление"
    else -> raw.trim()
}

fun operationTimeOnlyMoscow(ms: Long?): String {
    if (ms == null) return "—"
    return TIME_ONLY_FORMATTER.format(Instant.ofEpochMilli(ms).atZone(MOSCOW_ZONE))
}

fun operationDayEpochMoscow(ms: Long?): Long? {
    if (ms == null) return null
    return Instant.ofEpochMilli(ms).atZone(MOSCOW_ZONE).toLocalDate().toEpochDay()
}

fun groupOperationsByDayMoscow(operations: List<OperationView>): List<OperationDayGroup> {
    val grouped = LinkedHashMap<Long?, MutableList<OperationView>>()
    for (operation in operations) {
        val day = operationDayEpochMoscow(operation.timeMs)
        grouped.getOrPut(day) { mutableListOf() }.add(operation)
    }
    return grouped.map { (day, ops) ->
        val header = if (day == null) {
            "Без даты"
        } else {
            val firstMs = ops.firstNotNullOfOrNull { it.timeMs }
            if (firstMs == null) "Без даты" else MoneyFormat.formatDayHeader(firstMs)
        }
        OperationDayGroup(dayEpoch = day, header = header, operations = ops)
    }
}
