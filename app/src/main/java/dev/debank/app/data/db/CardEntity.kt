package dev.debank.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "cards",
    indices = [Index(value = ["accountId"])],
)
data class CardEntity(
    @PrimaryKey val cardKey: String,
    val accountId: String,
    val id: String,
    val ucid: String?,
    val name: String,
    val maskedNumber: String,
    val status: String,
    val paymentSystem: String,
    val isVirtual: Boolean,
    val sortOrder: Int,
    val updatedAt: Long,
)
