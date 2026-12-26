package dev.debank.app.feature.payments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.debank.app.R
import dev.debank.app.ui.components.DebankCard
import dev.debank.app.ui.components.EmptyState
import dev.debank.app.ui.components.ErrorBanner
import dev.debank.app.ui.components.LoadingPlaceholderList
import dev.debank.app.ui.theme.Dimens
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument

/**
 * Bank documents and account statements: explicit load action, hint before first
 * load, retryable errors, compact rows with trailing per-item download state.
 */
internal fun LazyListScope.documentsSection(
    state: PaymentsExtrasUiState,
    onLoad: () -> Unit,
    onDismissDocsError: () -> Unit,
    onDismissStatementsError: () -> Unit,
    onDownloadDocument: (BankDocument) -> Unit,
    onDownloadStatement: (AccountStatement) -> Unit,
) {
    item(key = "payments-docs-header", contentType = "section-header") {
        PaymentsSectionHeader(
            title = stringResource(R.string.pay_documents_title),
            actionLabel = when {
                state.docsLoading -> stringResource(R.string.pay_documents_loading)
                state.docsLoaded -> stringResource(R.string.pay_refresh)
                else -> stringResource(R.string.pay_documents_load)
            },
            onAction = onLoad,
            actionEnabled = !state.docsLoading,
            loading = state.docsLoading,
        )
    }
    if (!state.docsLoaded) {
        item(key = "payments-docs-hint", contentType = "hint") {
            Text(
                text = stringResource(R.string.pay_documents_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    state.docsError?.let { error ->
        item(key = "payments-docs-error", contentType = "banner") {
            ErrorBanner(
                message = stringResource(R.string.pay_documents_error, error),
                onRetry = onLoad,
                onDismiss = onDismissDocsError,
            )
        }
    }
    state.statementsError?.let { error ->
        item(key = "payments-statements-error", contentType = "banner") {
            ErrorBanner(
                message = stringResource(R.string.pay_statements_error, error),
                onRetry = onLoad,
                onDismiss = onDismissStatementsError,
            )
        }
    }
    val loadingWithoutContent = state.docsLoading &&
        state.bankDocuments.isEmpty() &&
        state.statements.isEmpty()
    if (loadingWithoutContent) {
        item(key = "payments-docs-loading", contentType = "skeleton") {
            LoadingPlaceholderList(count = 2)
        }
        return
    }
    if (!state.docsLoaded) return

    if (state.bankDocuments.isNotEmpty()) {
        item(key = "payments-docs-bank-caption", contentType = "caption") {
            PaymentsGroupCaption(text = stringResource(R.string.pay_documents_bank_caption))
        }
        itemsIndexed(
            items = state.bankDocuments,
            key = { index, document -> "payments-bank-doc-$index-${document.id}" },
            contentType = { _, _ -> "bank-doc-row" },
        ) { _, document ->
            val downloadKey = remember(document.id) { bankDocumentCacheKey(document) }
            BankDocumentRow(
                document = document,
                downloading = downloadKey.isNotEmpty() && state.downloadingKey == downloadKey,
                downloadable = downloadKey.isNotEmpty(),
                onDownload = { onDownloadDocument(document) },
            )
        }
    }
    if (state.statements.isNotEmpty()) {
        item(key = "payments-docs-statements-caption", contentType = "caption") {
            PaymentsGroupCaption(text = stringResource(R.string.pay_documents_statements_caption))
        }
        itemsIndexed(
            items = state.statements,
            key = { index, statement -> "payments-statement-$index-${statement.id}" },
            contentType = { _, _ -> "statement-row" },
        ) { _, statement ->
            val downloadKey = remember(statement.accountId, statement.id) {
                statementCacheKey(statement)
            }
            StatementRow(
                statement = statement,
                downloading = downloadKey.isNotEmpty() && state.downloadingKey == downloadKey,
                downloadable = downloadKey.isNotEmpty(),
                onDownload = { onDownloadStatement(statement) },
            )
        }
    }
    if (
        !state.docsLoading &&
        state.bankDocuments.isEmpty() &&
        state.statements.isEmpty() &&
        state.docsError == null &&
        state.statementsError == null
    ) {
        item(key = "payments-docs-empty", contentType = "empty") {
            EmptyState(title = stringResource(R.string.pay_documents_empty))
        }
    }
}

@Composable
private fun BankDocumentRow(
    document: BankDocument,
    downloading: Boolean,
    downloadable: Boolean,
    onDownload: () -> Unit,
) {
    val fallbackTitle = stringResource(R.string.pay_document_fallback)
    val title = remember(document.title) {
        document.title.trim().ifBlank { fallbackTitle }
    }
    val subtitle = remember(document.subtitleTop, document.subtitleBottom) {
        listOf(document.subtitleTop, document.subtitleBottom)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
    }
    val status = remember(document.status) { bankDocumentStatusLabel(document.status) }
    val date = remember(document.creationDateMs) { bankDocumentDateLabel(document.creationDateMs) }
    val meta = listOf(subtitle, status, date)
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

    DebankCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = Dimens.nestedRowPadding,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(Dimens.space2xs))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(Dimens.spaceXs))
            DownloadTrailing(
                downloading = downloading,
                enabled = downloadable && !downloading,
                onDownload = onDownload,
            )
        }
    }
}

@Composable
private fun StatementRow(
    statement: AccountStatement,
    downloading: Boolean,
    downloadable: Boolean,
    onDownload: () -> Unit,
) {
    val fallbackTitle = stringResource(R.string.pay_statement_fallback)
    val title = statement.title.trim().ifBlank { fallbackTitle }
    val period = remember(
        statement.periodStartMs,
        statement.periodEndMs,
        statement.periodStartText,
        statement.periodEndText,
    ) {
        statementPeriodLabel(statement)
    }
    val status = remember(statement.status) { statementStatusLabel(statement.status) }
    val operationsCount = statement.operationsCount?.let { count ->
        stringResource(R.string.pay_operations_count, count)
    }
    val meta = listOfNotNull(
        period.takeIf { it.isNotEmpty() },
        status.takeIf { it.isNotEmpty() },
        operationsCount,
    ).joinToString(" · ")

    DebankCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = Dimens.nestedRowPadding,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(Dimens.space2xs))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(Dimens.spaceXs))
            DownloadTrailing(
                downloading = downloading,
                enabled = downloadable && !downloading,
                onDownload = onDownload,
            )
        }
    }
}

@Composable
private fun DownloadTrailing(
    downloading: Boolean,
    enabled: Boolean,
    onDownload: () -> Unit,
) {
    if (downloading) {
        val description = stringResource(R.string.pay_downloading)
        Box(
            modifier = Modifier
                .size(Dimens.touchTarget)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(Dimens.iconSizeSmall),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
            )
        }
    } else {
        IconButton(
            onClick = onDownload,
            enabled = enabled,
            modifier = Modifier.size(Dimens.touchTarget),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = stringResource(R.string.pay_download),
                modifier = Modifier.size(Dimens.iconSize),
            )
        }
    }
}
