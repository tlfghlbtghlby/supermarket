package com.supermarket.debtbook.kt

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class SyncState(
    val running: Boolean = false,
    val lastSyncAt: Long? = null,
    val offline: Boolean = false,
    val error: String? = null,
)

data class LicenseInfo(val plan: String = "", val expiresAt: String? = null, val known: Boolean = false, val active: Boolean = true, val daysLeft: Long? = null)

class SyncEngine(private val ctx: Context, private val api: Api, private val db: AppDb) {
    private val dao = db.dao()
    private val prefs = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncLock = Mutex()
    private val trigger = Channel<Unit>(Channel.CONFLATED)
    private val forceFlag = AtomicBoolean(false)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(SyncState(lastSyncAt = prefs.getLong("last", 0L).takeIf { it > 0 }))
    val state: StateFlow<SyncState> = _state
    private val _license = MutableStateFlow(readLicense())
    val license: StateFlow<LicenseInfo> = _license

    init {
        scope.launch {
            for (u in trigger) {
                val force = forceFlag.getAndSet(false)
                runSync(force)
            }
        }
        scope.launch {
            while (isActive) {
                delay(60_000)
                refreshLicenseState()
            }
        }
    }

    /** طلب مزامنة فوري (يُدمج مع الطلبات المتتالية). force = زر المزامنة: يعيد محاولة كل ما فشل سابقاً */
    fun kick(force: Boolean = false) {
        if (force) forceFlag.set(true)
        trigger.trySend(Unit)
    }

    /** يُستدعى بعد أي حفظ محلي */
    fun onLocalWrite() {
        kick()
        SyncScheduler.enqueueNow(ctx)
    }

    /** للعمل الخلفي: مزامنة واحدة وانتظار نتيجتها */
    suspend fun syncOnce(force: Boolean): Boolean = runSync(force)

    private suspend fun runSync(force: Boolean): Boolean {
        if (api.userId == null) return false
        return syncLock.withLock {
            _state.update { it.copy(running = true) }
            var ok = false
            try {
                if (force) dao.retryFailed()
                if (api.isEmployee && !api.refreshEmployee()) { api.signOut(); throw AuthException("تم إيقاف حسابك، تواصل مع صاحب المحل") }
                push()
                pull()
                loadLicense()
                purgeOldTrash()
                val now = System.currentTimeMillis()
                prefs.edit().putLong("last", now).apply()
                _state.update { it.copy(lastSyncAt = now, offline = false, error = null) }
                ok = true
            } catch (e: IOException) {
                _state.update { it.copy(offline = true, error = null) }
            } catch (e: AuthException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: ApiException) {
                _state.update { it.copy(error = friendlyError(e)) }
            } catch (e: Exception) {
                _state.update { it.copy(error = "تعذرت المزامنة، ستُعاد المحاولة تلقائياً") }
            } finally {
                _state.update { it.copy(running = false) }
            }
            ok
        }
    }

    // ---------- الرفع ----------
    private suspend fun push() {
        for (op in dao.pendingOps()) {
            val body = json.parseToJsonElement(op.payload).jsonObject
            try {
                when (op.op) {
                    "INSERT" -> {
                        api.insert(op.tbl, body)
                        if (op.tbl == "transactions") notifyTelegram(op.rowId)
                    }
                    else -> api.patch(op.tbl, if (op.tbl == "shops") "owner_id" else "id", op.rowId, body)
                }
                dao.deleteOp(op.seq)
            } catch (e: ApiException) {
                if (e.permanent) dao.markFailed(op.seq, e.pg ?: e.http.toString()) else throw e
            }
        }
    }

    private suspend fun notifyTelegram(txId: String) {
        try {
            val sh = dao.shop()
            if (sh != null && sh.telegramLinked && sh.telegramAlerts) {
                api.fn("telegram", buildJsonObject { put("action", "notify"); put("tx_id", txId) })
            }
        } catch (_: Exception) {
        }
    }

    // ---------- السحب (تغييرات فقط) ----------
    private suspend fun pull() {
        pullShop()
        pullTable("debtors") { rows, skip ->
            dao.putDebtors(rows.filter { it.s("id") !in skip }.map {
                DebtorE(
                    id = it.s("id"), name = it.s("name"), phone = it.s("phone"), address = it.s("address"),
                    notes = it.s("notes"), creditLimit = it.d("credit_limit"),
                    createdAt = normTs(it.s("created_at")) ?: nowIso(),
                    updatedAt = normTs(it.sn("updated_at")), deletedAt = normTs(it.sn("deleted_at")),
                    phone2 = it.s("phone2"),
                )
            })
        }
        pullTable("suppliers") { rows, skip ->
            dao.putSuppliers(rows.filter { it.s("id") !in skip }.map {
                SupplierE(
                    id = it.s("id"), name = it.s("name"), companyName = it.s("company_name"), phone = it.s("phone"),
                    phone2 = it.s("phone2"), category = it.s("category"), notes = it.s("notes"), creditLimit = it.d("credit_limit"),
                    createdAt = normTs(it.s("created_at")) ?: nowIso(),
                    updatedAt = normTs(it.sn("updated_at")), deletedAt = normTs(it.sn("deleted_at")),
                )
            })
        }
        pullTable("supplier_transactions") { rows, skip ->
            dao.putSupplierTxs(rows.filter { it.s("id") !in skip }.map {
                SupplierTxE(
                    id = it.s("id"), supplierId = it.s("supplier_id"), type = it.s("type"), amount = it.d("amount") ?: 0.0,
                    occurredAt = normTs(it.s("occurred_at")) ?: nowIso(), description = it.s("description"),
                    notes = it.s("notes"), paymentMethod = it.s("payment_method"), invoiceNumber = it.s("invoice_number"), currency = it.s("currency"),
                    createdBy = it.s("created_by"),
                    createdAt = normTs(it.s("created_at")) ?: nowIso(),
                    updatedAt = normTs(it.sn("updated_at")), deletedAt = normTs(it.sn("deleted_at")),
                )
            })
        }
        pullTable("records") { rows, skip ->
            dao.putRecs(rows.filter { it.s("id") !in skip }.map {
                RecE(
                    id = it.s("id"), kind = it.s("kind"), data = (it["data"] ?: JsonObject(emptyMap())).toString(),
                    createdBy = it.s("created_by"),
                    createdAt = normTs(it.s("created_at")) ?: nowIso(),
                    updatedAt = normTs(it.sn("updated_at")), deletedAt = normTs(it.sn("deleted_at")),
                )
            })
        }
        pullTable("transactions") { rows, skip ->
            dao.putTxs(rows.filter { it.s("id") !in skip }.map {
                TxE(
                    id = it.s("id"), debtorId = it.s("debtor_id"), type = it.s("type"), amount = it.d("amount") ?: 0.0,
                    occurredAt = normTs(it.s("occurred_at")) ?: nowIso(), description = it.s("description"),
                    notes = it.s("notes"), paymentMethod = it.s("payment_method"), invoiceNumber = it.s("invoice_number"), currency = it.s("currency"),
                    createdBy = it.s("created_by"),
                    createdAt = normTs(it.s("created_at")) ?: nowIso(),
                    updatedAt = normTs(it.sn("updated_at")), deletedAt = normTs(it.sn("deleted_at")),
                )
            })
        }
    }

    private suspend fun pullShop() {
        val uid = api.ownerId ?: return
        val (rows, _) = api.select("shops", listOf("select" to "*", "owner_id" to "eq.$uid"))
        val r = rows.firstOrNull()?.jsonObject ?: return
        if (uid in dao.outboxRowIds("shops")) return
        dao.putShop(
            ShopE(
                ownerId = uid, storeName = r.s("store_name"), ownerName = r.s("owner_name"), phone = r.s("phone"),
                address = r.s("address"), currency = r.s("currency").ifEmpty { "دينار عراقي" },
                whatsappMessage = r.s("whatsapp_message"), strictCreditLimit = r.b("strict_credit_limit"),
                shopCode = r.s("shop_code"), suppliersEnabled = r.sn("suppliers_enabled")?.let { it == "true" } ?: true,
                telegramLinked = r.s("telegram_chat_id").isNotEmpty(),
                telegramOwner = r.s("telegram_owner_name"),
                telegramAlerts = r.b("enable_telegram_alerts"),
                dailyReport = r.sn("enable_daily_report")?.let { it == "true" } ?: true,
            )
        )
    }

    private suspend fun pullTable(table: String, apply: suspend (List<JsonObject>, Set<String>) -> Unit) {
        val cursor = prefs.getString("cur_$table", null)
        val overlapStart = cursor?.let { parseInstant(it)?.minus(120, ChronoUnit.SECONDS)?.toString() }
        var lastTs: String? = null
        var lastId: String? = null
        var maxInstant: Instant? = parseInstant(cursor)
        var maxTs: String? = cursor
        while (true) {
            val q = mutableListOf("select" to "*", "order" to "updated_at.asc,id.asc", "limit" to PAGE.toString())
            if (lastTs != null) q += "or" to "(updated_at.gt.$lastTs,and(updated_at.eq.$lastTs,id.gt.$lastId))"
            else if (overlapStart != null) q += "updated_at" to "gte.$overlapStart"
            val (arr, _) = api.select(table, q)
            if (arr.isEmpty()) break
            val rows = arr.map { it.jsonObject }
            apply(rows, dao.outboxRowIds(table).toSet())
            val last = rows.last()
            lastTs = normTs(last.s("updated_at"))
            lastId = last.s("id")
            val inst = parseInstant(lastTs)
            if (inst != null && (maxInstant == null || inst.isAfter(maxInstant))) { maxInstant = inst; maxTs = lastTs }
            if (rows.size < PAGE) break
        }
        if (maxTs != null) prefs.edit().putString("cur_$table", maxTs).apply()
    }

    private suspend fun purgeOldTrash() {
        val cutoff = Instant.now().minus(Config.TRASH_DAYS, ChronoUnit.DAYS).toString()
        dao.purgeTx(cutoff)
        dao.purgeDebtors(cutoff)
        dao.purgeSupplierTx(cutoff)
        dao.purgeSuppliers(cutoff)
        dao.purgeRecs(cutoff)
    }

    // ---------- الاشتراك ----------
    private fun readLicense(): LicenseInfo {
        val lp = ctx.getSharedPreferences("license", Context.MODE_PRIVATE)
        if (!lp.contains("known")) return LicenseInfo()
        return computeLicense(lp.getString("plan", "") ?: "", lp.getString("exp", null))
    }

    private fun computeLicense(plan: String, exp: String?): LicenseInfo {
        val e = parseInstant(exp)
        if (e == null) return LicenseInfo(plan, exp, true, true, null)
        val left = e.toEpochMilli() - api.serverNow()
        return LicenseInfo(plan, exp, true, left > 0, if (left > 0) (left + 86_399_999L) / 86_400_000L else 0L)
    }

    fun refreshLicenseState() { _license.value = readLicense() }

    private suspend fun loadLicense() {
        val (rows, headers) = api.select("licenses", listOf("select" to "plan,expires_at"))
        headers.getDate("Date")?.let { api.serverOffsetMs = it.time - System.currentTimeMillis() }
        val r = rows.firstOrNull()?.jsonObject ?: return
        ctx.getSharedPreferences("license", Context.MODE_PRIVATE).edit()
            .putBoolean("known", true).putString("plan", r.s("plan")).putString("exp", normTs(r.sn("expires_at"))).apply()
        _license.value = readLicense()
    }

    fun resetForNewAccount() {
        prefs.edit().clear().apply()
        ctx.getSharedPreferences("license", Context.MODE_PRIVATE).edit().clear().apply()
        _state.value = SyncState()
        _license.value = LicenseInfo()
    }

    companion object { const val PAGE = 500 }
}

/** إشارة التغييرات الحية: لا تحمل بيانات، فقط تطلب سحباً فورياً */
class RealtimeTrigger(private val api: Api, private val onChange: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var debounce: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var backoff = 3_000L
            while (isActive) {
                val tok = api.accessTokenOrNull()
                if (tok == null) { delay(15_000); continue }
                val closed = CompletableDeferred<Unit>()
                var ws: WebSocket? = null
                try {
                    val req = Request.Builder().url(api.realtimeUrl()).build()
                    ws = api.http.newWebSocket(req, object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            val tables = listOf("debtors", "transactions", "shops", "suppliers", "supplier_transactions", "records")
                            val join = buildJsonObject {
                                put("topic", "realtime:public")
                                put("event", "phx_join")
                                put("ref", "1")
                                put("payload", buildJsonObject {
                                    put("access_token", tok)
                                    put("config", buildJsonObject {
                                        put("postgres_changes", kotlinx.serialization.json.JsonArray(tables.map { t ->
                                            buildJsonObject { put("event", "*"); put("schema", "public"); put("table", t) }
                                        }))
                                    })
                                })
                            }
                            webSocket.send(join.toString())
                        }

                        override fun onMessage(webSocket: WebSocket, text: String) {
                            if (text.contains("\"postgres_changes\"") && !text.contains("phx_reply")) fire()
                        }

                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(Unit) }
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(Unit) }
                    })
                    val hb = launch {
                        while (isActive) {
                            delay(25_000)
                            ws?.send("""{"topic":"phoenix","event":"heartbeat","payload":{},"ref":"hb"}""")
                        }
                    }
                    val renew = launch { delay(50 * 60_000L); ws?.close(1000, "renew") }
                    closed.await()
                    hb.cancel(); renew.cancel()
                    backoff = 3_000L
                } catch (e: Exception) {
                    // نحاول مجدداً
                } finally {
                    try { ws?.cancel() } catch (_: Exception) {}
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }
    }

    private fun fire() {
        debounce?.cancel()
        debounce = scope.launch { delay(400); onChange() }
    }

    fun stop() { job?.cancel(); job = null; debounce?.cancel() }
}

object SyncScheduler {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** عمل خلفي يضمن الرفع حتى لو أُغلق التطبيق قبل عودة الإنترنت */
    fun enqueueNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE, req)
    }

    fun schedulePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as App
        if (app.api.userId == null) return Result.success()
        return if (app.engine.syncOnce(false)) Result.success() else Result.retry()
    }
}

/** عند رجوع الإنترنت نزامن فوراً */
class NetworkWatcher(ctx: Context, private val onAvailable: () -> Unit) {
    private val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun start() {
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { onAvailable() }
            })
        } catch (_: Exception) {
        }
    }
}
