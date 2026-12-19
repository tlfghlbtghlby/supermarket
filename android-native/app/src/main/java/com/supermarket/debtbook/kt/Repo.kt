package com.supermarket.debtbook.kt

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shop ADD COLUMN telegramLinked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE shop ADD COLUMN telegramOwner TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE shop ADD COLUMN telegramAlerts INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE debtors ADD COLUMN phone2 TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE TABLE IF NOT EXISTS suppliers (id TEXT NOT NULL, name TEXT NOT NULL, companyName TEXT NOT NULL, phone TEXT NOT NULL, phone2 TEXT NOT NULL, category TEXT NOT NULL, notes TEXT NOT NULL, creditLimit REAL, createdAt TEXT NOT NULL, updatedAt TEXT, deletedAt TEXT, PRIMARY KEY(id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS supplier_transactions (id TEXT NOT NULL, supplierId TEXT NOT NULL, type TEXT NOT NULL, amount REAL NOT NULL, occurredAt TEXT NOT NULL, description TEXT NOT NULL, notes TEXT NOT NULL, paymentMethod TEXT NOT NULL, invoiceNumber TEXT NOT NULL, createdAt TEXT NOT NULL, updatedAt TEXT, deletedAt TEXT, PRIMARY KEY(id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_supplier_transactions_supplierId ON supplier_transactions (supplierId)")
    }
}

class ReadOnlyException : Exception("انتهت فترة الاشتراك، التطبيق بوضع المعاينة فقط حتى يتم التجديد")

class Repo(val db: AppDb, private val api: Api, private val engine: SyncEngine) {
    val dao = db.dao()

    private fun ensureWritable() {
        if (!engine.license.value.active) throw ReadOnlyException()
    }

    private fun uid(): String = api.userId ?: throw AuthException("سجّل الدخول أولاً")

    private suspend fun enqueue(tbl: String, rowId: String, op: String, payload: JsonObject) {
        dao.addOutbox(OutboxE(tbl = tbl, rowId = rowId, op = op, payload = payload.toString()))
    }

    private fun nullable(v: Double?) = if (v == null) JsonNull else JsonPrimitive(v)

    suspend fun addDebtor(name: String, phone: String, address: String, notes: String, credit: Double?, phone2: String = ""): String {
        ensureWritable()
        val id = UUID.randomUUID().toString()
        val owner = uid()
        db.withTransaction {
            dao.putDebtor(DebtorE(id, name, phone, address, notes, credit, nowIso(), phone2 = phone2))
            enqueue("debtors", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("name", name)
                putNotEmpty("phone", phone); putNotEmpty("phone2", phone2); putNotEmpty("address", address); putNotEmpty("notes", notes)
                if (credit != null) put("credit_limit", credit)
            })
        }
        engine.onLocalWrite()
        return id
    }

    suspend fun updateDebtor(id: String, name: String, phone: String, address: String, notes: String, credit: Double?, phone2: String = "") {
        ensureWritable()
        db.withTransaction {
            val cur = dao.debtor(id) ?: return@withTransaction
            dao.putDebtor(cur.copy(name = name, phone = phone, phone2 = phone2, address = address, notes = notes, creditLimit = credit))
            enqueue("debtors", id, "PATCH", buildJsonObject {
                put("name", name); put("phone", phone); put("phone2", phone2); put("address", address); put("notes", notes)
                put("credit_limit", nullable(credit))
            })
        }
        engine.onLocalWrite()
    }

    /** نقل الزبون إلى السلة (الخادم ينقل حركاته معه بنفس الوقت) */
    suspend fun trashDebtor(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            dao.setDebtorDeleted(id, ts)
            dao.trashAllTxOf(id, ts)
            enqueue("debtors", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    suspend fun restoreDebtor(id: String) {
        ensureWritable()
        db.withTransaction {
            val d = dao.debtor(id) ?: return@withTransaction
            val dt = parseInstant(d.deletedAt)
            val same = dao.trashedTxOf(id).filter { dt != null && parseInstant(it.deletedAt) == dt }.map { it.id }
            if (same.isNotEmpty()) dao.restoreTxIds(same)
            dao.setDebtorDeleted(id, null)
            enqueue("debtors", id, "PATCH", buildJsonObject { put("deleted_at", JsonNull) })
        }
        engine.onLocalWrite()
    }

    suspend fun addTx(debtorId: String, type: String, amount: Double, method: String, description: String, notes: String) {
        ensureWritable()
        require(amount > 0)
        val id = UUID.randomUUID().toString()
        val owner = uid()
        val now = nowIso()
        db.withTransaction {
            dao.putTx(TxE(id, debtorId, type, amount, now, description, notes, method, "", now))
            enqueue("transactions", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("debtor_id", debtorId); put("type", type)
                put("amount", amount); put("occurred_at", now)
                putNotEmpty("payment_method", method); putNotEmpty("description", description); putNotEmpty("notes", notes)
            })
        }
        engine.onLocalWrite()
    }

    suspend fun trashTx(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            dao.setTxDeleted(id, ts)
            enqueue("transactions", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    suspend fun restoreTx(id: String) {
        ensureWritable()
        db.withTransaction {
            dao.setTxDeleted(id, null)
            enqueue("transactions", id, "PATCH", buildJsonObject { put("deleted_at", JsonNull) })
        }
        engine.onLocalWrite()
    }

    suspend fun setTelegramAlerts(on: Boolean) {
        ensureWritable()
        val owner = uid()
        db.withTransaction {
            val cur = dao.shop() ?: return@withTransaction
            dao.putShop(cur.copy(telegramAlerts = on))
            enqueue("shops", owner, "PATCH", buildJsonObject { put("enable_telegram_alerts", on) })
        }
        engine.onLocalWrite()
    }

    suspend fun telegramLinkCode(): String = api.fn("telegram", buildJsonObject { put("action", "link_code") }).s("code")

    suspend fun telegramUnlink() {
        api.fn("telegram", buildJsonObject { put("action", "unlink") })
        engine.kick(true)
    }

    // ---------------- الموردون ----------------
    suspend fun addSupplier(name: String, company: String, phone: String, phone2: String, category: String, notes: String, credit: Double?): String {
        ensureWritable()
        val id = UUID.randomUUID().toString()
        val owner = uid()
        db.withTransaction {
            dao.putSupplier(SupplierE(id, name, company, phone, phone2, category, notes, credit, nowIso()))
            enqueue("suppliers", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("name", name)
                putNotEmpty("company_name", company); putNotEmpty("phone", phone); putNotEmpty("phone2", phone2)
                putNotEmpty("category", category); putNotEmpty("notes", notes)
                if (credit != null) put("credit_limit", credit)
            })
        }
        engine.onLocalWrite()
        return id
    }

    suspend fun updateSupplier(id: String, name: String, company: String, phone: String, phone2: String, category: String, notes: String, credit: Double?) {
        ensureWritable()
        db.withTransaction {
            val cur = dao.supplier(id) ?: return@withTransaction
            dao.putSupplier(cur.copy(name = name, companyName = company, phone = phone, phone2 = phone2, category = category, notes = notes, creditLimit = credit))
            enqueue("suppliers", id, "PATCH", buildJsonObject {
                put("name", name); put("company_name", company); put("phone", phone); put("phone2", phone2)
                put("category", category); put("notes", notes); put("credit_limit", nullable(credit))
            })
        }
        engine.onLocalWrite()
    }

    suspend fun trashSupplier(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            dao.setSupplierDeleted(id, ts)
            dao.trashAllSupplierTxOf(id, ts)
            enqueue("suppliers", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    suspend fun restoreSupplier(id: String) {
        ensureWritable()
        db.withTransaction {
            val d = dao.supplier(id) ?: return@withTransaction
            val dt = parseInstant(d.deletedAt)
            val same = dao.trashedSupplierTxOf(id).filter { dt != null && parseInstant(it.deletedAt) == dt }.map { it.id }
            if (same.isNotEmpty()) dao.restoreSupplierTxIds(same)
            dao.setSupplierDeleted(id, null)
            enqueue("suppliers", id, "PATCH", buildJsonObject { put("deleted_at", JsonNull) })
        }
        engine.onLocalWrite()
    }

    suspend fun addSupplierTx(supplierId: String, type: String, amount: Double, method: String, description: String, notes: String, invoice: String = "") {
        ensureWritable()
        require(amount > 0)
        val id = UUID.randomUUID().toString()
        val owner = uid()
        val now = nowIso()
        db.withTransaction {
            dao.putSupplierTx(SupplierTxE(id, supplierId, type, amount, now, description, notes, method, invoice, now))
            enqueue("supplier_transactions", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("supplier_id", supplierId); put("type", type)
                put("amount", amount); put("occurred_at", now)
                putNotEmpty("payment_method", method); putNotEmpty("description", description)
                putNotEmpty("notes", notes); putNotEmpty("invoice_number", invoice)
            })
        }
        engine.onLocalWrite()
    }

    suspend fun trashSupplierTx(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            dao.setSupplierTxDeleted(id, ts)
            enqueue("supplier_transactions", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    suspend fun restoreSupplierTx(id: String) {
        ensureWritable()
        db.withTransaction {
            dao.setSupplierTxDeleted(id, null)
            enqueue("supplier_transactions", id, "PATCH", buildJsonObject { put("deleted_at", JsonNull) })
        }
        engine.onLocalWrite()
    }

    suspend fun updateShopInfo(ownerName: String, phone: String, address: String, storeName: String, currency: String) {
        ensureWritable()
        val owner = uid()
        db.withTransaction {
            val cur = dao.shop() ?: ShopE(ownerId = owner)
            dao.putShop(cur.copy(ownerName = ownerName, phone = phone, address = address, storeName = storeName, currency = currency))
            enqueue("shops", owner, "PATCH", buildJsonObject {
                put("owner_name", ownerName); put("phone", phone); put("address", address)
                put("store_name", storeName); put("currency", currency)
            })
        }
        engine.onLocalWrite()
    }

    suspend fun updateShop(storeName: String, currency: String, strict: Boolean, whatsappMessage: String) {
        ensureWritable()
        val owner = uid()
        db.withTransaction {
            val cur = dao.shop() ?: ShopE(ownerId = owner)
            dao.putShop(cur.copy(storeName = storeName, currency = currency, strictCreditLimit = strict, whatsappMessage = whatsappMessage))
            enqueue("shops", owner, "PATCH", buildJsonObject {
                put("store_name", storeName); put("currency", currency)
                put("strict_credit_limit", strict); put("whatsapp_message", whatsappMessage)
            })
        }
        engine.onLocalWrite()
    }
}

class App : Application() {
    lateinit var api: Api
    lateinit var db: AppDb
    lateinit var engine: SyncEngine
    lateinit var repo: Repo
    lateinit var realtime: RealtimeTrigger
    lateinit var prefs: Prefs

    override fun onCreate() {
        super.onCreate()
        api = Api(this)
        prefs = Prefs(this)
        db = Room.databaseBuilder(this, AppDb::class.java, "debtbook.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        engine = SyncEngine(this, api, db)
        repo = Repo(db, api, engine)
        realtime = RealtimeTrigger(api) { engine.kick() }
        SyncScheduler.schedulePeriodic(this)
        NetworkWatcher(this) { engine.kick() }.start()
        if (api.userId != null) engine.kick()
    }
}
