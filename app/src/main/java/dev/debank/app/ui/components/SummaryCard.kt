package dev.debank.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.withTabularNumbers

/**
 * Payment/operation summary card: caller-supplied label/value rows, optional
 * total after a divider, and an optional note.
 *
 * The total row is rendered whenever [totalLabel] is non-null, using
 * [totalValue] (empty string if not supplied).
 */
@Composable
fun SummaryCard(
    modifier: Modifier = Modifier,
    totalLabel: String? = null,
    totalValue: String? = null,
    note: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    DebankCard(modifier = modifier.fillMaxWidth()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Dimens.spaceSm),
        ) {
            content()
            if (totalLabel != null) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                SummaryRow(
                    label = totalLabel,
                    value = totalValue.orEmpty(),
                    emphasized = true,
                )
            }
            if (!note.isNullOrBlank()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Label/value row; values use tabular figures and right alignment. */
@Composable
fun SummaryRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    valueColor: Color? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(Dimens.spaceMd))
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = (
                if (emphasized) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                }
                ).withTabularNumbers(),
            color = valueColor ?: MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

/** Detail screen label/value block. */
@Composable
fun DetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueContentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Dimens.space2xs))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = valueContentColor,
        )
    }
}
