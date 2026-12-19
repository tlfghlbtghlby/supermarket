package com.supermarket.debtbook.kt

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "debtors")
data class DebtorE(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val notes: String = "",
    val creditLimit: Double? = null,
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
)

@Entity(tableName = "transactions", indices = [Index("debtorId")])
data class TxE(
    @PrimaryKey val id: String,
    val debtorId: String,
    val type: String,
    val amount: Double,
    val occurredAt: String,
    val description: String = "",
    val notes: String = "",
    val paymentMethod: String = "",
    val invoiceNumber: String = "",
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
)

@Entity(tableName = "shop")
data class ShopE(
    @PrimaryKey val ownerId: String,
    val storeName: String = "",
    val ownerName: String = "",
    val phone: String = "",
    val address: String = "",
    val currency: String = "دينار عراقي",
    val whatsappMessage: String = "",
    val strictCreditLimit: Boolean = false,
    val shopCode: String = "",
    @ColumnInfo(defaultValue = "0") val telegramLinked: Boolean = false,
    @ColumnInfo(defaultValue = "''") val telegramOwner: String = "",
    @ColumnInfo(defaultValue = "0") val telegramAlerts: Boolean = false,
)

@Entity(tableName = "outbox")
data class OutboxE(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val tbl: String,
    val rowId: String,
    val op: String,
    val payload: String,
    val failed: Boolean = false,
    val error: String? = null,
)

data class DebtorRow(
    val id: String,
    val name: String,
    val phone: String,
    val address: String,
    val notes: String,
    val creditLimit: Double?,
    val createdAt: String,
    val totalDebt: Double,
    val totalPaid: Double,
    val lastActivity: String?,
) {
    val balance: Double get() = totalDebt - totalPaid
    val overLimit: Boolean get() = creditLimit != null && creditLimit > 0 && balance > creditLimit
}

data class TxRow(
    @Embedded val tx: TxE,
    val debtorName: String?,
)

const val DEBTOR_ROWS = """
SELECT d.id AS id, d.name AS name, d.phone AS phone, d.address AS address, d.notes AS notes,
  d.creditLimit AS creditLimit, d.createdAt AS createdAt,
  COALESCE(SUM(CASE WHEN t.type='DEBT' THEN t.amount END), 0) AS totalDebt,
  COALESCE(SUM(CASE WHEN t.type='PAYMENT' THEN t.amount END), 0) AS totalPaid,
  MAX(t.occurredAt) AS lastActivity
FROM debtors d LEFT JOIN transactions t ON t.debtorId = d.id AND t.deletedAt IS NULL
WHERE d.deletedAt IS NULL GROUP BY d.id
"""

@Dao
interface AppDao {
    @Query(DEBTOR_ROWS)
    fun debtorRows(): Flow<List<DebtorRow>>

    @Query("SELECT * FROM debtors WHERE id = :id")
    fun debtorFlow(id: String): Flow<DebtorE?>

    @Query("SELECT * FROM debtors WHERE id = :id")
    suspend fun debtor(id: String): DebtorE?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDebtor(d: DebtorE)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDebtors(l: List<DebtorE>)

    @Query("UPDATE debtors SET deletedAt = :ts WHERE id = :id")
    suspend fun setDebtorDeleted(id: String, ts: String?)

    @Query("SELECT * FROM debtors WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun trashedDebtors(): Flow<List<DebtorE>>

    @Query("SELECT * FROM transactions WHERE debtorId = :id AND deletedAt IS NULL ORDER BY occurredAt DESC")
    fun txOfDebtor(id: String): Flow<List<TxE>>

    @Query("SELECT * FROM transactions WHERE debtorId = :id AND deletedAt IS NOT NULL")
    suspend fun trashedTxOf(id: String): List<TxE>

    @Query("UPDATE transactions SET deletedAt = :ts WHERE debtorId = :id AND deletedAt IS NULL")
    suspend fun trashAllTxOf(id: String, ts: String)

    @Query("UPDATE transactions SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreTxIds(ids: List<String>)

    @Query("UPDATE transactions SET deletedAt = :ts WHERE id = :id")
    suspend fun setTxDeleted(id: String, ts: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTx(t: TxE)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putTxs(l: List<TxE>)

    @Query("SELECT t.*, d.name AS debtorName FROM transactions t LEFT JOIN debtors d ON d.id = t.debtorId WHERE t.deletedAt IS NULL AND d.deletedAt IS NULL ORDER BY t.occurredAt DESC LIMIT 60")
    fun recentTx(): Flow<List<TxRow>>

    @Query("SELECT t.*, d.name AS debtorName FROM transactions t LEFT JOIN debtors d ON d.id = t.debtorId WHERE t.deletedAt IS NOT NULL AND (d.deletedAt IS NULL) ORDER BY t.deletedAt DESC")
    fun trashedTx(): Flow<List<TxRow>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM transactions WHERE type = 'PAYMENT' AND deletedAt IS NULL AND occurredAt >= :from")
    fun paidSince(from: String): Flow<Double>

    @Query("SELECT * FROM shop LIMIT 1")
    fun shopFlow(): Flow<ShopE?>

    @Query("SELECT * FROM shop LIMIT 1")
    suspend fun shop(): ShopE?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putShop(s: ShopE)

    @Insert
    suspend fun addOutbox(o: OutboxE)

    @Query("SELECT * FROM outbox WHERE failed = 0 ORDER BY seq ASC")
    suspend fun pendingOps(): List<OutboxE>

    @Query("DELETE FROM outbox WHERE seq = :seq")
    suspend fun deleteOp(seq: Long)

    @Query("UPDATE outbox SET failed = 1, error = :err WHERE seq = :seq")
    suspend fun markFailed(seq: Long, err: String)

    @Query("UPDATE outbox SET failed = 0, error = NULL WHERE failed = 1")
    suspend fun retryFailed()

    @Query("SELECT COUNT(*) FROM outbox WHERE failed = 0")
    fun pendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE failed = 1")
    fun failedCount(): Flow<Int>

    @Query("SELECT rowId FROM outbox WHERE tbl = :tbl")
    suspend fun outboxRowIds(tbl: String): List<String>

    @Query("DELETE FROM transactions WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeTx(cutoff: String)

    @Query("DELETE FROM debtors WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeDebtors(cutoff: String)
}

@Database(
    entities = [DebtorE::class, TxE::class, ShopE::class, OutboxE::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
}
