package com.supermarket.admin

import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

const val SB_URL = "https://ltfekivqzjedoucollpq.supabase.co"
// مفتاح عام مخصص للتطبيقات؛ الحماية الفعلية في الخادم (دوال لا يستطيع استدعاءها إلا حساب مدير)
const val SB_KEY = "sb_publishable_M02jt_oulzj8I5d3Cuxf6Q_-g11loly"

class ApiErr(val http: Int, message: String, val forbidden: Boolean = false) : Exception(message)

class AdminApi(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("admin_auth", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()

    val signedIn: Boolean get() = prefs.getString("access", null) != null

    private suspend fun call(req: Request): Pair<Int, String> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
    }

    private fun save(o: JsonObject) {
        val exp = System.currentTimeMillis() / 1000 + ((o["expires_in"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 3600L)
        prefs.edit().putString("access", o.str("access_token")).putString("refresh", o.str("refresh_token")).putLong("exp", exp).apply()
    }

    suspend fun signIn(email: String, password: String) {
        val body = buildJsonObject { put("email", email); put("password", password) }.toString().toRequestBody(jsonType)
        val (code, text) = call(Request.Builder().url("$SB_URL/auth/v1/token?grant_type=password").header("apikey", SB_KEY).post(body).build())
        if (code != 200) throw ApiErr(code, if (code == 400) "الحساب أو كلمة المرور غير صحيحة" else "تعذر تسجيل الدخول")
        save(json.parseToJsonElement(text).jsonObject)
        prefs.edit().putString("email", email).apply()
    }

    val email: String get() = prefs.getString("email", "") ?: ""

    suspend fun changePassword(email: String, current: String, newPw: String) {
        val b = buildJsonObject { put("email", email); put("password", current) }.toString().toRequestBody(jsonType)
        val (c1, t1) = call(Request.Builder().url("$SB_URL/auth/v1/token?grant_type=password").header("apikey", SB_KEY).post(b).build())
        if (c1 != 200) throw ApiErr(c1, "كلمة المرور الحالية غير صحيحة")
        save(json.parseToJsonElement(t1).jsonObject)
        val tok = token()
        val u = buildJsonObject { put("password", newPw) }.toString().toRequestBody(jsonType)
        val (c2, _) = call(Request.Builder().url("$SB_URL/auth/v1/user").header("apikey", SB_KEY).header("Authorization", "Bearer $tok").put(u).build())
        if (c2 !in 200..299) throw ApiErr(c2, "تعذر تغيير كلمة المرور، اختر كلمة أطول وأقوى")
    }

    fun signOut() { prefs.edit().clear().apply() }

    private suspend fun refresh(): Boolean {
        val rt = prefs.getString("refresh", null) ?: return false
        val body = buildJsonObject { put("refresh_token", rt) }.toString().toRequestBody(jsonType)
        val (code, text) = call(Request.Builder().url("$SB_URL/auth/v1/token?grant_type=refresh_token").header("apikey", SB_KEY).post(body).build())
        if (code == 200) { save(json.parseToJsonElement(text).jsonObject); return true }
        if (code in 400..403) signOut()
        return false
    }

    private suspend fun token(): String {
        if (prefs.getString("access", null) == null) throw ApiErr(401, "انتهت الجلسة، سجّل الدخول من جديد")
        if (prefs.getLong("exp", 0L) - System.currentTimeMillis() / 1000 < 60 && !refresh()) throw ApiErr(401, "انتهت الجلسة، سجّل الدخول من جديد")
        return prefs.getString("access", null) ?: throw ApiErr(401, "انتهت الجلسة، سجّل الدخول من جديد")
    }

    /** استدعاء دالة على الخادم (rpc) */
    suspend fun rpc(name: String, args: JsonObject = buildJsonObject { }): JsonElement {
        try {
            var tok = token()
            val make = { t: String ->
                Request.Builder().url("$SB_URL/rest/v1/rpc/$name").header("apikey", SB_KEY).header("Authorization", "Bearer $t")
                    .post(args.toString().toRequestBody(jsonType)).build()
            }
            var (code, text) = call(make(tok))
            if (code == 401 && refresh()) { tok = token(); val r = call(make(tok)); code = r.first; text = r.second }
            if (code == 403 || code == 42501) throw ApiErr(code, "هذا الحساب ليس حساب إدارة", forbidden = true)
            if (code !in 200..299) {
                val j = try { json.parseToJsonElement(text).jsonObject } catch (_: Exception) { null }
                if (j?.str("code") == "42501" || j?.str("message") == "forbidden") throw ApiErr(403, "هذا الحساب ليس حساب إدارة", forbidden = true)
                val why = (j?.str("message") ?: text).take(160)
                throw ApiErr(code, "حدث خطأ ($code): $why")
            }
            return if (text.isBlank()) JsonNull else json.parseToJsonElement(text)
        } catch (e: IOException) {
            throw ApiErr(0, "لا يوجد اتصال بالإنترنت")
        }
    }

    /** استدعاء دالة خادم (Edge Function) بصلاحيات المدير */
    suspend fun fn(name: String, args: JsonObject): JsonObject {
        try {
            var tok = token()
            val make = { t: String ->
                Request.Builder().url("$SB_URL/functions/v1/$name").header("apikey", SB_KEY).header("Authorization", "Bearer $t")
                    .post(args.toString().toRequestBody(jsonType)).build()
            }
            var (code, text) = call(make(tok))
            if (code == 401 && refresh()) { tok = token(); val r = call(make(tok)); code = r.first; text = r.second }
            if (code == 403) throw ApiErr(403, "هذا الحساب ليس حساب إدارة", forbidden = true)
            if (code !in 200..299) throw ApiErr(code, "تعذر الإرسال، حاول مرة أخرى")
            return json.parseToJsonElement(text).jsonObject
        } catch (e: IOException) {
            throw ApiErr(0, "لا يوجد اتصال بالإنترنت")
        }
    }
}

fun JsonObject.str(k: String): String? { val v = this[k]; return if (v is JsonPrimitive && v !is JsonNull) v.content else null }
fun JsonObject.int(k: String): Int = str(k)?.toIntOrNull() ?: 0
fun JsonObject.bool(k: String): Boolean = str(k) == "true"
