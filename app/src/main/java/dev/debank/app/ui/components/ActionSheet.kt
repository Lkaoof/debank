package dev.debank.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.debank.app.R
import dev.debank.app.ui.theme.Dimens

/**
 * Material 3 bottom sheet for 2+ related secondary actions (receipt/PDF menus).
 * Rows should be [SheetAction]s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.spaceLg)
                .padding(bottom = Dimens.space2xl)
                .navigationBarsPadding(),
        ) {
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Dimens.spaceSm))
            content()
        }
    }
}

/** Single action row inside [ActionSheet]: 48 dp min target, icon + label. */
@Composable
fun SheetAction(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    destructive: Boolean = false,
) {
    val clickable = enabled && !loading
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.touchTarget)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                enabled = clickable,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = Dimens.spaceMd, vertical = Dimens.spaceMd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(Dimens.iconSizeSmall),
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(Dimens.iconSize),
                    tint = LocalContentColor.current,
                )
            }
            Spacer(Modifier.width(Dimens.spaceLg))
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = LocalContentColor.current,
            )
        }
    }
}

/**
 * Receipt/PDF actions sheet: loading, error with retry, and open/share/save/close
 * actions for a cached PDF.
 */
@Composable
fun PdfActionsSheet(
    title: String,
    subtitle: String? = null,
    loading: Boolean = false,
    error: String? = null,
    canOpen: Boolean = true,
    canSave: Boolean = true,
    saving: Boolean = false,
    busy: Boolean = saving,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ActionSheet(
        title = title,
        onDismiss = { if (!busy) onDismiss() },
        modifier = modifier,
    ) {
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimens.spaceSm))
        }
        when {
            loading -> {
                InlineLoading(text = stringResource(R.string.pdf_loading))
                Spacer(Modifier.height(Dimens.spaceSm))
                SheetAction(
                    icon = painterResource(R.drawable.ic_close),
                    label = stringResource(R.string.close),
                    onClick = onDismiss,
                )
            }

            error != null -> {
                ErrorBanner(
                    message = error,
                    onRetry = onRetry,
                )
                Spacer(Modifier.height(Dimens.spaceSm))
                SheetAction(
                    icon = painterResource(R.drawable.ic_close),
                    label = stringResource(R.string.close),
                    onClick = onDismiss,
                )
            }

            else -> {
                Text(
                    text = stringResource(R.string.pdf_ready),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimens.spaceSm))
                SheetAction(
                    icon = painterResource(R.drawable.ic_open_external),
                    label = stringResource(R.string.action_open),
                    onClick = onOpen,
                    enabled = canOpen && !busy,
                )
                SheetAction(
                    icon = painterResource(R.drawable.ic_share),
                    label = stringResource(R.string.action_share),
                    onClick = onShare,
                    enabled = !busy,
                )
                SheetAction(
                    icon = painterResource(R.drawable.ic_download),
                    label = if (saving) {
                        stringResource(R.string.pdf_saving)
                    } else {
                        stringResource(R.string.action_save_to_files)
                    },
                    onClick = onSave,
                    enabled = canSave && !busy,
                    loading = saving,
                )
                SheetAction(
                    icon = painterResource(R.drawable.ic_close),
                    label = stringResource(R.string.close),
                    onClick = onDismiss,
                    enabled = !busy,
                )
            }
        }
    }
}
