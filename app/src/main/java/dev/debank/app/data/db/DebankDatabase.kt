package dev.debank.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.debank.app.data.payments.PaymentAttemptDao
import dev.debank.app.data.payments.PaymentAttemptEntity

@Database(
    entities = [
        AccountEntity::class,
        CardEntity::class,
        OperationEntity::class,
        SyncStateEntity::class,
        PaymentAttemptEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class DebankDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    abstract fun operationDao(): OperationDao

    abstract fun syncDao(): SyncDao

    abstract fun paymentAttemptDao(): PaymentAttemptDao

    companion object {
        const val NAME = "debank.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `payment_attempts` (
                        `key` TEXT NOT NULL,
                        `created_at_ms` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `recipient_label` TEXT NOT NULL,
                        `recipient_phone` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `source_account_id` TEXT NOT NULL,
                        `source_account_name` TEXT NOT NULL,
                        `amount_minor` INTEGER NOT NULL,
                        `commission_minor` INTEGER NOT NULL,
                        `total_minor` INTEGER NOT NULL,
                        `currency` TEXT NOT NULL,
                        `pay_parameters_json` TEXT NOT NULL,
                        `payment_id` TEXT NOT NULL,
                        `pending_ticket` TEXT NOT NULL,
                        `pending_initial_operation` TEXT NOT NULL,
                        `pending_confirmation_type` TEXT NOT NULL,
                        `pending_code_length` INTEGER NOT NULL,
                        `confirm_attempts_used` INTEGER NOT NULL,
                        `last_error` TEXT NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `operations` ADD COLUMN `effectiveTimeMs` INTEGER")
                db.execSQL(
                    "ALTER TABLE `operations` ADD COLUMN `isTransfer` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE `operations` SET `effectiveTimeMs` = COALESCE(`operationTimeMs`, `debitingTimeMs`)",
                )
                db.execSQL(
                    """
                    UPDATE `operations` SET `isTransfer` = 1
                    WHERE `type` = 'Debit' AND (
                        `description` LIKE '%еревод%' OR `description` LIKE '%ЕРЕВОД%'
                        OR `categoryName` LIKE '%еревод%' OR `categoryName` LIKE '%ЕРЕВОД%'
                        OR `merchant` LIKE '%еревод%' OR `merchant` LIKE '%ЕРЕВОД%'
                        OR `description` LIKE '%сбп%' OR `description` LIKE '%СБП%'
                        OR `categoryName` LIKE '%сбп%' OR `categoryName` LIKE '%СБП%'
                        OR `merchant` LIKE '%сбп%' OR `merchant` LIKE '%СБП%'
                        OR LOWER(`description`) LIKE '%p2p%'
                        OR LOWER(`categoryName`) LIKE '%p2p%'
                        OR LOWER(`merchant`) LIKE '%p2p%'
                        OR LOWER(`rawJson`) LIKE '%"workflowtype"%'
                        OR LOWER(`rawJson`) LIKE '%"pointertype"%'
                        OR LOWER(`rawJson`) LIKE '%"p2p-anybank"%'
                        OR LOWER(`rawJson`) LIKE '%"tinkoffinner"%'
                    )
                    """.trimIndent(),
                )
                db.execSQL("DROP INDEX IF EXISTS `index_operations_operationTimeMs`")
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_operations_effectiveTimeMs_id`
                    ON `operations` (`effectiveTimeMs` DESC, `id` DESC)
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `payment_attempts` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'transfer'",
                )
            }
        }

        fun build(context: Context): DebankDatabase =
            Room.databaseBuilder(context.applicationContext, DebankDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
