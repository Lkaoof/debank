package dev.debank.app.data.documents

import dev.debank.core.client.TBankClient
import dev.debank.core.model.AccountStatement
import dev.debank.core.model.BankDocument

class BankDocumentsRepository(private val client: TBankClient) {
    suspend fun bankDocuments(): List<BankDocument> = client.documents.bankDocuments()

    suspend fun bankDocumentPdf(documentId: String): ByteArray =
        client.documents.bankDocumentPdf(documentId)

    suspend fun statements(accountIds: List<String>, dateFromMs: Long): List<AccountStatement> {
        val result = mutableListOf<AccountStatement>()
        for (accountId in accountIds) {
            if (accountId.isBlank()) continue
            result += client.documents.statements(accountId, dateFromMs)
        }
        return result
    }

    suspend fun statementPdf(accountId: String, statementId: String): ByteArray =
        client.documents.statementPdf(accountId, statementId)

    suspend fun receiptPdf(paymentId: String): ByteArray =
        client.documents.receiptPdf(paymentId)
}
