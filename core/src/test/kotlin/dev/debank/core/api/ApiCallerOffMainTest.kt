package dev.debank.core.api

import com.google.common.truth.Truth.assertThat
import dev.debank.core.model.Period
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ApiCallerOffMainTest {
    @Test
    fun `parses responses and maps models on the injected work dispatcher`() = runTest {
        val dispatches = AtomicInteger()
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "debank-parse-worker").apply { isDaemon = true }
        }
        val worker = executor.asCoroutineDispatcher()
        val counting = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                worker.dispatch(context, block)
            }
        }
        try {
            TestBank(workDispatcher = counting).use { bank ->
                bank.client.load()
                bank.route { request ->
                    when (request.path) {
                        "/v1/accounts_light" -> okResponseJson(
                            """[{"id":"1","name":"Main","accountType":"Current","currency":"RUB"}]""",
                        )
                        "/v1/operations" -> okResponseJson(
                            """[{"id":"op","account":"1","type":"Debit","amount":1}]""",
                        )
                        else -> errorResponse(404, "{}")
                    }
                }

                val accounts = bank.client.accounts.all()
                assertThat(accounts).hasSize(1)
                val afterAccounts = dispatches.get()
                assertThat(afterAccounts).isAtLeast(2)

                val operations = bank.client.operations.history(
                    Period(1_767_225_600_000L, 1_767_312_000_000L),
                )
                assertThat(operations).hasSize(1)
                assertThat(dispatches.get()).isAtLeast(afterAccounts + 2)
            }
        } finally {
            worker.close()
        }
    }
}
