package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.ConfirmationPendingException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.errors.UnreadableResponseException
import org.junit.Test

class EnvelopeTest {
    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    @Test
    fun unwrapsPayload() {
        val result = Envelope.unwrap(200, bytes("{\"resultCode\":\"OK\",\"payload\":[1]}"))
        assertThat(result).isEqualTo(Fixtures.parse("[1]"))
    }

    @Test
    fun unwrapsResult() {
        val result = Envelope.unwrap(200, bytes("{\"resultCode\":\"OK\",\"result\":{\"a\":1}}"))
        assertThat(result).isEqualTo(Fixtures.parse("{\"a\":1}"))
    }

    @Test
    fun okSpellingIsCaseInsensitive() {
        val body = "{\"ResultCode\":\"Ok\",\"Payload\":1}"
        assertThat(Envelope.unwrap(200, bytes(body))).isEqualTo(Fixtures.parse(body))
    }

    @Test
    fun resultCodeError() {
        val ex = expectThrows<ApiException> {
            Envelope.unwrap(200, bytes("{\"resultCode\":\"INVALID_REQUEST_DATA\",\"errorMessage\":\"bad\"}"))
        }
        assertThat(ex.code).isEqualTo("INVALID_REQUEST_DATA")
        assertThat(ex.bankMessage).isEqualTo("bad")
        assertThat(ex.status).isEqualTo(200)
    }

    @Test
    fun sessionErrors() {
        val cases = listOf(
            200 to bytes("{\"resultCode\":\"INSUFFICIENT_PRIVILEGES_SESSION\"}"),
            400 to bytes("{\"error\":\"invalid_grant\"}"),
            401 to bytes("{\"message\":\"no\"}"),
            403 to ByteArray(0),
        )
        for ((status, body) in cases) {
            expectThrows<SessionExpiredException> { Envelope.unwrap(status, body) }
        }
    }

    @Test
    fun httpErrorWithNeutralBodyIsNotData() {
        val ex = expectThrows<ApiException> {
            Envelope.unwrap(404, bytes("{\"errorCode\":\"FAQ_NOT_FOUND\"}"))
        }
        assertThat(ex).isNotInstanceOf(SessionExpiredException::class.java)
        assertThat(ex.code).isEqualTo("HTTP_404")
        assertThat(ex.message).contains("FAQ_NOT_FOUND")
        assertThat(ex.status).isEqualTo(404)
    }

    @Test
    fun unreadableSuccessIsUnknownOutcome() {
        val ex = expectThrows<UnreadableResponseException> {
            Envelope.unwrap(200, bytes("<html>proxy</html>"))
        }
        assertThat(ex.httpStatus).isEqualTo(200)
        assertThat(ex.message).contains("unreadable body")
    }

    @Test
    fun waitingConfirmationIsResumable() {
        val body = """
            {
              "resultCode": "WAITING_CONFIRMATION",
              "operationTicket": "ticket-1",
              "initialOperation": "pay",
              "confirmations": ["SMSBYID"],
              "confirmationData": {"SMSBYID": {"codeLength": 4, "paymentId": "p-1"}}
            }
        """.trimIndent()
        val ex = expectThrows<ConfirmationPendingException> {
            Envelope.unwrap(200, bytes(body))
        }
        assertThat(ex.code).isEqualTo("WAITING_CONFIRMATION")
        val pending = ex.pending
        assertThat(pending.ticket).isEqualTo("ticket-1")
        assertThat(pending.confirmationType).isEqualTo("SMSBYID")
        assertThat(pending.codeLength).isEqualTo(4)
        assertThat(pending.paymentId).isEqualTo("p-1")
        assertThat(pending.initialOperation).isEqualTo("pay")
    }

    @Test
    fun pendingConfirmationDefaultsWhenFieldsMissing() {
        val ex = expectThrows<ConfirmationPendingException> {
            Envelope.unwrap(200, bytes("{\"resultCode\":\"CONFIRMATION_REQUIRED\"}"))
        }
        assertThat(ex.pending.ticket).isEqualTo("")
        assertThat(ex.pending.initialOperation).isEqualTo("pay")
        assertThat(ex.pending.confirmationType).isEqualTo("SMSBYID")
        assertThat(ex.pending.codeLength).isEqualTo(0)
        assertThat(ex.pending.paymentId).isEqualTo("")
    }

    @Test
    fun isSessionErrorMatchesReferenceRules() {
        assertThat(Envelope.isSessionError("NOT_AUTHORIZED")).isTrue()
        assertThat(Envelope.isSessionError("invalid_grant")).isTrue()
        assertThat(Envelope.isSessionError("MY_SESSION_BROKEN")).isTrue()
        assertThat(Envelope.isSessionError("preauthorized_issue")).isTrue()
        assertThat(Envelope.isSessionError("INVALID_GRANT")).isFalse()
        assertThat(Envelope.isSessionError("INVALID_REQUEST_DATA")).isFalse()
    }

    @Test
    fun errorOnNonSuccessJsonBody() {
        val ex = expectThrows<ApiException> {
            Envelope.unwrap(500, bytes("{\"resultCode\":\"OK\"}"))
        }
        assertThat(ex.code).isEqualTo("HTTP_500")
        assertThat(ex.status).isEqualTo(500)
    }
}
