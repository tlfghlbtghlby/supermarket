package com.supermarket.debtbook.kt

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/** واتساب داخلي: المحل يربط رقمه كجهاز مرتبط، والتطبيق يرسل الرسائل تلقائياً من رقمه */
object WaManager {
    val linked = MutableStateFlow(false)
    val connected = MutableStateFlow(false)
    val pairCode = MutableStateFlow<String?>(null)
    val queued = MutableStateFlow(0)
    val lastError = MutableStateFlow<String?>(null)

    private var inited = false
    private var qrSignal: CompletableDeferred<Unit>? = null
    @Volatile var pairing = false

    private val listener = object : wa.Listener {
        override fun onQR(code: String) { qrSignal?.complete(Unit) }
        override fun onState(state: String) {
            if (state.startsWith("log:")) {
                if (pairing) {
                    val raw = state.removePrefix("log:")
                    lastError.value = if (raw.contains("websocket", true) || raw.contains("EOF", true) || raw.contains("closed", true)) {
                        pairCode.value = null
                        "انقطع الاتصال بواتساب قبل اكتمال الربط. تأكد من الرقم مع رمز الدولة (العراق 964) ثم اضغط «الحصول على رمز الربط» من جديد.\n" + raw.takeLast(60)
                    } else raw.take(140)
                }
                return
            }
            when (state) {
                "connected" -> { connected.value = true; linked.value = wa.Wa.isLinked(); if (linked.value) { pairCode.value = null; pairing = false } }
                "paired" -> { linked.value = true; pairCode.value = null; pairing = false; lastError.value = null }
                "disconnected" -> connected.value = false
                "loggedout" -> { linked.value = false; connected.value = false }
            }
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        if (inited) return
        wa.Wa.init(File(ctx.filesDir, "wa.db").path, listener)
        inited = true
        linked.value = wa.Wa.isLinked()
        queued.value = queue(ctx).size
    }

    // ---------- الربط ----------
    suspend fun pair(ctx: Context, phone: String): String = withContext(Dispatchers.IO) {
        init(ctx)
        lastError.value = null
        pairing = true
        start(ctx) // خدمة بالخلفية تُبقي التطبيق حياً أثناء إدخال الرمز في واتساب
        try { wa.Wa.connectForPair() } catch (e: Exception) { pairing = false; throw IllegalStateException("تعذر الاتصال بواتساب، تأكد من الإنترنت") }
        val code = try { wa.Wa.pairPhone(phone) } catch (e: Exception) { pairing = false; throw IllegalStateException("رفض واتساب الرقم، تأكد منه مع رمز الدولة") }
        pairCode.value = code
        code
    }

    fun cancelPair() { pairing = false; pairCode.value = null; try { wa.Wa.disconnect() } catch (_: Exception) { } }

    suspend fun unlink(ctx: Context) = withContext(Dispatchers.IO) {
        init(ctx)
        try { wa.Wa.logout() } catch (_: Exception) { }
        linked.value = false; connected.value = false
        ctx.stopService(Intent(ctx, WaService::class.java))
    }

    suspend fun connectIfLinked(ctx: Context) = withContext(Dispatchers.IO) {
        init(ctx)
        if (wa.Wa.isLinked() && !wa.Wa.isConnected()) try { wa.Wa.connect() } catch (e: Exception) { lastError.value = e.message }
    }

    // ---------- طابور الرسائل (يبقى محفوظاً حتى لو أُغلق التطبيق) ----------
    private fun sp(ctx: Context) = ctx.getSharedPreferences("waq", Context.MODE_PRIVATE)

    @Synchronized
    fun queue(ctx: Context): MutableList<JsonObject> =
        try { Json.parseToJsonElement(sp(ctx).getString("q", "[]") ?: "[]").jsonArray.map { it.jsonObject }.toMutableList() } catch (_: Exception) { mutableListOf() }

    @Synchronized
    private fun save(ctx: Context, l: List<JsonObject>) {
        sp(ctx).edit().putString("q", JsonArray(l).toString()).apply()
        queued.value = l.size
    }

    @Synchronized
    fun enqueue(ctx: Context, phone: String, text: String) {
        val l = queue(ctx)
        l += buildJsonObject { put("phone", whatsappNumber(phone)); put("text", text); put("tries", 0) }
        save(ctx, l)
        start(ctx)
    }

    @Synchronized
    fun peek(ctx: Context): JsonObject? = queue(ctx).firstOrNull()

    @Synchronized
    fun done(ctx: Context) { val l = queue(ctx); if (l.isNotEmpty()) { l.removeAt(0); save(ctx, l) } }

    @Synchronized
    fun failed(ctx: Context): Boolean {
        val l = queue(ctx)
        if (l.isEmpty()) return false
        val m = l[0]
        val t = (m.d("tries") ?: 0.0).toInt() + 1
        if (t >= 5) { l.removeAt(0); save(ctx, l); return true }
        l[0] = buildJsonObject { put("phone", m.s("phone")); put("text", m.s("text")); put("tries", t) }
        save(ctx, l)
        return false
    }


    /** يجلب طلبات الإرسال التي وصلت من الموقع أو من جهاز آخر، ويضعها في طابور هذا الهاتف */
    suspend fun pullCloud(ctx: Context) {
        val api = (ctx.applicationContext as App).api
        if (api.userId == null) return
        val (rows, _) = api.select("wa_outbox", listOf("select" to "id,phone,text", "status" to "eq.pending", "created_at" to "gte.${java.time.Instant.now().minusSeconds(3 * 86400)}", "order" to "created_at.asc", "limit" to "20"))
        for (r in rows) {
            val o = r.jsonObject
            val id = o.s("id")
            // نعلّمه مستلماً أولاً حتى لا يُرسل مرتين، ثم نضعه في الطابور المحلي
            api.patch("wa_outbox", "id", id, buildJsonObject { put("status", "sent"); put("sent_at", nowIso()) })
            enqueue(ctx, o.s("phone"), o.s("text"))
        }
    }

    fun start(ctx: Context) {
        try { ContextCompat.startForegroundService(ctx, Intent(ctx, WaService::class.java)) } catch (_: Exception) { }
    }
}
