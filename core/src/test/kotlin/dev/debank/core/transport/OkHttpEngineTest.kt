package dev.debank.core.transport

import com.google.common.truth.Truth.assertThat
import dev.debank.core.errors.TransportException
import dev.debank.core.protocol.HttpRequest
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class OkHttpEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var engine: OkHttpEngine

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        engine = OkHttpEngine()
    }

    @After
    fun tearDown() {
        engine.close()
        server.shutdown()
    }

    @Test
    fun `GET returns status body and multi-value headers`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Set-Cookie", "a=1; Path=/")
                .addHeader("Set-Cookie", "b=2; Path=/")
                .addHeader("Content-Type", "application/json")
                .setBody("""{"resultCode":"OK","payload":{"x":1}}"""),
        )
        val response = engine.send(
            HttpRequest(
                method = "GET",
                url = server.url("/v1/test?sessionid=abc&x=1").toString(),
                headers = mapOf("Accept" to "application/json", "Authorization" to "Bearer token"),
            ),
        )
        assertThat(response.status).isEqualTo(200)
        assertThat(response.isSuccessful).isTrue()
        assertThat(response.body.decodeToString()).contains("\"resultCode\":\"OK\"")
        assertThat(response.headerValues("Set-Cookie")).containsExactly("a=1; Path=/", "b=2; Path=/").inOrder()
        assertThat(response.headerValues("content-type")).containsExactly("application/json")
        val recorded = server.takeRequest()
        assertThat(recorded.method).isEqualTo("GET")
        assertThat(recorded.getHeader("Accept")).isEqualTo("application/json")
        assertThat(recorded.getHeader("Authorization")).isEqualTo("Bearer token")
        assertThat(recorded.getHeader("Cookie")).isNull()
    }

    @Test
    fun `POST sends body and non-2xx status is returned as-is`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setBody("not found"),
        )
        val body = "step=complete".encodeToByteArray()
        val response = engine.send(
            HttpRequest(
                method = "POST",
                url = server.url("/auth/step?cid=1").toString(),
                headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                body = body,
            ),
        )
        assertThat(response.status).isEqualTo(404)
        assertThat(response.isSuccessful).isFalse()
        assertThat(response.body.decodeToString()).isEqualTo("not found")
        val recorded = server.takeRequest()
        assertThat(recorded.method).isEqualTo("POST")
        assertThat(recorded.body.readUtf8()).isEqualTo("step=complete")
        assertThat(recorded.getHeader("Content-Type")).isEqualTo("application/x-www-form-urlencoded")
    }

    @Test
    fun `POST with empty body still sends a valid request`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val response = engine.send(HttpRequest("POST", server.url("/empty").toString()))
        assertThat(response.status).isEqualTo(200)
        val recorded = server.takeRequest()
        assertThat(recorded.method).isEqualTo("POST")
        assertThat(recorded.body.readUtf8()).isEmpty()
    }

    @Test
    fun `IO failures become redacted TransportException`() {
        val failing = OkHttpClient.Builder()
            .addInterceptor(
                object : Interceptor {
                    override fun intercept(chain: Interceptor.Chain): Response {
                        throw IOException("failed https://api.t-bank-app.ru/x?sessionid=super-secret&code=1234")
                    }
                },
            )
            .build()
        val failingEngine = OkHttpEngine(failing)
        try {
            val error = assertThrows(TransportException::class.java) {
                runBlocking {
                    failingEngine.send(HttpRequest("GET", "https://api.t-bank-app.ru/x?sessionid=super-secret"))
                }
            }
            assertThat(error.message).contains("IOException")
            assertThat(error.message).contains("sessionid=***")
            assertThat(error.message).contains("code=***")
            assertThat(error.message).doesNotContain("super-secret")
            assertThat(error.message).doesNotContain("1234")
            assertThat(error.cause).isInstanceOf(IOException::class.java)
        } finally {
            failingEngine.close()
        }
    }

    @Test
    fun `connection failure to a closed port becomes TransportException`() {
        val port = server.port
        server.shutdown()
        try {
            val error = assertThrows(TransportException::class.java) {
                runBlocking {
                    engine.send(HttpRequest("GET", "http://127.0.0.1:$port/closed"))
                }
            }
            assertThat(error.message).isNotEmpty()
        } finally {
            server = MockWebServer()
            server.start()
        }
    }

    @Test
    fun `rate limiter is consulted once per request`() = runBlocking {
        var acquires = 0
        val limiter = RateLimiter(
            minIntervalMillis = 1000,
            clock = { 0L },
            sleep = { acquires++ },
        )
        val limited = OkHttpEngine(rateLimiter = limiter)
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            limited.send(HttpRequest("GET", server.url("/a").toString()))
            limited.send(HttpRequest("GET", server.url("/b").toString()))
            assertThat(acquires).isEqualTo(1)
        } finally {
            limited.close()
        }
    }
}
