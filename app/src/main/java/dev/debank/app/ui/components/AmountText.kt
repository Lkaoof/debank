package dev.debank.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.R
import dev.debank.app.ui.theme.DebankTheme
import dev.debank.app.ui.theme.LocalAmountMask
import dev.debank.app.ui.theme.withTabularNumbers
import dev.debank.app.util.MoneyFormat
import java.util.Locale

/**
 * Money text formatted via [MoneyFormat] with tabular figures.
 *
 * [income] = true renders credit amounts in the semantic income color with a
 * `+` sign; [income] = false keeps default ink and forces a `-` sign for debits.
 * Passing [signed] explicitly overrides sign handling (false hides the sign).
 *
 * When privacy masking is active and [maskable] is true, the amount is replaced
 * by `••••` + currency symbol and tapping calls the mask's `onReveal`.
 */
@Composable
fun AmountText(
    amountMinor: Long,
    modifier: Modifier = Modifier,
    currency: String = "RUB",
    signed: Boolean? = null,
    income: Boolean? = null,
    emphasized: Boolean = false,
    maskable: Boolean = true,
    onClick: (() -> Unit)? = null,
    textAlign: TextAlign = TextAlign.End,
    style: TextStyle? = null,
    contentColor: Color? = null,
) {
    val mask = LocalAmountMask.current
    val masked = maskable && mask.hideBalances && !mask.revealed
    val resolvedStyle: TextStyle = (
        style ?: if (emphasized) {
            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        } else {
            MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
        }
        ).withTabularNumbers()

    if (masked) {
        val hiddenDescription = stringResource(R.string.amount_hidden)
        val reveal = mask.onReveal
        Text(
            text = maskedText(currency),
            modifier = modifier
                .then(if (reveal != null) Modifier.clickable(onClick = reveal) else Modifier)
                .semantics { contentDescription = hiddenDescription },
            style = resolvedStyle,
            color = contentColor ?: MaterialTheme.colorScheme.onSurface,
            textAlign = textAlign,
        )
        return
    }

    val color: Color = contentColor ?: if (income == true) {
        DebankTheme.colors.income
    } else {
        DebankTheme.colors.expense
    }
    Text(
        text = formatAmount(amountMinor, currency, signed, income),
        modifier = modifier.then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        ),
        style = resolvedStyle,
        color = color,
        textAlign = textAlign,
    )
}

@Composable
private fun maskedText(currency: String): String {
    val code = currency.trim().uppercase(Locale.ROOT)
    return if (code.isEmpty() || code == "RUB" || code == "RUR") {
        stringResource(R.string.amount_masked)
    } else {
        stringResource(R.string.amount_masked_currency, code)
    }
}

private fun formatAmount(
    amountMinor: Long,
    currency: String,
    signed: Boolean?,
    income: Boolean?,
): String = when {
    signed == false -> MoneyFormat.formatMinor(amountMinor, currency, signed = false)
    income == true -> MoneyFormat.formatMinor(amountMinor, currency, signed = true)
    income == false -> {
        val value = if (amountMinor > 0L) -amountMinor else amountMinor
        MoneyFormat.formatMinor(value, currency, signed = false)
    }
    signed == true -> MoneyFormat.formatMinor(amountMinor, currency, signed = true)
    else -> MoneyFormat.formatMinor(amountMinor, currency)
}
