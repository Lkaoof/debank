package dev.debank.core.auth

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.LoginException
import dev.debank.core.transport.OkHttpEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class LoginFlowTest {
    private lateinit var server: MockWebServer
    private lateinit var transport: RewritingTransport

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        transport = RewritingTransport(server.url("/").toString(), OkHttpEngine())
    }

    @After
    fun tearDown() {
        transport.close()
        server.shutdown()
    }

    private fun manager(store: SessionStore = MemorySessionStore()) =
        SessionManager(transport, store)

    @Test
    fun `walks phone otp password complete and persists session`() {
        var stepCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/authorize" -> jsonResponse(
                        """{"cid":"cid-1"}""",
                        200,
                        "Set-Cookie" to "SSO_CONVERSATION_CSRF=csrf",
                    )
                    "/auth/step" -> when (++stepCount) {
                        1 -> jsonResponse("""{"step":"otp","token":"t1"}""")
                        2 -> jsonResponse("""{"step":"password","token":"t2"}""")
                        3 -> jsonResponse("""{"step":"complete"}""")
                        else -> jsonResponse("""{"code":"code-1"}""")
                    }
                    "/auth/token/mobile" -> jsonResponse(
                        TOKEN_JSON,
                        200,
                        "Set-Cookie" to "SSO_SESSION=sso; HttpOnly",
                    )
                    "/v1/ping" -> jsonResponse(PING_CLIENT_JSON)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val store = MemorySessionStore()
        val sessions = manager(store)
        var completedState: SessionState? = null
        runBlocking {
            val flow = LoginFlow(sessions)
            val start = flow.start("8 999 123 45 67")
            assertThat(start).isEqualTo(LoginOutcome.Challenge("otp"))
            val second = flow.submit("1234")
            assertThat(second).isEqualTo(LoginOutcome.Challenge("password"))
            val done = flow.submit("secret")
            assertThat(done).isInstanceOf(LoginOutcome.Completed::class.java)
            val completed = done as LoginOutcome.Completed
            assertThat(completed.state.sessionId).isEqualTo("session-2")
            assertThat(completed.state.accessToken).isEqualTo("access-2")
            assertThat(sessions.authenticated).isTrue()
            assertThat(store.state).isEqualTo(completed.state)
            completedState = completed.state
        }

        val forms = transport.requestsTo("/auth/step").map { formOf(it) }
        assertThat(forms).hasSize(4)
        assertThat(forms[0]).containsExactly(
            "step", "phone",
            "phone", "+79991234567",
            "fingerprint", completedState!!.fingerprint,
        )
        assertThat(forms[1]).containsExactly("step", "otp", "otp", "1234", "token", "t1")
        assertThat(forms[2]).containsExactly("step", "password", "password", "secret", "token", "t2")
        assertThat(forms[3]).containsExactly("step", "complete")
        assertThat(store.state!!.sessionId).isEqualTo("session-2")
        assertThat(store.state!!.ssoCookies.keys).containsExactly("SSO_CONVERSATION_CSRF", "SSO_SESSION")
        assertThat(store.state!!.ssoCookies["SSO_CONVERSATION_CSRF"]).isEqualTo("csrf")
        assertThat(store.state!!.ssoCookies["SSO_SESSION"]).isEqualTo("sso")
    }

    @Test
    fun `totp step submits totpCode field`() {
        var stepCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/authorize" -> jsonResponse("""{"cid":"cid-totp"}""")
                    "/auth/step" -> when (++stepCount) {
                        1 -> jsonResponse("""{"step":"totp"}""")
                        else -> jsonResponse("""{"code":"code-totp"}""")
                    }
                    "/auth/token/mobile" -> jsonResponse(TOKEN_JSON)
                    "/v1/ping" -> jsonResponse(PING_CLIENT_JSON)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager()
        runBlocking {
            val flow = LoginFlow(sessions)
            assertThat(flow.start("+79991234567")).isEqualTo(LoginOutcome.Challenge("totp"))
            val done = flow.submit("654321")
            assertThat(done).isInstanceOf(LoginOutcome.Completed::class.java)
        }
        val forms = transport.requestsTo("/auth/step").map { formOf(it) }
        assertThat(forms[1]).containsExactly("step", "totp", "totpCode", "654321")
        assertThat(forms[1]).doesNotContainKey("totp")
    }

    @Test
    fun `complete hop is bare and its chained token is not replayed`() {
        var stepCount = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/authorize" -> jsonResponse("""{"cid":"cid-1"}""")
                    "/auth/step" -> when (++stepCount) {
                        1 -> jsonResponse("""{"step":"otp","token":"t1"}""")
                        2 -> jsonResponse("""{"step":"complete","token":"t2"}""")
                        3 -> jsonResponse("""{"step":"totp"}""")
                        else -> jsonResponse("""{"code":"code-1"}""")
                    }
                    "/auth/token/mobile" -> jsonResponse(TOKEN_JSON)
                    "/v1/ping" -> jsonResponse(PING_CLIENT_JSON)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager()
        runBlocking {
            val flow = LoginFlow(sessions)
            assertThat(flow.start("79991234567")).isEqualTo(LoginOutcome.Challenge("otp"))
            assertThat(flow.submit("1234")).isEqualTo(LoginOutcome.Challenge("totp"))
            assertThat(flow.submit("111222")).isInstanceOf(LoginOutcome.Completed::class.java)
        }
        val forms = transport.requestsTo("/auth/step").map { formOf(it) }
        assertThat(forms[2]).containsExactly("step", "complete")
        assertThat(forms[3]).containsExactly("step", "totp", "totpCode", "111222", "token", "t2")
    }

    @Test
    fun `submit before start is rejected`() {
        val sessions = manager()
        val error = assertThrows(LoginException::class.java) {
            runBlocking { LoginFlow(sessions).submit("1234") }
        }
        assertThat(error.code).isEqualTo("NO_CHALLENGE")
    }

    @Test
    fun `login error from step is surfaced`() {
        server.enqueue(jsonResponse("""{"error":"invalid_phone","error_description":"bad"}""", 400))
        val sessions = manager()
        val error = assertThrows(LoginException::class.java) {
            runBlocking {
                val flow = LoginFlow(sessions)
                flow.start("89991234567")
            }
        }
        // authorize itself answered with an error -> NO_CID/an error, but a step error must also surface
        assertThat(error).isInstanceOf(LoginException::class.java)
    }

    @Test
    fun `step error after authorize is surfaced`() {
        server.enqueue(jsonResponse("""{"cid":"cid-1"}"""))
        server.enqueue(jsonResponse("""{"error":"invalid_phone","error_description":"bad phone"}""", 400))
        val sessions = manager()
        val error = assertThrows(LoginException::class.java) {
            runBlocking {
                val flow = LoginFlow(sessions)
                flow.start("89991234567")
            }
        }
        assertThat(error.code).isEqualTo("invalid_phone")
        assertThat(error.bankMessage).isEqualTo("bad phone")
    }
}
