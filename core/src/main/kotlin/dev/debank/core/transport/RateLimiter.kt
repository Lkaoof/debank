package dev.debank.core.transport

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-host request pacing. Calls for the same host are serialized by a mutex
 * and spaced at least [minIntervalMillis] apart (default: at most one request
 * per second per host).
 */
class RateLimiter(
    val minIntervalMillis: Long = 1000,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private class Gate {
        val mutex = Mutex()
        var lastMillis: Long? = null
    }

    private val gates = ConcurrentHashMap<String, Gate>()

    suspend fun acquire(host: String) {
        if (minIntervalMillis <= 0) return
        val gate = gates.computeIfAbsent(host.lowercase()) { Gate() }
        gate.mutex.withLock {
            val last = gate.lastMillis
            if (last != null) {
                val wait = minIntervalMillis - (clock() - last)
                if (wait > 0) sleep(wait)
            }
            gate.lastMillis = clock()
        }
    }
}
