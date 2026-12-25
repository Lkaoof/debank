package dev.debank.core.auth

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.LoginException
import dev.debank.core.transport.OkHttpEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class IdApiTest {
    private lateinit var server: MockWebServer
    private lateinit var transport: RewritingTransport
    private lateinit var api: IdApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        transport = RewritingTransport(server.url("/").toString(), OkHttpEngine())
        api = IdApi(transport)
    }

    @After
    fun tearDown() {
        transport.close()
        server.shutdown()
    }

    @Test
    fun `authorize returns cid and merges set-cookie including deletions`() {
        server.enqueue(
            jsonResponse(
                """{"cid":"cid-1"}""",
                200,
                "Set-Cookie" to "NEW=1; Path=/; HttpOnly",
                "Set-Cookie" to "OLD=; Max-Age=0; Path=/",
                "Set-Cookie" to "api_sso_id=new-id; Path=/",
            ),
        )
        val (cid, cookies) = runBlocking {
            api.authorize("DEVICE-ID", mapOf("OLD" to "x", "KEEP" to "y"))
        }
        assertThat(cid).isEqualTo("cid-1")
        assertThat(cookies).containsExactlyEntriesIn(
            mapOf("KEEP" to "y", "NEW" to "1", "api_sso_id" to "new-id"),
        )
        val request = transport.requestsTo("/auth/authorize").single()
        assertThat(request.method).isEqualTo("GET")
        val query = queryOf(request)
        assertThat(query["client_id"]).isEqualTo("gorod-app")
        assertThat(query["device_id"]).isEqualTo("DEVICE-ID")
        assertThat(query["client_version"]).isEqualTo("112.0.0")
        assertThat(query["response_type"]).isEqualTo("code")
        assertThat(query["redirect_uri"]).isEqualTo("mobile://")
        assertThat(query["state"]).matches("[0-9A-F-]{36}")
        assertThat(query["claims"]).contains("\"api_sso_id\"")
        assertThat(request.headers["Cookie"]).isEqualTo("OLD=x; KEEP=y")
    }

    @Test
    fun `authorize without cid raises NO_CID without leaking payload values`() {
        server.enqueue(jsonResponse("""{"unexpected":"secret-value"}"""))
        val error = assertThrows(LoginException::class.java) {
            runBlocking { api.authorize("DEVICE-ID", emptyMap()) }
        }
        assertThat(error.code).isEqualTo("NO_CID")
        assertThat(error.message).contains("unexpected")
        assertThat(error.message).doesNotContain("secret-value")
    }

    @Test
    fun `step surfaces error field as LoginException`() {
        server.enqueue(
            jsonResponse(
                """{"error":"invalid_request","error_description":"bad code"}""",
                400,
            ),
        )
        val error = assertThrows(LoginException::class.java) {
            runBlocking { api.step("cid-1", mapOf("step" to "otp", "otp" to "1"), emptyMap()) }
        }
        assertThat(error.code).isEqualTo("invalid_request")
        assertThat(error.bankMessage).isEqualTo("bad code")
        assertThat(error.status).isEqualTo(400)
        val request = transport.requestsTo("/auth/step").single()
        assertThat(request.method).isEqualTo("POST")
        assertThat(queryOf(request)["cid"]).isEqualTo("cid-1")
        assertThat(formOf(request)).containsExactly("step", "otp", "otp", "1")
    }

    @Test
    fun `step non-json error becomes HTTP status login error`() {
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        val error = assertThrows(LoginException::class.java) {
            runBlocking { api.step("cid-1", mapOf("step" to "phone"), emptyMap()) }
        }
        assertThat(error.code).isEqualTo("HTTP_502")
        assertThat(error.status).isEqualTo(502)
        assertThat(error.message).contains("bad gateway")
    }

    @Test
    fun `exchangeCode parses grant and merges cookies`() {
        server.enqueue(
            jsonResponse(
                TOKEN_JSON,
                200,
                "Set-Cookie" to "SSO_SESSION=sso-2; HttpOnly; Path=/",
            ),
        )
        val (grant, cookies) = runBlocking {
            api.exchangeCode("code-1", "DEVICE-ID", mapOf("SSO_CONVERSATION_CSRF" to "csrf"))
        }
        assertThat(grant.accessToken).isEqualTo("access-2")
        assertThat(grant.refreshToken).isEqualTo("refresh-2")
        assertThat(grant.expiresIn).isEqualTo(7199)
        assertThat(grant.sessionId).isEqualTo("session-2")
        assertThat(cookies).containsExactlyEntriesIn(
            mapOf("SSO_CONVERSATION_CSRF" to "csrf", "SSO_SESSION" to "sso-2"),
        )
        val request = transport.requestsTo("/auth/token/mobile").single()
        assertThat(request.method).isEqualTo("POST")
        val query = queryOf(request)
        assertThat(query["ccc"]).isEqualTo("true")
        assertThat(query["cpswc"]).isEqualTo("true")
        val form = formOf(request)
        assertThat(form).containsEntry("device_id", "DEVICE-ID")
        assertThat(form).containsEntry("client_version", "112.0.0")
        assertThat(form).containsEntry("grant_type", "authorization_code")
        assertThat(form).containsEntry("code", "code-1")
        assertThat(form).containsEntry("redirect_uri", "mobile://")
        assertThat(form).containsEntry("appName", "mobile")
        assertThat(form).containsEntry("appVersion", "7.31.6")
        assertThat(request.headers["Authorization"]).startsWith("Basic ")
        assertThat(request.headers["X-SSO-No-Adapter"]).isEqualTo("true")
        assertThat(request.headers["Cookie"]).isEqualTo("SSO_CONVERSATION_CSRF=csrf")
    }

    @Test
    fun `malformed token response reports shape without leaking values`() {
        val leaky =
            """{"accessToken":"leaked-access","refresh_token":"leaked-refresh","mobile":{"sessionid":"leaked-session"}}"""
        server.enqueue(jsonResponse(leaky))
        val error = assertThrows(LoginException::class.java) {
            runBlocking { api.exchangeCode("code-1", "DEVICE-ID", emptyMap()) }
        }
        assertThat(error.code).isEqualTo("NOT_A_TOKEN_RESPONSE")
        assertThat(error.message).contains("accessToken")
        assertThat(error.message).doesNotContain("leaked")
    }

    @Test
    fun `exchangeCode converts unwrapped API errors to LoginException`() {
        server.enqueue(jsonResponse("""{"error":"invalid_request","errorMessage":"used code"}""", 400))
        val error = assertThrows(LoginException::class.java) {
            runBlocking { api.exchangeCode("code-1", "DEVICE-ID", emptyMap()) }
        }
        assertThat(error.code).isEqualTo("invalid_request")
        assertThat(error.bankMessage).isEqualTo("used code")
        assertThat(error.status).isEqualTo(400)
    }

    @Test
    fun `refresh sends refresh grant using wide cookies only`() {
        server.enqueue(jsonResponse(TOKEN_JSON))
        val state = testState().copy(
            ssoCookies = mapOf(
                "SSO_SESSION" to "s",
                "__P__wuid" to "w",
                "api_sso_id" to "id",
                "sso_used" to "u",
            ),
        )
        val grant = runBlocking { api.refresh(state) }
        assertThat(grant.accessToken).isEqualTo("access-2")
        assertThat(grant.refreshToken).isEqualTo("refresh-2")
        assertThat(grant.sessionId).isEqualTo("session-2")
        val request = transport.requestsTo("/auth/token/mobile").single()
        val form = formOf(request)
        assertThat(form).containsEntry("grant_type", "refresh_token")
        assertThat(form).containsEntry("refresh_token", "refresh-1")
        assertThat(form).containsEntry("device_id", "DEVICE-ID")
        assertThat(form).containsEntry("fingerprint", state.fingerprint)
        assertThat(form).containsEntry("appName", "mobile")
        assertThat(form).containsEntry("appVersion", "7.31.6")
        assertThat(request.headers["Cookie"]).isEqualTo("__P__wuid=w; api_sso_id=id; sso_used=u")
        assertThat(request.headers["x-lang"]).isEqualTo("ru")
        assertThat(request.headers["X-SSO-No-Adapter"]).isEqualTo("true")
    }
}
