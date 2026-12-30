package com.supermarket.debtbook.kt

import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class ApiException(val http: Int, val pg: String?, message: String) : Exception(message) {
    /** خطأ دائم: إعادة المحاولة لن تفيد (صلاحية/قيد/بيانات خاطئة) */
    val permanent: Boolean get() = http in 400..499 && http != 401 && http != 408 && http != 429
}

class AuthException(message: String) : Exception(message)

private class Raw(val code: Int, val body: String, val headers: Headers)

class Api(ctx: Context) {
    private val prefs: android.content.SharedPreferences = SecureAuthPrefs(ctx.getSharedPreferences("auth", Context.MODE_PRIVATE))
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val refreshLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private val _uid = MutableStateFlow(prefs.getString("uid", null))
    val uidFlow: StateFlow<String?> = _uid
    val userId: String? get() = _uid.value

    // ----- الموظف: يعمل على بيانات محل مالكه -----
    /** صاحب المحل الذي تُكتب باسمه البيانات: المالك نفسه، أو مالك الموظف */
    val ownerId: String? get() = prefs.getString("owner", null) ?: _uid.value
    val isEmployee: Boolean get() = prefs.getBoolean("emp", false)
    val empName: String get() = prefs.getString("emp_name", "") ?: ""
    val isManager: Boolean get() = !isEmployee || prefs.getBoolean("emp_manager", false)
    private fun empPerms(): Set<String> = try {
        json.parseToJsonElement(prefs.getString("emp_perms", "{}") ?: "{}").jsonObject
            .filter { (it.value as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" }.keys
    } catch (e: Exception) { emptySet() }
    /** هل يملك المستخدم الصلاحية؟ المالك والمدير: نعم دائماً */
    fun can(key: String): Boolean = isManager || key in empPerms()
    /** المالك الأصلي فقط (إعدادات الحساب والاشتراك) */
    val isOwnerAccount: Boolean get() = !isEmployee

    /** فرق الساعة بين الخادم والجهاز (لمنع التلاعب بتاريخ الجهاز في الاشتراك) */
    var serverOffsetMs: Long
        get() = prefs.getLong("offset", 0L)
        set(v) { prefs.edit().putLong("offset", v).apply() }

    fun serverNow(): Long = System.currentTimeMillis() + serverOffsetMs

    private fun saveSession(o: JsonObject) {
        val access = o.s("access_token")
        val refresh = o.s("refresh_token")
        val expiresIn = o.d("expires_in")?.toLong() ?: 3600L
        val uid = (o["user"] as? JsonObject)?.s("id") ?: _uid.value ?: ""
        prefs.edit()
            .putString("access", access)
            .putString("refresh", refresh)
            .putLong("exp", System.currentTimeMillis() / 1000 + expiresIn)
            .putString("uid", uid)
            .apply()
        (o["user"] as? JsonObject)?.s("email")?.takeIf { it.isNotEmpty() }?.let { prefs.edit().putString("email", it).apply() }
        _uid.value = uid
    }

    private fun clearSession() {
        prefs.edit().clear().apply()
        _uid.value = null
    }

    private suspend fun raw(req: Request): Raw = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { r -> Raw(r.code, r.body?.string() ?: "", r.headers) }
    }

    private fun base(path: String) = Request.Builder().url(Config.URL + path).header("apikey", Config.KEY)

    private fun body(o: JsonObject) = o.toString().toRequestBody("application/json".toMediaType())

    private fun errorOf(r: Raw): ApiException {
        val j = try { json.parseToJsonElement(r.body).jsonObject } catch (e: Exception) { null }
        val pg = j?.sn("code")
        val msg = j?.sn("message") ?: j?.sn("msg") ?: j?.sn("error_description") ?: "خطأ ${r.code}"
        return ApiException(r.code, pg ?: j?.sn("error_code") ?: j?.sn("error"), msg)
    }

    // ---------- الحساب ----------

    suspend fun signIn(email: String, password: String) {
        val r = raw(
            base("/auth/v1/token?grant_type=password")
                .post(body(buildJsonObject { put("email", email); put("password", password) })).build()
        )
        if (r.code != 200) throw errorOf(r)
        saveSession(json.parseToJsonElement(r.body).jsonObject)
    }

    /** دخول بحساب Google برمز الهوية. الحساب الجديد يُنشأ تلقائياً بتجربة مجانية */
    suspend fun signInWithGoogle(idToken: String, nonce: String) {
        val r = raw(
            base("/auth/v1/token?grant_type=id_token")
                .post(body(buildJsonObject { put("provider", "google"); put("id_token", idToken); put("nonce", nonce) })).build()
        )
        if (r.code != 200) throw AuthException("تعذر الدخول بحساب Google، حاول مرة أخرى")
        saveSession(json.parseToJsonElement(r.body).jsonObject)
    }

    suspend fun signUp(email: String, password: String, storeName: String, ownerName: String) {
        val r = raw(
            base("/auth/v1/signup").post(
                body(buildJsonObject {
                    put("email", email)
                    put("password", password)
                    put("data", buildJsonObject { put("store_name", storeName); put("owner_name", ownerName) })
                })
            ).build()
        )
        if (r.code !in 200..299) throw errorOf(r)
        val o = json.parseToJsonElement(r.body).jsonObject
        if (o.s("access_token").isEmpty()) throw AuthException("تعذر إكمال إنشاء الحساب، حاول مرة أخرى")
        saveSession(o)
    }

    /** دخول موظف بالرمز الدائم أو برقم الهاتف وكلمة السر؛ الخادم يرجع جلسة جاهزة */
    suspend fun employeeLogin(code: String?, phone: String?, password: String?) {
        val r = raw(
            base("/functions/v1/employee-login").post(body(buildJsonObject {
                if (!code.isNullOrBlank()) put("code", code) else { put("phone", phone ?: ""); put("password", password ?: "") }
            })).build()
        )
        if (r.code != 200) throw errorOf(r)
        val o = json.parseToJsonElement(r.body).jsonObject
        if (o.s("access_token").isEmpty()) throw AuthException("تعذر الدخول، حاول مرة أخرى")
        val uid = o.s("user_id")
        prefs.edit()
            .putString("access", o.s("access_token")).putString("refresh", o.s("refresh_token"))
            .putLong("exp", System.currentTimeMillis() / 1000 + (o.d("expires_in")?.toLong() ?: 3600L))
            .putString("uid", uid).putString("owner", o.s("owner_id")).putBoolean("emp", true)
            .putString("emp_name", o.s("name")).putBoolean("emp_manager", (o["manager"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true")
            .putString("emp_perms", (o["perms"] ?: JsonObject(emptyMap())).toString())
            .apply()
        _uid.value = uid
    }

    /** يحدّث صلاحيات الموظف من الخادم (قد يغيّرها المالك بعد دخوله). false = أُوقف حسابه */
    suspend fun refreshEmployee(): Boolean {
        val uid = userId ?: return true
        if (!isEmployee) return true
        val (rows, _) = select("employee_links", listOf("select" to "name,manager,perms,active", "employee_id" to "eq.$uid"))
        val o = rows.firstOrNull()?.jsonObject ?: return false
        val active = (o["active"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        prefs.edit().putString("emp_name", o.s("name"))
            .putBoolean("emp_manager", (o["manager"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true")
            .putString("emp_perms", (o["perms"] ?: JsonObject(emptyMap())).toString()).apply()
        return active
    }

    /** إدارة الموظفين (للمالك أو المدير) عبر وظيفة الخادم */
    suspend fun empAdmin(payload: JsonObject): JsonObject = fn("employee-admin", payload)
    suspend fun setSuppliersEnabled(on: Boolean) { rpcCall("set_suppliers_enabled", buildJsonObject { put("p_on", on) }) }
    suspend fun listEmployees(): JsonArray = json.parseToJsonElement(rpcCall("list_employees", buildJsonObject { }).body).jsonArray
    suspend fun staffNames(): Map<String, String> =
        json.parseToJsonElement(rpcCall("shop_staff_names", buildJsonObject { }).body).jsonArray
            .associate { it.jsonObject.s("id") to it.jsonObject.s("name") }
    suspend fun employeeCollection(fromIso: String, toIso: String): JsonArray =
        json.parseToJsonElement(rpcCall("employee_collection", buildJsonObject { put("p_from", fromIso); put("p_to", toIso) }).body).jsonArray

    val email: String? get() = prefs.getString("email", null)

    /** تغيير كلمة المرور بعد التحقق من الحالية */
    suspend fun changePassword(current: String, newPw: String) {
        val em = email ?: throw AuthException("سجّل الدخول من جديد ثم أعد المحاولة")
        val chk = raw(base("/auth/v1/token?grant_type=password").post(body(buildJsonObject { put("email", em); put("password", current) })).build())
        if (chk.code != 200) throw AuthException("كلمة المرور الحالية غير صحيحة")
        saveSession(json.parseToJsonElement(chk.body).jsonObject)
        authed { tok ->
            Request.Builder().url("${Config.URL}/auth/v1/user").header("apikey", Config.KEY).header("Authorization", "Bearer $tok")
                .put(body(buildJsonObject { put("password", newPw) })).build()
        }
    }

    /** التحقق من كلمة المرور الحالية دون تغيير شيء */
    suspend fun verifyPassword(pw: String) {
        val em = email ?: throw AuthException("سجّل الدخول من جديد ثم أعد المحاولة")
        val chk = raw(base("/auth/v1/token?grant_type=password").post(body(buildJsonObject { put("email", em); put("password", pw) })).build())
        if (chk.code != 200) throw AuthException("كلمة المرور غير صحيحة")
        saveSession(json.parseToJsonElement(chk.body).jsonObject)
    }

    suspend fun signOut() {
        val tok = prefs.getString("access", null)
        clearSession()
        if (tok != null) {
            try {
                raw(base("/auth/v1/logout").header("Authorization", "Bearer $tok").post("{}".toRequestBody("application/json".toMediaType())).build())
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun refresh(): Boolean = refreshLock.withLock {
        val rt = prefs.getString("refresh", null) ?: return false
        val r = raw(
            base("/auth/v1/token?grant_type=refresh_token")
                .post(body(buildJsonObject { put("refresh_token", rt) })).build()
        )
        when {
            r.code == 200 -> { saveSession(json.parseToJsonElement(r.body).jsonObject); true }
            r.code == 400 || r.code == 401 || r.code == 403 -> { clearSession(); false }
            else -> throw IOException("refresh failed ${r.code}")
        }
    }

    private suspend fun freshToken(): String {
        val exp = prefs.getLong("exp", 0L)
        if (prefs.getString("access", null) == null) throw AuthException("انتهت الجلسة، سجّل الدخول من جديد")
        if (exp - System.currentTimeMillis() / 1000 < 60) {
            if (!refresh()) throw AuthException("انتهت الجلسة، سجّل الدخول من جديد")
        }
        return prefs.getString("access", null) ?: throw AuthException("انتهت الجلسة، سجّل الدخول من جديد")
    }

    suspend fun accessTokenOrNull(): String? = try { freshToken() } catch (e: AuthException) { null }

    /** هل الحساب الحالي حساب إدارة؟ (حسابات الإدارة لا تدخل التطبيق العادي) */
    suspend fun isAdmin(): Boolean {
        val r = authed { tok ->
            Request.Builder().url("${Config.URL}/rest/v1/rpc/am_i_admin").header("apikey", Config.KEY).header("Authorization", "Bearer $tok")
                .post(body(buildJsonObject { })).build()
        }
        return r.body.trim() == "true"
    }

    /** إعداد عام يحدده المدير (مثل رابط قناة التليكرام). فارغ إن لم يُحدَّد أو تعذّر الجلب */
    suspend fun appSetting(key: String): String = try {
        val r = authed { tok ->
            Request.Builder().url("${Config.URL}/rest/v1/rpc/app_setting").header("apikey", Config.KEY).header("Authorization", "Bearer $tok")
                .post(body(buildJsonObject { put("p_key", key) })).build()
        }
        if (r.code in 200..299) r.body.trim().removeSurrounding("\"") else ""
    } catch (_: Exception) { "" }

    private suspend fun authed(build: (String) -> Request): Raw {
        var r = raw(build(freshToken()))
        if (r.code == 401) {
            if (!refresh()) throw AuthException("انتهت الجلسة، سجّل الدخول من جديد")
            r = raw(build(freshToken()))
        }
        if (r.code !in 200..299) throw errorOf(r)
        return r
    }

    // ---------- البيانات ----------

    suspend fun select(table: String, params: List<Pair<String, String>>): Pair<JsonArray, Headers> {
        val url = "${Config.URL}/rest/v1/$table".toHttpUrl().newBuilder().apply {
            params.forEach { addQueryParameter(it.first, it.second) }
        }.build()
        val r = authed { tok ->
            Request.Builder().url(url).header("apikey", Config.KEY).header("Authorization", "Bearer $tok").get().build()
        }
        return json.parseToJsonElement(r.body).jsonArray to r.headers
    }

    /** إضافة آمنة للتكرار: إن وُجد الصف مسبقاً يُتجاهل */
    suspend fun insert(table: String, row: JsonObject) {
        val url = "${Config.URL}/rest/v1/$table".toHttpUrl().newBuilder().addQueryParameter("on_conflict", "id").build()
        authed { tok ->
            Request.Builder().url(url).header("apikey", Config.KEY).header("Authorization", "Bearer $tok")
                .header("Prefer", "resolution=ignore-duplicates,return=minimal").post(body(row)).build()
        }
    }

    suspend fun patch(table: String, keyCol: String, key: String, changes: JsonObject) {
        val url = "${Config.URL}/rest/v1/$table".toHttpUrl().newBuilder().addQueryParameter(keyCol, "eq.$key").build()
        val r = authed { tok ->
            Request.Builder().url(url).header("apikey", Config.KEY).header("Authorization", "Bearer $tok")
                .header("Prefer", "return=representation").patch(body(changes)).build()
        }
        // لا صفوف معدّلة = رفضتها قواعد الوصول (مثلاً الاشتراك منتهٍ)
        if (json.parseToJsonElement(r.body).jsonArray.isEmpty()) {
            throw ApiException(403, "42501", "تعذر حفظ التعديل")
        }
    }

    // ---------- إشعارات الإدارة ----------
    private suspend fun rpcCall(name: String, args: JsonObject): Raw = authed { tok ->
        Request.Builder().url("${Config.URL}/rest/v1/rpc/$name").header("apikey", Config.KEY).header("Authorization", "Bearer $tok").post(body(args)).build()
    }
    suspend fun registerPushToken(deviceId: String, token: String) { rpcCall("register_push_token", buildJsonObject { put("p_device", deviceId); put("p_token", token) }) }
    suspend fun unregisterPushToken(deviceId: String) { rpcCall("unregister_push_token", buildJsonObject { put("p_device", deviceId) }) }
    suspend fun myNotifications(): List<NoteItem> {
        val arr = json.parseToJsonElement(rpcCall("my_notifications", buildJsonObject { }).body).jsonArray
        return arr.map { e -> val o = e.jsonObject; NoteItem(o.s("id"), o.s("title"), o.s("body"), o.s("created_at")) }
    }

    /** استدعاء وظيفة على الخادم بصلاحيات المستخدم */
    suspend fun fn(name: String, payload: JsonObject): JsonObject {
        val r = authed { tok ->
            Request.Builder().url("${Config.URL}/functions/v1/$name").header("apikey", Config.KEY)
                .header("Authorization", "Bearer $tok").post(body(payload)).build()
        }
        return json.parseToJsonElement(r.body).jsonObject
    }

    fun realtimeUrl(): String = Config.URL.replace("https://", "wss://") + "/realtime/v1/websocket?apikey=${Config.KEY}&vsn=1.0.0"
}

fun friendlyError(e: Throwable): String = when (e) {
    is PrinterException -> e.message ?: "تعذرت الطباعة"
    is ReadOnlyException -> e.message ?: "التطبيق بوضع المعاينة فقط"
    is AuthException -> e.message ?: "انتهت الجلسة"
    is IOException -> "لا يوجد اتصال بالإنترنت"
    is ApiException -> when {
        e.pg == "invalid_credentials" || e.message?.contains("Invalid login", true) == true -> "رقم الهاتف أو كلمة المرور غير صحيحة"
        e.pg == "user_already_exists" || e.message?.contains("already", true) == true -> "هذا الرقم مسجل مسبقاً، سجّل الدخول بدلاً من ذلك"
        e.pg == "weak_password" || e.message?.contains("at least", true) == true -> "كلمة المرور قصيرة، استخدم 6 أحرف على الأقل"
        e.pg == "phone_taken" -> "رقم الهاتف مستخدم مسبقاً لدى موظف أو صاحب محل آخر"
        e.pg == "limit_reached" -> "وصلت إلى الحد الأقصى لعدد الموظفين المسموح لمحلك، تواصل معنا لزيادته"
        e.pg == "wrong" ->"بيانات الدخول غير صحيحة أو الحساب موقوف"
        e.pg == "too_many" -> "محاولات كثيرة، انتظر عشر دقائق ثم أعد المحاولة"
        e.pg == "over_request_rate_limit" || e.http == 429 -> "محاولات كثيرة، انتظر قليلاً ثم أعد المحاولة"
        e.pg == "42501" || e.http == 403 -> "لا يمكن الحفظ حالياً، تأكد أن الاشتراك فعّال"
        else -> "حدث خطأ غير متوقع، حاول مرة أخرى"
    }
    else -> "حدث خطأ غير متوقع، حاول مرة أخرى"
}
