package dev.debank.app.feature.payments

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.PaymentJournal
import dev.debank.core.model.Recipient

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferScreen(
    viewModel: TransferViewModel,
    onBack: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.resolving || state.quoting || state.submitting

    val handleBack: () -> Unit = {
        if (!busy) {
            when (state.step) {
                TransferStep.PHONE,
                TransferStep.CODE,
                TransferStep.RESULT -> onBack()

                TransferStep.RECIPIENT,
                TransferStep.AMOUNT,
                TransferStep.CONFIRM -> viewModel.back()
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
                title = { Text("Перевод по телефону") },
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
                TransferStep.PHONE -> PhoneStep(
                    state = state,
                    onPhoneChange = viewModel::onPhoneChange,
                    onSubmit = viewModel::submitPhone,
                )

                TransferStep.RECIPIENT -> RecipientStep(
                    state = state,
                    onSelect = viewModel::selectRecipient,
                    onContinue = viewModel::confirmRecipient,
                    onChangePhone = viewModel::back,
                )

                TransferStep.AMOUNT -> AmountStep(
                    state = state,
                    onAmountChange = viewModel::onAmountChange,
                    onMessageChange = viewModel::onMessageChange,
                    onSelectAccount = viewModel::selectSourceAccount,
                    onCalculate = viewModel::requestQuote,
                )

                TransferStep.CONFIRM -> ConfirmStep(
                    state = state,
                    onCancel = viewModel::back,
                    onConfirm = { viewModel.confirmPayment() },
                )

                TransferStep.CODE -> CodeStep(
                    state = state,
                    onCodeChange = viewModel::onCodeChange,
                    onSubmit = viewModel::submitCode,
                    onVerify = viewModel::verifyStatus,
                )

                TransferStep.RESULT -> ResultStep(
                    state = state,
                    onOpenReceipt = onOpenReceipt,
                    onVerify = viewModel::verifyStatus,
                    onNewTransfer = viewModel::reset,
                )
            }
        }
    }
}

@Composable
private fun PhoneStep(
    state: TransferUiState,
    onPhoneChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Text(
        text = "Введите номер телефона получателя. Мы найдём его счёт в Т-Банке или в СБП.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = state.phoneInput,
        onValueChange = onPhoneChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.resolving,
        label = { Text("Телефон получателя") },
        placeholder = { Text("+7 900 000-00-00") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                if (!state.resolving && state.phoneInput.isNotBlank()) onSubmit()
            },
        ),
    )
    PrimaryButton(
        text = "Далее",
        loading = state.resolving,
        enabled = !state.resolving && state.phoneInput.isNotBlank(),
        onClick = onSubmit,
    )
    Text(
        text = "Переводы доступны только по российским номерам (+7 или 8).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RecipientStep(
    state: TransferUiState,
    onSelect: (Recipient) -> Unit,
    onContinue: () -> Unit,
    onChangePhone: () -> Unit,
) {
    val enabled = !state.resolving && !state.quoting && !state.submitting
    Text(
        text = "Найдено несколько получателей. Выберите банк, в который нужно перевести.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (recipient in state.recipients) {
            val selected = state.selectedRecipient == recipient
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onSelect(recipient) },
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
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { onSelect(recipient) },
                        enabled = enabled,
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = recipient.maskedName.ifBlank { "Получатель" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = recipientBankName(recipient.bankName, recipient.isTbank),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            Badge(text = recipientProviderLabel(recipient.isTbank))
                        }
                        if (recipient.isDefaultBank) {
                            Spacer(Modifier.height(4.dp))
                            Badge(text = "По умолчанию")
                        }
                    }
                }
            }
        }
    }
    PrimaryButton(
        text = "Продолжить",
        loading = false,
        enabled = enabled && state.selectedRecipient != null,
        onClick = onContinue,
    )
    TextButton(
        onClick = onChangePhone,
        enabled = !state.submitting,
    ) {
        Text("Изменить номер")
    }
}

@Composable
private fun AmountStep(
    state: TransferUiState,
    onAmountChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onCalculate: () -> Unit,
) {
    val busy = state.resolving || state.quoting || state.submitting
    val summary = state.summary
    if (summary != null) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Получатель",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = summary.recipientLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (summary.recipientPhone.isNotBlank()) {
                    Text(
                        text = summary.recipientPhone,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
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
    Text(
        text = "Счёт списания",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    if (state.sourceAccounts.isEmpty()) {
        Text(
            text = "Нет доступных рублёвых счетов для перевода.",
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
    OutlinedTextField(
        value = state.message,
        onValueChange = onMessageChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        label = { Text("Сообщение получателю (необязательно)") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    )
    PrimaryButton(
        text = "Рассчитать комиссию",
        loading = state.quoting,
        enabled = !busy &&
            state.amountInput.isNotBlank() &&
            state.sourceAccountId.isNotBlank() &&
            state.sourceAccounts.isNotEmpty() &&
            state.selectedRecipient != null,
        onClick = onCalculate,
    )
}

@Composable
private fun ConfirmStep(
    state: TransferUiState,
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
        text = "Проверьте детали перевода",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    SummaryCard(
        summary = summary,
        note = "Перевод выполняется после подтверждения. Повторная отправка не выполняется автоматически.",
    )
    PrimaryButton(
        text = "Подтвердить перевод",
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
private fun CodeStep(
    state: TransferUiState,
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
        text = "Подтверждение перевода",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    if (summary != null) {
        SummaryCard(summary = summary)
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
private fun ResultStep(
    state: TransferUiState,
    onOpenReceipt: (String) -> Unit,
    onVerify: () -> Unit,
    onNewTransfer: () -> Unit,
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
            text = "Новый перевод",
            loading = false,
            enabled = !state.submitting,
            onClick = onNewTransfer,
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
            if (status == PaymentAttemptStatus.UNKNOWN || status == PaymentAttemptStatus.EXECUTING) {
                Text(
                    text = "Не создавайте новый платёж — сначала проверьте статус.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (status == PaymentAttemptStatus.AWAITING_CONFIRMATION && state.attemptsRemaining <= 0) {
                Text(
                    text = "Попытки ввода кода исчерпаны. Проверьте статус перевода.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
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
        SummaryCard(summary = summary)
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
    if (status == PaymentAttemptStatus.UNKNOWN ||
        status == PaymentAttemptStatus.EXECUTING ||
        status == PaymentAttemptStatus.AWAITING_CONFIRMATION
    ) {
        PrimaryButton(
            text = "Проверить статус",
            loading = state.submitting,
            enabled = !state.submitting,
            onClick = onVerify,
        )
    }
    if (status == PaymentAttemptStatus.COMPLETED || status == PaymentAttemptStatus.FAILED) {
        OutlinedButton(
            onClick = onNewTransfer,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            enabled = !state.submitting,
        ) {
            Text("Новый перевод")
        }
    }
}

@Composable
private fun SummaryCard(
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
            SummaryRow("Телефон", summary.recipientPhone.ifBlank { "—" })
            if (summary.provider.isNotBlank()) {
                SummaryRow("Банк / способ", summary.provider)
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
private fun Badge(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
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
