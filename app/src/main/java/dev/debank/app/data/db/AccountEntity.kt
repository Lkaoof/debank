package dev.debank.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val accountType: String,
    val status: String,
    val currency: String,
    val balanceMinor: Long?,
    val creditLimitMinor: Long?,
    val debtMinor: Long?,
    val sortOrder: Int,
    val updatedAt: Long,
)
