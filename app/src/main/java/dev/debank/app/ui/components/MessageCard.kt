package dev.debank.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.debank.app.R
import dev.debank.app.ui.theme.Dimens

/**
 * Generic result/message card: status headline, body, optional extra content and
 * a primary action. Used for honest result/error states.
 */
@Composable
fun MessageCard(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    icon: Painter? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val accentColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val resolvedIcon = icon ?: painterResource(
        if (isError) R.drawable.ic_error else R.drawable.ic_info,
    )
    DebankCard(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                painter = resolvedIcon,
                contentDescription = null,
                modifier = Modifier
                    .padding(top = Dimens.space2xs)
                    .size(Dimens.iconSize),
                tint = accentColor,
            )
            Spacer(Modifier.width(Dimens.spaceMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(Dimens.spaceXs))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (content != null) {
            Spacer(Modifier.height(Dimens.spaceMd))
            content()
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Dimens.spaceMd))
            PrimaryButton(
                text = actionLabel,
                onClick = onAction,
            )
        }
    }
}
