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
    @ColumnInfo(defaultValue = "''") val phone2: String = "",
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
    @ColumnInfo(defaultValue = "''") val currency: String = "",
    @ColumnInfo(defaultValue = "''") val createdBy: String = "",
)

@Entity(tableName = "suppliers")
data class SupplierE(
    @PrimaryKey val id: String,
    val name: String,
    val companyName: String = "",
    val phone: String = "",
    val phone2: String = "",
    val category: String = "",
    val notes: String = "",
    val creditLimit: Double? = null,
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
)

@Entity(tableName = "supplier_transactions", indices = [Index("supplierId")])
data class SupplierTxE(
    @PrimaryKey val id: String,
    val supplierId: String,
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
    @ColumnInfo(defaultValue = "''") val currency: String = "",
    @ColumnInfo(defaultValue = "''") val createdBy: String = "",
)

@Entity(tableName = "records")
data class RecE(
    @PrimaryKey val id: String,
    val kind: String,
    val data: String,
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null,
    @ColumnInfo(defaultValue = "''") val createdBy: String = "",
)

data class SupplierRow(
    val id: String,
    val name: String,
    val companyName: String,
    val phone: String,
    val phone2: String,
    val category: String,
    val notes: String,
    val creditLimit: Double?,
    val createdAt: String,
    val totalBills: Double,
    val totalPaid: Double,
    val lastActivity: String?,
) {
    val balance: Double get() = totalBills - totalPaid
}

data class SupplierTxRow(
    @Embedded val tx: SupplierTxE,
    val supplierName: String?,
    val balanceAfter: Double = 0.0,
)

const val SUPPLIER_ROWS = """
SELECT s.id AS id, s.name AS name, s.companyName AS companyName, s.phone AS phone, s.phone2 AS phone2,
  s.category AS category, s.notes AS notes, s.creditLimit AS creditLimit, s.createdAt AS createdAt,
  COALESCE(SUM(CASE WHEN t.type='SUPPLY_BILL' THEN t.amount END), 0) AS totalBills,
  COALESCE(SUM(CASE WHEN t.type='SUPPLY_PAYMENT' THEN t.amount END), 0) AS totalPaid,
  MAX(t.occurredAt) AS lastActivity
FROM suppliers s LEFT JOIN supplier_transactions t ON t.supplierId = s.id AND t.deletedAt IS NULL AND t.currency = ''
WHERE s.deletedAt IS NULL GROUP BY s.id
"""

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
    val suppliersEnabled: Boolean = true,
    val shopCode: String = "",
    @ColumnInfo(defaultValue = "0") val telegramLinked: Boolean = false,
    @ColumnInfo(defaultValue = "''") val telegramOwner: String = "",
    @ColumnInfo(defaultValue = "0") val telegramAlerts: Boolean = false,
    @ColumnInfo(defaultValue = "1") val dailyReport: Boolean = true,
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

data class CurBal(val ownerKey: String, val currency: String, val balance: Double)

data class TxRow(
    @Embedded val tx: TxE,
    val debtorName: String?,
    val balanceAfter: Double = 0.0,
)

const val DEBTOR_ROWS = """
SELECT d.id AS id, d.name AS name, d.phone AS phone, d.address AS address, d.notes AS notes,
  d.creditLimit AS creditLimit, d.createdAt AS createdAt,
  COALESCE(SUM(CASE WHEN t.type='DEBT' THEN t.amount END), 0) AS totalDebt,
  COALESCE(SUM(CASE WHEN t.type='PAYMENT' THEN t.amount END), 0) AS totalPaid,
  MAX(t.occurredAt) AS lastActivity
FROM debtors d LEFT JOIN transactions t ON t.debtorId = d.id AND t.deletedAt IS NULL AND t.currency = ''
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

    @Query("SELECT * FROM transactions WHERE debtorId = :id AND deletedAt IS NULL ORDER BY createdAt DESC LIMIT 1")
    suspend fun txOfDebtorOnce(id: String): List<TxE>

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

    @Query("SELECT t.*, d.name AS debtorName, (SELECT COALESCE(SUM(CASE WHEN x.type='DEBT' THEN x.amount ELSE -x.amount END),0) FROM transactions x WHERE x.debtorId=t.debtorId AND x.currency=t.currency AND x.deletedAt IS NULL AND x.occurredAt <= t.occurredAt) AS balanceAfter FROM transactions t LEFT JOIN debtors d ON d.id = t.debtorId WHERE t.deletedAt IS NULL AND d.deletedAt IS NULL ORDER BY t.occurredAt DESC LIMIT 200")
    fun recentTx(): Flow<List<TxRow>>

    @Query("SELECT t.*, d.name AS debtorName, (SELECT COALESCE(SUM(CASE WHEN x.type='DEBT' THEN x.amount ELSE -x.amount END),0) FROM transactions x WHERE x.debtorId=t.debtorId AND x.currency=t.currency AND x.deletedAt IS NULL AND x.occurredAt <= t.occurredAt) AS balanceAfter FROM transactions t LEFT JOIN debtors d ON d.id = t.debtorId WHERE t.deletedAt IS NOT NULL AND (d.deletedAt IS NULL) ORDER BY t.deletedAt DESC")
    fun trashedTx(): Flow<List<TxRow>>

    @Query("SELECT COALESCE(SUM(amount), 0) FROM transactions WHERE type = 'PAYMENT' AND currency = '' AND deletedAt IS NULL AND occurredAt >= :from")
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

    // أرصدة العملات الأخرى (غير عملة المحل الأساسية)
    @Query("SELECT t.debtorId AS ownerKey, t.currency AS currency, COALESCE(SUM(CASE WHEN t.type='DEBT' THEN t.amount ELSE -t.amount END),0) AS balance FROM transactions t JOIN debtors d ON d.id=t.debtorId WHERE t.deletedAt IS NULL AND d.deletedAt IS NULL AND t.currency != '' GROUP BY t.debtorId, t.currency")
    fun debtorCurBalances(): Flow<List<CurBal>>

    @Query("SELECT t.supplierId AS ownerKey, t.currency AS currency, COALESCE(SUM(CASE WHEN t.type='SUPPLY_BILL' THEN t.amount ELSE -t.amount END),0) AS balance FROM supplier_transactions t JOIN suppliers s ON s.id=t.supplierId WHERE t.deletedAt IS NULL AND s.deletedAt IS NULL AND t.currency != '' GROUP BY t.supplierId, t.currency")
    fun supplierCurBalances(): Flow<List<CurBal>>

    // ---- سجلات عامة: منتجات، مبيعات، مشتريات، مصروفات، ملاحظات ----
    @Query("SELECT * FROM records WHERE kind = :kind AND deletedAt IS NULL ORDER BY createdAt DESC")
    fun recs(kind: String): Flow<List<RecE>>

    @Query("SELECT * FROM records WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun trashedRecs(): Flow<List<RecE>>

    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun rec(id: String): RecE?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRec(r: RecE)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRecs(l: List<RecE>)

    @Query("UPDATE records SET deletedAt = :ts WHERE id = :id")
    suspend fun setRecDeleted(id: String, ts: String?)

    @Query("DELETE FROM records WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeRecs(cutoff: String)

    // ---- الموردون ----
    @Query(SUPPLIER_ROWS)
    fun supplierRows(): Flow<List<SupplierRow>>

    @Query("SELECT * FROM suppliers WHERE id = :id")
    fun supplierFlow(id: String): Flow<SupplierE?>

    @Query("SELECT * FROM suppliers WHERE id = :id")
    suspend fun supplier(id: String): SupplierE?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSupplier(s: SupplierE)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSuppliers(l: List<SupplierE>)

    @Query("UPDATE suppliers SET deletedAt = :ts WHERE id = :id")
    suspend fun setSupplierDeleted(id: String, ts: String?)

    @Query("SELECT * FROM suppliers WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun trashedSuppliers(): Flow<List<SupplierE>>

    @Query("SELECT * FROM supplier_transactions WHERE supplierId = :id AND deletedAt IS NULL ORDER BY occurredAt DESC")
    fun txOfSupplier(id: String): Flow<List<SupplierTxE>>

    @Query("SELECT * FROM supplier_transactions WHERE supplierId = :id AND deletedAt IS NOT NULL")
    suspend fun trashedSupplierTxOf(id: String): List<SupplierTxE>

    @Query("UPDATE supplier_transactions SET deletedAt = :ts WHERE supplierId = :id AND deletedAt IS NULL")
    suspend fun trashAllSupplierTxOf(id: String, ts: String)

    @Query("UPDATE supplier_transactions SET deletedAt = NULL WHERE id IN (:ids)")
    suspend fun restoreSupplierTxIds(ids: List<String>)

    @Query("UPDATE supplier_transactions SET deletedAt = :ts WHERE id = :id")
    suspend fun setSupplierTxDeleted(id: String, ts: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSupplierTx(t: SupplierTxE)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSupplierTxs(l: List<SupplierTxE>)

    @Query("SELECT t.*, s.name AS supplierName, (SELECT COALESCE(SUM(CASE WHEN x.type='SUPPLY_BILL' THEN x.amount ELSE -x.amount END),0) FROM supplier_transactions x WHERE x.supplierId=t.supplierId AND x.currency=t.currency AND x.deletedAt IS NULL AND x.occurredAt <= t.occurredAt) AS balanceAfter FROM supplier_transactions t LEFT JOIN suppliers s ON s.id = t.supplierId WHERE t.deletedAt IS NULL AND s.deletedAt IS NULL ORDER BY t.occurredAt DESC LIMIT 200")
    fun recentSupplierTx(): Flow<List<SupplierTxRow>>

    @Query("SELECT t.*, s.name AS supplierName, (SELECT COALESCE(SUM(CASE WHEN x.type='SUPPLY_BILL' THEN x.amount ELSE -x.amount END),0) FROM supplier_transactions x WHERE x.supplierId=t.supplierId AND x.currency=t.currency AND x.deletedAt IS NULL AND x.occurredAt <= t.occurredAt) AS balanceAfter FROM supplier_transactions t LEFT JOIN suppliers s ON s.id = t.supplierId WHERE t.deletedAt IS NOT NULL AND s.deletedAt IS NULL ORDER BY t.deletedAt DESC")
    fun trashedSupplierTx(): Flow<List<SupplierTxRow>>

    @Query("SELECT COUNT(*) FROM transactions WHERE deletedAt IS NULL AND occurredAt >= :from")
    fun txCountSince(from: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM supplier_transactions WHERE deletedAt IS NULL AND occurredAt >= :from")
    fun supplierTxCountSince(from: String): Flow<Int>

    @Query("DELETE FROM supplier_transactions WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeSupplierTx(cutoff: String)

    @Query("DELETE FROM suppliers WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeSuppliers(cutoff: String)

    @Query("SELECT * FROM transactions ORDER BY occurredAt")
    suspend fun allTx(): List<TxE>

    @Query("SELECT * FROM debtors")
    suspend fun allDebtors(): List<DebtorE>

    @Query("SELECT * FROM suppliers")
    suspend fun allSuppliers(): List<SupplierE>

    @Query("SELECT * FROM supplier_transactions ORDER BY occurredAt")
    suspend fun allSupplierTx(): List<SupplierTxE>
}

@Database(
    entities = [DebtorE::class, TxE::class, ShopE::class, OutboxE::class, SupplierE::class, SupplierTxE::class, RecE::class],
    version = 8,
    exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
}
