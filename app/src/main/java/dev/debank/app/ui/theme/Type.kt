package dev.debank.app.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * System-font typography scale from design guidelines
 * Screens should use `MaterialTheme.typography.*` slots instead of inline weights.
 */
val DebankTypography = Typography(
    displayLarge = debankTextStyle(48, 56, FontWeight.Normal),
    displayMedium = debankTextStyle(40, 48, FontWeight.Normal),
    displaySmall = debankTextStyle(32, 38, FontWeight.Bold),
    headlineLarge = debankTextStyle(28, 36, FontWeight.SemiBold),
    headlineMedium = debankTextStyle(24, 32, FontWeight.SemiBold),
    headlineSmall = debankTextStyle(22, 28, FontWeight.SemiBold),
    titleLarge = debankTextStyle(22, 28, FontWeight.SemiBold),
    titleMedium = debankTextStyle(16, 22, FontWeight.SemiBold),
    titleSmall = debankTextStyle(14, 20, FontWeight.Medium),
    bodyLarge = debankTextStyle(16, 22, FontWeight.Medium),
    bodyMedium = debankTextStyle(14, 20, FontWeight.Normal),
    bodySmall = debankTextStyle(13, 18, FontWeight.Normal),
    labelLarge = debankTextStyle(15, 20, FontWeight.SemiBold),
    labelMedium = debankTextStyle(13, 18, FontWeight.Medium),
    labelSmall = debankTextStyle(11, 16, FontWeight.Normal),
)

private fun debankTextStyle(
    fontSizeSp: Int,
    lineHeightSp: Int,
    weight: FontWeight,
): TextStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = fontSizeSp.sp,
    lineHeight = lineHeightSp.sp,
    letterSpacing = 0.sp,
)

/** OpenType feature value for tabular (fixed-width) digits. */
const val TabularNumbersFeature: String = "tnum"

/** Returns this style with tabular numbers enabled, preserving all other attributes. */
fun TextStyle.withTabularNumbers(): TextStyle =
    copy(fontFeatureSettings = TabularNumbersFeature)

/** Alias kept for older call sites. */
fun TextStyle.tabular(): TextStyle = withTabularNumbers()

/** Convenience helper for [androidx.compose.material3.LocalTextStyle] with tabular numbers. */
@androidx.compose.runtime.Composable
@androidx.compose.runtime.ReadOnlyComposable
fun tabularNumbersStyle(
    base: TextStyle = LocalTextStyle.current,
): TextStyle = base.withTabularNumbers()
