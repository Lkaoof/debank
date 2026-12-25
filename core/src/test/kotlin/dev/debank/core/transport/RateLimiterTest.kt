package dev.debank.core.transport

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Test

class RateLimiterTest {
    @Test
    fun `spaces requests to the same host by the minimum interval`() = runBlocking {
        var now = 0L
        val slept = mutableListOf<Long>()
        val limiter = RateLimiter(
            minIntervalMillis = 1000,
            clock = { now },
            sleep = { millis ->
                slept.add(millis)
                now += millis
            },
        )
        limiter.acquire("api.t-bank-app.ru")
        limiter.acquire("api.t-bank-app.ru")
        limiter.acquire("api.t-bank-app.ru")
        assertThat(slept).containsExactly(1000L, 1000L).inOrder()
        assertThat(now).isEqualTo(2000L)
    }

    @Test
    fun `hosts are paced independently`() = runBlocking {
        var now = 0L
        val slept = mutableListOf<Long>()
        val limiter = RateLimiter(
            minIntervalMillis = 1000,
            clock = { now },
            sleep = { millis ->
                slept.add(millis)
                now += millis
            },
        )
        limiter.acquire("api.t-bank-app.ru")
        limiter.acquire("id.t-bank-app.ru")
        assertThat(slept).isEmpty()
    }

    @Test
    fun `no wait when the interval already elapsed`() = runBlocking {
        var now = 0L
        val slept = mutableListOf<Long>()
        val limiter = RateLimiter(
            minIntervalMillis = 1000,
            clock = { now },
            sleep = { millis ->
                slept.add(millis)
                now += millis
            },
        )
        limiter.acquire("host")
        now += 1500
        limiter.acquire("host")
        assertThat(slept).isEmpty()
    }

    @Test
    fun `concurrent acquires are serialized per host`() = runBlocking {
        var now = 0L
        val slept = mutableListOf<Long>()
        val limiter = RateLimiter(
            minIntervalMillis = 1000,
            clock = { now },
            sleep = { millis ->
                slept.add(millis)
                now += millis
            },
        )
        coroutineScope {
            repeat(3) {
                async {
                    limiter.acquire("host")
                }
            }
        }
        assertThat(slept).containsExactly(1000L, 1000L).inOrder()
        assertThat(now).isEqualTo(2000L)
    }
}
