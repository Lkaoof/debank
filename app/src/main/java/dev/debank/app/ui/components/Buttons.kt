package dev.debank.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.debank.app.R
import dev.debank.app.ui.theme.Dimens
import dev.debank.app.ui.theme.PillShape

/** Shared button content row: optional spinner while loading, optional leading icon, label. */
@Composable
private fun ButtonLabel(
    text: String,
    loading: Boolean,
    icon: Painter?,
) {
    if (loading) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = LocalContentColor.current,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(Dimens.spaceSm))
    } else if (icon != null) {
        Icon(
            painter = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Dimens.spaceSm))
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
    )
}

/**
 * Filled primary action. Full width by default, min height 52 dp (never fixed),
 * disabled while [loading], spinner + label keep the button's size and name.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: Painter? = null,
    fillWidth: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = Dimens.primaryButtonMinHeight),
        enabled = enabled && !loading,
        shape = PillShape,
        contentPadding = PaddingValues(
            horizontal = Dimens.spaceXl,
            vertical = Dimens.spaceMd,
        ),
    ) {
        ButtonLabel(text = text, loading = loading, icon = icon)
    }
}

/** Outlined secondary action; full width by default, min height 52 dp. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: Painter? = null,
    fillWidth: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = Dimens.secondaryButtonMinHeight),
        enabled = enabled && !loading,
        shape = PillShape,
        border = BorderStroke(Dimens.cardBorderWidth, MaterialTheme.colorScheme.outline),
        contentPadding = PaddingValues(
            horizontal = Dimens.spaceXl,
            vertical = Dimens.spaceMd,
        ),
    ) {
        ButtonLabel(text = text, loading = loading, icon = icon)
    }
}

/** Inline text action; min 48 dp touch target, content-width unless modifier widens it. */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: Painter? = null,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = Dimens.buttonMinHeight),
        enabled = enabled && !loading,
        shape = PillShape,
        contentPadding = PaddingValues(
            horizontal = Dimens.spaceMd,
            vertical = Dimens.spaceSm,
        ),
    ) {
        ButtonLabel(text = text, loading = loading, icon = icon)
    }
}

/**
 * Destructive filled action (error container family), min height 52 dp.
 * Used only after explicit confirmation or on confirmed destructive steps.
 */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: Painter? = null,
    fillWidth: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = Dimens.primaryButtonMinHeight),
        enabled = enabled && !loading,
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        contentPadding = PaddingValues(
            horizontal = Dimens.spaceXl,
            vertical = Dimens.spaceMd,
        ),
    ) {
        ButtonLabel(text = text, loading = loading, icon = icon)
    }
}

/**
 * Explicit destructive confirmation dialog. Never use to confirm a payment.
 * While [busy] the dialog cannot be dismissed and the confirm action shows a spinner.
 */
@Composable
fun DangerConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    dismissLabel: String? = null,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        modifier = modifier,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            DangerButton(
                text = confirmLabel,
                onClick = onConfirm,
                enabled = !busy,
                loading = busy,
                fillWidth = false,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.heightIn(min = Dimens.buttonMinHeight),
            ) {
                Text(
                    text = dismissLabel ?: stringResource(R.string.action_cancel),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
