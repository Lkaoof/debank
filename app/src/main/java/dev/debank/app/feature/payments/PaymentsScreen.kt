package dev.debank.app.feature.payments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.data.OperationView
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.feature.operations.operationStatusLabel
import dev.debank.app.feature.operations.signedOperationAmount
import dev.debank.app.feature.receipts.ReceiptActions
import dev.debank.app.util.MoneyFormat
import dev.debank.app.util.formatOperationTime
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentsScreen(
    viewModel: PaymentsViewModel,
    extrasViewModel: PaymentsExtrasViewModel,
    onNewTransfer: () -> Unit,
    onNewQr: () -> Unit,
    onResumeAttempt: (PaymentAttempt) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val extras by extrasViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val active = state.attempts.filter {
        it.status == PaymentAttemptStatus.EXECUTING ||
            it.status == PaymentAttemptStatus.AWAITING_CONFIRMATION ||
            it.status == PaymentAttemptStatus.UNKNOWN
    }
    val completed = state.attempts.filter { it.status == PaymentAttemptStatus.COMPLETED }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }
    LaunchedEffect(extras.message) {
        val message = extras.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        extrasViewModel.consumeMessage()
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.dismissReceipt() }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = { TopAppBar(title = { Text("Платежи") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onNewTransfer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Text("Перевод по телефону")
                    }
                    OutlinedButton(
                        onClick = onNewQr,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Text("Оплата по QR")
                    }
                }
            }

            if (active.isNotEmpty()) {
                item(key = "active-header") {
                    Text(
                        text = "Активные платежи",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(
                    items = active,
                    key = { "active-${it.key}" },
                ) { attempt ->
                    ActiveAttemptCard(
                        attempt = attempt,
                        onResume = { onResumeAttempt(attempt) },
                    )
                }
            }

            item(key = "transfers-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Переводы",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = extrasViewModel::refreshTransfers,
                        enabled = !extras.transfersRefreshing,
                    ) {
                        Text(if (extras.transfersRefreshing) "Обновляем…" else "Обновить")
                    }
                }
            }
            extras.transfersError?.let { error ->
                item(key = "transfers-error") {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (extras.transfers.isEmpty()) {
                item(key = "transfers-empty") {
                    Text(
                        text = "Переводов в истории загрузки пока нет.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = extras.transfers,
                    key = { "transfer-${it.id}" },
                ) { operation ->
                    TransferOperationCard(
                        operation = operation,
                        onClick = { extrasViewModel.selectTransfer(operation) },
                    )
                }
            }

            item(key = "receipts-header") {
                Text(
                    text = "Чеки",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (completed.isEmpty()) {
                item(key = "receipts-empty") {
                    Text(
                        text = "Чеков пока нет. Он появится после первого успешного перевода.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = completed,
                    key = { "receipt-${it.key}" },
                ) { attempt ->
                    ReceiptAttemptCard(
                        attempt = attempt,
                        onOpenReceipt = { viewModel.requestReceipt(attempt.paymentId) },
                    )
                }
            }

            item(key = "documents-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Справки и выписки",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = extrasViewModel::loadDocuments,
                        enabled = !extras.docsLoading,
                    ) {
                        Text(
                            when {
                                extras.docsLoading -> "Загружаем…"
                                extras.docsLoaded -> "Обновить"
                                else -> "Загрузить"
                            },
                        )
                    }
                }
            }
            if (!extras.docsLoaded) {
                item(key = "documents-hint") {
                    Text(
                        text = "Справки банка и выписки по счетам. Загружаются по запросу.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            extras.docsError?.let { error ->
                item(key = "documents-error") {
                    Text(
                        text = "Справки: $error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            extras.statementsError?.let { error ->
                item(key = "statements-error") {
                    Text(
                        text = "Выписки: $error",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (extras.docsLoaded && !extras.docsLoading) {
                if (extras.bankDocuments.isNotEmpty()) {
                    item(key = "bank-docs-caption") {
                        Text(
                            text = "Справки банка",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    itemsIndexed(
                        items = extras.bankDocuments,
                        key = { index, item -> "bank-doc-$index-${item.id}" },
                    ) { _, document ->
                        BankDocumentCard(
                            document = document,
                            onDownload = { extrasViewModel.downloadBankDocument(document) },
                        )
                    }
                }
                if (extras.statements.isNotEmpty()) {
                    item(key = "statements-caption") {
                        Text(
                            text = "Выписки",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    itemsIndexed(
                        items = extras.statements,
                        key = { index, item -> "statement-$index-${item.id}" },
                    ) { _, statement ->
                        StatementCard(
                            statement = statement,
                            onDownload = { extrasViewModel.downloadStatement(statement) },
                        )
                    }
                }
                if (
                    extras.bankDocuments.isEmpty() &&
                    extras.statements.isEmpty() &&
                    extras.docsError == null &&
                    extras.statementsError == null
                ) {
                    item(key = "documents-empty") {
                        Text(
                            text = "Справок и выписок не найдено.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val failed = state.attempts.filter { it.status == PaymentAttemptStatus.FAILED }
            if (failed.isNotEmpty()) {
                item(key = "failed-header") {
                    Text(
                        text = "Неуспешные попытки",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(
                    items = failed,
                    key = { "failed-${it.key}" },
                ) { attempt ->
                    FailedAttemptCard(attempt = attempt)
                }
            }
        }
    }

    state.receipt?.let { receipt ->
        var saving by remember(receipt.paymentId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = viewModel::dismissReceipt,
            title = { Text("Чек") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        receipt.loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Загружаем PDF…")
                            }
                        }

                        receipt.error != null -> {
                            Text(
                                text = receipt.error,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        receipt.file != null -> {
                            Text("PDF получен и сохранён в кэше приложения.")
                        }
                    }
                }
            },
            confirmButton = {
                val file = receipt.file
                if (file != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(
                            onClick = {
                                ReceiptActions.open(context, file).onFailure { error ->
                                    viewModel.setMessage(error.message ?: "Не удалось открыть PDF")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Открыть")
                        }
                        OutlinedButton(
                            onClick = {
                                ReceiptActions.share(context, file).onFailure { error ->
                                    viewModel.setMessage(error.message ?: "Не удалось поделиться PDF")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Поделиться")
                        }
                        OutlinedButton(
                            onClick = {
                                if (saving) return@OutlinedButton
                                saving = true
                                scope.launch {
                                    val result = ReceiptActions.saveToDownloads(context, file)
                                    saving = false
                                    result.fold(
                                        onSuccess = { name ->
                                            viewModel.setMessage("Сохранено в Загрузки: $name")
                                        },
                                        onFailure = {
                                            viewModel.setMessage(
                                                it.message ?: "Не удалось сохранить PDF",
                                            )
                                        },
                                    )
                                }
                            },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (saving) "Сохраняем…" else "Сохранить в Загрузки")
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissReceipt) {
                    Text("Закрыть")
                }
            },
        )
    }

    extras.selectedTransfer?.let { operation ->
        AlertDialog(
            onDismissRequest = extrasViewModel::closeTransfer,
            title = { Text("Перевод") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = operation.description.ifBlank { "Перевод" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = signedOperationAmount(operation),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    DetailLine("Статус", operationStatusLabel(operation.status))
                    DetailLine(
                        "Время",
                        formatOperationTime(operation.operationTimeMs ?: operation.debitingTimeMs),
                    )
                    val category = operation.categoryName.trim()
                    if (category.isNotEmpty()) DetailLine("Категория", category)
                    if (operation.merchant.trim().isNotEmpty()) {
                        DetailLine("Получатель", operation.merchant.trim())
                    }
                    if (operation.cardMasked.trim().isNotEmpty()) {
                        DetailLine("Карта", operation.cardMasked.trim())
                    }
                    Text(
                        text = "Чек запрашивается у банка по платёжной операции. Если банк не хранит чек, загрузка не удастся.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (operationPaymentId(operation).isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                extrasViewModel.closeTransfer()
                                extrasViewModel.downloadOperationReceipt(operation)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Открыть чек")
                        }
                    }
                    TextButton(onClick = extrasViewModel::closeTransfer) {
                        Text("Закрыть")
                    }
                }
            },
        )
    }

    extras.pdf?.let { pdf ->
        var saving by remember(pdf.title, pdf.file) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = extrasViewModel::dismissPdf,
            title = { Text(pdf.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        pdf.loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Загружаем PDF…")
                            }
                        }

                        pdf.error != null -> {
                            Text(
                                text = pdf.error,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        pdf.file != null -> {
                            Text("PDF получен и сохранён в кэше приложения.")
                        }
                    }
                }
            },
            confirmButton = {
                val file = pdf.file
                if (file != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(
                            onClick = {
                                ReceiptActions.open(context, file).onFailure { error ->
                                    extrasViewModel.setMessage(error.message ?: "Не удалось открыть PDF")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Открыть")
                        }
                        OutlinedButton(
                            onClick = {
                                ReceiptActions.share(context, file).onFailure { error ->
                                    extrasViewModel.setMessage(error.message ?: "Не удалось поделиться PDF")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Поделиться")
                        }
                        OutlinedButton(
                            onClick = {
                                if (saving) return@OutlinedButton
                                saving = true
                                scope.launch {
                                    val result = ReceiptActions.saveToDownloads(context, file)
                                    saving = false
                                    result.fold(
                                        onSuccess = { name ->
                                            extrasViewModel.setMessage("Сохранено в Загрузки: $name")
                                        },
                                        onFailure = {
                                            extrasViewModel.setMessage(
                                                it.message ?: "Не удалось сохранить PDF",
                                            )
                                        },
                                    )
                                }
                            },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (saving) "Сохраняем…" else "Сохранить в Загрузки")
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = extrasViewModel::dismissPdf) {
                    Text("Закрыть")
                }
            },
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun TransferOperationCard(
    operation: OperationView,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = operation.description.ifBlank { "Перевод" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatOperationTime(operation.operationTimeMs ?: operation.debitingTimeMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = signedOperationAmount(operation),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun BankDocumentCard(
    document: BankDocument,
    onDownload: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = document.title.ifBlank { "Документ" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            val subtitle = listOf(document.subtitleTop, document.subtitleBottom)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val status = bankDocumentStatusLabel(document.status)
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val date = bankDocumentDateLabel(document.creationDateMs)
            if (date.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (document.id.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Скачать PDF")
                }
            }
        }
    }
}

@Composable
private fun StatementCard(
    statement: AccountStatement,
    onDownload: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = statement.title.ifBlank { "Выписка по счёту" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            val period = statementPeriodLabel(statement)
            if (period.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = period,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val status = statementStatusLabel(statement.status)
            if (status.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            statement.operationsCount?.let { count ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Операций: $count",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (statement.id.isNotBlank() && statement.accountId.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Скачать PDF")
                }
            }
        }
    }
}

@Composable
private fun ActiveAttemptCard(
    attempt: PaymentAttempt,
    onResume: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attempt.recipientLabel.ifBlank { "Получатель" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = moneyText(attempt.totalMinor, attempt.currency),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (attempt.status == PaymentAttemptStatus.FAILED) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ) {
                    Text(
                        text = transferStatusLabel(attempt.status),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Обновлено: ${formatOperationTime(attempt.updatedAtMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (attempt.lastError.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = attempt.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            val canResume = when (attempt.status) {
                PaymentAttemptStatus.AWAITING_CONFIRMATION,
                PaymentAttemptStatus.UNKNOWN,
                PaymentAttemptStatus.EXECUTING -> true

                else -> false
            }
            if (canResume) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onResume,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (attempt.status == PaymentAttemptStatus.AWAITING_CONFIRMATION) {
                            "Продолжить подтверждение"
                        } else {
                            "Проверить статус"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptAttemptCard(
    attempt: PaymentAttempt,
    onOpenReceipt: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = attempt.recipientLabel.ifBlank { "Перевод" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = moneyText(attempt.totalMinor, attempt.currency),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatOperationTime(attempt.updatedAtMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            OutlinedButton(
                onClick = onOpenReceipt,
                enabled = attempt.paymentId.isNotBlank(),
            ) {
                Text("Чек")
            }
        }
    }
}

@Composable
private fun FailedAttemptCard(attempt: PaymentAttempt) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = attempt.recipientLabel.ifBlank { "Перевод" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${moneyText(attempt.totalMinor, attempt.currency)} · ${formatOperationTime(attempt.updatedAtMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (attempt.lastError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = attempt.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

private fun moneyText(minor: Long, currency: String): String =
    MoneyFormat.formatMinor(minor, currency.ifBlank { "RUB" })

private fun transferStatusLabel(status: PaymentAttemptStatus): String = when (status) {
    PaymentAttemptStatus.EXECUTING -> "Исполняется"
    PaymentAttemptStatus.AWAITING_CONFIRMATION -> "Ждёт код"
    PaymentAttemptStatus.COMPLETED -> "Выполнен"
    PaymentAttemptStatus.FAILED -> "Отклонён"
    PaymentAttemptStatus.UNKNOWN -> "Статус неизвестен"
}
