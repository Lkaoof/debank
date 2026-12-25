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
    version = 2,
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

        fun build(context: Context): DebankDatabase =
            Room.databaseBuilder(context.applicationContext, DebankDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
