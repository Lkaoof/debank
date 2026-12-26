package dev.debank.app.feature.payments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.debank.app.R
import dev.debank.app.feature.receipts.ReceiptActions
import dev.debank.app.ui.components.PdfActionsSheet
import kotlinx.coroutines.launch

/**
 * Hosts the shared [PdfActionsSheet] for document/statement PDF downloads held in
 * [PaymentsExtrasViewModel]. Actions open/share/save the cached file with its
 * friendly display name; errors are surfaced through the payments snackbar.
 */
@Composable
internal fun PaymentsPdfSheet(
    pdf: PdfDownloadUiState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val displayName = pdf.fileName.ifBlank { pdf.title }.trim().ifBlank { "document.pdf" }
    val sheetTitle = pdf.title.trim().ifBlank { displayName }
    val subtitle = displayName.takeIf { it != sheetTitle }
    var saving by remember(pdf.fileName, pdf.title, pdf.file) { mutableStateOf(false) }
    var actionBusy by remember(pdf.fileName, pdf.title, pdf.file) { mutableStateOf(false) }

    val openFailed = stringResource(R.string.pay_open_pdf_failed)
    val shareFailed = stringResource(R.string.pay_share_pdf_failed)
    val saveFailed = stringResource(R.string.pay_save_pdf_failed)

    val actionBusyNow = saving || actionBusy
    val openAction: () -> Unit = {
        val file = pdf.file
        if (file != null && !actionBusyNow) {
            actionBusy = true
            scope.launch {
                val result = ReceiptActions.open(context, file, displayName = displayName)
                actionBusy = false
                result.onFailure { error ->
                    onMessage(error.message ?: openFailed)
                }
            }
        }
    }
    val shareAction: () -> Unit = {
        val file = pdf.file
        if (file != null && !actionBusyNow) {
            actionBusy = true
            scope.launch {
                val result = ReceiptActions.share(context, file, displayName = displayName)
                actionBusy = false
                result.onFailure { error ->
                    onMessage(error.message ?: shareFailed)
                }
            }
        }
    }
    val saveAction: () -> Unit = {
        val file = pdf.file
        if (file != null && !actionBusyNow) {
            saving = true
            scope.launch {
                val result = ReceiptActions.saveToDownloads(
                    context,
                    file,
                    displayName = displayName,
                )
                saving = false
                result.fold(
                    onSuccess = { name ->
                        onMessage(context.getString(R.string.pay_saved_to_downloads, name))
                    },
                    onFailure = { error ->
                        onMessage(error.message ?: saveFailed)
                    },
                )
            }
        }
    }

    PdfActionsSheet(
        title = sheetTitle,
        subtitle = subtitle,
        loading = pdf.loading,
        error = pdf.error,
        canOpen = pdf.file != null && !actionBusyNow,
        canSave = pdf.file != null && !actionBusyNow,
        saving = saving,
        busy = actionBusyNow,
        onOpen = openAction,
        onShare = shareAction,
        onSave = saveAction,
        onRetry = if (pdf.error != null && pdf.canRetry) onRetry else null,
        onDismiss = onDismiss,
    )
}
