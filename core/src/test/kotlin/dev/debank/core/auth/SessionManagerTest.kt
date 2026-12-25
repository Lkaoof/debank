package dev.debank.core.auth

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.ApiException
import dev.debank.core.errors.NotAuthenticatedException
import dev.debank.core.errors.SessionExpiredException
import dev.debank.core.transport.OkHttpEngine
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class SessionManagerTest {
    private lateinit var server: MockWebServer
    private lateinit var transport: RewritingTransport

    private val now = 1_700_000_000.0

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

    private fun manager(store: SessionStore, clock: () -> Double = { now }): SessionManager {
        val sessions = SessionManager(transport, store, clock)
        runBlocking { sessions.load() }
        return sessions
    }

    private fun staleState() = testState(now).copy(mintedAt = 0.0)

    @Test
    fun `fresh session is used as-is without network calls`() {
        val store = MemorySessionStore(testState(now))
        val errors = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                errors.incrementAndGet()
                return MockResponse().setResponseCode(500)
            }
        }
        val sessions = manager(store) { now }
        val credentials = runBlocking { sessions.ensureFresh() }
        assertThat(credentials.accessToken).isEqualTo("access-1")
        assertThat(credentials.sessionId).isEqualTo("session-1")
        assertThat(credentials.deviceId).isEqualTo("DEVICE-ID")
        assertThat(errors.get()).isEqualTo(0)
    }

    @Test
    fun `stale token is refreshed once under concurrency and persisted`() {
        val store = MemorySessionStore(staleState())
        val tokenCalls = AtomicInteger()
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/token/mobile" -> {
                        tokenCalls.incrementAndGet()
                        jsonResponse(TOKEN_JSON)
                    }
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        runBlocking {
            val credentials = coroutineScope {
                (1..5).map {
                    async(Dispatchers.Default) { sessions.ensureFresh() }
                }.awaitAll()
            }
            assertThat(credentials).hasSize(5)
            assertThat(credentials.all { it.accessToken == "access-2" }).isTrue()
            assertThat(credentials.all { it.sessionId == "session-2" }).isTrue()
        }
        assertThat(tokenCalls.get()).isEqualTo(1)
        assertThat(pingCalls.get()).isEqualTo(1)
        assertThat(store.state!!.refreshToken).isEqualTo("refresh-2")
        assertThat(store.state!!.accessToken).isEqualTo("access-2")
        val refresh = transport.requestsTo("/auth/token/mobile").single()
        val refreshForm = formOf(refresh)
        assertThat(refreshForm).containsEntry("grant_type", "refresh_token")
        assertThat(refreshForm).containsEntry("refresh_token", "refresh-1")
        assertThat(refreshForm).containsEntry("device_id", "DEVICE-ID")
    }

    @Test
    fun `rejected refresh falls back to silent relogin via fingerprint`() {
        val store = MemorySessionStore(staleState())
        val tokenCalls = AtomicInteger()
        val authorizeCalls = AtomicInteger()
        val stepCalls = AtomicInteger()
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/token/mobile" -> when (tokenCalls.incrementAndGet()) {
                        1 -> jsonResponse("""{"error":"invalid_grant"}""", 400)
                        else -> jsonResponse(
                            TOKEN_JSON,
                            200,
                            "Set-Cookie" to "SSO_SESSION=sso-2; Path=/",
                        )
                    }
                    "/auth/authorize" -> {
                        authorizeCalls.incrementAndGet()
                        jsonResponse(
                            """{"cid":"cid-1"}""",
                            200,
                            "Set-Cookie" to "SSO_CONVERSATION_CSRF=csrf; Path=/",
                        )
                    }
                    "/auth/step" -> {
                        stepCalls.incrementAndGet()
                        jsonResponse("""{"code":"code-1"}""")
                    }
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val credentials = runBlocking { sessions.ensureFresh() }
        assertThat(credentials.accessToken).isEqualTo("access-2")
        assertThat(credentials.sessionId).isEqualTo("session-2")
        assertThat(credentials.cookie).isEqualTo("api_sso_id=sso-id")
        assertThat(tokenCalls.get()).isEqualTo(2)
        assertThat(authorizeCalls.get()).isEqualTo(1)
        assertThat(stepCalls.get()).isEqualTo(1)
        assertThat(pingCalls.get()).isEqualTo(1)
        assertThat(store.state!!.ssoCookies["SSO_SESSION"]).isEqualTo("sso-2")
        assertThat(store.state!!.ssoCookies["SSO_CONVERSATION_CSRF"]).isEqualTo("csrf")

        val authorize = transport.requestsTo("/auth/authorize").single()
        assertThat(authorize.headers["Cookie"]).contains("SSO_SESSION=sso")
        assertThat(authorize.headers["Cookie"]).contains("api_sso_id=sso-id")

        val step = transport.requestsTo("/auth/step").single()
        val form = formOf(step)
        assertThat(form).containsExactly(
            "step", "fingerprint",
            "fingerprint", testState().fingerprint,
        )
        assertThat(step.headers["Cookie"]).contains("SSO_CONVERSATION_CSRF=csrf")
        assertThat(step.headers["Cookie"]).contains("SSO_SESSION=sso")

        val tokenRequests = transport.requestsTo("/auth/token/mobile")
        assertThat(tokenRequests).hasSize(2)
        val exchangeForm = formOf(tokenRequests[1])
        assertThat(exchangeForm).containsEntry("grant_type", "authorization_code")
        assertThat(exchangeForm).containsEntry("code", "code-1")
        assertThat(exchangeForm).containsEntry("device_id", "DEVICE-ID")
        assertThat(tokenRequests[1].headers["Cookie"]).contains("SSO_CONVERSATION_CSRF=csrf")
    }

    @Test
    fun `dead refresh without sso cookies raises SessionExpiredException`() {
        val store = MemorySessionStore(staleState().copy(ssoCookies = emptyMap()))
        val tokenCalls = AtomicInteger()
        val authorizeCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/token/mobile" -> {
                        tokenCalls.incrementAndGet()
                        jsonResponse("""{"error":"invalid_grant"}""", 400)
                    }
                    "/auth/authorize" -> {
                        authorizeCalls.incrementAndGet()
                        jsonResponse("""{"cid":"cid-1"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val error = assertThrows(SessionExpiredException::class.java) {
            runBlocking { sessions.ensureFresh() }
        }
        assertThat(error.code).isEqualTo("invalid_grant")
        assertThat(error.status).isEqualTo(400)
        assertThat(tokenCalls.get()).isEqualTo(1)
        assertThat(authorizeCalls.get()).isEqualTo(0)
    }

    @Test
    fun `rejected code exchange during silent relogin expires the session`() {
        val store = MemorySessionStore(staleState())
        val tokenCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/token/mobile" -> when (tokenCalls.incrementAndGet()) {
                        1 -> jsonResponse("""{"error":"invalid_grant"}""", 400)
                        else -> jsonResponse("""{"error":"invalid_request"}""", 400)
                    }
                    "/auth/authorize" -> jsonResponse("""{"cid":"cid-1"}""")
                    "/auth/step" -> jsonResponse("""{"code":"code-1"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val error = assertThrows(SessionExpiredException::class.java) {
            runBlocking { sessions.ensureFresh() }
        }
        assertThat(error.code).isEqualTo("invalid_request")
        assertThat(error.status).isEqualTo(400)
        assertThat(tokenCalls.get()).isEqualTo(2)
    }

    @Test
    fun `propagation retries ping until CLIENT`() {
        val store = MemorySessionStore(staleState())
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/auth/token/mobile" -> jsonResponse(TOKEN_JSON)
                    "/v1/ping" -> when (pingCalls.incrementAndGet()) {
                        1, 2 -> jsonResponse(
                            """{"resultCode":"INSUFFICIENT_PRIVILEGES","errorMessage":"not ready"}""",
                        )
                        else -> jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val started = System.nanoTime()
        val credentials = runBlocking { sessions.ensureFresh() }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertThat(credentials.accessToken).isEqualTo("access-2")
        assertThat(pingCalls.get()).isEqualTo(3)
        assertThat(elapsedMs).isAtLeast(500L)
        assertThat(store.state!!.accessToken).isEqualTo("access-2")
    }

    @Test
    fun `ping TTL governs client-level checks`() {
        val store = MemorySessionStore(testState(now))
        var clock = now
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { clock }
        runBlocking {
            sessions.ensureClientLevel()
            sessions.ensureClientLevel()
        }
        assertThat(pingCalls.get()).isEqualTo(1)
        clock = now + 571.0
        runBlocking { sessions.ensureClientLevel() }
        assertThat(pingCalls.get()).isEqualTo(2)
        clock = now + 572.0
        runBlocking { sessions.ensureClientLevel() }
        assertThat(pingCalls.get()).isEqualTo(2)
    }

    @Test
    fun `concurrent client-level checks ping once`() {
        val store = MemorySessionStore(testState(now))
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        runBlocking {
            coroutineScope {
                (1..5).map {
                    async(Dispatchers.Default) { sessions.ensureClientLevel() }
                }.awaitAll()
            }
        }
        assertThat(pingCalls.get()).isEqualTo(1)
    }

    @Test
    fun `raiseLevel remints when ping reports a lower level`() {
        val store = MemorySessionStore(testState(now))
        val pingCalls = AtomicInteger()
        val tokenCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/v1/ping" -> when (pingCalls.incrementAndGet()) {
                        1 -> jsonResponse(ok("""{"accessLevel":"ANONYMOUS"}"""))
                        else -> jsonResponse(PING_CLIENT_JSON)
                    }
                    "/auth/token/mobile" -> {
                        tokenCalls.incrementAndGet()
                        jsonResponse(TOKEN_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val credentials = runBlocking { sessions.raiseLevel() }
        assertThat(credentials.accessToken).isEqualTo("access-2")
        assertThat(credentials.sessionId).isEqualTo("session-2")
        assertThat(tokenCalls.get()).isEqualTo(1)
        assertThat(pingCalls.get()).isEqualTo(3)
        assertThat(store.state!!.accessToken).isEqualTo("access-2")
    }

    @Test
    fun `raiseLevel with confirmed cached level does not remint`() {
        val store = MemorySessionStore(testState(now))
        val pingCalls = AtomicInteger()
        val tokenCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    "/auth/token/mobile" -> {
                        tokenCalls.incrementAndGet()
                        jsonResponse(TOKEN_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        runBlocking {
            sessions.ensureClientLevel()
            val credentials = sessions.raiseLevel(trustCached = true)
            assertThat(credentials.accessToken).isEqualTo("access-1")
        }
        assertThat(pingCalls.get()).isEqualTo(1)
        assertThat(tokenCalls.get()).isEqualTo(0)
    }

    @Test
    fun `adopt installs waits for propagation and persists`() {
        val store = MemorySessionStore()
        val pingCalls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when ((request.path ?: "").substringBefore('?')) {
                    "/v1/ping" -> {
                        pingCalls.incrementAndGet()
                        jsonResponse(PING_CLIENT_JSON)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        val sessions = manager(store) { now }
        val device = SessionState(deviceId = "D-1", fingerprint = "F-1")
        val installed = runBlocking {
            sessions.adopt(
                TokenGrant("access-9", "refresh-9", 7199, "session-9"),
                mapOf("SSO_SESSION" to "sso-9"),
                device,
            )
        }
        assertThat(installed.accessToken).isEqualTo("access-9")
        assertThat(installed.refreshToken).isEqualTo("refresh-9")
        assertThat(installed.sessionId).isEqualTo("session-9")
        assertThat(installed.ssoCookies).containsExactly("SSO_SESSION", "sso-9")
        assertThat(installed.mintedAt).isEqualTo(now)
        assertThat(store.state).isEqualTo(installed)
        assertThat(pingCalls.get()).isEqualTo(1)
        assertThat(sessions.authenticated).isTrue()
    }

    @Test
    fun `unauthenticated manager refuses calls`() {
        val store = MemorySessionStore()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(500)
        }
        val sessions = manager(store) { now }
        runBlocking { sessions.load() }
        assertThat(sessions.authenticated).isFalse()
        assertThat(sessions.state).isNull()
        val error = assertThrows(NotAuthenticatedException::class.java) {
            runBlocking { sessions.ensureFresh() }
        }
        assertThat(error.code).isEqualTo("NOT_AUTHENTICATED")
        assertThat(sessions.device().authenticated).isFalse()
    }

    @Test
    fun `load restores persisted session`() {
        val saved = testState(now)
        val store = MemorySessionStore(saved)
        val sessions = manager(store) { now }
        runBlocking { sessions.load() }
        assertThat(sessions.authenticated).isTrue()
        assertThat(sessions.state).isEqualTo(saved)
    }

    @Test
    fun `logout forgets live state and clears persisted session`() {
        val store = MemorySessionStore(testState(now))
        val sessions = manager(store) { now }
        assertThat(sessions.authenticated).isTrue()
        runBlocking { sessions.logout() }
        assertThat(sessions.authenticated).isFalse()
        assertThat(sessions.state).isNull()
        assertThat(store.state).isNull()
        val error = assertThrows(NotAuthenticatedException::class.java) {
            runBlocking { sessions.ensureFresh() }
        }
        assertThat(error.code).isEqualTo("NOT_AUTHENTICATED")
    }

    @Test
    fun `transport errors during refresh propagate`() {
        val store = MemorySessionStore(staleState())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(500).setBody("boom")
        }
        val sessions = manager(store) { now }
        val error = assertThrows(ApiException::class.java) {
            runBlocking { sessions.ensureFresh() }
        }
        assertThat(error.code).isEqualTo("HTTP_500")
    }
}
