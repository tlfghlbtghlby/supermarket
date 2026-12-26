package com.supermarket.debtbook.kt

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class SavedEmp(val id: String, val name: String, val phone: String)
class SavedShop(val owner: String, val store: String, val loginId: String, val google: Boolean, val emps: List<SavedEmp>)

/**
 * الحسابات المحفوظة على هذا الهاتف ليظهر بعد تسجيل الخروج «من أنت؟».
 * تُحفظ الأسماء والمعرّفات فقط: كل حساب يُطلب منه كلمة سره، ولا تُحفظ أي كلمة سر أبداً.
 */
object SavedAccounts {
    private fun sp(c: Context) = c.getSharedPreferences("vm_saved", Context.MODE_PRIVATE)

    fun all(c: Context): List<SavedShop> = try {
        val a = JSONArray(sp(c).getString("shops", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ea = o.optJSONArray("emps") ?: JSONArray()
            SavedShop(o.getString("owner"), o.optString("store"), o.optString("login"), o.optBoolean("google"),
                (0 until ea.length()).map { j -> ea.getJSONObject(j).let { SavedEmp(it.getString("id"), it.optString("name"), it.optString("phone")) } })
        }
    } catch (e: Exception) { emptyList() }

    private fun save(c: Context, l: List<SavedShop>) {
        val a = JSONArray()
        l.forEach { s ->
            a.put(JSONObject().put("owner", s.owner).put("store", s.store).put("login", s.loginId).put("google", s.google)
                .put("emps", JSONArray().also { arr -> s.emps.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)) } }))
        }
        sp(c).edit().putString("shops", a.toString()).apply()
    }

    private fun upsert(c: Context, owner: String, f: (SavedShop?) -> SavedShop) {
        val l = all(c).toMutableList()
        val i = l.indexOfFirst { it.owner == owner }
        val n = f(l.getOrNull(i))
        if (i >= 0) l[i] = n else l.add(n)
        save(c, l)
    }

    fun rememberOwner(c: Context, owner: String, loginId: String, google: Boolean) = upsert(c, owner) { o ->
        SavedShop(owner, o?.store ?: "", loginId.ifBlank { o?.loginId ?: "" }, google, o?.emps ?: emptyList())
    }
    fun setStore(c: Context, owner: String, store: String) {
        if (store.isBlank() || all(c).firstOrNull { it.owner == owner }?.store == store) return
        upsert(c, owner) { o -> SavedShop(owner, store, o?.loginId ?: "", o?.google ?: false, o?.emps ?: emptyList()) }
    }
    /** قائمة موظفي المحل كما يعرفها الخادم (يراها المدير)؛ يبقى رقم الهاتف المحفوظ إن لم يرجع من الخادم. */
    fun setEmployees(c: Context, owner: String, emps: List<SavedEmp>) = upsert(c, owner) { o ->
        val old = o?.emps ?: emptyList()
        SavedShop(owner, o?.store ?: "", o?.loginId ?: "", o?.google ?: false,
            emps.map { e -> if (e.phone.isBlank()) SavedEmp(e.id, e.name, old.firstOrNull { it.id == e.id }?.phone ?: "") else e })
    }
    fun rememberEmployee(c: Context, owner: String, id: String, name: String, phone: String) = upsert(c, owner) { o ->
        val old = o?.emps ?: emptyList()
        val cur = old.firstOrNull { it.id == id }
        SavedShop(owner, o?.store ?: "", o?.loginId ?: "", o?.google ?: false,
            old.filter { it.id != id } + SavedEmp(id, name.ifBlank { cur?.name ?: "" }, phone.ifBlank { cur?.phone ?: "" }))
    }
    fun removeShop(c: Context, owner: String) = save(c, all(c).filter { it.owner != owner })
    fun removeEmp(c: Context, owner: String, id: String) =
        save(c, all(c).map { s -> if (s.owner == owner) SavedShop(s.owner, s.store, s.loginId, s.google, s.emps.filter { it.id != id }) else s })
}

@Composable
private fun PersonCircle(label: String, size: Int, onClick: () -> Unit, onLong: () -> Unit) {
    val ring = Color.White
    @OptIn(ExperimentalFoundationApi::class)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLong).padding(6.dp)) {
        Box(Modifier.size(size.dp).background(Color.White.copy(alpha = 0.12f), CircleShape).border(BorderStroke(3.dp, ring), CircleShape), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size((size * 0.5f).dp)) {
                val w = this.size.width; val h = this.size.height
                drawCircle(ring, radius = w * 0.24f, center = Offset(w / 2, h * 0.28f))
                val p = Path().apply { moveTo(w * 0.04f, h); cubicTo(w * 0.04f, h * 0.62f, w * 0.96f, h * 0.62f, w * 0.96f, h); close() }
                drawPath(p, ring)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White,
            modifier = Modifier.widthIn(max = (size + 24).dp), textAlign = TextAlign.Center)
    }
}

/** شاشة «من أنت؟» بعد تسجيل الخروج: المدير والموظفون بدوائر مصغّرة، وكلٌّ يدخل بكلمة سره. */
@Composable
fun SavedAccountsScreen(vm: AppVm, onOther: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val shops = remember(tick) { SavedAccounts.all(ctx) }
    var sel by remember { mutableStateOf(if (shops.size == 1) shops[0].owner else null) }
    var ask by remember { mutableStateOf<Pair<SavedShop, SavedEmp?>?>(null) }
    var drop by remember { mutableStateOf<Pair<SavedShop, SavedEmp?>?>(null) }
    if (shops.isEmpty()) { LaunchedEffect(Unit) { onOther() }; return }
    val cur = shops.firstOrNull { it.owner == sel }
    if (cur == null) sel = null
    BackHandler(enabled = cur != null && shops.size > 1) { sel = null }

    val brush = Brush.verticalGradient(listOf(Color(0xFF0B3B36), Color(0xFF0F766E), Color(0xFF14B8A6)))
    Box(Modifier.fillMaxSize().background(brush)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(cur?.store?.ifBlank { "المحل" } ?: "الحسابات المحفوظة", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    if (cur != null && shops.size > 1) TextButton({ sel = null }, contentPadding = PaddingValues(0.dp)) { Text("‹ كل المحلات", color = Color.White.copy(alpha = 0.85f)) }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.app_logo), null, Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).padding(3.dp))
                    Text("VIP Market", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            Spacer(Modifier.height(18.dp))
            if (cur == null) {
                shops.forEach { s ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).clickable { sel = s.owner }, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(s.store.ifBlank { "محل" }, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("${s.emps.size} موظف", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                Text("تسجيل دخول المدير", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(8.dp))
                PersonCircle("المدير", 110, onClick = { ask = cur to null }, onLong = { drop = cur to null })
                if (cur.emps.isNotEmpty()) {
                    Spacer(Modifier.height(22.dp))
                    Text("الموظفون", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    cur.emps.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            row.forEach { e -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                PersonCircle(e.name.ifBlank { "موظف" }, 84, onClick = { ask = cur to e }, onLong = { drop = cur to e })
                            } }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("اضغط مطولاً على دائرة لإزالتها من هذا الهاتف", fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f))
            }
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onOther, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.8f))) {
                Text("خروج", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    ask?.let { (s, e) ->
        var pw by remember { mutableStateOf("") }
        var byCode by remember { mutableStateOf(e != null && e.phone.isBlank()) }
        var err by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val isOwner = e == null
        val googleOwner = isOwner && s.google
        val cannot = isOwner && !s.google && s.loginId.isBlank()
        fun go() {
            busy = true; err = ""
            scope.launch {
                try {
                    when {
                        googleOwner -> GoogleAuth.pick(ctx)?.let { vm.loginGoogle(it.idToken, it.rawNonce) } ?: run { busy = false; return@launch }
                        isOwner -> vm.login(s.loginId, pw)
                        byCode -> vm.loginEmployee(pw.trim(), null, null)
                        else -> vm.loginEmployee(null, e!!.phone, pw)
                    }
                    ask = null
                } catch (ex: Exception) { err = friendlyError(ex) }
                busy = false
            }
        }
        AlertDialog(onDismissRequest = { if (!busy) ask = null },
            title = { Text(if (isOwner) "دخول المدير" else "دخول ${e!!.name.ifBlank { "الموظف" }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cannot) Text("لا يوجد حساب محفوظ للمدير على هذا الهاتف. اضغط «خروج» ثم ادخل بحسابك.")
                    else if (googleOwner) Text("هذا الحساب يدخل بحساب Google. اضغط «متابعة».")
                    else {
                        OutlinedTextField(pw, { pw = if (byCode) it.uppercase() else it; err = "" }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(if (byCode) "رمز الموظف" else "كلمة المرور") },
                            visualTransformation = if (byCode) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = if (byCode) KeyboardType.Text else KeyboardType.Password))
                        if (!isOwner) TextButton({ byCode = !byCode; pw = ""; err = "" }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (byCode) "الدخول بكلمة المرور" else "الدخول بالرمز")
                        }
                    }
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { if (!cannot) TextButton(enabled = !busy && (googleOwner || pw.isNotEmpty()) && (byCode || isOwner || e!!.phone.isNotBlank()), onClick = { go() }) {
                Text(if (googleOwner) "متابعة" else "دخول") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { ask = null }) { Text(if (cannot) "حسناً" else "إلغاء") } })
    }

    drop?.let { (s, e) ->
        AlertDialog(onDismissRequest = { drop = null },
            title = { Text("إزالة من هذا الهاتف") },
            text = { Text(if (e == null) "يُزال المحل «${s.store}» بكل موظفيه من هذا الهاتف فقط، ولا يتأثر الحساب نفسه."
                else "يُزال «${e.name}» من هذا الهاتف فقط، ولا يتأثر حسابه.") },
            confirmButton = { TextButton({
                if (e == null) { SavedAccounts.removeShop(ctx, s.owner); sel = null } else SavedAccounts.removeEmp(ctx, s.owner, e.id)
                drop = null; tick++
            }) { Text("إزالة", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ drop = null }) { Text("إلغاء") } })
    }
}
