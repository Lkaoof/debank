package dev.debank.core.api

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.InvalidPdfException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.protocol.Constants
import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Test

class DocumentsApiTest {
    private val pdfBytes = "%PDF-1.7\nfake".toByteArray()

    @Test
    fun bankDocumentsParsesBareListWithV2Shape() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v3/cx-evolution-api/documents/get-document-list" -> jsonResponse(
                        """
                        [
                          {"tecmId":"-42","extensionId":"pdf","type":"income",
                           "title":"Справка о доходах","subtitleTop":"2-НДФЛ",
                           "subtitleBottom":"за 2026 год","language":"ru",
                           "creationDate":"2026-12-01T10:00:00+03:00"},
                          {"tecmUuid":"doc-1","title":"Справка о движении средств"}
                        ]
                        """.trimIndent(),
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val docs = bank.client.documents.bankDocuments()

            assertThat(docs).hasSize(2)
            assertThat(docs[0].id).isEqualTo("-42")
            assertThat(docs[0].extensionId).isEqualTo("pdf")
            assertThat(docs[0].type).isEqualTo("income")
            assertThat(docs[0].title).isEqualTo("Справка о доходах")
            assertThat(docs[0].subtitleTop).isEqualTo("2-НДФЛ")
            assertThat(docs[0].subtitleBottom).isEqualTo("за 2026 год")
            assertThat(docs[0].language).isEqualTo("ru")
            assertThat(docs[0].creationDateMs)
                .isEqualTo(Instant.parse("2026-12-01T07:00:00Z").toEpochMilli())
            assertThat(docs[1].id).isEqualTo("doc-1")
            assertThat(docs[1].creationDateMs).isNull()

            val request = bank.requestsTo(
                "/v3/cx-evolution-api/documents/get-document-list",
                "GET",
            ).single()
            assertThat(request.header("X-Api-Version")).isEqualTo("v2")
            assertThat(request.header("X-App-Name")).isEqualTo("mobile")
            assertThat(request.query["appName"]).isEqualTo("mobile")
        }
    }

    @Test
    fun bankDocumentPdfDecodesBase64AndPassesDocumentId() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/cx-evolution-api/documents/get-document" -> jsonResponse(
                        Base64.getEncoder().encodeToString(pdfBytes),
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val bytes = bank.client.documents.bankDocumentPdf("-42")

            assertThat(bytes).isEqualTo(pdfBytes)
            val request = bank.requestsTo(
                "/v1/cx-evolution-api/documents/get-document",
                "GET",
            ).single()
            assertThat(request.query["documentId"]).isEqualTo("-42")
            assertThat(request.header("X-App-Name")).isEqualTo("mobile")
        }
    }

    @Test
    fun bankDocumentPdfRejectsNonPdfBase64() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/cx-evolution-api/documents/get-document" -> jsonResponse(
                        Base64.getEncoder().encodeToString("<html>".toByteArray()),
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<InvalidPdfException> {
                bank.client.documents.bankDocumentPdf("doc-1")
            }
            assertThat(error.shape).isEqualTo("html")
            assertThat(error.httpStatus).isEqualTo(200)
        }
    }

    @Test
    fun bankDocumentPdfAcceptsRawPdfBytes() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/cx-evolution-api/documents/get-document" -> MockResponse().setResponseCode(200).also {
                        it.setHeader("Content-Type", "application/pdf")
                        it.setBody(Buffer().write(pdfBytes))
                    }
                    else -> errorResponse(404, "{}")
                }
            }

            assertThat(bank.client.documents.bankDocumentPdf("-42")).isEqualTo(pdfBytes)
        }
    }

    @Test
    fun statementsSendsOfficialShapeAndParsesStatementApiFields() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/statements" -> jsonResponse(
                        """
                        [
                          {"id":"st-1","date":"2026-12-01T00:00:00+03:00","noOverdue":true,
                           "period":{"start":"2026-11-01T00:00:00+03:00",
                                     "end":"2026-12-01T00:00:00+03:00"},
                           "balance":{"value":1000},"income":{"value":500},
                           "expense":{"value":200},"periodStartBalance":{"value":700},
                           "periodEndBalance":{"value":1000},"creditLimit":{"value":0},
                           "minimalPaymentAmount":{"value":0}},
                          {"id":"st-2","date":"2026-11-01T00:00:00+03:00","noOverdue":false,
                           "period":{"start":"2026-10-01T00:00:00+03:00",
                                     "end":"2026-11-01T00:00:00+03:00"}}
                        ]
                        """.trimIndent(),
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val statements = bank.client.documents.statements("acc-1", 1_767_225_600_000L)

            assertThat(statements).hasSize(2)
            assertThat(statements[0].id).isEqualTo("st-1")
            assertThat(statements[0].accountId).isEqualTo("acc-1")
            assertThat(statements[0].noOverdue).isTrue()
            assertThat(statements[0].periodStartMs)
                .isEqualTo(Instant.parse("2026-10-31T21:00:00Z").toEpochMilli())
            assertThat(statements[0].periodEndMs)
                .isEqualTo(Instant.parse("2026-11-30T21:00:00Z").toEpochMilli())
            assertThat(statements[0].createdAtMs)
                .isEqualTo(Instant.parse("2026-11-30T21:00:00Z").toEpochMilli())
            assertThat(statements[1].accountId).isEqualTo("acc-1")
            assertThat(statements[1].noOverdue).isFalse()

            val request = bank.requestsTo("/v1/statements", "GET").single()
            assertThat(request.query["account"]).isEqualTo("acc-1")
            assertThat(request.query["itemsOrder"]).isEqualTo("asc")
            assertThat(request.query["dateFrom"]).isEqualTo("2026-01-01T03:00:00.000+03:00")
        }
    }

    @Test
    fun statementPdfRequestsAccountAndStatementId() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/statement_file" -> MockResponse().setResponseCode(200).also {
                        it.setBody(Buffer().write(pdfBytes))
                    }
                    else -> errorResponse(404, "{}")
                }
            }

            val bytes = bank.client.documents.statementPdf("acc-1", "st-1")

            assertThat(bytes).isEqualTo(pdfBytes)
            val request = bank.requestsTo("/v1/statement_file", "GET").single()
            assertThat(request.query["account"]).isEqualTo("acc-1")
            assertThat(request.query["statementId"]).isEqualTo("st-1")
            assertThat(request.header("Accept")).isEqualTo(Constants.NATIVE_ACCEPT)
        }
    }

    @Test
    fun paymentOrderPdfUsesDownloadReceiptByOperation() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/download_receipt" -> MockResponse().setResponseCode(200).also {
                        it.setBody(Buffer().write(pdfBytes))
                    }
                    else -> errorResponse(404, "{}")
                }
            }

            val bytes = bank.client.documents.paymentOrderPdf("op-1", "acc-1")

            assertThat(bytes).isEqualTo(pdfBytes)
            val request = bank.requestsTo("/v1/download_receipt", "GET").single()
            assertThat(request.query["operationId"]).isEqualTo("op-1")
            assertThat(request.query["accountId"]).isEqualTo("acc-1")
            assertThat(request.header("Accept")).isEqualTo(Constants.NATIVE_ACCEPT)
        }
    }

    @Test
    fun paymentOrderPdfUnwraps200JsonErrorEnvelope() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/download_receipt" -> jsonResponse(
                        """{"resultCode":"INTERNAL_ERROR","errorMessage":"Чек не найден"}""",
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<ApiException> {
                bank.client.documents.paymentOrderPdf("op-1", "acc-1")
            }
            assertThat(error.code).isEqualTo("INTERNAL_ERROR")
            assertThat(error.bankMessage).isEqualTo("Чек не найден")
        }
    }

    @Test
    fun paymentOrderPdfPropagatesSessionExpiredFrom200Envelope() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/statement_file" -> jsonResponse(
                        """{"resultCode":"SESSION_EXPIRED","errorMessage":"Сессия истекла"}""",
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<SessionExpiredException> {
                bank.client.documents.statementPdf("acc-1", "st-1")
            }
            assertThat(error.code).isEqualTo("SESSION_EXPIRED")
        }
    }

    @Test
    fun statementPdfRejectsHtmlResponseWithSafeDiagnostics() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/statement_file" -> MockResponse().setResponseCode(200).also {
                        it.setHeader("Content-Type", "text/html; charset=utf-8")
                        it.setBody("<html>access denied</html>")
                    }
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<InvalidPdfException> {
                bank.client.documents.statementPdf("acc-1", "st-1")
            }
            assertThat(error.shape).isEqualTo("html")
            assertThat(error.httpStatus).isEqualTo(200)
            assertThat(error.contentType).isEqualTo("text/html")
            assertThat(error.message).doesNotContain("access denied")
        }
    }

    @Test
    fun paymentOrderPdfRejects200JsonSuccessAsUnexpectedResponse() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/download_receipt" -> jsonResponse("""{"resultCode":"OK","payload":null}""")
                    else -> errorResponse(404, "{}")
                }
            }

            val error = expectThrowsSuspend<UnexpectedResponseException> {
                bank.client.documents.paymentOrderPdf("op-1", "acc-1")
            }
            assertThat(error.shape).isEqualTo("unexpected JSON response")
        }
    }
}
