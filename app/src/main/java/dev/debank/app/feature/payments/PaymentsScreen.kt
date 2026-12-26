package dev.debank.app.feature.payments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.debank.app.R
import dev.debank.app.data.payments.PaymentAttempt
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.ui.components.DebankTopBar
import dev.debank.app.ui.theme.Dimens
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

private sealed interface PaymentsSnackbarMessage {
    val text: String

    data class Own(override val text: String) : PaymentsSnackbarMessage
    data class Extras(override val text: String) : PaymentsSnackbarMessage
}

@Composable
fun PaymentsScreen(
    viewModel: PaymentsViewModel,
    extrasViewModel: PaymentsExtrasViewModel,
    onNewTransfer: () -> Unit,
    onNewQr: () -> Unit,
    onResumeAttempt: (PaymentAttempt) -> Unit,
    onOpenReceipt: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val extras by extrasViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var failedCollapsed by rememberSaveable { mutableStateOf(false) }

    val active = remember(state.attempts) {
        state.attempts.filter { isActiveAttemptStatus(it.status) }
    }
    val completed = remember(state.attempts) {
        state.attempts.filter { it.status == PaymentAttemptStatus.COMPLETED }
    }
    val failed = remember(state.attempts) {
        state.attempts.filter { it.status == PaymentAttemptStatus.FAILED }
    }

    val selectedTransfer = extras.selectedTransfer
    BackHandler(enabled = selectedTransfer != null) {
        extrasViewModel.closeTransfer()
    }
    BackHandler(enabled = selectedTransfer == null && onBack != null) {
        onBack?.invoke()
    }

    // Single snackbar consumer: own and extras messages are merged and shown
    // sequentially from one place.
    LaunchedEffect(Unit) {
        merge<PaymentsSnackbarMessage>(
            viewModel.state
                .map { current ->
                    current.message?.let { PaymentsSnackbarMessage.Own(it) }
                }
                .distinctUntilChanged()
                .filterNotNull(),
            extrasViewModel.state
                .map { current ->
                    current.message?.let { PaymentsSnackbarMessage.Extras(it) }
                }
                .distinctUntilChanged()
                .filterNotNull(),
        ).collect { message ->
            when (message) {
                is PaymentsSnackbarMessage.Own -> viewModel.consumeMessageIf(message.text)
                is PaymentsSnackbarMessage.Extras ->
                    extrasViewModel.consumeMessageIf(message.text)
            }
            snackbarHostState.showSnackbar(message.text)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            val detail = selectedTransfer
            if (detail != null) {
                DebankTopBar(
                    title = stringResource(R.string.pay_detail_title),
                    onBack = { extrasViewModel.closeTransfer() },
                )
            } else {
                DebankTopBar(
                    title = stringResource(R.string.pay_title),
                    onBack = onBack,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val detail = selectedTransfer
        if (detail != null) {
            TransferDetailContent(
                operation = detail,
                onOpenReceipt = onOpenReceipt,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
        } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                val horizontalPadding = if (maxWidth >= Dimens.wideBreakpoint) {
                    Dimens.screenPaddingWide
                } else {
                    Dimens.screenPaddingCompact
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = Dimens.maxContentWidth)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        horizontal = horizontalPadding,
                        vertical = Dimens.spaceMd,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Dimens.listSpacing),
                ) {
                    item(key = "payments-actions", contentType = "actions") {
                        PaymentsActionsSection(
                            onNewTransfer = onNewTransfer,
                            onNewQr = onNewQr,
                        )
                    }
                    activeAttemptsSection(
                        attempts = active,
                        onResume = onResumeAttempt,
                    )
                    transfersSection(
                        state = extras,
                        onRefresh = extrasViewModel::refreshTransfers,
                        onDismissError = extrasViewModel::clearTransfersError,
                        onSelectTransfer = extrasViewModel::selectTransfer,
                    )
                    receiptsSection(
                        completed = completed,
                        loaded = state.attemptsLoaded,
                        onOpenReceipt = onOpenReceipt,
                    )
                    documentsSection(
                        state = extras,
                        onLoad = extrasViewModel::loadDocuments,
                        onDismissDocsError = extrasViewModel::clearDocsError,
                        onDismissStatementsError = extrasViewModel::clearStatementsError,
                        onDownloadDocument = extrasViewModel::downloadBankDocument,
                        onDownloadStatement = extrasViewModel::downloadStatement,
                    )
                    failedAttemptsSection(
                        attempts = failed,
                        collapsed = failedCollapsed,
                        onToggleCollapsed = { failedCollapsed = !failedCollapsed },
                    )
                }
            }
        }
    }

    extras.pdf?.let { pdf ->
        PaymentsPdfSheet(
            pdf = pdf,
            onDismiss = extrasViewModel::dismissPdf,
            onRetry = extrasViewModel::retryPdf,
            onMessage = { message -> extrasViewModel.setMessage(message) },
        )
    }
}
