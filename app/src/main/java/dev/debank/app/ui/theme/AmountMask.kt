package dev.debank.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/**
 * Privacy masking state: balances are hidden when [hideBalances] is true and the
 * user has not explicitly tapped to [reveal] them. [onReveal] is invoked when a
 * masked, maskable amount is tapped.
 */
@Immutable
data class AmountMaskState(
    val hideBalances: Boolean = false,
    val revealed: Boolean = false,
    val onReveal: (() -> Unit)? = null,
) {
    val masked: Boolean get() = hideBalances && !revealed
}

val LocalAmountMask = compositionLocalOf { AmountMaskState() }

/** Alias matching the design guidelines naming for the same privacy-mask local. */
val LocalPrivacyMask = LocalAmountMask
