package dev.debank.app.ui.root

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.debank.app.AppContainer
import dev.debank.app.R
import dev.debank.app.feature.payments.friendlyPdfName
import dev.debank.app.feature.payments.pdfCacheKey
import dev.debank.app.feature.payments.shortPdfKey
import dev.debank.app.feature.receipts.ReceiptActions
import dev.debank.app.ui.components.PdfActionsSheet
import dev.debank.app.util.ErrorMessages
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed interface RootReceiptState {
    data object Loading : RootReceiptState
    data class Ready(val file: File) : RootReceiptState
    data class Failed(val message: String) : RootReceiptState
}

/**
 * Root-level receipt actions sheet. Loads the receipt PDF by payment id and
 * exposes the shared [PdfActionsSheet] actions regardless of which tab/flow is
 * currently active. Dismissing only cancels the UI wait; the cached file stays.
 */
@Composable
internal fun RootReceiptSheet(
    paymentId: String,
    container: AppContainer,
    onSessionExpired: () -> Unit,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.root_receipt_title)
    val friendlyName = remember(paymentId, title) {
        friendlyPdfName(
            title = title,
            dateMs = System.currentTimeMillis(),
            shortKey = shortPdfKey(pdfCacheKey("receipt", paymentId)),
        )
    }
    var retry by rememberSaveable(paymentId) { mutableStateOf(0) }
    var state by remember(paymentId, retry) { mutableStateOf<RootReceiptState>(RootReceiptState.Loading) }
    var saving by remember(paymentId) { mutableStateOf(false) }
    var actionBusy by remember(paymentId) { mutableStateOf(false) }

    LaunchedEffect(paymentId, retry) {
        state = RootReceiptState.Loading
        try {
            val file = container.receiptStore.pdfFile(paymentId)
            state = RootReceiptState.Ready(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (ErrorMessages.isSessionExpired(e)) {
                onSessionExpired()
            }
            state = RootReceiptState.Failed(ErrorMessages.userMessage(e))
        }
    }

    val file = (state as? RootReceiptState.Ready)?.file
    val openFailed = stringResource(R.string.root_open_pdf_failed)
    val shareFailed = stringResource(R.string.root_share_pdf_failed)
    val saveFailed = stringResource(R.string.root_save_pdf_failed)

    val actionBusyNow = saving || actionBusy
    val openAction: () -> Unit = {
        if (file != null && !actionBusyNow) {
            actionBusy = true
            scope.launch {
                val result = ReceiptActions.open(context, file, displayName = friendlyName)
                actionBusy = false
                result.onFailure { error ->
                    onMessage(error.message ?: openFailed)
                }
            }
        }
    }
    val shareAction: () -> Unit = {
        if (file != null && !actionBusyNow) {
            actionBusy = true
            scope.launch {
                val result = ReceiptActions.share(context, file, displayName = friendlyName)
                actionBusy = false
                result.onFailure { error ->
                    onMessage(error.message ?: shareFailed)
                }
            }
        }
    }
    val saveAction: () -> Unit = {
        if (file != null && !actionBusyNow) {
            saving = true
            scope.launch {
                val result = ReceiptActions.saveToDownloads(
                    context = context,
                    file = file,
                    displayName = friendlyName,
                )
                saving = false
                result.fold(
                    onSuccess = { savedName ->
                        onMessage(context.getString(R.string.root_saved_to_downloads, savedName))
                    },
                    onFailure = { error ->
                        onMessage(error.message ?: saveFailed)
                    },
                )
            }
        }
    }

    PdfActionsSheet(
        title = title,
        subtitle = friendlyName,
        loading = state is RootReceiptState.Loading,
        error = (state as? RootReceiptState.Failed)?.message,
        canOpen = file != null && !actionBusyNow,
        canSave = file != null && !actionBusyNow,
        saving = saving,
        busy = actionBusyNow,
        onOpen = openAction,
        onShare = shareAction,
        onSave = saveAction,
        onRetry = { retry += 1 },
        onDismiss = onDismiss,
    )
}
