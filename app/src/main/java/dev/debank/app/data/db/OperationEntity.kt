package dev.debank.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "operations",
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["operationTimeMs"]),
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
    val hasReceipt: Boolean,
    val rawJson: String,
    val updatedAt: Long,
)
