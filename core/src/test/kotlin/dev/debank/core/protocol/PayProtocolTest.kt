package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class PayProtocolTest {
    private val creds = Credentials(
        sessionId = "session-1",
        accessToken = "access-1",
        deviceId = "DEVICE-ID",
        cookie = "a=b",
    )

    @Test
    fun payRequestMatchesCapturedRequestShape() {
        val capture = Fixtures.obj("transfer")
        val payParameters = capture.getValue("pay_parameters").jsonObject.asAnyMap()
        val request = PayProtocol.buildPayRequest(creds, DeviceProfile(), payParameters)

        val query = queryParams(request.url)
        val expectedQueryKeys = capture.getValue("query_keys").stringList().sorted()
        assertThat(query.keys.sorted()).isEqualTo(expectedQueryKeys)

        val queryStatic = capture.getValue("query_static").jsonObject
        for ((key, value) in queryStatic) {
            assertThat(query[key]).isEqualTo(value.jsonPrimitive.content)
        }

        val form = parseEncodedForm(request.body.toString(Charsets.UTF_8))
        val formKeys = capture.getValue("form_keys").stringList()
        assertThat(form.keys.all { it in formKeys }).isTrue()
        val parsedPayParameters = Fixtures.parse(form.getValue("payParameters"))
        assertThat(parsedPayParameters).isEqualTo(capture.getValue("pay_parameters"))
    }

    @Test
    fun signatureCoversExactlyWhatIsSent() {
        val request = PayProtocol.buildPayRequest(
            creds,
            DeviceProfile(),
            mapOf("provider" to "p2p-anybank"),
        )
        val query = rawQuery(request.url)
        val message = "POST\n/v1/pay\n$query\n${request.body.toString(Charsets.UTF_8)}"
        val expected = hmacSha256Base64("session-1", message)
        assertThat(request.headers["x-api-signature"]).isEqualTo(expected)
    }

    @Test
    fun headersDescribeIosDevice() {
        val headers = PayProtocol.buildPayRequest(creds, DeviceProfile(), emptyMap()).headers
        assertThat(headers["User-Agent"]).startsWith("iPhone/iOS(")
        assertThat(headers["Authorization"]).isEqualTo("Bearer access-1")
        assertThat(headers["Cookie"]).isEqualTo("a=b")
        assertThat(headers["Accept"]).isEqualTo(Constants.NATIVE_ACCEPT)
        assertThat(headers["Content-Type"]).isEqualTo(PayProtocol.FORM_CONTENT_TYPE)
    }

    @Test
    fun appVersionIsFrozenToSignedCapture() {
        val capture = Fixtures.obj("transfer")
        val queryStatic = capture.getValue("query_static").jsonObject
        assertThat(queryStatic.getValue("appVersion").jsonPrimitive.content)
            .isEqualTo(Constants.APP_VERSION)
    }

    @Test
    fun deviceProfileIsConfigurable() {
        val device = DeviceProfile(screenWidth = 1170, language = "ru-RU")
        val query = queryParams(PayProtocol.buildPayRequest(creds, device, emptyMap()).url)
        assertThat(query["device_screen_width"]).isEqualTo("1170")
        assertThat(query["language"]).isEqualTo("ru-RU")
    }

    @Test
    fun signUsesVersionedPathTail() {
        val expected = hmacSha256Base64("k", "POST\n/v1/pay\nq=1")
        assertThat(PayProtocol.sign("k", "POST", "/api/v1/pay", "q=1", "")).isEqualTo(expected)
    }

    @Test
    fun confirmIsNeitherSignedNorBearerAuthorised() {
        val request = PayProtocol.buildConfirmRequest(
            creds,
            DeviceProfile(),
            ticket = "ticket-1",
            code = "1234",
            initialOperation = "pay",
            confirmationType = "SMSBYID",
        )
        assertThat(request.headers).doesNotContainKey("Authorization")
        assertThat(request.headers).doesNotContainKey("x-api-signature")
        val form = parseEncodedForm(request.body.toString(Charsets.UTF_8))
        assertThat(form["secretValue"]).isEqualTo("1234")
        assertThat(form["initialOperationTicket"]).isEqualTo("ticket-1")
        assertThat(queryParams(request.url)).isEqualTo(
            mapOf("sessionid" to "session-1", "ccc" to "true", "cpswc" to "true")
        )
    }
}
