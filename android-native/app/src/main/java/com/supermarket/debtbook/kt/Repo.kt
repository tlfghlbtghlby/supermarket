package com.supermarket.debtbook.kt

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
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

val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shop ADD COLUMN suppliersEnabled INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE transactions ADD COLUMN createdBy TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE supplier_transactions ADD COLUMN createdBy TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE records ADD COLUMN createdBy TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shop ADD COLUMN dailyReport INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS records (id TEXT NOT NULL, kind TEXT NOT NULL, data TEXT NOT NULL, createdAt TEXT NOT NULL, updatedAt TEXT, deletedAt TEXT, PRIMARY KEY(id))")
    }
}

val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE transactions ADD COLUMN currency TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE supplier_transactions ADD COLUMN currency TEXT NOT NULL DEFAULT ''")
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
    /** صاحب المحل: تُكتب كل البيانات باسمه حتى لو أدخلها موظف (الخادم يسجّل المنفّذ بنفسه) */
    private fun owner(): String = api.ownerId ?: throw AuthException("سجّل الدخول أولاً")

    private suspend fun enqueue(tbl: String, rowId: String, op: String, payload: JsonObject) {
        dao.addOutbox(OutboxE(tbl = tbl, rowId = rowId, op = op, payload = payload.toString()))
    }

    private fun nullable(v: Double?) = if (v == null) JsonNull else JsonPrimitive(v)

    suspend fun addDebtor(name: String, phone: String, address: String, notes: String, credit: Double?, phone2: String = ""): String {
        ensureWritable()
        val id = UUID.randomUUID().toString()
        val owner = owner()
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

    suspend fun addTx(debtorId: String, type: String, amount: Double, method: String, description: String, notes: String, currency: String = "") {
        ensureWritable()
        require(amount > 0)
        val id = UUID.randomUUID().toString()
        val owner = owner()
        val now = nowIso()
        db.withTransaction {
            dao.putTx(TxE(id, debtorId, type, amount, now, description, notes, method, "", now, currency = currency, createdBy = api.userId ?: ""))
            enqueue("transactions", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("debtor_id", debtorId); put("type", type)
                put("amount", amount); put("occurred_at", now)
                putNotEmpty("payment_method", method); putNotEmpty("description", description); putNotEmpty("notes", notes)
                putNotEmpty("currency", currency)
            })
        }
        engine.onLocalWrite()
    }

    // ---------- سجلات عامة (منتجات ومبيعات ...) ----------

    suspend fun addRec(kind: String, data: JsonObject, id: String = UUID.randomUUID().toString()): String {
        ensureWritable()
        val owner = owner()
        val now = nowIso()
        db.withTransaction {
            dao.putRec(RecE(id, kind, data.toString(), now, createdBy = api.userId ?: ""))
            enqueue("records", id, "INSERT", buildJsonObject { put("id", id); put("owner_id", owner); put("kind", kind); put("data", data) })
        }
        engine.onLocalWrite()
        return id
    }

    suspend fun updateRec(id: String, data: JsonObject) {
        ensureWritable()
        db.withTransaction {
            val cur = dao.rec(id) ?: return@withTransaction
            dao.putRec(cur.copy(data = data.toString()))
            enqueue("records", id, "PATCH", buildJsonObject { put("data", data) })
        }
        engine.onLocalWrite()
    }

    suspend fun trashRec(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            dao.setRecDeleted(id, ts)
            enqueue("records", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    /** تعديل كمية منتج (سالب = نقص) داخل معاملة قائمة */
    private suspend fun bumpStock(pid: String, delta: Double) {
        val cur = dao.rec(pid) ?: return
        if (cur.deletedAt != null) return
        val o = kotlinx.serialization.json.Json.parseToJsonElement(cur.data).jsonObject
        val q = (o["qty"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
        val n = JsonObject(o + ("qty" to JsonPrimitive(q + delta)))
        dao.putRec(cur.copy(data = n.toString()))
        enqueue("records", pid, "PATCH", buildJsonObject { put("data", n) })
    }

    /** استرجاع سجل محذوف (وللفواتير يُعاد تعديل المخزون) */
    suspend fun restoreRec(id: String) {
        ensureWritable()
        db.withTransaction {
            val r = dao.rec(id) ?: return@withTransaction
            if (r.kind == "sale" || r.kind == "purchase") {
                val sign = if (r.kind == "sale") -1.0 else 1.0
                (Json.parseToJsonElement(r.data).jsonObject["items"] as? JsonArray)?.forEach { e ->
                    val i = e.jsonObject
                    val pid = (i["pid"] as? JsonPrimitive)?.content ?: ""
                    val q = (i["qty"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
                    if (pid.isNotBlank()) bumpStock(pid, sign * q)
                }
            }
            dao.setRecDeleted(id, null)
            enqueue("records", id, "PATCH", buildJsonObject { put("deleted_at", JsonNull) })
        }
        engine.onLocalWrite()
    }

    /** حذف فاتورة بيع أو شراء مع إرجاع المخزون */
    suspend fun trashInvoice(id: String) {
        ensureWritable()
        val ts = nowIso()
        db.withTransaction {
            val r = dao.rec(id) ?: return@withTransaction
            val o = Json.parseToJsonElement(r.data).jsonObject
            val sign = if (r.kind == "sale") 1.0 else -1.0
            (o["items"] as? JsonArray)?.forEach { e ->
                val i = e.jsonObject
                val pid = (i["pid"] as? JsonPrimitive)?.content ?: ""
                val q = (i["qty"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
                if (pid.isNotBlank()) bumpStock(pid, sign * q)
            }
            dao.setRecDeleted(id, ts)
            enqueue("records", id, "PATCH", buildJsonObject { put("deleted_at", ts) })
        }
        engine.onLocalWrite()
    }

    /** إنهاء فاتورة بيع: يحفظ الفاتورة وينقص المخزون، وعند البيع بالدين يسجل دين على الزبون */
    suspend fun finishSale(lines: List<CartLine>, discount: Double, customerId: String?, customerName: String, credit: Boolean, recordDebt: Boolean = true): String {
        ensureWritable()
        require(lines.isNotEmpty())
        val sum = lines.sumOf { it.price * it.qty }
        val total = (sum - discount).coerceAtLeast(0.0)
        val data = buildJsonObject {
            put("total", total); put("discount", discount); put("credit", credit)
            put("customerId", customerId ?: ""); put("customerName", customerName)
            put("items", JsonArray(lines.map { l -> buildJsonObject { put("pid", l.pid); put("name", l.name); put("price", l.price); put("qty", l.qty); put("cost", l.cost) } }))
        }
        val id = UUID.randomUUID().toString()
        val owner = owner()
        db.withTransaction {
            dao.putRec(RecE(id, "sale", data.toString(), nowIso(), createdBy = api.userId ?: ""))
            enqueue("records", id, "INSERT", buildJsonObject { put("id", id); put("owner_id", owner); put("kind", "sale"); put("data", data) })
            lines.filter { it.pid.isNotBlank() }.forEach { bumpStock(it.pid, -it.qty) }
        }
        if (recordDebt && credit && customerId != null && total > 0) addTx(customerId, "DEBT", total, "", "فاتورة بيع", "")
        engine.onLocalWrite()
        return id
    }

    /** فاتورة شراء: تزيد المخزون وتسجّل فاتورة للمورد إن اختير */
    suspend fun finishPurchase(lines: List<CartLine>, supplierId: String?, supplierName: String, paid: Double): String {
        ensureWritable()
        require(lines.isNotEmpty())
        val total = lines.sumOf { it.price * it.qty }
        val data = buildJsonObject {
            put("total", total); put("paid", paid); put("supplierId", supplierId ?: ""); put("supplierName", supplierName)
            put("items", JsonArray(lines.map { l -> buildJsonObject { put("pid", l.pid); put("name", l.name); put("price", l.price); put("qty", l.qty) } }))
        }
        val id = UUID.randomUUID().toString()
        val owner = owner()
        db.withTransaction {
            dao.putRec(RecE(id, "purchase", data.toString(), nowIso(), createdBy = api.userId ?: ""))
            enqueue("records", id, "INSERT", buildJsonObject { put("id", id); put("owner_id", owner); put("kind", "purchase"); put("data", data) })
            lines.filter { it.pid.isNotBlank() }.forEach { bumpStock(it.pid, it.qty) }
        }
        if (supplierId != null && total > 0) {
            addSupplierTx(supplierId, "SUPPLY_BILL", total, "", "فاتورة شراء", "")
            if (paid > 0) addSupplierTx(supplierId, "SUPPLY_PAYMENT", paid.coerceAtMost(total), "CASH", "دفعة عند الشراء", "")
        }
        engine.onLocalWrite()
        return id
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

    suspend fun setDailyReport(on: Boolean) {
        ensureWritable()
        val owner = owner()
        db.withTransaction {
            val cur = dao.shop() ?: return@withTransaction
            dao.putShop(cur.copy(dailyReport = on))
            enqueue("shops", owner, "PATCH", buildJsonObject { put("enable_daily_report", on) })
        }
        engine.onLocalWrite()
    }

    suspend fun setTelegramAlerts(on: Boolean) {
        ensureWritable()
        val owner = owner()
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
        val owner = owner()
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

    suspend fun addSupplierTx(supplierId: String, type: String, amount: Double, method: String, description: String, notes: String, invoice: String = "", currency: String = "") {
        ensureWritable()
        require(amount > 0)
        val id = UUID.randomUUID().toString()
        val owner = owner()
        val now = nowIso()
        db.withTransaction {
            dao.putSupplierTx(SupplierTxE(id, supplierId, type, amount, now, description, notes, method, invoice, now, currency = currency, createdBy = api.userId ?: ""))
            enqueue("supplier_transactions", id, "INSERT", buildJsonObject {
                put("id", id); put("owner_id", owner); put("supplier_id", supplierId); put("type", type)
                put("amount", amount); put("occurred_at", now)
                putNotEmpty("payment_method", method); putNotEmpty("description", description)
                putNotEmpty("notes", notes); putNotEmpty("invoice_number", invoice)
                putNotEmpty("currency", currency)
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
        val owner = owner()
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
        val owner = owner()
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

    // ---------- الأجهزة ----------
    suspend fun registerDevice(deviceId: String, name: String, info: String, reset: Boolean = false) {
        val owner = uid()
        try {
            api.insert("device_sessions", buildJsonObject {
                put("owner_id", owner); put("device_id", deviceId); put("name", name); put("device_type", "MOBILE"); put("device_info", info)
            })
        } catch (_: Exception) { /* موجود مسبقاً */ }
        try { api.patch("device_sessions", "device_id", deviceId, buildJsonObject { put("last_active_at", nowIso()); put("name", name); if (reset) put("is_terminated", false) }) } catch (_: Exception) {}
    }

    /** إيقاف/تفعيل ميزة الموردين لكل أجهزة المحل (للمالك أو الموظف المدير) */
    suspend fun setSuppliersEnabled(on: Boolean) {
        api.setSuppliersEnabled(on)
        db.withTransaction { dao.shop()?.let { dao.putShop(it.copy(suppliersEnabled = on)) } }
    }

    suspend fun devices(): List<JsonObject> =
        api.select("device_sessions", listOf("select" to "*", "deleted_at" to "is.null", "order" to "last_active_at.desc")).first.map { it.jsonObject }

    suspend fun terminateDevice(rowId: String) {
        api.patch("device_sessions", "id", rowId, buildJsonObject { put("is_terminated", true) })
    }

    /** هل أُنهيت جلسة هذا الجهاز من جهاز آخر؟ */
    suspend fun isThisDeviceTerminated(deviceId: String): Boolean = try {
        api.select("device_sessions", listOf("select" to "is_terminated", "device_id" to "eq.$deviceId")).first
            .firstOrNull()?.jsonObject?.b("is_terminated") == true
    } catch (_: Exception) { false }

    suspend fun deleteAccount(password: String) {
        api.verifyPassword(password)
        api.fn("telegram", buildJsonObject { put("action", "delete_account"); put("confirm", "DELETE"); put("password", password) }).let {
            if (it.s("error").isNotEmpty()) throw ApiException(500, "x", "تعذر حذف الحساب، حاول لاحقاً")
        }
    }

    // ---------- استعادة نسخة احتياطية ----------
    /** يعيد عدد العناصر المضافة. العناصر الموجودة أو المحذوفة في الملف تُتجاهل */
    suspend fun importBackup(text: String): Int {
        ensureWritable()
        val root = Json.parseToJsonElement(text).jsonObject
        if (root.s("app") != "debtbook") throw IllegalArgumentException("هذا الملف ليس نسخة احتياطية من التطبيق")
        val owner = owner()
        // النسخة تُسترجع فقط إلى الحساب الذي خرجت منه (حساب المحل أو حساب الموظف نفسه)
        val from = root.s("owner")
        if (from.isEmpty() || (from != owner && from != api.userId)) throw IllegalArgumentException("هذه النسخة خرجت من حساب آخر، لا يمكن استرجاعها في هذا الحساب")
        val sameAccount = true
        val map = HashMap<String, String>()
        fun nid(old: String): String = if (sameAccount) old else map.getOrPut(old) { UUID.randomUUID().toString() }
        fun arr(k: String) = (root[k] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
        var n = 0
        db.withTransaction {
            for (o in arr("customers")) {
                if (o.b("deleted")) continue
                val id = nid(o.s("id")); if (dao.debtor(id) != null) continue
                val cl = o.d("creditLimit")
                dao.putDebtor(DebtorE(id, o.s("name"), o.s("phone"), o.s("address"), o.s("notes"), cl, nowIso(), phone2 = o.s("phone2")))
                enqueue("debtors", id, "INSERT", buildJsonObject {
                    put("id", id); put("owner_id", owner); put("name", o.s("name"))
                    putNotEmpty("phone", o.s("phone")); putNotEmpty("phone2", o.s("phone2")); putNotEmpty("address", o.s("address")); putNotEmpty("notes", o.s("notes"))
                    if (cl != null) put("credit_limit", cl)
                }); n++
            }
            for (o in arr("customerTransactions")) {
                if (o.b("deleted")) continue
                val id = nid(o.s("id")); val did = nid(o.s("customerId"))
                if (dao.debtor(did) == null) continue
                val amt = o.d("amount") ?: continue
                val date = o.s("date").ifEmpty { nowIso() }
                dao.putTx(TxE(id, did, o.s("type"), amt, date, o.s("description"), o.s("notes"), o.s("method"), "", nowIso()))
                enqueue("transactions", id, "INSERT", buildJsonObject {
                    put("id", id); put("owner_id", owner); put("debtor_id", did); put("type", o.s("type")); put("amount", amt); put("occurred_at", date)
                    putNotEmpty("payment_method", o.s("method")); putNotEmpty("description", o.s("description")); putNotEmpty("notes", o.s("notes"))
                }); n++
            }
            for (o in arr("suppliers")) {
                if (o.b("deleted")) continue
                val id = nid(o.s("id")); if (dao.supplier(id) != null) continue
                val cl = o.d("creditLimit")
                dao.putSupplier(SupplierE(id, o.s("name"), o.s("company"), o.s("phone"), o.s("phone2"), o.s("category"), o.s("notes"), cl, nowIso()))
                enqueue("suppliers", id, "INSERT", buildJsonObject {
                    put("id", id); put("owner_id", owner); put("name", o.s("name"))
                    putNotEmpty("company_name", o.s("company")); putNotEmpty("phone", o.s("phone")); putNotEmpty("phone2", o.s("phone2"))
                    putNotEmpty("category", o.s("category")); putNotEmpty("notes", o.s("notes"))
                    if (cl != null) put("credit_limit", cl)
                }); n++
            }
            for (o in arr("supplierTransactions")) {
                if (o.b("deleted")) continue
                val id = nid(o.s("id")); val sid = nid(o.s("supplierId"))
                if (dao.supplier(sid) == null) continue
                val amt = o.d("amount") ?: continue
                val date = o.s("date").ifEmpty { nowIso() }
                dao.putSupplierTx(SupplierTxE(id, sid, o.s("type"), amt, date, o.s("description"), o.s("notes"), o.s("method"), "", nowIso()))
                enqueue("supplier_transactions", id, "INSERT", buildJsonObject {
                    put("id", id); put("owner_id", owner); put("supplier_id", sid); put("type", o.s("type")); put("amount", amt); put("occurred_at", date)
                    putNotEmpty("payment_method", o.s("method")); putNotEmpty("description", o.s("description")); putNotEmpty("notes", o.s("notes"))
                }); n++
            }
        }
        engine.onLocalWrite()
        return n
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
        CrashLog.install(this)
        Push.ensureChannel(this)
        prefs = Prefs(this)
        db = Room.databaseBuilder(this, AppDb::class.java, "debtbook.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build()
        engine = SyncEngine(this, api, db)
        repo = Repo(db, api, engine)
        realtime = RealtimeTrigger(api) { engine.kick() }
        SyncScheduler.schedulePeriodic(this)
        NetworkWatcher(this) { engine.kick() }.start()
        if (api.userId != null) engine.kick()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { kotlinx.coroutines.delay(6000); try { CrashLog.flush(this@App) } catch (_: Throwable) { } }
    }
}
