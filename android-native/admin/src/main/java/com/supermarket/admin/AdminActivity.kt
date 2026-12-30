package com.supermarket.admin

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

private val Violet = Color(0xFF8B5CF6)
private val Green = Color(0xFF22C55E)
private val Orange = Color(0xFFF59E0B)
private val Red = Color(0xFFEF4444)
private val Gray = Color(0xFF94A3B8)

data class Shop(
    val owner: String, val code: String, val name: String, val ownerName: String, val phone: String, val email: String,
    val created: String, val telegram: Boolean, val plan: String, val expires: Instant?, val debtors: Int, val devices: Int, val lastActive: String?,
    val maxEmployees: Int = 10, val employees: Int = 0,
) {
    val daysLeft: Long? get() = expires?.let { ChronoUnit.HOURS.between(Instant.now(), it).let { h -> if (h >= 0) (h + 23) / 24 else -((-h + 23) / 24) } }
    val login: String get() = if (email.startsWith("phone_")) email.removePrefix("phone_").removeSuffix("@supermarket.app") else email
}

data class Dev(val id: String, val name: String, val type: String, val last: String?, val main: Boolean, val ended: Boolean)

private fun parseShop(o: JsonObject) = Shop(
    o.str("owner_id") ?: "", o.str("shop_code") ?: "", o.str("store_name") ?: "", o.str("owner_name") ?: "", o.str("phone") ?: "",
    o.str("email") ?: "", o.str("created_at") ?: "", o.bool("telegram"), o.str("plan") ?: "",
    o.str("expires_at")?.let { try { Instant.parse(it) } catch (_: Exception) { try { java.time.OffsetDateTime.parse(it).toInstant() } catch (_: Exception) { null } } },
    o.int("debtors"), o.int("devices"), o.str("last_active"),
    if (o.containsKey("max_employees")) o.int("max_employees") else 10, o.int("employees"),
)

private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH).withZone(ZoneId.systemDefault())
private val dateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault())
private fun fmtDate(i: Instant?) = i?.let { dateFmt.format(it) } ?: "-"
private fun fmtIso(s: String?): String = s?.let { try { dateTimeFmt.format(java.time.OffsetDateTime.parse(it).toInstant()) } catch (_: Exception) { it.take(16) } } ?: "-"

class AdminVm(app: Application) : AndroidViewModel(app) {
    val api = AdminApi(app)
    val loggedIn = MutableStateFlow(api.signedIn)
    val shops = MutableStateFlow<List<Shop>>(emptyList())
    val devices = MutableStateFlow<List<Dev>?>(null)
    val loading = MutableStateFlow(false)
    val msg = MutableStateFlow<String?>(null)
    private val _x = MutableStateFlow(0)
    val tick = _x.asStateFlow()

    init { if (api.signedIn) refresh() }

    fun say(t: String) { msg.value = t }

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch {
        loading.value = true
        try { block() } catch (e: ApiErr) {
            if (e.forbidden) { api.signOut(); loggedIn.value = false }
            else if (e.http == 401) loggedIn.value = false
            say(e.message ?: "حدث خطأ")
        } catch (e: Exception) { say("حدث خطأ، حاول مرة أخرى") } finally { loading.value = false }
    }

    fun login(user: String, pw: String) = launch {
        val t = user.trim()
        val email = if (t.contains("@")) t.lowercase() else "phone_${normalizePhone(t)}@supermarket.app"
        api.signIn(email, pw)
        loggedIn.value = true
        load()
    }

    fun changePw(current: String, newPw: String) = launch {
        api.changePassword(api.email, current, newPw)
        say("تم تغيير كلمة المرور")
    }

    fun resetShopPw(owner: String, pw: String) = launch {
        try {
            api.fn("admin-reset-password", buildJsonObject { put("owner", owner); put("password", pw) })
            say("تم تعيين كلمة المرور الجديدة. أعطها لصاحب المحل")
        } catch (e: ApiErr) {
            if (e.forbidden) throw e
            say("تعذّر تغيير كلمة المرور، تأكد من الاتصال وحاول مرة أخرى")
        }
    }

    fun logout() { api.signOut(); loggedIn.value = false; shops.value = emptyList() }

    private suspend fun load() {
        val arr = api.rpc("admin_shops").jsonArray
        shops.value = arr.map { parseShop(it.jsonObject) }
    }

    fun refresh() = launch { load() }

    fun extend(owner: String, days: Int) = launch {
        api.rpc("admin_set_license", buildJsonObject { put("p_owner", owner); put("p_days", days); put("p_plan", "custom") })
        load(); say("تم تمديد الاشتراك $days يوم")
    }

    fun setMaxEmployees(owner: String, n: Int) = launch {
        api.rpc("admin_set_max_employees", buildJsonObject { put("p_owner", owner); put("p_max", n) })
        load(); say("تم حفظ حد الموظفين: $n")
    }

    fun endNow(owner: String) = launch {
        api.rpc("admin_set_expiry", buildJsonObject { put("p_owner", owner); put("p_expires", Instant.now().toString()) })
        load(); say("تم إنهاء الاشتراك")
    }

    fun loadDevices(owner: String) = launch {
        devices.value = null
        val arr = api.rpc("admin_devices", buildJsonObject { put("p_owner", owner) }).jsonArray
        devices.value = arr.map {
            val o = it.jsonObject
            Dev(o.str("id") ?: "", o.str("name") ?: "جهاز", o.str("device_type") ?: "", o.str("last_active_at"), o.bool("is_main"), o.bool("is_terminated"))
        }
    }

    fun setDevice(owner: String, id: String, ended: Boolean) = launch {
        api.rpc("admin_terminate_device", buildJsonObject { put("p_id", id); put("p_terminated", ended) })
        val arr = api.rpc("admin_devices", buildJsonObject { put("p_owner", owner) }).jsonArray
        devices.value = arr.map {
            val o = it.jsonObject
            Dev(o.str("id") ?: "", o.str("name") ?: "جهاز", o.str("device_type") ?: "", o.str("last_active_at"), o.bool("is_main"), o.bool("is_terminated"))
        }
        say(if (ended) "تم إنهاء جلسة الجهاز" else "تمت إعادة الجهاز")
    }

    val channel = MutableStateFlow("")
    fun loadChannel() = launch { channel.value = (api.rpc("app_setting", buildJsonObject { put("p_key", "telegram_channel") }) as? JsonPrimitive)?.content ?: "" }
    fun saveChannel(v: String) = launch {
        val t = v.trim()
        if (t.isNotEmpty() && !Regex("^https://(t|telegram)\\.me/[A-Za-z0-9_+/-]{3,64}$").matches(t)) { say("الرابط غير صحيح، مثال: https://t.me/اسم_القناة"); return@launch }
        api.rpc("admin_set_setting", buildJsonObject { put("p_key", "telegram_channel"); put("p_value", t) })
        channel.value = t
        say(if (t.isEmpty()) "تم الرجوع للقناة الافتراضية" else "تم حفظ رابط القناة")
    }

    fun sendNote(title: String, body: String, target: String?) = launch {
        val r = api.fn("send-notification", buildJsonObject { put("title", title.trim()); put("body", body.trim()); if (target != null) put("target", target) })
        val sent = r.int("sent"); val dev = r.int("devices")
        say(when {
            r.bool("not_configured") -> "تم حفظ الإشعار في صندوق الوارد. الإرسال للهواتف غير مفعّل بعد"
            dev == 0 -> "تم حفظ الإشعار. لا توجد أجهزة مسجّلة للإشعارات بعد"
            else -> "تم الإرسال إلى $sent من $dev جهاز"
        })
    }

    fun promote(email: String) = launch {
        api.rpc("admin_promote", buildJsonObject { put("p_email", email.trim()) })
        say("تمت إضافة المدير")
    }
}

private fun normalizePhone(input: String): String {
    val sb = StringBuilder()
    for (ch in input) when (ch) {
        in '\u0660'..'\u0669' -> sb.append('0' + (ch - '\u0660'))
        in '\u06F0'..'\u06F9' -> sb.append('0' + (ch - '\u06F0'))
        else -> if (ch.isDigit()) sb.append(ch)
    }
    var d = sb.toString()
    if (d.startsWith("00964")) d = d.drop(5) else if (d.startsWith("964")) d = d.drop(3)
    if (d.startsWith("0")) d = d.drop(1)
    return d
}

class AdminActivity : ComponentActivity() {
    private val vm: AdminVm by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AdminTheme { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { AdminApp(vm) } } }
    }
}

@Composable
private fun AdminTheme(content: @Composable () -> Unit) {
    val ff = FontFamily(Font(R.font.tajawal_regular), Font(R.font.tajawal_medium, FontWeight.Medium), Font(R.font.tajawal_bold, FontWeight.Bold))
    val base = Typography()
    val typo = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = ff), headlineLarge = base.headlineLarge.copy(fontFamily = ff), headlineMedium = base.headlineMedium.copy(fontFamily = ff),
        headlineSmall = base.headlineSmall.copy(fontFamily = ff), titleLarge = base.titleLarge.copy(fontFamily = ff), titleMedium = base.titleMedium.copy(fontFamily = ff),
        titleSmall = base.titleSmall.copy(fontFamily = ff), bodyLarge = base.bodyLarge.copy(fontFamily = ff), bodyMedium = base.bodyMedium.copy(fontFamily = ff),
        bodySmall = base.bodySmall.copy(fontFamily = ff), labelLarge = base.labelLarge.copy(fontFamily = ff), labelMedium = base.labelMedium.copy(fontFamily = ff),
        labelSmall = base.labelSmall.copy(fontFamily = ff),
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet, background = Color(0xFF0B0D14), surface = Color(0xFF111522), surfaceVariant = Color(0xFF181D2B),
            onSurfaceVariant = Color(0xFF9AA4B8), outline = Color(0xFF2A3350), error = Red,
        ),
        typography = typo, content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminApp(vm: AdminVm) {
    val logged by vm.loggedIn.collectAsStateWithLifecycle()
    val msg by vm.msg.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    LaunchedEffect(msg) { msg?.let { host.showSnackbar(it); vm.msg.value = null } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(host) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!logged) LoginScreen(vm) else ShopsScreen(vm)
        }
    }
}

@Composable
private fun LoginScreen(vm: AdminVm) {
    val loading by vm.loading.collectAsStateWithLifecycle()
    var user by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(26.dp)).background(Violet.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.AdminPanelSettings, null, tint = Violet, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("إدارة VIP Market", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("دخول المدير فقط", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(26.dp))
        OutlinedTextField(user, { user = it }, label = { Text("البريد أو رقم الهاتف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = { vm.login(user, pw) },
            enabled = !loading && user.isNotBlank() && pw.length >= 6,
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp),
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("دخول", fontSize = 17.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShopsScreen(vm: AdminVm) {
    val shops by vm.shops.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<Shop?>(null) }
    var menu by remember { mutableStateOf(false) }
    var addAdmin by remember { mutableStateOf(false) }
    var chPw by remember { mutableStateOf(false) }
    var chan by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf(false) }
    val list = remember(shops, q) {
        val t = q.trim().lowercase()
        if (t.isEmpty()) shops else shops.filter { it.name.lowercase().contains(t) || it.code.lowercase().contains(t) || it.phone.contains(t) || it.login.contains(t) || it.ownerName.lowercase().contains(t) }
    }
    val active = shops.count { (it.daysLeft ?: -1) > 0 }
    val soon = shops.count { (it.daysLeft ?: -1) in 1..7 }
    val ended = shops.size - active
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("المحلات", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            IconButton(onClick = { vm.refresh() }) { Icon(Icons.Default.Refresh, "تحديث") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("إضافة مدير") }, onClick = { menu = false; addAdmin = true })
                    DropdownMenuItem(text = { Text("إرسال إشعار") }, onClick = { menu = false; note = true })
                    DropdownMenuItem(text = { Text("قناة التليكرام") }, onClick = { menu = false; vm.loadChannel(); chan = true })
                    DropdownMenuItem(text = { Text("تغيير كلمة المرور") }, onClick = { menu = false; chPw = true })
                    DropdownMenuItem(text = { Text("تسجيل الخروج") }, onClick = { menu = false; vm.logout() })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("الكل", shops.size, Violet, Modifier.weight(1f)); Stat("فعّال", active, Green, Modifier.weight(1f))
            Stat("ينتهي قريباً", soon, Orange, Modifier.weight(1f)); Stat("منتهٍ", ended, Red, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(q, { q = it }, placeholder = { Text("بحث بالاسم أو الرمز أو الهاتف") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isEmpty() && !loading) item { Text("لا توجد محلات", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp).fillMaxWidth(), textAlign = TextAlign.Center) }
            items(list, key = { it.owner }) { s -> ShopCard(s) { sel = s; vm.loadDevices(s.owner) } }
        }
    }
    sel?.let { cur ->
        val live = shops.firstOrNull { it.owner == cur.owner } ?: cur
        ModalBottomSheet(onDismissRequest = { sel = null }, containerColor = MaterialTheme.colorScheme.surface) { ShopDetail(vm, live) }
    }
    if (chPw) {
        var cur by remember { mutableStateOf("") }
        var nw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { chPw = false }, title = { Text("تغيير كلمة المرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cur, { cur = it }, singleLine = true, label = { Text("كلمة المرور الحالية") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    OutlinedTextField(nw, { nw = it }, singleLine = true, label = { Text("كلمة المرور الجديدة (8 أحرف فأكثر)") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            },
            confirmButton = { TextButton(onClick = { vm.changePw(cur, nw); chPw = false }, enabled = cur.isNotEmpty() && nw.length >= 8) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { chPw = false }) { Text("إلغاء") } },
        )
    }
    if (chan) {
        val cur by vm.channel.collectAsStateWithLifecycle()
        var url by remember(cur) { mutableStateOf(cur) }
        AlertDialog(
            onDismissRequest = { chan = false }, title = { Text("قناة التليكرام") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الرابط الذي يفتحه المستخدمون من الإعدادات. اتركه فارغاً للرجوع للقناة الافتراضية.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("رابط القناة") }, placeholder = { Text("https://t.me/...") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            } },
            confirmButton = { TextButton(onClick = { vm.saveChannel(url); chan = false }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { chan = false }) { Text("إلغاء") } },
        )
    }
    if (note) {
        var t by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        var tgt by remember { mutableStateOf<Shop?>(null) }
        var pick by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { note = false }, title = { Text("إرسال إشعار") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Box {
                    OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) { Text(tgt?.name ?: "كل المحلات", maxLines = 1) }
                    DropdownMenu(pick, { pick = false }) {
                        DropdownMenuItem(text = { Text("كل المحلات") }, onClick = { tgt = null; pick = false })
                        shops.forEach { sh -> DropdownMenuItem(text = { Text(sh.name.ifBlank { sh.login }) }, onClick = { tgt = sh; pick = false }) }
                    }
                }
                OutlinedTextField(t, { if (it.length <= 120) t = it }, singleLine = true, label = { Text("العنوان") })
                OutlinedTextField(b, { if (it.length <= 1000) b = it }, minLines = 3, maxLines = 6, label = { Text("نص الإشعار") })
            } },
            confirmButton = { TextButton(onClick = { vm.sendNote(t, b, tgt?.owner); note = false }, enabled = t.isNotBlank() && b.isNotBlank() && !loading) { Text("إرسال") } },
            dismissButton = { TextButton(onClick = { note = false }) { Text("إلغاء") } },
        )
    }
    if (addAdmin) {
        var em by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addAdmin = false }, title = { Text("إضافة مدير") },
            text = { Column { Text("اكتب بريد حساب مسجّل مسبقاً ليصبح مديراً.", color = MaterialTheme.colorScheme.onSurfaceVariant); OutlinedTextField(em, { em = it }, singleLine = true, label = { Text("البريد") }) } },
            confirmButton = { TextButton(onClick = { vm.promote(em); addAdmin = false }, enabled = em.contains("@")) { Text("إضافة") } },
            dismissButton = { TextButton(onClick = { addAdmin = false }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun Stat(label: String, n: Int, c: Color, m: Modifier) {
    Column(m.clip(RoundedCornerShape(14.dp)).background(c.copy(alpha = 0.12f)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$n", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun daysColor(d: Long?) = when { d == null -> Gray; d <= 0 -> Red; d <= 7 -> Orange; else -> Green }

@Composable
private fun Pill(text: String, c: Color) {
    Text(text, color = c, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.15f)).padding(horizontal = 9.dp, vertical = 4.dp))
}

@Composable
private fun ShopCard(s: Shop, onClick: () -> Unit) {
    val d = s.daysLeft
    Card(onClick = onClick, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))) {
        Column(Modifier.padding(14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.name.ifBlank { "محل بدون اسم" }, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                    Text(s.code + (if (s.ownerName.isNotBlank()) " · ${s.ownerName}" else ""), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1)
                }
                Pill(when { d == null -> "بلا اشتراك"; d <= 0 -> "منتهٍ"; else -> "$d يوم" }, daysColor(d))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(if (s.plan == "trial") "تجريبي" else if (s.plan.isBlank()) "-" else "مدفوع", if (s.plan == "trial") Orange else Violet)
                Pill("${s.devices} جهاز", Gray)
                Pill("${s.debtors} زبون", Gray)
                if (s.telegram) Pill("تلغرام", Green)
            }
        }
    }
}

@Composable
private fun ShopDetail(vm: AdminVm, s: Shop) {
    val ctx = LocalContext.current
    val devs by vm.devices.collectAsStateWithLifecycle()
    var custom by remember { mutableStateOf("") }
    var confirmEnd by remember { mutableStateOf(false) }
    var resetPw by remember { mutableStateOf(false) }
    var maxEmp by remember(s.owner, s.maxEmployees) { mutableStateOf(s.maxEmployees.toString()) }
    val d = s.daysLeft
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(s.name.ifBlank { "محل بدون اسم" }, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("رمز الحساب: ${s.code}", color = Violet, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("code", s.code)); vm.say("تم نسخ الرمز")
            }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("نسخ") }
        }
        Info("الدخول", s.login.ifBlank { "-" }); Info("الاسم", s.ownerName.ifBlank { "-" }); Info("الهاتف", s.phone.ifBlank { "-" })
        Info("تاريخ التسجيل", fmtIso(s.created)); Info("آخر نشاط", fmtIso(s.lastActive))
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("الاشتراك", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Pill(when { d == null -> "بلا اشتراك"; d <= 0 -> "منتهٍ منذ ${-d} يوم"; else -> "يتبقى $d يوم" }, daysColor(d))
        }
        Info("ينتهي في", fmtDate(s.expires)); Info("النوع", if (s.plan == "trial") "تجريبي" else "مدفوع")
        Text("تمديد الاشتراك", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 90, 180, 365).forEach { n -> FilledTonalButton(onClick = { vm.extend(s.owner, n) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) { Text("+$n") } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(custom, { custom = it.filter { c -> c.isDigit() }.take(4) }, label = { Text("عدد أيام") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            Button(onClick = { vm.extend(s.owner, custom.toInt()); custom = "" }, enabled = (custom.toIntOrNull() ?: 0) > 0) { Text("تمديد") }
        }
        OutlinedButton(onClick = { confirmEnd = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Red), modifier = Modifier.fillMaxWidth()) { Text("إنهاء الاشتراك الآن") }
        HorizontalDivider()
        OutlinedButton(onClick = { resetPw = true }, modifier = Modifier.fillMaxWidth()) { Text("تعيين كلمة مرور جديدة لصاحب المحل") }
        HorizontalDivider()
        Text("الموظفون", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Info("الفعّالون الآن", "${s.employees} من ${s.maxEmployees}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(maxEmp, { maxEmp = it.filter { c -> c.isDigit() }.take(3) }, label = { Text("الحد الأقصى لعدد الموظفين") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            Button(onClick = { vm.setMaxEmployees(s.owner, maxEmp.toInt()) }, enabled = (maxEmp.toIntOrNull() ?: -1) in 0..500 && maxEmp.toInt() != s.maxEmployees) { Text("حفظ") }
        }
        HorizontalDivider()
        Text("الأجهزة", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        when {
            devs == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            devs!!.isEmpty() -> Text("لا توجد أجهزة مسجّلة", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> devs!!.forEach { dv ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Smartphone, null, tint = if (dv.ended) Gray else Green)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(dv.name + if (dv.main) " (الأساسي)" else "", fontWeight = FontWeight.Medium, maxLines = 1)
                        Text(if (dv.ended) "منتهية الجلسة" else "آخر نشاط ${fmtIso(dv.last)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.setDevice(s.owner, dv.id, !dv.ended) }) { Text(if (dv.ended) "إعادة" else "إنهاء", color = if (dv.ended) Green else Red) }
                }
            }
        }
    }
    if (resetPw) {
        var nw by remember { mutableStateOf("") }
        var nw2 by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { resetPw = false }, title = { Text("كلمة مرور جديدة") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اكتب كلمة مرور جديدة لـ ${s.name.ifBlank { s.login }} ثم أعطها له. كلمته القديمة لا تُعرض لأحد.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(nw, { nw = it }, singleLine = true, label = { Text("كلمة المرور الجديدة (8 أحرف فأكثر)") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(nw2, { nw2 = it }, singleLine = true, label = { Text("أعد كتابتها") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            } },
            confirmButton = { TextButton(onClick = { vm.resetShopPw(s.owner, nw); resetPw = false }, enabled = nw.length >= 8 && nw == nw2) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { resetPw = false }) { Text("إلغاء") } },
        )
    }
    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false }, title = { Text("إنهاء الاشتراك") },
        text = { Text("سيتوقف حفظ التعديلات لهذا المحل فوراً ويبقى عرض بياناته فقط. تستطيع التمديد لاحقاً.") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; vm.endNow(s.owner) }) { Text("إنهاء", color = Red) } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("إلغاء") } },
    )
}

@Composable
private fun Info(k: String, v: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(v, modifier = Modifier.weight(1f))
    }
}
