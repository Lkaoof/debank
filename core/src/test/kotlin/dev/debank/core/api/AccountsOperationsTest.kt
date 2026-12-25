package dev.debank.core.api

import com.google.common.truth.Truth.assertThat
import dev.debank.core.model.Period
import dev.debank.core.protocol.QrProtocol
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.Test
import java.math.BigDecimal

class AccountsOperationsTest {
    @Test
    fun accountsParseCardsCurrencyAndRawExtras() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/accounts_light" -> okResponseJson(
                        """[
                          {"id":5001,"name":"Black","accountType":"Current",
                           "currency":{"name":"RUB","code":643},
                           "moneyAmount":{"value":10.5,"currency":{"name":"RUB"}},
                           "cards":[{"id":1,"ucid":77,"paymentSystem":"MIR"}],
                           "somethingNew":true},
                          {"id":"card-only","accountType":"Current",
                           "currency":"RUB",
                           "moneyAmount":{"value":5},
                           "card":{"id":"c2","ucid":"88"}}
                        ]"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }

            val accounts = bank.client.accounts.all()
            assertThat(accounts).hasSize(2)
            val first = accounts[0]
            assertThat(first.id).isEqualTo("5001")
            assertThat(first.name).isEqualTo("Black")
            assertThat(first.isRub).isTrue()
            assertThat(first.balance!!.value.compareTo(BigDecimal("10.5"))).isEqualTo(0)
            assertThat(first.allCards).hasSize(1)
            assertThat(first.allCards[0].ucid).isEqualTo("77")
            assertThat(first.allCards[0].paymentSystem).isEqualTo("MIR")
            assertThat(first.raw["somethingNew"]!!.jsonPrimitive.content).isEqualTo("true")

            val second = accounts[1]
            assertThat(second.cards).isEmpty()
            assertThat(second.allCards).hasSize(1)
            assertThat(second.allCards[0].ucid).isEqualTo("88")
            assertThat(second.isRub).isTrue()
        }
    }

    @Test
    fun defaultSourceNeverChoosesCreditAndOrdersPaymentSources() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/accounts_light" -> okResponseJson(
                        """[
                          {"id":"credit","accountType":"Credit","moneyAmount":{"value":9000}},
                          {"id":"empty","accountType":"Current","moneyAmount":{"value":0}},
                          {"id":"debit","accountType":"Current","moneyAmount":{"value":5}}
                        ]"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            assertThat(bank.client.accounts.defaultSource()).isEqualTo("debit")
            val sources = bank.client.accounts.paymentSources()
            assertThat(sources.map { it.id to it.isCredit })
                .containsExactly("debit" to false, "credit" to true).inOrder()

            bank.route { request ->
                when (request.path) {
                    "/v1/accounts_light" -> okResponseJson(
                        """[{"id":"credit","accountType":"Credit","moneyAmount":{"value":9000}}]"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            expectThrowsSuspend<NoSourceAccountException> {
                bank.client.accounts.defaultSource()
            }
        }
    }

    @Test
    fun reshapedAccountsAndRecipientsRaiseUnexpectedResponseWithoutLeakingValues() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/accounts_light" -> okResponseJson(
                        """{"items":[{"id":"1","accountType":"Current"}]}"""
                    )
                    "/v1/get_requisites" -> okResponseJson(
                        """{"recipients":[{"pointerLinkId":"secret-id"}]}"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            val accountsError = expectThrowsSuspend<UnexpectedResponseException> {
                bank.client.accounts.all()
            }
            assertThat(accountsError.path).isEqualTo("/v1/accounts_light")
            assertThat(accountsError.shape).isEqualTo("items")

            val recipientError = expectThrowsSuspend<UnexpectedResponseException> {
                bank.client.payments.resolveRecipient("+79991234567")
            }
            assertThat(recipientError.path).isEqualTo("/v1/get_requisites")
            assertThat(recipientError.shape).isEqualTo("recipients")
            assertThat(recipientError.message).doesNotContain("secret-id")
        }
    }

    @Test
    fun operationsParseTimesAndFilterByAccount() = runTest {
        TestBank().use { bank ->
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/operations" -> okResponseJson(
                        """[
                          {"id":"op","account":"acc1","type":"Debit",
                           "amount":{"value":1,"currency":{"name":"RUB"}},
                           "operationTime":{"milliseconds":1767225600000}},
                          {"id":"op2","account":"acc2","type":"Credit",
                           "amount":5,
                           "operation_time":{"milliseconds":1767225700000}}
                        ]"""
                    )
                    else -> errorResponse(404, "{}")
                }
            }
            val period = Period(1_767_225_600_000L, 1_767_312_000_000L)
            val filtered = bank.client.operations.history(period, accountId = "acc1")
            assertThat(filtered).hasSize(1)
            val operation = filtered[0]
            assertThat(operation.id).isEqualTo("op")
            assertThat(operation.account).isEqualTo("acc1")
            assertThat(operation.isDebit).isTrue()
            assertThat(operation.time).isEqualTo(1_767_225_600_000L)
            assertThat(operation.amount.value.compareTo(BigDecimal.ONE)).isEqualTo(0)
            val request = bank.requestsTo("/v1/operations", "GET").single()
            assertThat(request.query["start"]).isEqualTo("1767225600000")
            assertThat(request.query["end"]).isEqualTo("1767312000000")

            val all = bank.client.operations.history(period)
            assertThat(all).hasSize(2)
            assertThat(all[1].time).isEqualTo(1_767_225_700_000L)
            assertThat(all[1].isDebit).isFalse()
            assertThat(all[1].amount.value.compareTo(BigDecimal("5"))).isEqualTo(0)
        }
    }

    @Test
    fun periodLastDaysComputesMillisecondBounds() {
        val now = 1_767_312_000_000L
        val period = Period.lastDays(30, now)
        assertThat(period.endMs).isEqualTo(now)
        assertThat(period.startMs).isEqualTo(now - 30L * 86_400_000L)
    }

    @Test
    fun receiptPdfReturnsRawBytesAndQueriesPaymentId() = runTest {
        TestBank().use { bank ->
            val pdf = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34, 0x0A)
            bank.client.load()
            bank.route { request ->
                when (request.path) {
                    "/v1/payment_receipt_pdf" -> MockResponse().setResponseCode(200).also {
                        it.setBody(Buffer().write(pdf))
                    }
                    else -> errorResponse(404, "{}")
                }
            }
            val bytes = bank.client.documents.receiptPdf("p-1")
            assertThat(bytes).isEqualTo(pdf)
            val request = bank.requestsTo("/v1/payment_receipt_pdf", "GET").single()
            assertThat(request.query["paymentId"]).isEqualTo("p-1")
        }
    }
}
