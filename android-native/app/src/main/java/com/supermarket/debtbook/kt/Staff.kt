package com.supermarket.debtbook.kt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.time.ZoneId

/** الصلاحيات التي يختار منها المالك لكل موظف (خيار «مدير» يفعّلها كلها). */
val SUP_PERMS = setOf("supplier_tx", "del_supplier", "del_supplier_debt")
val STAFF_PERMS = listOf(
    "sale" to "البيع السريع (الكاشير)",
    "debt_pay" to "تسجيل دين وتسديد دفعة للزبائن",
    "parties" to "إضافة وتعديل الزبائن والموردين",
    "goods" to "المنتجات والمشتريات والصرفيات",
    "supplier_tx" to "حركات الموردين (فواتير وتسديد)",
    "del_debt" to "حذف دين زبون",
    "del_payment" to "حذف تسديد زبون",
    "del_customer" to "حذف زبون",
    "del_supplier" to "حذف مورد",
    "del_supplier_debt" to "حذف حركة مورد",
    "reports" to "إظهار الأرباح وسعر التكلفة",
)

private data class Emp(val id: String, val name: String, val phone: String, val manager: Boolean, val active: Boolean, val perms: Set<String>)

private fun parseEmp(o: JsonObject) = Emp(
    o.s("employee_id"), o.s("name"), o.s("phone"), o.b("manager"), o.b("active"),
    (o["perms"] as? JsonObject)?.filter { (it.value as? JsonPrimitive)?.content == "true" }?.keys ?: emptySet(),
)

private fun groupCode(c: String) = c.chunked(4).joinToString("-")

@Composable
fun StaffPage(vm: AppVm, onBack: () -> Unit) {
    val api = vm.api
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Emp>>(emptyList()) }
    var today by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var sel by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            try {
                list = api.listEmployees().map { parseEmp(it.jsonObject) }
                val zone = ZoneId.systemDefault()
                val start = java.time.LocalDate.now(zone).atStartOfDay(zone)
                today = api.employeeCollection(start.toInstant().toString(), start.plusDays(1).toInstant().toString()).map { it.jsonObject }
                err = null
            } catch (e: Exception) { err = friendlyError(e) } finally { loading = false }
        }
    }
    LaunchedEffect(Unit) { reload() }

    val cur = list.firstOrNull { it.id == sel }
    if (cur != null) {
        StaffEdit(vm, cur, onBack = { sel = null }, onChanged = { reload() })
    } else {
        SubScreen("الموظفون", onBack) {
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("إضافة موظف")
            }
            if (today.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("ما حصّله كل موظف اليوم", fontWeight = FontWeight.Bold)
                        today.forEach { r ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(r.s("name").ifEmpty { "المدير" })
                                Text("${fmtMoney(r.d("total") ?: 0.0)} ${currencyLabel(r.s("currency"))}  (${(r.d("cnt") ?: 0.0).toInt()})", fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            if (loading && list.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            if (!loading && list.isEmpty() && err == null)
                Text("لا يوجد موظفون بعد. أضف موظفاً ليدخل بحسابه وصلاحياته.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.forEach { e ->
                val sub = buildString {
                    append(if (e.manager) "مدير" else "${e.perms.size} صلاحية")
                    if (e.phone.isNotEmpty()) append("  •  ${e.phone}")
                    if (!e.active) append("  •  موقوف")
                }
                SettingNav(if (e.manager) Icons.Default.AdminPanelSettings else Icons.Default.Person, e.name, sub, if (e.active) Blue else Gray) { sel = e.id }
            }
        }
    }
    if (adding) AddStaffDialog(vm, onDismiss = { adding = false }, onDone = { adding = false; reload(); sel = it })
}

@Composable
private fun AddStaffDialog(vm: AppVm, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val supOn = vm.shop.collectAsStateWithLifecycle().value?.suppliersEnabled != false
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var manager by remember { mutableStateOf(false) }
    var perms by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, title = { Text("إضافة موظف") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم الموظف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = normalizeDigits(it) }, label = { Text("رقم الهاتف") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور (8 أحرف على الأقل)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                if (vm.api.isOwnerAccount) PermRow("مدير (كل الصلاحيات)", manager) { manager = it }
                if (!manager) STAFF_PERMS.filter { supOn || it.first !in SUP_PERMS }.forEach { (k, label) -> PermRow(label, k in perms) { on -> perms = if (on) perms + k else perms - k } }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                if (name.isBlank()) { err = "أدخل اسم الموظف"; return@Button }
                if (phone.isBlank()) { err = "أدخل رقم الهاتف"; return@Button }
                if (pw.length < 8) { err = "كلمة المرور 8 أحرف على الأقل"; return@Button }
                busy = true; err = null
                scope.launch {
                    try {
                        val r = vm.api.empAdmin(buildJsonObject {
                            put("action", "create"); put("name", name.trim()); put("phone", phone); put("password", pw)
                            put("manager", manager); put("perms", buildJsonObject { perms.forEach { put(it, true) } })
                        })
                        onDone(r.s("id"))
                    } catch (e: Exception) { err = friendlyError(e) } finally { busy = false }
                }
            }) { Text(if (busy) "..." else "إنشاء") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } },
    )
}

@Composable
private fun PermRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(on, onChange)
    }
}

@Composable
private fun StaffEdit(vm: AppVm, e: Emp, onBack: () -> Unit, onChanged: () -> Unit) {
    val supOn = vm.shop.collectAsStateWithLifecycle().value?.suppliersEnabled != false
    val api = vm.api
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var name by remember(e.id) { mutableStateOf(e.name) }
    var phone by remember(e.id) { mutableStateOf(e.phone) }
    var perms by remember(e.id, e.perms) { mutableStateOf(e.perms) }
    var code by remember(e.id) { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var dlg by remember { mutableStateOf("") }
    val canEditManager = api.isOwnerAccount
    val locked = e.manager && !canEditManager && e.id != api.userId

    fun run(ok: String, body: JsonObject, after: (JsonObject) -> Unit = {}) {
        scope.launch {
            try { val r = api.empAdmin(body); msg = ok; after(r); onChanged() } catch (x: Exception) { msg = friendlyError(x) }
        }
    }
    fun base(action: String) = buildJsonObject { put("action", action); put("acc", e.id) }
    LaunchedEffect(e.id) { try { code = api.empAdmin(base("ensure_code")).s("code") } catch (_: Exception) { } }

    SubScreen(e.name, onBack) {
        if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !locked)
        Button(enabled = !locked && name.isNotBlank() && name.trim() != e.name, onClick = {
            run("تم حفظ الاسم", buildJsonObject { put("action", "set_name"); put("acc", e.id); put("name", name.trim()) })
        }) { Text("حفظ الاسم") }
        OutlinedTextField(phone, { phone = normalizeDigits(it) }, label = { Text("رقم الهاتف") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(), enabled = !locked)
        Button(enabled = !locked && phone != e.phone, onClick = {
            run("تم حفظ الرقم", buildJsonObject { put("action", "set_phone"); put("acc", e.id); put("phone", phone) })
        }) { Text("حفظ الرقم") }
        SettingNav(Icons.Default.Lock, "تعيين كلمة مرور جديدة", "يخرج الموظف من أجهزته ويدخل بالجديدة", Orange) { if (!locked) dlg = "pw" }

        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("رمز الدخول الدائم", fontWeight = FontWeight.Bold)
                Text(if (code.isEmpty()) "..." else groupCode(code), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("يدخل به الموظف بدل الهاتف وكلمة المرور (زر «أنا موظف» في شاشة الدخول).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { if (code.isNotEmpty()) { clip.setText(AnnotatedString(groupCode(code))); msg = "تم نسخ الرمز" } }) { Text("نسخ") }
                    OutlinedButton(enabled = !locked, onClick = { dlg = "rot" }) { Text("تغيير الرمز") }
                }
            }
        }

        SettingToggle(Icons.Default.PowerSettingsNew, "الحساب مفعّل", "إيقافه يمنع الموظف من الدخول ويُخرجه فوراً", e.active) { on ->
            if (!locked && e.id != api.userId) run(if (on) "تم تفعيل الحساب" else "تم إيقاف الحساب", buildJsonObject { put("action", "set_active"); put("acc", e.id); put("active", on) })
        }
        if (canEditManager) SettingToggle(Icons.Default.AdminPanelSettings, "مدير", "كل الصلاحيات، ويدير الموظفين", e.manager) { on ->
            run(if (on) "أصبح مديراً" else "أصبح موظفاً عادياً", buildJsonObject { put("action", "set_perms"); put("acc", e.id); put("manager", on); put("perms", buildJsonObject { perms.forEach { put(it, true) } }) })
        }
        if (!e.manager) {
            Text("الصلاحيات", fontWeight = FontWeight.Bold)
            STAFF_PERMS.filter { supOn || it.first !in SUP_PERMS }.forEach { (k, label) ->
                PermRow(label, k in perms) { on ->
                    if (locked) return@PermRow
                    perms = if (on) perms + k else perms - k
                    run("تم حفظ الصلاحيات", buildJsonObject { put("action", "set_perms"); put("acc", e.id); put("perms", buildJsonObject { perms.forEach { put(it, true) } }) })
                }
            }
            Text("الحذف يذهب دائماً إلى سلة المحذوفات، ولا حذف نهائي للموظف مهما كانت صلاحياته.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(enabled = !locked, onClick = { run("تم تسجيل خروج الموظف من كل أجهزته", base("logout")) }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل خروج الموظف من كل أجهزته") }
    }

    if (dlg == "pw") SetPasswordDialog("كلمة مرور جديدة لـ ${e.name}", { dlg = "" }) { pw ->
        if (pw.length < 8) { msg = "كلمة المرور 8 أحرف على الأقل"; dlg = "" }
        else { dlg = ""; run("تم تعيين كلمة المرور", buildJsonObject { put("action", "set_password"); put("acc", e.id); put("password", pw) }) }
    }
    if (dlg == "rot") ConfirmDialog("تغيير الرمز", "يتوقف الرمز القديم فوراً. هل تريد أيضاً إخراج الموظف من أجهزته الحالية؟", "تغيير وإخراجه", { dlg = "" }) {
        dlg = ""; run("تم تغيير الرمز وسُجّل خروجه", buildJsonObject { put("action", "rotate_code"); put("acc", e.id); put("logout_all", true) }) { code = it.s("code") }
    }
}
