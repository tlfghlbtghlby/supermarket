@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

sealed interface Route {
    data class Main(val tab: Int) : Route
    data class Debtor(val id: String) : Route
    data class Supplier(val id: String) : Route
    data class AllTx(val suppliers: Boolean) : Route
    data object Settings : Route
    data class Trash(val kind: Int) : Route
    data class Pos(val key: String) : Route
    data class Page(val key: String) : Route
    data object Inbox : Route
}

@Composable
fun PlanCard(vm: AppVm) {
    val lic by vm.license.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val ok = !lic.known || lic.active
    val planName = when (lic.plan) { "trial", "" -> "تجريبي"; "paid", "pro", "custom", "1_month", "2_months", "1_year", "lifetime" -> "مدفوع"; else -> lic.plan }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBox(Icons.Default.WorkspacePremium, Blue, 46)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("خطة الحساب", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(planName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Chip(if (ok) "فعّال" else "منتهي", if (ok) Green else Red)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    lic.expiresAt?.let { Chip(it.take(10), Gray, Icons.Default.CalendarMonth) }
                    Chip(if (ok) "الخطة فعّالة" else "الخطة غير فعالة", if (ok) Green else Red)
                }
                Chip("الجهاز المسؤول", Green, Icons.Default.Smartphone)
                lic.daysLeft?.let { if (ok) Text("يتبقى $it يوم", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        LicenseCard(vm)
    }
}

@Composable
fun Chip(text: String, color: androidx.compose.ui.graphics.Color, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)) }
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
    }
}

@Composable
fun SettingsScreen(vm: AppVm, onBack: () -> Unit, push: (Route) -> Unit) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    val shopS by vm.shop.collectAsStateWithLifecycle()
    val supOn = shopS?.suppliersEnabled != false
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val p = vm.prefs
    var open by rememberSaveable { mutableStateOf("") }
    var dlg by remember { mutableStateOf("") }
    fun sec(k: String) = if (open == k) "" else k
    fun page(k: String) = { push(Route.Page(k)) }

    SubScreen("الإعدادات", onBack) {
        if (vm.api.isOwnerAccount) PlanCard(vm)

        if (vm.api.isManager) SettingNav(Icons.Default.Groups, "الموظفون", "إضافة موظفين وتحديد صلاحياتهم ورموز دخولهم", Teal, onClick = page("staff"))
        if (vm.api.isOwnerAccount) SettingSection("الحساب والبيانات", "الحسابات، الأجهزة، النسخ الاحتياطي والعمل دون إنترنت", Icons.Default.ManageAccounts, Blue, open == "acc", { open = sec("acc") }) {
            SettingNav(Icons.Default.Edit, "تعديل بيانات الحساب", "اسم المحل، صاحب المحل، الهاتف، العنوان، العملة", Blue, onClick = page("account_edit"))
            SettingNav(Icons.Default.Group, "إدارة الحسابات", "الحساب الحالي والخروج منه", Blue, onClick = page("accounts"))
            SettingNav(Icons.Default.Devices, "الأجهزة المرتبطة", "الأجهزة التي تعمل بهذا الحساب", Green, onClick = page("devices"))
            SettingNav(Icons.Default.CloudOff, "الاستخدام بدون إنترنت", "كيف يعمل التطبيق عند انقطاع الإنترنت", Purple, onClick = page("offline"))
            SettingNav(Icons.Default.Lock, "تغيير كلمة المرور", "تحديث كلمة مرور الحساب", Orange, onClick = page("password"))
            if (vm.api.isManager) SettingNav(Icons.Default.Backup, "النسخ الاحتياطي والاستعادة", "حفظ نسخة من كل بياناتك", Teal, onClick = page("backup"))
            SettingNav(Icons.Default.DeleteSweep, "الحركات المحذوفة", "استرجاع حركات الزبائن أو الموردين المحذوفة خلال آخر ${Config.TRASH_DAYS} يوماً", Orange) { push(Route.Trash(0)) }
            SettingNav(Icons.Default.PersonOff, "الزبائن المحذوفون", "استرجاع الزبون والحركات التي حُذفت معه خلال ${Config.TRASH_DAYS} يوماً", Orange) { push(Route.Trash(1)) }
            if (supOn) SettingNav(Icons.Default.LocalShipping, "الموردون المحذوفون", "استرجاع المورد والحركات التي حُذفت معه خلال ${Config.TRASH_DAYS} يوماً", Orange) { push(Route.Trash(2)) }
        }

        SettingSection("طريقة استخدام التطبيق", "خصص الإضافة والبحث وما يظهر في الصفحات", Icons.Default.Tune, Purple, open == "use", { open = sec("use") }) {
            SettingToggle(Icons.Default.VolumeUp, "صوت قراءة الباركود", "تشغيل صوت عند قراءة الباركود", ps.bool(K.BARCODE_SOUND, true)) { p.set(K.BARCODE_SOUND, it) }
            SettingToggle(Icons.Default.Calculate, "استخدام الحاسبة عند الإضافة", "فتح الحاسبة تلقائياً عند إضافة المبلغ", ps.bool(K.CALC_ON_ADD)) { p.set(K.CALC_ON_ADD, it) }
            SettingNav(Icons.Default.NoteAlt, "ملاحظات الحركات الافتراضية", "نص يظهر تلقائياً عند تسجيل كل حركة", Purple, onClick = page("notes"))
            SettingToggle(Icons.Default.Search, "بحث الزبائن في الرئيسية", "إظهار شريط بحث الزبائن في الصفحة الرئيسية", ps.bool(K.SEARCH_CUSTOMERS_HOME)) { p.set(K.SEARCH_CUSTOMERS_HOME, it) }
            SettingToggle(Icons.Default.Inventory2, "بحث المنتجات في الرئيسية", "إظهار شريط بحث المنتجات في الصفحة الرئيسية", ps.bool(K.SEARCH_PRODUCTS_HOME)) { p.set(K.SEARCH_PRODUCTS_HOME, it) }
            SettingToggle(Icons.Default.Undo, "العودة بعد إضافة المبلغ", "الرجوع تلقائياً بعد حفظ الحركة", ps.bool(K.BACK_AFTER_ADD, true)) { p.set(K.BACK_AFTER_ADD, it) }
            SettingNav(Icons.Default.VisibilityOff, "إخفاء أرقام الرئيسية", "اختر البطاقات التي تُخفى أرقامها", Purple, onClick = page("hide_home"))
            SettingToggle(Icons.Default.HourglassEmpty, "إخفاء تحميل إضافة المبلغ", "عدم عرض مؤشر التحميل أثناء الإضافة", ps.bool(K.HIDE_ADD_LOADING)) { p.set(K.HIDE_ADD_LOADING, it) }
            SettingToggle(Icons.Default.Bolt, "زر التسديد السريع", "التسديد مباشرة من قائمة الزبائن", ps.bool(K.QUICK_PAY)) { p.set(K.QUICK_PAY, it) }
            if (vm.api.isManager) SettingToggle(Icons.Default.LocalShipping, "استخدام الموردين", "عند الإيقاف تختفي كل ميزات الموردين من التطبيق على كل أجهزة المحل", supOn) { on ->
                scope.launch { try { vm.repo.setSuppliersEnabled(on) } catch (e: Exception) { vm.say(friendlyError(e)) } }
            }
            SettingToggle(Icons.Default.PhoneAndroid, "رقم هاتف ثانٍ للزبون", "إظهار حقل رقم إضافي عند إضافة الزبون أو المورد", ps.bool(K.SECOND_PHONE)) { p.set(K.SECOND_PHONE, it) }
        }

        SettingSection("المظهر والحماية", "الألوان والخط وقفل التطبيق وصلاحيات الحذف", Icons.Default.Palette, Orange, open == "look", { open = sec("look") }) {
            SettingToggle(Icons.Default.DarkMode, "الوضع الداكن", "تبديل بين المظهر الداكن والفاتح", ps.bool(K.DARK, true)) { p.set(K.DARK, it) }
            FontPicker(ps.str(K.FONT, "tajawal")) { p.set(K.FONT, it) }
            SettingToggle(Icons.Default.Fingerprint, "قفل التطبيق", "كلمة مرور أو بصمة الجهاز عند الفتح", ps.bool(K.APP_LOCK)) {
                if (it && !isDeviceSecure(ctx)) vm.say("فعّل قفل الشاشة (رقم سري أو بصمة) في هاتفك أولاً")
                else { p.set(K.APP_LOCK, it); vm.unlocked.value = true }
            }
            SettingToggle(Icons.Default.DeleteForever, "إظهار حذف الحركات", "إظهار خيار حذف الحركة داخل صفحة الزبون", ps.bool(K.SHOW_DEL_TX)) { p.set(K.SHOW_DEL_TX, it) }
            PwToggle(vm, "customer", K.PW_DEL_CUSTOMER, "كلمة مرور لحذف الزبون", "طلب كلمة مرور قبل حذف أي زبون")
            if (supOn) SettingToggle(Icons.Default.DeleteForever, "إظهار حذف حركات المورد", "إظهار خيار حذف حركة المورد", ps.bool(K.SHOW_DEL_SUP_TX)) { p.set(K.SHOW_DEL_SUP_TX, it) }
            if (supOn) PwToggle(vm, "supplier", K.PW_DEL_SUPPLIER, "كلمة مرور لحذف المورد", "طلب كلمة مرور قبل حذف أي مورد")
        }

        SettingSection("الطباعة والفواتير", "الطابعة، الطباعة المباشرة، الشعارات وبيانات الفاتورة", Icons.Default.Print, Teal, open == "print", { open = sec("print") }) {
            SettingToggle(Icons.Default.Layers, "طباعة الفواتير والوصولات على دفعات", "إرسال بطيء للطابعات الضعيفة مثل NT-1809DD", ps.bool(K.BATCH_PRINT)) { p.set(K.BATCH_PRINT, it) }
            SettingNav(Icons.Default.Bluetooth, if (ps.str(K.PRINTER_ADDR).isEmpty()) "غير متصل بالطابعة" else "الطابعة: ${ps.str(K.PRINTER_NAME)}", "اضغط للاتصال بطابعة بلوتوث", Teal, onClick = page("printer"))
            SettingNav(Icons.Default.Print, "نوع الطابعة", if (ps.str(K.PRINTER_TYPE, "escpos") == "escpos") "ESC/POS حرارية" else "أخرى", Teal, onClick = page("printer"))
            SettingToggle(Icons.Default.Preview, "معاينة الطباعة المباشرة", "عرض الفاتورة قبل الطباعة", ps.bool(K.LIVE_PREVIEW)) { p.set(K.LIVE_PREVIEW, it) }
            SettingToggle(Icons.Default.ScreenRotation, "تصحيح اتجاه الطباعة", "إن ظهرت الطباعة معكوسة", ps.bool(K.FIX_ORIENTATION)) { p.set(K.FIX_ORIENTATION, it) }
            SettingToggle(Icons.Default.BluetoothConnected, "الاتصال التلقائي بالطابعة", "الاتصال بآخر طابعة عند فتح التطبيق", ps.bool(K.AUTO_CONNECT)) { p.set(K.AUTO_CONNECT, it) }
            SettingToggle(Icons.Default.Receipt, "طباعة الحركة بعد الإضافة", "طباعة وصل تلقائي بعد كل حركة", ps.bool(K.PRINT_AFTER_ADD)) { p.set(K.PRINT_AFTER_ADD, it) }
            SettingNav(Icons.Default.Phone, "رقم هاتف الفاتورة", ps.str(K.INVOICE_PHONE).ifEmpty { "يظهر أسفل الفاتورة" }, Teal, onClick = page("invoice_phone"))
            SettingNav(Icons.Default.Image, "شعار المحل", "للـ PDF والطابعة الحرارية", Teal, onClick = page("logo"))
        }

        if (vm.api.isOwnerAccount) SettingSection("الرسائل والربط", "واتساب وSMS وبوت التليكرام وقوالب الرسائل", Icons.Default.Chat, Green, open == "msg", { open = sec("msg") }) {
            SettingToggle(Icons.Default.Chat, "إرسال رسالة واتساب", "إرسال رسالة للزبون عند كل حركة", ps.bool(K.WA_ENABLED, true)) { p.set(K.WA_ENABLED, it) }
            SettingNav(Icons.Default.Link, "ربط واتساب (إرسال تلقائي)", "إرسال الرسائل من رقمك بدون فتح واتساب", Green, onClick = page("wa_link"))
            SettingToggle(Icons.Default.Sms, "إرسال رسالة SMS", "عند التفعيل يتوقف واتساب التلقائي", ps.bool(K.SMS_ENABLED)) { p.set(K.SMS_ENABLED, it) }
            SettingToggle(Icons.Default.History, "إظهار مبلغ الدين السابق", "إضافة الدين السابق داخل الرسالة", ps.bool(K.SHOW_PREV_DEBT, true)) { p.set(K.SHOW_PREV_DEBT, it) }
            SettingNav(Icons.Default.Edit, "تخصيص رسائل الواتساب وSMS", "قوالب الدين والتسديد والتذكير", Green, onClick = page("msg_templates"))
            SettingNav(Icons.Default.Send, "ربط بوت التليكرام", "إشعار فوري على تلغرام بكل حركة", Blue, onClick = page("telegram"))
        }

        if (!vm.api.isOwnerAccount) SettingSection("الحساب", "أنت تعمل كموظف: ${vm.api.empName}", Icons.Default.ManageAccounts, Blue, open == "acc", { open = sec("acc") }) {
            if (vm.api.isManager) {
                SettingNav(Icons.Default.DeleteSweep, "الحركات المحذوفة", "استرجاع حركات الزبائن أو الموردين المحذوفة خلال آخر ${Config.TRASH_DAYS} يوماً", Orange) { push(Route.Trash(0)) }
                SettingNav(Icons.Default.PersonOff, "الزبائن المحذوفون", "استرجاع زبون وحركاته", Orange) { push(Route.Trash(1)) }
                if (supOn) SettingNav(Icons.Default.LocalShipping, "الموردون المحذوفون", "استرجاع مورد وحركاته", Orange) { push(Route.Trash(2)) }
            }
            SettingNav(Icons.Default.Logout, "تسجيل الخروج", "", Orange) { dlg = "logout" }
        }
        if (vm.api.isOwnerAccount) SettingSection("المساعدة والحساب", "الدعم والتواصل وإدارة الحساب", Icons.Default.Help, Gray, open == "help", { open = sec("help") }) {
            SettingNav(Icons.Default.Send, "قناة التليكرام", "آخر الأخبار والتحديثات", Blue) { scope.launch { val u = vm.api.appSetting("telegram_channel"); openUrl(ctx, if (u.startsWith("https://t.me/") || u.startsWith("https://telegram.me/")) u else "https://t.me/deptstbot") } }
            SettingNav(Icons.Default.SupportAgent, "التواصل مع الدعم", "نرد عليك عبر واتساب", Green) { openUrl(ctx, "https://wa.me/$SUPPORT_WHATSAPP") }
            SettingNav(Icons.Default.Logout, "تسجيل الخروج", "", Orange) { dlg = "logout" }
            SettingNav(Icons.Default.DeleteForever, "حذف الحساب", "حذف الحساب وكل بياناته نهائياً", danger = true, onClick = page("delete_account"))
        }
    }

    if (dlg == "logout") ConfirmDialog("تسجيل الخروج", "سيتم الخروج من الحساب على هذا الجهاز. تأكد أن كل بياناتك تمت مزامنتها قبل الخروج.", "خروج", { dlg = "" }) { dlg = ""; vm.logout() }
}

fun openUrl(ctx: android.content.Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

fun isDeviceSecure(ctx: android.content.Context): Boolean =
    (ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure

@Composable
private fun PwToggle(vm: AppVm, slot: String, key: String, title: String, sub: String) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    var set by remember { mutableStateOf(false) }
    val on = ps.bool(key) && vm.prefs.hasPassword(slot)
    SettingToggle(Icons.Default.Key, title, sub, on) {
        if (it) set = true else { vm.prefs.set(key, false); vm.prefs.clearPassword(slot) }
    }
    if (set) SetPasswordDialog(title, { set = false }) { pw -> vm.prefs.setPassword(slot, pw); vm.prefs.set(key, true); set = false }
}

@Composable
private fun FontPicker(cur: String, onPick: (String) -> Unit) {
    val fonts = listOf("rubik" to "Rubik", "notokufi" to "Noto Kufi", "tajawal" to "Tajawal")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(Icons.Default.TextFields, Orange, 42)
            Column(Modifier.padding(horizontal = 12.dp)) { Text("خط التطبيق", fontWeight = FontWeight.Medium); Text("اختر الخط الذي يعجبك", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fonts.forEach { (k, label) -> FilterChip(cur == k, { onPick(k) }, label = { Text(label) }) }
        }
    }
}

// ---------------- صفحات فرعية ----------------

@Composable
fun SettingsPage(vm: AppVm, key: String, onBack: () -> Unit) {
    when (key) {
        "account_edit" -> AccountEditPage(vm, onBack)
        "accounts" -> AccountsPage(vm, onBack)
        "devices" -> DevicesPage(vm, onBack)
        "offline" -> OfflinePage(onBack)
        "password" -> PasswordPage(vm, onBack)
        "backup" -> if (vm.api.isManager) BackupPage(vm, onBack) else onBack()
        "notes" -> NotesPage(vm, onBack)
        "hide_home" -> HideHomePage(vm, onBack)
        "msg_templates" -> TemplatesPage(vm, onBack)
        "telegram" -> SubScreen("ربط بوت التليكرام", onBack) { TelegramCard(vm) }
        "printer" -> PrinterPage(vm, onBack)
        "invoice_phone" -> InvoicePhonePage(vm, onBack)
        "delete_account" -> DeleteAccountPage(vm, onBack)
        "staff" -> StaffPage(vm, onBack)
        "logo" -> LogoPage(vm, onBack)
        "wa_link" -> WaLinkPage(vm, onBack)
        else -> SubScreen("", onBack) { Text("غير متوفرة") }
    }
}

@Composable
private fun AccountEditPage(vm: AppVm, onBack: () -> Unit) {
    val shop by vm.shop.collectAsStateWithLifecycle()
    var store by remember(shop?.storeName) { mutableStateOf(shop?.storeName ?: "") }
    var owner by remember(shop?.ownerName) { mutableStateOf(shop?.ownerName ?: "") }
    var phone by remember(shop?.phone) { mutableStateOf(shop?.phone ?: "") }
    var address by remember(shop?.address) { mutableStateOf(shop?.address ?: "") }
    var cur by remember(shop?.currency) { mutableStateOf(shop?.currency ?: "دينار عراقي") }
    var strict by remember(shop?.strictCreditLimit) { mutableStateOf(shop?.strictCreditLimit ?: false) }
    SubScreen("تعديل بيانات الحساب", onBack) {
        OutlinedTextField(store, { store = it }, label = { Text("اسم المحل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(owner, { owner = it }, label = { Text("اسم صاحب المحل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(phone, { phone = it }, label = { Text("رقم الهاتف") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(address, { address = it }, label = { Text("العنوان") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cur, { cur = it }, label = { Text("العملة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SettingToggle(Icons.Default.Block, "منع تجاوز حد الدين", "عدم السماح بتسجيل دين فوق الحد المحدد للزبون", strict) { strict = it }
        Button(
            onClick = {
                vm.run(onDone = { vm.say("تم الحفظ"); onBack() }) {
                    vm.repo.updateShopInfo(owner.trim(), phone.trim(), address.trim(), store.trim(), cur.trim().ifEmpty { "دينار عراقي" })
                    vm.repo.updateShop(store.trim(), cur.trim().ifEmpty { "دينار عراقي" }, strict, shop?.whatsappMessage ?: "")
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("حفظ") }
    }
}

@Composable
private fun AccountsPage(vm: AppVm, onBack: () -> Unit) {
    val shop by vm.shop.collectAsStateWithLifecycle()
    var out by remember { mutableStateOf(false) }
    SubScreen("إدارة الحسابات", onBack) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(shop?.storeName ?: "")
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(shop?.storeName ?: "", fontWeight = FontWeight.Bold)
                    Text(vm.api.email ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Chip("الحساب الحالي", Green)
            }
        }
        OutlinedButton(onClick = { out = true }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل الخروج من هذا الحساب") }
    }
    if (out) ConfirmDialog("تسجيل الخروج", "تأكد أن كل بياناتك تمت مزامنتها قبل الخروج.", "خروج", { out = false }) { out = false; vm.logout() }
}

@Composable
private fun DevicesPage(vm: AppVm, onBack: () -> Unit) {
    var list by remember { mutableStateOf<List<JsonObject>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var kill by remember { mutableStateOf<JsonObject?>(null) }
    val me = vm.deviceId()
    fun load() { vm.run { try { list = vm.repo.devices(); err = null } catch (e: Exception) { err = friendlyError(e) } } }
    LaunchedEffect(Unit) { load() }
    SubScreen("الأجهزة المرتبطة", onBack) {
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (list == null && err == null) CircularProgressIndicator()
        list?.forEach { d ->
            val mine = d.s("device_id") == me
            val ended = d.b("is_terminated")
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBox(Icons.Default.Smartphone, if (ended) Gray else Green, 46)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(d.s("name").ifEmpty { "جهاز" } + if (mine) " (هذا الجهاز)" else "", fontWeight = FontWeight.Bold)
                        Text("آخر نشاط: " + fmtDateTime(d.sn("last_active_at") ?: d.s("created_at")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                            if (d.b("is_main")) Chip("الجهاز المسؤول", Green)
                            if (ended) Chip("أُنهيت جلسته", Red)
                        }
                    }
                    if (!mine && !ended) TextButton(onClick = { kill = d }) { Text("إنهاء", color = Red) }
                }
            }
        }
        Text("يمكنك الدخول بنفس الحساب من أي جهاز وستتزامن البيانات تلقائياً. إنهاء جلسة جهاز يُخرجه من الحساب.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    kill?.let { d ->
        ConfirmDialog("إنهاء الجلسة", "سيُخرَج هذا الجهاز من الحساب.", "إنهاء", { kill = null }) {
            kill = null
            vm.run(onDone = { load() }) { vm.repo.terminateDevice(d.s("id")) }
        }
    }
}

@Composable
private fun DeleteAccountPage(vm: AppVm, onBack: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    SubScreen("حذف الحساب", onBack) {
        Text("سيُحذف حسابك وكل زبائنك وموردينك وحركاتك نهائياً من كل الأجهزة ولا يمكن التراجع. احفظ نسخة احتياطية أولاً إن أردت.", color = Red)
        OutlinedTextField(pw, { pw = it }, label = { Text("أدخل كلمة المرور للتأكيد") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(ok, { ok = it }); Text("أفهم أن الحذف نهائي") }
        Button(
            enabled = ok && pw.isNotBlank() && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = Red),
            onClick = {
                busy = true
                vm.run(onDone = { vm.logout() }) { try { vm.repo.deleteAccount(pw) } catch (e: Exception) { busy = false; throw e } }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("حذف الحساب نهائياً") }
    }
}

@Composable
private fun LogoPage(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val ps by vm.ps.collectAsStateWithLifecycle()
    var ver by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.run(onDone = { ver++; vm.say("تم حفظ الشعار") }) { withContext(Dispatchers.IO) { Logo.save(ctx, uri) } }
    }
    val bmp = remember(ver) { Logo.load(ctx) }
    SubScreen("شعار المحل", onBack) {
        Text("يظهر الشعار أعلى كشف الحساب PDF وأعلى وصل الطابعة الحرارية.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (bmp != null) androidx.compose.foundation.Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().height(140.dp))
        Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (bmp == null) "اختيار صورة الشعار" else "تغيير الشعار") }
        if (bmp != null) OutlinedButton(onClick = { Logo.delete(ctx); ver++ }, modifier = Modifier.fillMaxWidth()) { Text("حذف الشعار") }
        SettingToggle(Icons.Default.Image, "إضافة شعار لملفات PDF", "", ps.bool(K.PDF_LOGO)) { vm.prefs.set(K.PDF_LOGO, it) }
        SettingToggle(Icons.Default.Image, "إضافة شعار للطابعة الحرارية", "", ps.bool(K.THERMAL_LOGO)) { vm.prefs.set(K.THERMAL_LOGO, it) }
    }
}

@Composable
private fun OfflinePage(onBack: () -> Unit) {
    SubScreen("الاستخدام بدون إنترنت", onBack) {
        listOf(
            Icons.Default.CloudOff to "التطبيق يعمل كاملاً بدون إنترنت، وكل ما تسجله يُحفظ على جهازك فوراً.",
            Icons.Default.Sync to "عند عودة الإنترنت تُرسل التغييرات تلقائياً وبسرعة، ولا يُرسل إلا ما تغيّر.",
            Icons.Default.Refresh to "زر المزامنة أعلى الصفحة الرئيسية يفرض المزامنة في أي وقت.",
            Icons.Default.DeleteSweep to "المحذوفات تبقى في السلة ${Config.TRASH_DAYS} يوماً ويمكن استرجاعها.",
        ).forEach { (i, t) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBox(i, Purple, 42)
                Text(t, Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable
private fun PasswordPage(vm: AppVm, onBack: () -> Unit) {
    var cur by remember { mutableStateOf("") }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val kb = KeyboardOptions(keyboardType = KeyboardType.Password)
    SubScreen("تغيير كلمة المرور", onBack) {
        OutlinedTextField(cur, { cur = it }, label = { Text("كلمة المرور الحالية") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(a, { a = it }, label = { Text("كلمة المرور الجديدة") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(b, { b = it }, label = { Text("أعد كتابة الجديدة") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = kb, modifier = Modifier.fillMaxWidth())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = !busy,
            onClick = {
                err = null
                if (cur.isBlank()) { err = "أدخل كلمة المرور الحالية"; return@Button }
                if (a.length < 6) { err = "كلمة المرور الجديدة قصيرة (6 أحرف على الأقل)"; return@Button }
                if (a != b) { err = "الكلمتان غير متطابقتين"; return@Button }
                busy = true
                vm.run(onDone = { busy = false; vm.say("تم تغيير كلمة المرور"); onBack() }) {
                    try { vm.api.changePassword(cur, a) } catch (e: Exception) { busy = false; throw e }
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("تغيير") }
    }
}

@Composable
private fun BackupPage(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val dao = vm.repo.dao
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.run(onDone = { vm.say("تم حفظ النسخة الاحتياطية") }) {
            withContext(Dispatchers.IO) {
                val j = buildJsonObject {
                    put("app", "debtbook"); put("version", 1); put("owner", vm.api.userId ?: ""); put("exportedAt", nowIso())
                    put("customers", buildJsonArray { dao.allDebtors().forEach { add(buildJsonObject { put("id", it.id); put("name", it.name); put("phone", it.phone); put("phone2", it.phone2); put("address", it.address); put("notes", it.notes); put("creditLimit", it.creditLimit); put("deleted", it.deletedAt != null) }) } })
                    put("customerTransactions", buildJsonArray { dao.allTx().forEach { add(buildJsonObject { put("id", it.id); put("customerId", it.debtorId); put("type", it.type); put("amount", it.amount); put("date", it.occurredAt); put("description", it.description); put("notes", it.notes); put("method", it.paymentMethod); put("deleted", it.deletedAt != null) }) } })
                    put("suppliers", buildJsonArray { dao.allSuppliers().forEach { add(buildJsonObject { put("id", it.id); put("name", it.name); put("company", it.companyName); put("phone", it.phone); put("phone2", it.phone2); put("category", it.category); put("notes", it.notes); put("creditLimit", it.creditLimit); put("deleted", it.deletedAt != null) }) } })
                    put("supplierTransactions", buildJsonArray { dao.allSupplierTx().forEach { add(buildJsonObject { put("id", it.id); put("supplierId", it.supplierId); put("type", it.type); put("amount", it.amount); put("date", it.occurredAt); put("description", it.description); put("notes", it.notes); put("method", it.paymentMethod); put("deleted", it.deletedAt != null) }) } })
                }
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(j.toString().toByteArray()) }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.run {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "" }
            val n = try { vm.repo.importBackup(text) } catch (e: IllegalArgumentException) { throw e } catch (e: kotlinx.serialization.SerializationException) { throw IllegalArgumentException("الملف غير صالح") }
            vm.say(if (n == 0) "لا توجد عناصر جديدة للاستعادة" else "تمت استعادة $n عنصراً")
        }
    }
    SubScreen("النسخ الاحتياطي والاستعادة", onBack) {
        Text("بياناتك محفوظة تلقائياً وآمنة على حسابك. يمكنك أيضاً حفظ نسخة كاملة كملف على جهازك.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { launcher.launch("debtbook-backup-${java.time.LocalDate.now()}.json") }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Icon(Icons.Default.Download, null); Text("  حفظ نسخة احتياطية") }
        OutlinedButton(onClick = { picker.launch(arrayOf("application/json", "*/*")) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Icon(Icons.Default.Upload, null); Text("  استعادة من ملف") }
        Text("الاستعادة تضيف العناصر غير الموجودة فقط ولا تحذف شيئاً. والدخول من أي جهاز يسترجع كل بياناتك تلقائياً.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NotesPage(vm: AppVm, onBack: () -> Unit) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    val supOn = vm.shop.collectAsStateWithLifecycle().value?.suppliersEnabled != false
    val items = listOf(K.NOTE_DEBT to "ملاحظة الدين الافتراضية", K.NOTE_PAY to "ملاحظة التسديد الافتراضية") + if (supOn) listOf(K.NOTE_SUP_BILL to "ملاحظة فاتورة المورد", K.NOTE_SUP_PAY to "ملاحظة تسديد المورد") else emptyList()
    val vals = remember { items.map { mutableStateOf(ps.str(it.first)) } }
    SubScreen("ملاحظات الحركات الافتراضية", onBack) {
        items.forEachIndexed { i, (_, label) -> OutlinedTextField(vals[i].value, { vals[i].value = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth()) }
        Button(onClick = { items.forEachIndexed { i, (k, _) -> vm.prefs.set(k, vals[i].value.trim()) }; vm.say("تم الحفظ"); onBack() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("حفظ") }
    }
}

@Composable
private fun HideHomePage(vm: AppVm, onBack: () -> Unit) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    val hidden = ps.str(K.HIDE_HOME).split(",").filter { it.isNotEmpty() }.toSet()
    SubScreen("إخفاء أرقام الرئيسية", onBack) {
        Text("اختر البطاقات التي تريد إخفاء أرقامها (تظهر نقاط بدل الرقم).", color = MaterialTheme.colorScheme.onSurfaceVariant)
        HOME_CARDS.forEach { (k, label) ->
            SettingToggle(Icons.Default.VisibilityOff, label, "", k in hidden) { on -> vm.prefs.setHidden(if (on) hidden + k else hidden - k) }
        }
    }
}

@Composable
private fun TemplatesPage(vm: AppVm, onBack: () -> Unit) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    var debt by remember { mutableStateOf(ps.str(K.MSG_DEBT).ifBlank { DEF_MSG_DEBT }) }
    var pay by remember { mutableStateOf(ps.str(K.MSG_PAY).ifBlank { DEF_MSG_PAY }) }
    var remind by remember(shop?.whatsappMessage) { mutableStateOf(shop?.whatsappMessage?.ifBlank { DEF_MSG_REMIND } ?: DEF_MSG_REMIND) }
    SubScreen("تخصيص رسائل الواتساب وSMS", onBack) {
        Text("يمكنك استخدام: {NAME} اسم الزبون، {STORE} اسم المحل، {AMOUNT} المبلغ، {CURRENCY} العملة، {BALANCE} الرصيد، {PREVIOUS} الدين السابق، {DATE} التاريخ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(debt, { debt = it }, label = { Text("رسالة تسجيل دين") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pay, { pay = it }, label = { Text("رسالة تسجيل تسديد") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(remind, { remind = it }, label = { Text("رسالة التذكير") }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                vm.prefs.set(K.MSG_DEBT, debt.trim()); vm.prefs.set(K.MSG_PAY, pay.trim())
                vm.run(onDone = { vm.say("تم الحفظ"); onBack() }) {
                    val s = shop
                    vm.repo.updateShop(s?.storeName ?: "", s?.currency ?: "دينار عراقي", s?.strictCreditLimit ?: false, remind.trim())
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("حفظ") }
        OutlinedButton(onClick = { debt = DEF_MSG_DEBT; pay = DEF_MSG_PAY; remind = DEF_MSG_REMIND }, modifier = Modifier.fillMaxWidth()) { Text("استعادة النصوص الافتراضية") }
    }
}

@Composable
private fun InvoicePhonePage(vm: AppVm, onBack: () -> Unit) {
    val ps by vm.ps.collectAsStateWithLifecycle()
    var v by remember { mutableStateOf(ps.str(K.INVOICE_PHONE)) }
    SubScreen("رقم هاتف الفاتورة", onBack) {
        OutlinedTextField(v, { v = it }, label = { Text("الهاتف الذي يظهر في الفاتورة") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
        Button(onClick = { vm.prefs.set(K.INVOICE_PHONE, v.trim()); onBack() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("حفظ") }
    }
}

@Composable
private fun PrinterPage(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val ps by vm.ps.collectAsStateWithLifecycle()
    var devices by remember { mutableStateOf(Printer.bonded(ctx)) }
    var busy by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { devices = Printer.bonded(ctx) }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 31 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            perm.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
    }
    val width = ps.str(K.PRINTER_TYPE, "58")
    SubScreen("الطابعة", onBack) {
        Text("اقرن الطابعة أولاً من إعدادات البلوتوث في هاتفك، ثم اخترها هنا.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(width == "58", { vm.prefs.set(K.PRINTER_TYPE, "58") }, label = { Text("طابعة 58 مم") })
            FilterChip(width == "80", { vm.prefs.set(K.PRINTER_TYPE, "80") }, label = { Text("طابعة 80 مم") })
        }
        if (devices.isEmpty()) Text("لا توجد أجهزة مقرونة. اقرن الطابعة ثم ارجع.", color = MaterialTheme.colorScheme.error)
        devices.forEach { d ->
            @Suppress("MissingPermission")
            val name = try { d.name ?: d.address } catch (e: SecurityException) { d.address }
            SettingNav(Icons.Default.Print, name, if (ps.str(K.PRINTER_ADDR) == d.address) "المحددة الآن" else d.address, if (ps.str(K.PRINTER_ADDR) == d.address) Green else Teal) {
                vm.prefs.set(K.PRINTER_ADDR, d.address); vm.prefs.set(K.PRINTER_NAME, name); vm.say("تم اختيار الطابعة")
            }
        }
        if (ps.str(K.PRINTER_ADDR).isNotEmpty()) {
            Button(enabled = !busy, onClick = { busy = true; vm.run(onDone = { busy = false }) { try { vm.printTest() } finally { busy = false } } }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("طباعة تجريبية") }
        }
        OutlinedButton(onClick = { devices = Printer.bonded(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("تحديث القائمة") }
    }
}

@Composable
private fun WaLinkPage(vm: AppVm, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val linked by WaManager.linked.collectAsStateWithLifecycle()
    val connected by WaManager.connected.collectAsStateWithLifecycle()
    val code by WaManager.pairCode.collectAsStateWithLifecycle()
    val queued by WaManager.queued.collectAsStateWithLifecycle()
    val err by WaManager.lastError.collectAsStateWithLifecycle()
    var phone by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testTo by remember { mutableStateOf("") }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(code) {
        if (code != null) {
            kotlinx.coroutines.delay(180_000)
            if (!WaManager.linked.value) { WaManager.cancelPair(); WaManager.lastError.value = "لم يكتمل الربط. اضغط «الحصول على رمز الربط» وأعد المحاولة" }
        }
    }
    LaunchedEffect(Unit) {
        try { WaManager.init(ctx) } catch (e: Throwable) { WaManager.lastError.value = "تعذر تشغيل واتساب على هذا الجهاز" }
        if (Build.VERSION.SDK_INT >= 33) notif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    SubScreen("ربط واتساب", onBack) {
        if (!linked) {
            Text("اربط رقم واتساب المحل مرة واحدة، وبعدها يرسل التطبيق رسائل الزبائن تلقائياً بدون فتح واتساب.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(phone, { phone = it }, label = { Text("رقم واتساب المحل (مع رمز الدولة)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            Button(
                enabled = !busy && phone.filter { it.isDigit() }.length >= 8,
                onClick = {
                    busy = true
                    vm.run(onDone = { busy = false }) { try { WaManager.pair(ctx, whatsappNumber(phone)) } catch (e: Throwable) { busy = false; throw Exception(e.message ?: "تعذر الربط") } }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("الحصول على رمز الربط") }
            code?.let {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("رمز الربط", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Blue, modifier = Modifier.weight(1f))
                            FilledTonalButton(onClick = {
                                (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("code", it))
                                vm.say("تم نسخ الرمز")
                            }) { Icon(Icons.Default.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("نسخ") }
                        }
                        Text("افتح واتساب ← الإعدادات ← الأجهزة المرتبطة ← ربط جهاز ← الربط برقم الهاتف بدلاً من ذلك ← أدخل هذا الرمز.")
                        Text("بعد إدخال الرمز عد إلى هذا التطبيق وانتظر قليلاً حتى يكتمل الربط.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } else {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBox(Icons.Default.Chat, Green, 46)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("واتساب مربوط", fontWeight = FontWeight.Bold)
                    Text(if (connected) "متصل" else "سيتصل عند أول رسالة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Chip(if (queued > 0) "$queued بالانتظار" else "جاهز", if (queued > 0) Orange else Green)
            }
            OutlinedTextField(testTo, { testTo = it }, label = { Text("رقم لرسالة تجريبية") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            Button(enabled = testTo.filter { it.isDigit() }.length >= 8, onClick = { WaManager.enqueue(ctx, testTo, "رسالة تجريبية من تطبيق VIP Market ✓"); vm.say("أُضيفت للإرسال") }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("إرسال رسالة تجريبية") }
            err?.let { Text("آخر خطأ: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            var unrestricted by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { unrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName) }
            if (!unrestricted) Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("لضمان عمل الإرسال بالخلفية", fontWeight = FontWeight.Bold)
                    Text("بعض الهواتف توقف التطبيقات بالخلفية. اسمح للتطبيق بالعمل دون قيود البطارية.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        try { ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))) } catch (_: Exception) { openUrl(ctx, "package:${ctx.packageName}") }
                    }, modifier = Modifier.fillMaxWidth()) { Text("السماح بالعمل بالخلفية") }
                }
            }
            OutlinedButton(onClick = { vm.run { WaManager.unlink(ctx); vm.say("تم فك الربط") } }, modifier = Modifier.fillMaxWidth()) { Text("فك ربط واتساب", color = Red) }
        }
    }
}
