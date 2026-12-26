package dev.debank.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import dev.debank.app.data.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF2F4A6D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3F5),
    onPrimaryContainer = Color(0xFF0B1D33),
    inversePrimary = Color(0xFFA9C7EE),
    secondary = Color(0xFF8A5A00),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE0A3),
    onSecondaryContainer = Color(0xFF2B1A00),
    tertiary = Color(0xFF4F5F70),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3E4F7),
    onTertiaryContainer = Color(0xFF0B1D33),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFF7F8FA),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFE4E8EE),
    onSurfaceVariant = Color(0xFF444C56),
    surfaceTint = Color(0xFF2F4A6D),
    inverseSurface = Color(0xFF2C3137),
    inverseOnSurface = Color(0xFFEFF1F4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF737B86),
    outlineVariant = Color(0xFFC3CAD3),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF7F8FA),
    surfaceDim = Color(0xFFD8DCE2),
    surfaceContainer = Color(0xFFEEF1F5),
    surfaceContainerHigh = Color(0xFFE8ECF1),
    surfaceContainerHighest = Color(0xFFE2E6EC),
    surfaceContainerLow = Color(0xFFF3F5F8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA9C7EE),
    onPrimary = Color(0xFF0F2A45),
    primaryContainer = Color(0xFF24425F),
    onPrimaryContainer = Color(0xFFD6E3F5),
    inversePrimary = Color(0xFF2F4A6D),
    secondary = Color(0xFFE7BE6B),
    onSecondary = Color(0xFF3F2E00),
    secondaryContainer = Color(0xFF5A4300),
    onSecondaryContainer = Color(0xFFFFE0A3),
    tertiary = Color(0xFFB7C9DC),
    onTertiary = Color(0xFF213240),
    tertiaryContainer = Color(0xFF374857),
    onTertiaryContainer = Color(0xFFD3E4F7),
    background = Color(0xFF11151A),
    onBackground = Color(0xFFE1E5EA),
    surface = Color(0xFF11151A),
    onSurface = Color(0xFFE1E5EA),
    surfaceVariant = Color(0xFF3A424C),
    onSurfaceVariant = Color(0xFFC0C7D0),
    surfaceTint = Color(0xFFA9C7EE),
    inverseSurface = Color(0xFFE1E5EA),
    inverseOnSurface = Color(0xFF2C3137),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF8A929C),
    outlineVariant = Color(0xFF444C56),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF353C44),
    surfaceDim = Color(0xFF11151A),
    surfaceContainer = Color(0xFF1B2026),
    surfaceContainerHigh = Color(0xFF252B32),
    surfaceContainerHighest = Color(0xFF30363E),
    surfaceContainerLow = Color(0xFF171C22),
    surfaceContainerLowest = Color(0xFF0C1014),
)

internal val LightExtendedColors = ExtendedColors(
    income = Color(0xFF1B6E3A),
    incomeContainer = Color(0xFFD9F2E1),
    onIncomeContainer = Color(0xFF0D3B20),
    expense = LightColors.onSurface,
    warning = LightColors.secondary,
    warningContainer = LightColors.secondaryContainer,
    onWarningContainer = LightColors.onSecondaryContainer,
    infoContainer = LightColors.primaryContainer,
    onInfoContainer = LightColors.onPrimaryContainer,
)

internal val DarkExtendedColors = ExtendedColors(
    income = Color(0xFF7BD89A),
    incomeContainer = Color(0xFF1E4A2F),
    onIncomeContainer = Color(0xFFC9F2D8),
    expense = DarkColors.onSurface,
    warning = DarkColors.secondary,
    warningContainer = DarkColors.secondaryContainer,
    onWarningContainer = DarkColors.onSecondaryContainer,
    infoContainer = DarkColors.primaryContainer,
    onInfoContainer = DarkColors.onPrimaryContainer,
)

/**
 * Resolves the effective dark-theme flag from the saved preference and the
 * system setting. SYSTEM follows [systemDark]; LIGHT/DARK force the mode.
 */
fun resolveDarkTheme(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Composable convenience overload that reads the system dark setting. */
@Composable
@ReadOnlyComposable
fun resolveDarkTheme(mode: ThemeMode): Boolean = resolveDarkTheme(mode, isSystemInDarkTheme())

/**
 * Application theme. Source-compatible with `DebankTheme { ... }` and
 * `DebankTheme(darkTheme = true) { ... }`.
 *
 * Exposes design tokens via [DebankTheme.colors], [DebankTheme.isDark] and
 * [LocalDebankColors] / [LocalDebankDarkTheme].
 */
object DebankTheme {
    val colors: ExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalDebankColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalDebankDarkTheme.current

    @Composable
    operator fun invoke(
        darkTheme: Boolean = isSystemInDarkTheme(),
        themeMode: ThemeMode = ThemeMode.SYSTEM,
        content: @Composable () -> Unit,
    ) {
        val resolvedDark = resolveDarkTheme(themeMode, darkTheme)
        val colorScheme = if (resolvedDark) DarkColors else LightColors
        val extendedColors = if (resolvedDark) DarkExtendedColors else LightExtendedColors
        CompositionLocalProvider(
            LocalDebankColors provides extendedColors,
            LocalDebankDarkTheme provides resolvedDark,
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = DebankTypography,
                shapes = DebankShapes,
                content = content,
            )
        }
    }
}
