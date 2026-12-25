package dev.debank.core.protocol

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RequestTest {
    private val creds = Credentials(
        sessionId = "session-1",
        accessToken = "access-1",
        deviceId = "DEVICE-ID",
        cookie = "a=b",
    )

    @Test
    fun nativeContextAndAuth() {
        val request = buildRequest(Endpoints.OPERATIONS, creds, query = mapOf("start" to "1"))
        val query = queryParams(request.url)
        assertThat(query["sessionid"]).isEqualTo("session-1")
        assertThat(query["deviceId"]).isEqualTo("DEVICE-ID")
        assertThat(query["oldDeviceId"]).isEqualTo("DEVICE-ID")
        assertThat(query["appVersion"]).isEqualTo(Constants.APP_VERSION)
        assertThat(query["start"]).isEqualTo("1")
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer access-1")
        assertThat(request.headers).doesNotContainKey("X-App-Name")
    }

    @Test
    fun strictHostsGetAppHeaders() {
        val request = buildRequest(Endpoints.PORTFOLIO_STATISTICS, creds)
        assertThat(request.headers["X-App-Name"]).isEqualTo("mobile")
        assertThat(request.headers["X-App-Version"]).isEqualTo(Constants.APP_VERSION)
        assertThat(request.headers["X-Platform"]).isEqualTo("ios")
    }

    @Test
    fun bareContextSendsOnlyItsOwnParams() {
        val query = queryParams(buildRequest(Endpoints.USER_INFO, creds).url)
        assertThat(query).isEqualTo(
            mapOf("ccc" to "true", "cpswc" to "true", "client_id" to "gorod-app")
        )
    }

    @Test
    fun formBodyJsonEncodesNestedValues() {
        val request = buildRequest(
            Endpoints.PAYMENT_COMMISSION,
            creds,
            body = linkedMapOf("payParameters" to linkedMapOf("a" to 1)),
        )
        assertThat(parseEncodedForm(request.body.toString(Charsets.UTF_8)))
            .isEqualTo(mapOf("payParameters" to "{\"a\": 1}"))
        assertThat(request.headers["Content-Type"])
            .isEqualTo("application/x-www-form-urlencoded")
    }

    @Test
    fun jsonBodyUsesPythonDumpsSeparators() {
        val request = buildRequest(
            Endpoints.PAYMENT_QR_RESOLVE,
            creds,
            body = linkedMapOf("qr" to "Привет мир", "a" to 1),
        )
        assertThat(request.body.toString(Charsets.UTF_8))
            .isEqualTo("{\"qr\": \"Привет мир\", \"a\": 1}")
        assertThat(request.headers["Content-Type"]).isEqualTo("application/json")
    }

    @Test
    fun nativeHeadersKeepOrderAndAddStrictHeaders() {
        val plain = nativeHeaders(Constants.MOBILE_API)
        assertThat(plain.keys.toList())
            .containsExactly("X-Lang", "Accept-Language", "Accept", "User-Agent")
            .inOrder()
        val strict = nativeHeaders(Constants.INVEST_GW)
        assertThat(strict.keys.toList()).containsExactly(
            "X-Lang",
            "Accept-Language",
            "Accept",
            "User-Agent",
            "X-App-Name",
            "X-App-Version",
            "X-Platform",
        ).inOrder()
    }

    @Test
    fun nativeQueryPreservesBaseOrder() {
        val query = nativeQuery(creds)
        assertThat(query.keys.toList()).containsExactly(
            "appName",
            "appVersion",
            "origin",
            "platform",
            "ccc",
            "cpswc",
            "connectionType",
            "inache",
            "sessionid",
            "deviceId",
            "oldDeviceId",
        ).inOrder()
    }

    @Test
    fun wideCookieFiltersAndPreservesWideOrder() {
        val cookies = linkedMapOf(
            "other" to "x",
            "sso_used" to "3",
            "__P__wuid" to "1",
            "api_sso_id" to "2",
        )
        assertThat(wideCookie(cookies)).isEqualTo("__P__wuid=1; api_sso_id=2; sso_used=3")
    }

    @Test
    fun encodeBodyNoneReturnsEmptyBytesAndNoContentType() {
        val (bytes, contentType) = encodeBody(BodyKind.NONE, mapOf("x" to "y"))
        assertThat(bytes.size).isEqualTo(0)
        assertThat(contentType).isNull()
    }
}
