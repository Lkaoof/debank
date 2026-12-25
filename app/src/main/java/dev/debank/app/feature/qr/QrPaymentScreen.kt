package dev.debank.app.feature.qr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.app.feature.payments.TransferSummary
import dev.debank.app.feature.payments.attemptStatusDescription
import dev.debank.app.feature.payments.attemptStatusLabel
import dev.debank.app.feature.payments.formatMinor
import dev.debank.app.qr.QrScannerPanel
import dev.debank.core.model.Provider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrPaymentScreen(
    viewModel: QrPaymentViewModel,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.busy

    val handleBack: () -> Unit = {
        if (!busy) {
            when (state.step) {
                QrPaymentStep.SCAN,
                QrPaymentStep.CODE,
                QrPaymentStep.RESULT -> onBack()

                QrPaymentStep.RESOLVING -> Unit
                QrPaymentStep.CHOOSE_PROVIDER,
                QrPaymentStep.FORM,
                QrPaymentStep.CONFIRM -> viewModel.back()
            }
        }
    }

    BackHandler {
        if (state.submitting) return@BackHandler
        handleBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Оплата по QR") },
                navigationIcon = {
                    TextButton(
                        onClick = handleBack,
                        enabled = !busy,
                    ) {
                        Text("←")
                    }
                },
                actions = {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.error?.let { error ->
                ErrorBanner(message = error)
            }
            when (state.step) {
                QrPaymentStep.SCAN -> ScanStep(
                    state = state,
                    onQrText = viewModel::onQrText,
                    onRetry = viewModel::consumeError,
                )

                QrPaymentStep.RESOLVING -> ResolvingStep()

                QrPaymentStep.CHOOSE_PROVIDER -> ProviderChoiceStep(
                    state = state,
                    onSelect = viewModel::selectProvider,
                )

                QrPaymentStep.FORM -> QrFormStep(
                    state = state,
                    onAmountChange = viewModel::onAmountChange,
                    onFieldChange = viewModel::onFieldChange,
                    onSelectNds = viewModel::selectNds,
                    onSelectAccount = viewModel::selectSourceAccount,
                    onCalculate = viewModel::requestQuote,
                )

                QrPaymentStep.CONFIRM -> QrConfirmStep(
                    state = state,
                    onCancel = viewModel::back,
                    onConfirm = { viewModel.confirmPayment() },
                )

                QrPaymentStep.CODE -> QrCodeStep(
                    state = state,
                    onCodeChange = viewModel::onCodeChange,
                    onSubmit = viewModel::submitCode,
                    onVerify = viewModel::verifyStatus,
                )

                QrPaymentStep.RESULT -> QrResultStep(
                    state = state,
                    onOpenReceipt = onOpenReceipt,
                    onVerify = viewModel::verifyStatus,
                    onNewScan = viewModel::reset,
                )
            }
        }
    }
}

@Composable
private fun ScanStep(
    state: QrPaymentUiState,
    onQrText: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val scannerActive = state.step == QrPaymentStep.SCAN && state.error == null
    QrScannerPanel(
        active = scannerActive,
        onDecoded = onQrText,
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.error != null) {
        PrimaryButton(
            text = "Сканировать снова",
            loading = false,
            enabled = true,
            onClick = onRetry,
        )
    }
    Text(
        text = "Наведите камеру на QR-код квитанции или вставьте текст QR-кода вручную.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Поддерживаются платёжные QR ГОСТ Р 56042-2014 (ST0001…) и QR, которые распознаёт банк. Неизвестные QR-коды не отправляются в банк.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ResolvingStep() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = "Проверяем QR…",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun ProviderChoiceStep(
    state: QrPaymentUiState,
    onSelect: (Provider) -> Unit,
) {
    val enabled = !state.busy
    Text(
        text = "Найдено несколько получателей. Выберите, кому выполнить платёж.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (provider in state.providers) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onSelect(provider) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = provider.name.ifBlank { provider.id.ifBlank { "Получатель" } },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (provider.name.isNotBlank() && provider.id.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = provider.id,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrFormStep(
    state: QrPaymentUiState,
    onAmountChange: (String) -> Unit,
    onFieldChange: (String, String) -> Unit,
    onSelectNds: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onCalculate: () -> Unit,
) {
    val provider = state.selectedProvider
    val legal = isLegalProvider(provider)
    val busy = state.busy
    if (provider != null) {
        Text(
            text = if (legal) {
                "Перевод юридическому лицу по QR. Проверьте реквизиты и укажите назначение платежа."
            } else {
                "Оплата услуги по QR: ${provider.name.ifBlank { provider.id }}"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    OutlinedTextField(
        value = state.amountInput,
        onValueChange = onAmountChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        label = { Text("Сумма, ₽") },
        placeholder = { Text("Например, 1000 или 1000,50") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
    )
    for (field in state.fields) {
        val label = field.label + if (field.required) " *" else ""
        OutlinedTextField(
            value = field.value,
            onValueChange = { onFieldChange(field.id, it) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            label = { Text(label) },
            supportingText = if (field.hint.isNotBlank()) {
                { Text(field.hint) }
            } else {
                null
            },
            singleLine = field.numeric || field.id != "comment",
            keyboardOptions = KeyboardOptions(
                keyboardType = if (field.numeric) {
                    KeyboardType.Number
                } else {
                    KeyboardType.Text
                },
                imeAction = if (field.numeric) ImeAction.Next else ImeAction.Default,
            ),
        )
    }
    if (legal) {
        Text(
            text = "НДС",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        NdsOptionRow(
            title = "НДС не облагается",
            selected = state.nds == UNSET_NDS,
            enabled = !busy,
            onClick = { onSelectNds(UNSET_NDS) },
        )
        NdsOptionRow(
            title = "НДС включён",
            selected = state.nds == INCLUDED_NDS,
            enabled = !busy,
            onClick = { onSelectNds(INCLUDED_NDS) },
        )
    }
    Text(
        text = "Счёт списания",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    if (state.sourceAccounts.isEmpty()) {
        Text(
            text = "Нет доступных рублёвых счетов для оплаты.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in state.sourceAccounts) {
                val selected = option.id == state.sourceAccountId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !busy) { onSelectAccount(option.id) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    tonalElevation = if (selected) 0.dp else 1.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { onSelectAccount(option.id) },
                            enabled = !busy,
                        )
                        Spacer(Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.name.ifBlank { "Счёт" },
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            val details = buildString {
                                append("Баланс: ")
                                append(formatMinor(option.balanceMinor))
                                if (option.isCredit) append(" · Кредитный счёт")
                            }
                            Text(
                                text = details,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (option.balanceMinor < 0L) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    PrimaryButton(
        text = "Рассчитать комиссию",
        loading = state.quoting,
        enabled = !busy &&
            state.amountInput.isNotBlank() &&
            state.sourceAccountId.isNotBlank() &&
            state.sourceAccounts.isNotEmpty() &&
            provider != null,
        onClick = onCalculate,
    )
}

@Composable
private fun NdsOptionRow(
    title: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        tonalElevation = if (selected) 0.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick,
                enabled = enabled,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun QrConfirmStep(
    state: QrPaymentUiState,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val summary = state.summary
    if (state.quote == null || summary == null) {
        Text(
            text = "Расчёт комиссии недоступен. Вернитесь назад и попробуйте снова.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(
            onClick = onCancel,
            enabled = !state.submitting,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("Назад")
        }
        return
    }
    Text(
        text = "Проверьте детали оплаты",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    QrSummaryCard(
        summary = summary,
        note = "Оплата выполняется после подтверждения. Повторная отправка не выполняется автоматически.",
    )
    PrimaryButton(
        text = "Подтвердить оплату",
        loading = state.submitting,
        enabled = !state.submitting,
        onClick = onConfirm,
    )
    OutlinedButton(
        onClick = onCancel,
        enabled = !state.submitting,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Text("Отменить")
    }
}

@Composable
private fun QrCodeStep(
    state: QrPaymentUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVerify: () -> Unit,
) {
    val attempt = state.currentAttempt
    val summary = state.summary
    val exhausted = state.codeAttemptsExhausted
    val codeLength = attempt?.pendingCodeLength?.takeIf { it > 0 } ?: 0
    val hint = if (codeLength > 0) {
        "Введите код из СМС или push-уведомления ($codeLength цифр)."
    } else {
        "Введите код из СМС или push-уведомления."
    }
    Text(
        text = "Подтверждение оплаты",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    if (summary != null) {
        QrSummaryCard(summary = summary)
    }
    Text(
        text = hint,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = "Осталось попыток: ${state.attemptsRemaining} из ${PaymentJournal.MAX_CONFIRM_ATTEMPTS}",
        style = MaterialTheme.typography.bodySmall,
        color = if (exhausted) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
    OutlinedTextField(
        value = state.codeInput,
        onValueChange = onCodeChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.submitting && !exhausted,
        label = { Text("Код подтверждения") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                if (!state.submitting && !exhausted && state.codeInput.isNotBlank()) onSubmit()
            },
        ),
    )
    state.codeError?.let { message ->
        ErrorBanner(message = message)
    }
    PrimaryButton(
        text = "Подтвердить код",
        loading = state.submitting && !exhausted,
        enabled = !state.submitting && !exhausted && state.codeInput.isNotBlank(),
        onClick = onSubmit,
    )
    if (exhausted) {
        PrimaryButton(
            text = "Проверить статус",
            loading = state.submitting,
            enabled = !state.submitting,
            onClick = onVerify,
        )
    }
}

@Composable
private fun QrResultStep(
    state: QrPaymentUiState,
    onOpenReceipt: (String) -> Unit,
    onVerify: () -> Unit,
    onNewScan: () -> Unit,
) {
    val attempt = state.currentAttempt
    val summary = state.summary
    if (attempt == null) {
        Text(
            text = "Нет данных об операции.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton(
            text = "Сканировать QR",
            loading = false,
            enabled = !state.submitting,
            onClick = onNewScan,
        )
        return
    }
    val status = attempt.status
    val statusColor = when (status) {
        PaymentAttemptStatus.COMPLETED -> MaterialTheme.colorScheme.primary
        PaymentAttemptStatus.AWAITING_CONFIRMATION -> MaterialTheme.colorScheme.primary
        PaymentAttemptStatus.FAILED -> MaterialTheme.colorScheme.error
        PaymentAttemptStatus.UNKNOWN -> MaterialTheme.colorScheme.error
        PaymentAttemptStatus.EXECUTING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val pending = status == PaymentAttemptStatus.UNKNOWN ||
        status == PaymentAttemptStatus.EXECUTING ||
        status == PaymentAttemptStatus.AWAITING_CONFIRMATION
    val paymentId = attempt.paymentId.orEmpty().trim()
    val lastError = attempt.lastError.orEmpty().trim()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = attemptStatusLabel(status),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = statusColor,
            )
            Text(
                text = attemptStatusDescription(status),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (pending) {
                Text(
                    text = "Не создавайте новый платёж — сначала проверьте статус.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (paymentId.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Номер платежа",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = paymentId,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (lastError.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Ошибка",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = lastError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
    if (summary != null) {
        QrSummaryCard(summary = summary)
    }
    if (status == PaymentAttemptStatus.COMPLETED && paymentId.isNotEmpty()) {
        Button(
            onClick = { onOpenReceipt(paymentId) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            enabled = !state.submitting,
        ) {
            Text("Чек")
        }
    }
    if (pending) {
        PrimaryButton(
            text = "Проверить статус",
            loading = state.submitting,
            enabled = !state.submitting,
            onClick = onVerify,
        )
    }
    if (status == PaymentAttemptStatus.COMPLETED || status == PaymentAttemptStatus.FAILED) {
        OutlinedButton(
            onClick = onNewScan,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            enabled = !state.submitting,
        ) {
            Text("Сканировать ещё раз")
        }
    }
}

@Composable
private fun QrSummaryCard(
    summary: TransferSummary,
    note: String? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SummaryRow("Получатель", summary.recipientLabel.ifBlank { "—" })
            if (summary.recipientPhone.isNotBlank()) {
                SummaryRow("Телефон", summary.recipientPhone)
            }
            if (summary.provider.isNotBlank()) {
                SummaryRow("Способ оплаты", summary.provider)
            }
            SummaryRow("Счёт списания", summary.sourceAccountName.ifBlank { "—" })
            HorizontalDivider()
            SummaryRow("Сумма", formatMinor(summary.amountMinor, summary.currency))
            SummaryRow("Комиссия", formatMinor(summary.commissionMinor, summary.currency))
            SummaryRow(
                label = "Итого",
                value = formatMinor(summary.totalMinor, summary.currency),
                emphasized = true,
            )
            if (note != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    emphasized: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = if (emphasized) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PrimaryButton(
    text: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        enabled = enabled,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.size(8.dp))
            }
            Text(text)
        }
    }
}
