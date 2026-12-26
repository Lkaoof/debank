package dev.debank.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Extended semantic colors layered on top of Material 3 [androidx.compose.material3.ColorScheme].
 * Read through [DebankTheme.colors] or [LocalDebankColors].
 */
@Immutable
data class ExtendedColors(
    /** Positive amounts, completed/received highlights. */
    val income: Color,
    /** Success status pill background. */
    val incomeContainer: Color,
    /** Content on [incomeContainer]. */
    val onIncomeContainer: Color,
    /** Debit/expense amount ink (sign carries meaning; default ink). */
    val expense: Color,
    /** Pending/awaiting/offline hint accent (alias of `secondary`). */
    val warning: Color,
    /** Pending/warning container (alias of `secondaryContainer`). */
    val warningContainer: Color,
    /** Content on [warningContainer] (alias of `onSecondaryContainer`). */
    val onWarningContainer: Color,
    /** Neutral/info pill container (alias of `primaryContainer`). */
    val infoContainer: Color,
    /** Content on [infoContainer] (alias of `onPrimaryContainer`). */
    val onInfoContainer: Color,
) {
    // Semantic aliases used by status/screen code.
    val success: Color get() = income
    val successContainer: Color get() = incomeContainer
    val onSuccessContainer: Color get() = onIncomeContainer
    val positive: Color get() = income
    val debit: Color get() = expense
    val pending: Color get() = warning
    val pendingContainer: Color get() = warningContainer
    val onPendingContainer: Color get() = onWarningContainer
    val info: Color get() = onInfoContainer
}

/** Compatibility alias matching design guidelines naming. */
typealias DebankExtendedColors = ExtendedColors

val LocalDebankColors = staticCompositionLocalOf { LightExtendedColors }

/** True when the resolved theme is dark (forced or from system). */
val LocalDebankDarkTheme = staticCompositionLocalOf { false }
