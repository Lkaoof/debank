package dev.debank.app.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.toView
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
class OperationDaoTest {
    private lateinit var db: DebankDatabase
    private lateinit var dao: OperationDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, DebankDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.operationDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun operation(
        id: String,
        effectiveTimeMs: Long?,
        description: String = "Покупка",
        categoryName: String = "Прочее",
        merchant: String = "Магазин",
        type: String = "Debit",
        isTransfer: Boolean = false,
        rawJson: String = """{"id":"$id"}""",
    ) = OperationEntity(
        id = id,
        accountId = "acc-1",
        type = type,
        status = "COMPLETED",
        amountMinor = 100L,
        currency = "RUB",
        description = description,
        categoryName = categoryName,
        merchant = merchant,
        mcc = "",
        cardMasked = "",
        operationTimeMs = effectiveTimeMs,
        debitingTimeMs = null,
        effectiveTimeMs = effectiveTimeMs,
        hasReceipt = false,
        isTransfer = isTransfer,
        rawJson = rawJson,
        updatedAt = 1L,
    )

    @Test
    fun `list query applies start boundary, ordering, limit and omits raw json`() {
        runBlocking {
            dao.upsertOperations(
                listOf(
                    operation("a", 1_000L, rawJson = """{"secret":"raw-a"}"""),
                    operation("b", 1_000L, rawJson = """{"secret":"raw-b"}"""),
                    operation("c", 2_000L, rawJson = """{"secret":"raw-c"}"""),
                    operation("d", 999L),
                    operation("null", null),
                ),
            )

            val rows = dao.observeOperationsSince(1_000L).first()
            assertThat(rows.map { it.id }).containsExactly("c", "b", "a").inOrder()
            val view = rows.last().toView()
            assertThat(view.rawJson).isEmpty()
            assertThat(view.timeMs).isEqualTo(1_000L)

            val recent = dao.observeRecentOperations(1_000L, 2).first()
            assertThat(recent.map { it.id }).containsExactly("c", "b").inOrder()

            val detail = dao.getById("a")
            assertThat(detail?.rawJson).isEqualTo("""{"secret":"raw-a"}""")
        }
    }

    @Test
    fun `search query matches description, merchant and category only`() {
        runBlocking {
            dao.upsertOperations(
                listOf(
                    operation("desc", 2_000L, description = "Кофе с собой"),
                    operation("merchant", 1_000L, merchant = "кофейня"),
                    operation("category", 500L, categoryName = "Кофейни"),
                    operation("raw", 900L, rawJson = """{"description":"кофе"}"""),
                    operation("old", 100L, description = "Кофе"),
                ),
            )

            val found = dao.observeOperationsSearch(500L, "кофе").first()
            assertThat(found.map { it.id }).containsExactly("desc", "merchant", "category").inOrder()
            assertThat(dao.observeOperationsSearch(500L, "с собой").first().map { it.id })
                .containsExactly("desc")
            assertThat(dao.observeOperationsSearch(500L, "кофе").first().map { it.id })
                .doesNotContain("old")
        }
    }

    @Test
    fun `transfer query uses stored flag within requested window`() {
        runBlocking {
            dao.upsertOperations(
                listOf(
                    operation("t1", 5_000L, isTransfer = true),
                    operation("t2", 4_000L, isTransfer = true),
                    operation("plain", 6_000L, rawJson = """{"workflowType":"TinkoffInner"}"""),
                    operation("old", 100L, isTransfer = true),
                ),
            )

            val transfers = dao.observeTransferOperationsSince(1_000L).first()
            assertThat(transfers.map { it.id }).containsExactly("t1", "t2").inOrder()
        }
    }

    @Test
    fun `upsert replaces changed rows and account stale rows can be deleted`() {
        runBlocking {
            val accounts = db.accountDao()
            accounts.upsertAccounts(
                listOf(
                    AccountEntity("acc-1", "Main", "Current", "Active", "RUB", 100L, null, null, 0, 1L),
                    AccountEntity("acc-2", "Old", "Current", "Active", "RUB", 50L, null, null, 1, 1L),
                ),
            )
            accounts.upsertCards(
                listOf(
                    CardEntity("card-1", "acc-1", "id1", null, "Main", "", "Active", "MIR", false, 0, 1L),
                    CardEntity("card-2", "acc-2", "id2", null, "Old", "", "Active", "MIR", false, 1, 1L),
                ),
            )
            accounts.deleteAccountsByIds(listOf("acc-2"))
            accounts.deleteCardsByKeys(listOf("card-2"))
            assertThat(accounts.getAccounts().map { it.id }).containsExactly("acc-1")
            assertThat(accounts.getCards().map { it.cardKey }).containsExactly("card-1")
        }
    }
}
