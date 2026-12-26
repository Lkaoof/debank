package dev.debank.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.db.AccountDao
import dev.debank.app.data.db.DebankDatabase
import dev.debank.core.auth.MemorySessionStore
import dev.debank.core.auth.SessionState
import dev.debank.core.client.TBankClient
import dev.debank.core.protocol.HttpRequest
import dev.debank.core.transport.HttpEngine
import dev.debank.core.transport.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class RepositoriesTest {
    private lateinit var db: DebankDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DebankDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun client(engine: HttpEngine): TBankClient {
        val now = 1_700_000_000.0
        val state = SessionState(
            deviceId = "device-1",
            fingerprint = "{}",
            sessionId = "session-1",
            accessToken = "token-1",
            refreshToken = "refresh-1",
            mintedAt = now,
        )
        return TBankClient(
            transport = engine,
            store = MemorySessionStore(state),
            clock = { now },
            workDispatcher = Dispatchers.Unconfined,
        )
    }

    @Test
    fun `operations refresh is throttled unless forced and lists omit raw json`() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val engine = object : HttpEngine {
            override suspend fun send(request: HttpRequest): HttpResponse {
                requests += request.url
                return okResponse(
                    """[{"id":"op","account":"acc-1","type":"Debit",
                       "amount":{"value":1,"currency":{"name":"RUB"}},
                       "operationTime":{"milliseconds":1700000000000},
                       "description":"Покупка","note":"raw-secret"}]""",
                )
            }
        }
        val client = client(engine)
        client.load()
        val repository = OperationsRepository(db, client, Dispatchers.Default)

        repository.refresh()
        repository.refresh()
        assertThat(requests).hasSize(1)

        val operations = repository.observeOperations(0L, "").first()
        assertThat(operations).hasSize(1)
        assertThat(operations.single().rawJson).isEmpty()

        val detail = repository.getOperation("op")
        assertThat(detail).isNotNull()
        assertThat(detail!!.rawJson).contains("raw-secret")

        repository.refresh(force = true)
        assertThat(requests).hasSize(2)
    }

    @Test
    fun `operations concurrent refresh shares one in-flight request`() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : HttpEngine {
            override suspend fun send(request: HttpRequest): HttpResponse {
                requests += request.url
                started.complete(Unit)
                release.await()
                return okResponse(
                    """[{"id":"op","account":"acc-1","type":"Debit",
                       "amount":{"value":1,"currency":{"name":"RUB"}},
                       "operationTime":{"milliseconds":1700000000000}}]""",
                )
            }
        }
        val client = client(engine)
        client.load()
        val repository = OperationsRepository(db, client, Dispatchers.Default)

        val first = async(Dispatchers.Default) { repository.refresh() }
        started.await()
        val second = async(Dispatchers.Default) { repository.refresh() }
        delay(100)
        release.complete(Unit)
        first.await()
        second.await()

        assertThat(requests).hasSize(1)
        assertThat(repository.observeOperations(0L, "").first()).hasSize(1)
    }

    @Test
    fun `accounts refresh updates in place and deletes stale rows`() = runBlocking {
        var call = 0
        val engine = object : HttpEngine {
            override suspend fun send(request: HttpRequest): HttpResponse {
                call++
                return if (call == 1) {
                    okResponse(
                        """[{"id":"acc-1","name":"Main","accountType":"Current",
                           "currency":{"name":"RUB"},"moneyAmount":{"value":10},
                           "cards":[{"id":"card-1","ucid":"u1"}]}]""",
                    )
                } else {
                    okResponse(
                        """[{"id":"acc-2","name":"New","accountType":"Current",
                           "currency":{"name":"RUB"},"moneyAmount":{"value":20}}]""",
                    )
                }
            }
        }
        val client = client(engine)
        client.load()
        val repository = AccountsRepository(db, client, Dispatchers.Default)
        val dao: AccountDao = db.accountDao()

        repository.refresh()
        assertThat(dao.getAccounts().map { it.id }).containsExactly("acc-1")
        assertThat(dao.getCards().map { it.cardKey }).containsExactly("u1")

        repository.refresh(force = true)
        assertThat(dao.getAccounts().map { it.id }).containsExactly("acc-2")
        assertThat(dao.getCards()).isEmpty()
    }

    private fun okResponse(payload: String): HttpResponse = HttpResponse(
        status = 200,
        headers = mapOf("Content-Type" to listOf("application/json")),
        body = """{"resultCode":"OK","payload":$payload}""".toByteArray(),
    )
}
