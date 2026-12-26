package dev.debank.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "operations",
    indices = [
        Index(value = ["accountId"]),
        Index(
            value = ["effectiveTimeMs", "id"],
            orders = [Index.Order.DESC, Index.Order.DESC],
        ),
    ],
)
data class OperationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val type: String,
    val status: String,
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val categoryName: String,
    val merchant: String,
    val mcc: String,
    val cardMasked: String,
    val operationTimeMs: Long?,
    val debitingTimeMs: Long?,
    val effectiveTimeMs: Long?,
    val hasReceipt: Boolean,
    @ColumnInfo(defaultValue = "0")
    val isTransfer: Boolean,
    val rawJson: String,
    val updatedAt: Long,
)

/**
 * Lightweight list projection for Room queries that don't need [OperationEntity.rawJson].
 * Keeping the large raw payload out of list rows avoids copying it into UI state.
 */
data class OperationListRow(
    val id: String,
    val accountId: String,
    val type: String,
    val status: String,
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val categoryName: String,
    val merchant: String,
    val mcc: String,
    val cardMasked: String,
    val operationTimeMs: Long?,
    val debitingTimeMs: Long?,
    val hasReceipt: Boolean,
)
