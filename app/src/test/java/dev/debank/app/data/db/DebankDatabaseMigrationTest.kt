package dev.debank.app.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.debank.app.data.payments.PaymentAttemptKind
import dev.debank.app.data.payments.PaymentAttemptStatus
import dev.debank.app.data.payments.toPaymentAttempt
import dev.debank.app.data.payments.toPaymentAttemptEntity
import dev.debank.app.data.toView
import kotlinx.coroutines.Dispatchers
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
class DebankDatabaseMigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(DebankDatabase.NAME)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DebankDatabase.NAME)
    }

    @Test
    fun `migration 2 to 3 backfills effective time and transfer flag and swaps index`() =
        runBlocking(Dispatchers.IO) {
            createVersion2Database()

            val db = DebankDatabase.build(context)
            try {
                val operations = db.operationDao().getAll().associateBy { it.id }
                assertThat(operations.keys)
                    .containsExactly("transfer-label", "transfer-raw", "credit", "plain", "debit-only")

                val label = operations.getValue("transfer-label")
                assertThat(label.effectiveTimeMs).isEqualTo(10_000L)
                assertThat(label.isTransfer).isTrue()

                val raw = operations.getValue("transfer-raw")
                assertThat(raw.effectiveTimeMs).isEqualTo(9_000L)
                assertThat(raw.isTransfer).isTrue()

                assertThat(operations.getValue("credit").isTransfer).isFalse()
                assertThat(operations.getValue("plain").isTransfer).isFalse()
                assertThat(operations.getValue("debit-only").effectiveTimeMs).isEqualTo(5_000L)

                val rows = db.operationDao().observeOperationsSince(9_000L).first()
                assertThat(rows.map { it.id }).containsExactly("transfer-label", "transfer-raw")
                assertThat(rows.first().toView().timeMs).isEqualTo(10_000L)

                val transfers = db.operationDao().observeTransferOperationsSince(0L).first()
                assertThat(transfers.map { it.id })
                    .containsExactly("transfer-label", "transfer-raw")
                    .inOrder()

                val indexes = mutableListOf<String>()
                db.openHelper.readableDatabase
                    .query("SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='operations'")
                    .use { cursor ->
                        while (cursor.moveToNext()) indexes += cursor.getString(0)
                    }
                assertThat(indexes).contains("index_operations_effectiveTimeMs_id")
                assertThat(indexes).doesNotContain("index_operations_operationTimeMs")
                assertThat(indexes).contains("index_operations_accountId")
            } finally {
                db.close()
            }
        }

    @Test
    fun `migration 3 to 4 preserves attempts with transfer default and round-trips qr`() =
        runBlocking(Dispatchers.IO) {
            createVersion3Database()

            val db = DebankDatabase.build(context)
            try {
                val tableSql = mutableListOf<String>()
                db.openHelper.readableDatabase
                    .query("SELECT sql FROM sqlite_master WHERE type='table' AND name='payment_attempts'")
                    .use { cursor ->
                        while (cursor.moveToNext()) tableSql += cursor.getString(0)
                    }
                assertThat(tableSql.single()).contains("`kind` TEXT NOT NULL DEFAULT 'transfer'")

                val legacy = db.paymentAttemptDao().get("legacy-key")
                assertThat(legacy).isNotNull()
                assertThat(legacy!!.kind).isEqualTo("transfer")
                assertThat(legacy.status).isEqualTo("completed")
                assertThat(legacy.recipientLabel).isEqualTo("Старый получатель")
                assertThat(legacy.amountMinor).isEqualTo(15_000L)
                assertThat(legacy.totalMinor).isEqualTo(15_100L)
                assertThat(legacy.toPaymentAttempt().kind).isEqualTo(PaymentAttemptKind.TRANSFER)

                val qr = legacy.toPaymentAttempt().copy(
                    key = "qr-key",
                    kind = PaymentAttemptKind.QR,
                    status = PaymentAttemptStatus.AWAITING_CONFIRMATION,
                )
                db.paymentAttemptDao().upsert(qr.toPaymentAttemptEntity())
                val qrRow = db.paymentAttemptDao().get("qr-key")!!
                assertThat(qrRow.kind).isEqualTo("qr")
                val mapped = qrRow.toPaymentAttempt()
                assertThat(mapped.kind).isEqualTo(PaymentAttemptKind.QR)
                assertThat(mapped.status).isEqualTo(PaymentAttemptStatus.AWAITING_CONFIRMATION)
            } finally {
                db.close()
            }
        }

    private fun createVersion3Database() {
        createVersion2Database()
        val path = context.getDatabasePath(DebankDatabase.NAME)
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE `operations` ADD COLUMN `effectiveTimeMs` INTEGER")
            db.execSQL(
                "ALTER TABLE `operations` ADD COLUMN `isTransfer` INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "UPDATE `operations` SET `effectiveTimeMs` = COALESCE(`operationTimeMs`, `debitingTimeMs`)",
            )
            db.execSQL("DROP INDEX IF EXISTS `index_operations_operationTimeMs`")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_operations_effectiveTimeMs_id` " +
                    "ON `operations` (`effectiveTimeMs` DESC, `id` DESC)",
            )
            db.execSQL(
                "INSERT INTO `payment_attempts` (`key`, `created_at_ms`, `updated_at_ms`, " +
                    "`status`, `recipient_label`, `recipient_phone`, `provider`, " +
                    "`source_account_id`, `source_account_name`, `amount_minor`, " +
                    "`commission_minor`, `total_minor`, `currency`, `pay_parameters_json`, " +
                    "`payment_id`, `pending_ticket`, `pending_initial_operation`, " +
                    "`pending_confirmation_type`, `pending_code_length`, " +
                    "`confirm_attempts_used`, `last_error`) VALUES ('legacy-key', 1, 2, " +
                    "'completed', 'Старый получатель', '+79990001122', 'p2p-anybank', " +
                    "'acc-1', 'Дебетовая', 15000, 100, 15100, 'RUB', " +
                    "'{\"provider\":\"p2p-anybank\"}', 'pay-1', '', '', '', 0, 0, '')",
            )
            db.version = 3
        }
    }

    private fun createVersion2Database() {
        val path = context.getDatabasePath(DebankDatabase.NAME)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL(
                "CREATE TABLE `accounts` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`accountType` TEXT NOT NULL, `status` TEXT NOT NULL, `currency` TEXT NOT NULL, " +
                    "`balanceMinor` INTEGER, `creditLimitMinor` INTEGER, `debtMinor` INTEGER, " +
                    "`sortOrder` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE `cards` (`cardKey` TEXT NOT NULL, `accountId` TEXT NOT NULL, " +
                    "`id` TEXT NOT NULL, `ucid` TEXT, `name` TEXT NOT NULL, " +
                    "`maskedNumber` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                    "`paymentSystem` TEXT NOT NULL, `isVirtual` INTEGER NOT NULL, " +
                    "`sortOrder` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`cardKey`))",
            )
            db.execSQL("CREATE INDEX `index_cards_accountId` ON `cards` (`accountId`)")
            db.execSQL(
                "CREATE TABLE `operations` (`id` TEXT NOT NULL, `accountId` TEXT NOT NULL, " +
                    "`type` TEXT NOT NULL, `status` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, " +
                    "`currency` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                    "`categoryName` TEXT NOT NULL, `merchant` TEXT NOT NULL, `mcc` TEXT NOT NULL, " +
                    "`cardMasked` TEXT NOT NULL, `operationTimeMs` INTEGER, " +
                    "`debitingTimeMs` INTEGER, `hasReceipt` INTEGER NOT NULL, " +
                    "`rawJson` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX `index_operations_accountId` ON `operations` (`accountId`)")
            db.execSQL(
                "CREATE INDEX `index_operations_operationTimeMs` ON `operations` (`operationTimeMs`)",
            )
            db.execSQL(
                "CREATE TABLE `sync_state` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                    "PRIMARY KEY(`key`))",
            )
            db.execSQL(
                "CREATE TABLE `payment_attempts` (`key` TEXT NOT NULL, " +
                    "`created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, " +
                    "`status` TEXT NOT NULL, `recipient_label` TEXT NOT NULL, " +
                    "`recipient_phone` TEXT NOT NULL, `provider` TEXT NOT NULL, " +
                    "`source_account_id` TEXT NOT NULL, `source_account_name` TEXT NOT NULL, " +
                    "`amount_minor` INTEGER NOT NULL, `commission_minor` INTEGER NOT NULL, " +
                    "`total_minor` INTEGER NOT NULL, `currency` TEXT NOT NULL, " +
                    "`pay_parameters_json` TEXT NOT NULL, `payment_id` TEXT NOT NULL, " +
                    "`pending_ticket` TEXT NOT NULL, `pending_initial_operation` TEXT NOT NULL, " +
                    "`pending_confirmation_type` TEXT NOT NULL, " +
                    "`pending_code_length` INTEGER NOT NULL, " +
                    "`confirm_attempts_used` INTEGER NOT NULL, `last_error` TEXT NOT NULL, " +
                    "PRIMARY KEY(`key`))",
            )
            insertV2Operation(
                db,
                id = "transfer-label",
                type = "Debit",
                description = "Исходящий перевод",
                operationTime = 10_000L,
                debitingTime = 9_500L,
                rawJson = "{}",
            )
            insertV2Operation(
                db,
                id = "transfer-raw",
                type = "Debit",
                description = "Оплата",
                operationTime = null,
                debitingTime = 9_000L,
                rawJson = """{"workflowType":"TinkoffInner"}""",
            )
            insertV2Operation(
                db,
                id = "credit",
                type = "Credit",
                description = "Перевод",
                operationTime = 8_000L,
                debitingTime = null,
                rawJson = "{}",
            )
            insertV2Operation(
                db,
                id = "plain",
                type = "Debit",
                description = "Покупка",
                operationTime = 7_000L,
                debitingTime = null,
                rawJson = "{}",
            )
            insertV2Operation(
                db,
                id = "debit-only",
                type = "Debit",
                description = "Покупка",
                operationTime = null,
                debitingTime = 5_000L,
                rawJson = "{}",
            )
            db.version = 2
        }
    }

    private fun insertV2Operation(
        db: SQLiteDatabase,
        id: String,
        type: String,
        description: String,
        operationTime: Long?,
        debitingTime: Long?,
        rawJson: String,
    ) {
        db.execSQL(
            "INSERT INTO operations (id, accountId, type, status, amountMinor, currency, " +
                "description, categoryName, merchant, mcc, cardMasked, operationTimeMs, " +
                "debitingTimeMs, hasReceipt, rawJson, updatedAt) " +
                "VALUES (?, 'acc-1', ?, 'COMPLETED', 100, 'RUB', ?, '', '', '', '', ?, ?, 0, ?, 1)",
            arrayOf<Any?>(id, type, description, operationTime, debitingTime, rawJson),
        )
    }
}
