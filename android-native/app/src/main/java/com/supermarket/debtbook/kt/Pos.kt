@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// ---------------- نماذج البيانات ----------------

data class CartLine(val pid: String, val name: String, val price: Double, val qty: Double, val cost: Double = 0.0)

data class Prod(val id: String, val name: String, val buy: Double, val sell: Double, val qty: Double, val barcode: String, val expiry: String, val notes: String)

fun parseObj(s: String): JsonObject = try { Json.parseToJsonElement(s).jsonObject } catch (e: Exception) { JsonObject(emptyMap()) }

fun RecE.prod(): Prod {
    val o = parseObj(data)
    return Prod(id, o.s("name"), o.d("buy") ?: 0.0, o.d("sell") ?: 0.0, o.d("qty") ?: 0.0, o.s("barcode"), o.s("expiry"), o.s("notes"))
}

fun fmtQty(v: Double): String = DecimalFormat("#,##0.###", DecimalFormatSymbols(Locale.US)).format(v)

private fun periodStart(period: String): Instant? = when (period) {
    "DAY" -> LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant()
    "WEEK" -> Instant.now().minus(7, ChronoUnit.DAYS)
    "MONTH" -> Instant.now().minus(30, ChronoUnit.DAYS)
    else -> null
}

private fun RecE.inPeriod(s: Instant?): Boolean = s == null || (parseInstant(createdAt)?.isAfter(s) == true)

/** يفتح الكاميرا لقراءة باركود ويعيد النص */
@Composable
fun rememberBarcodeScanner(onResult: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { onResult(it) } }
    return {
        launcher.launch(ScanOptions().setBeepEnabled(true).setOrientationLocked(false).setPrompt("وجّه الكاميرا نحو الباركود"))
    }
}

private fun ean13(): String {
    val base = "20" + (1..10).map { (0..9).random() }.joinToString("")
    var sum = 0
    base.forEachIndexed { i, c -> sum += (c - '0') * (if (i % 2 == 0) 1 else 3) }
    return base + ((10 - sum % 10) % 10)
}

// ---------------- قائمة الوصول السريع ----------------

@Composable
fun QuickAccessGrid(push: (Route) -> Unit, goTab: (Int) -> Unit, close: () -> Unit, can: (String) -> Boolean = { true }) {
    data class Item(val title: String, val icon: ImageVector, val isNew: Boolean = false, val perm: String? = null, val go: () -> Unit)
    val items = listOf(
        Item("مركز التقارير", Icons.Default.Assessment, true, "reports") { push(Route.Pos("reports")) },
        Item("التقارير القديمة", Icons.Default.History, false, "reports") { push(Route.AllTx(false)) },
        Item("الصرفيات", Icons.Default.Payments, true, "goods") { push(Route.Pos("expenses")) },
        Item("الملاحظات", Icons.Default.NoteAlt) { push(Route.Pos("notes")) },
        Item("بيع سريع", Icons.Default.PointOfSale, false, "sale") { push(Route.Pos("quick")) },
        Item("المشتريات", Icons.Default.ShoppingCart, false, "goods") { push(Route.Pos("purchases")) },
        Item("المنتجات", Icons.Default.Inventory2, false, "goods") { push(Route.Pos("products")) },
        Item("المبيعات", Icons.Default.Receipt, false, "sale") { push(Route.Pos("sales")) },
        Item("الزبائن", Icons.Default.Person) { goTab(1) },
        Item("الموردين", Icons.Default.LocalShipping, false, "_sup") { goTab(2) },
    ).filter { it.perm == null || can(it.perm) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("الوصول السريع", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("${items.size} واجهات", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        items.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { it2 ->
                    Card(
                        Modifier.weight(1f).clickable { close(); it2.go() },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.5.dp, BlueBorder),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(it2.icon, null, tint = Blue, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(it2.title, fontWeight = FontWeight.Medium)
                            if (it2.isNew) Text("جديد", color = Green, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ---------------- موزّع الشاشات ----------------

@Composable
fun PosHost(vm: AppVm, key: String, onBack: () -> Unit, push: (Route) -> Unit) {
    when (key) {
        "products" -> ProductsScreen(vm, onBack)
        "quick" -> CartScreen(vm, "sale", onBack)
        "purchase_new" -> CartScreen(vm, "purchase", onBack)
        "sales" -> InvoicesScreen(vm, "sale", onBack) { push(Route.Pos("quick")) }
        "purchases" -> InvoicesScreen(vm, "purchase", onBack) { push(Route.Pos("purchase_new")) }
        "expenses" -> ExpensesScreen(vm, onBack)
        "notes" -> NotesScreen(vm, onBack)
        "reports" -> ReportsScreen(vm, onBack)
        else -> onBack()
    }
}

@Composable
private fun PosBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
        actions = { actions() },
    )
}

// ---------------- المنتجات ----------------

@Composable
fun ProductsScreen(vm: AppVm, onBack: () -> Unit) {
    val recs by vm.products.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") }
    var editId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val edit = recs.firstOrNull { it.id == editId }
    var adding by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var del by remember { mutableStateOf<RecE?>(null) }
    val soon = LocalDate.now().plusDays(30).toString()
    val parsed = remember(recs) { recs.map { it to it.prod() } }
    val list = remember(parsed, q, filter, soon) {
        parsed.filter { (_, p) ->
            (q.isBlank() || p.name.contains(q.trim(), true) || p.barcode.contains(q.trim())) &&
                when (filter) {
                    "OUT" -> p.qty <= 0
                    "EXP" -> p.expiry.isNotBlank() && p.expiry <= soon
                    else -> true
                }
        }
    }
    fun guard(b: () -> Unit) { if (lic.active) b() else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }
    Scaffold(
        topBar = { PosBar("المنتجات (${recs.size})", onBack) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { guard { adding = true } }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("منتج جديد") })
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                q, { q = it }, singleLine = true, placeholder = { Text("ابحث بالاسم أو الباركود") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(filter == "ALL", { filter = "ALL" }, label = { Text("الكل") })
                FilterChip(filter == "OUT", { filter = "OUT" }, label = { Text("نافد") })
                FilterChip(filter == "EXP", { filter = "EXP" }, label = { Text("قارب الانتهاء") })
            }
            LazyColumn(contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) item { Text("لا توجد منتجات", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.first.id }) { (r, p) ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.Bold)
                                Text("البيع: ${fmtMoney(p.sell)} $cur" + (if (vm.api.can("reports")) "  •  الشراء: ${fmtMoney(p.buy)} $cur" else ""), style = MaterialTheme.typography.bodySmall)
                                Text("الكمية: ${fmtQty(p.qty)}", style = MaterialTheme.typography.bodySmall, color = if (p.qty <= 0) DebtRed else PaidGreen)
                                if (p.barcode.isNotBlank()) Text("الباركود: ${p.barcode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (p.expiry.isNotBlank()) Text("الانتهاء: ${p.expiry}", style = MaterialTheme.typography.bodySmall, color = if (p.expiry <= soon) DebtRed else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { guard { editId = r.id } }) { Icon(Icons.Default.Edit, "تعديل") }
                            IconButton(onClick = { guard { del = r } }) { Icon(Icons.Default.Delete, "حذف") }
                        }
                    }
                }
            }
        }
    }
    if (adding || edit != null) {
        val cur0 = edit
        ProductDialog(cur0?.prod(), cur, recs.map { it.prod() }, { adding = false; editId = null }) { data, again ->
            if (cur0 == null) vm.run { vm.repo.addRec("product", data); vm.say("تمت إضافة المنتج") } else vm.run { vm.repo.updateRec(cur0.id, data); vm.say("تم الحفظ") }
            if (!again || cur0 != null) { adding = false; editId = null }
            again && cur0 == null
        }
    }
    del?.let { r ->
        ConfirmDialog("حذف المنتج", "سيُحذف المنتج «${r.prod().name}» من القائمة.", "حذف", { del = null }) {
            del = null
            vm.run { vm.repo.trashRec(r.id) }
        }
    }
}

@Composable
private fun ProductDialog(init: Prod?, cur: String, all: List<Prod>, onDismiss: () -> Unit, onSave: (JsonObject, Boolean) -> Boolean) {
    val seeCost = (androidx.compose.ui.platform.LocalContext.current.applicationContext as App).api.can("reports")
    var key by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var name by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.name ?: "") }
    var buy by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.buy?.let { if (it == 0.0) "" else fmtQty(it).replace(",", "") } ?: "") }
    var sell by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.sell?.let { if (it == 0.0) "" else fmtQty(it).replace(",", "") } ?: "") }
    var qty by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.qty?.let { fmtQty(it).replace(",", "") } ?: "") }
    var barcode by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.barcode ?: "") }
    var expiry by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.expiry ?: "") }
    var notes by androidx.compose.runtime.saveable.rememberSaveable(key) { mutableStateOf(init?.notes ?: "") }
    var again by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun addFrac(f: Double) { qty = fmtQty(((parseAmount(qty) ?: 0.0) + f).coerceAtLeast(0.0)).replace(",", "") }
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    val scanCam = rememberBarcodeScanner { barcode = it }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (init == null) "إضافة منتج" else "تعديل المنتج") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم المنتج") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (seeCost) OutlinedTextField(buy, { buy = it }, label = { Text("سعر الشراء") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                    OutlinedTextField(sell, { sell = it }, label = { Text("سعر البيع") }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(qty, { qty = it }, label = { Text("الكمية") }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("½" to 0.5, "⅓" to 1.0 / 3, "¼" to 0.25, "¾" to 0.75).forEach { (l, v) ->
                        OutlinedButton(onClick = { addFrac(v) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(l) }
                    }
                }
                OutlinedTextField(
                    barcode, { barcode = it }, label = { Text("الباركود") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { scanCam() }) { Icon(Icons.Default.QrCodeScanner, "قراءة بالكاميرا") }
                            IconButton(onClick = { barcode = ean13() }) { Icon(Icons.Default.Autorenew, "توليد باركود") }
                        }
                    },
                )
                OutlinedTextField(expiry, { expiry = it }, label = { Text("تاريخ الانتهاء (2026-12-31)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (init == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("إضافة منتج آخر بعد الحفظ", Modifier.weight(1f))
                        Switch(again, { again = it })
                    }
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) { err = "اكتب اسم المنتج"; return@Button }
                val code = barcode.trim()
                if (code.isNotEmpty() && all.any { it.barcode == code && it.id != init?.id }) { err = "هذا الباركود مستخدم لمنتج آخر"; return@Button }
                if (expiry.isNotBlank() && runCatching { LocalDate.parse(expiry.trim()) }.isFailure) { err = "اكتب التاريخ هكذا: 2026-12-31"; return@Button }
                val data = buildJsonObject {
                    put("name", name.trim()); put("buy", parseAmount(buy) ?: 0.0); put("sell", parseAmount(sell) ?: 0.0)
                    put("qty", parseAmount(qty) ?: 0.0); put("barcode", code); put("expiry", expiry.trim()); put("notes", notes.trim())
                }
                val more = onSave(data, again)
                if (more) { key++; err = null }
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

// ---------------- البيع السريع / الباركود / فاتورة الشراء ----------------

@Composable
fun CartScreen(vm: AppVm, mode: String, onBack: () -> Unit) {
    val recs by vm.products.collectAsStateWithLifecycle()
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val suppliers by vm.suppliers.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    val sale = mode == "sale"
    var q by remember { mutableStateOf("") }
    var scan by remember { mutableStateOf(false) }
    val cart = remember { mutableStateListOf<CartLine>() }
    var discount by remember { mutableStateOf("") }
    var credit by remember { mutableStateOf(false) }
    var customer by remember { mutableStateOf<DebtorRow?>(null) }
    var supplier by remember { mutableStateOf<SupplierRow?>(null) }
    var paid by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf(false) }
    val prods = remember(recs) { recs.map { it.prod() } }
    val list = remember(prods, q) { prods.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.barcode.contains(q.trim()) }.take(60) }

    fun beep() {
        if (ps.bool(K.BARCODE_SOUND, true)) try { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80).startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120) } catch (_: Exception) { }
    }
    fun add(p: Prod) {
        val price = if (sale) p.sell else p.buy
        val i = cart.indexOfFirst { it.pid == p.id }
        if (i >= 0) cart[i] = cart[i].copy(qty = cart[i].qty + 1) else cart.add(CartLine(p.id, p.name, price, 1.0, p.buy))
    }
    fun tryBarcode(t: String): Boolean {
        val code = t.trim()
        if (code.length < 6) return false
        val p = prods.firstOrNull { it.barcode == code } ?: return false
        add(p); beep(); return true
    }
    val camScan = rememberBarcodeScanner { if (!tryBarcode(it)) vm.say("لا يوجد منتج بهذا الباركود") }
    val sum = cart.sumOf { it.price * it.qty }
    val disc = if (sale) (parseAmount(discount) ?: 0.0).coerceIn(0.0, sum) else 0.0
    val total = sum - disc

    fun finish(print: Boolean) {
        if (!lic.active) { vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط"); return }
        if (cart.isEmpty()) { vm.say("أضف منتجات للفاتورة أولاً"); return }
        val lines = cart.toList()
        if (sale) {
            if (credit && customer == null) { vm.say("اختر الزبون للبيع بالدين"); return }
            val c = customer
            vm.run {
                vm.repo.finishSale(lines, disc, if (credit) c?.id else null, if (credit) c?.name ?: "" else "", credit, recordDebt = false)
                if (credit && c != null && total > 0) vm.addDebtorTxWithMessage(c.id, "DEBT", total, "", "فاتورة بيع", "")
                if (print) try { vm.printSale(lines, disc, total, if (credit) c?.name ?: "" else "") } catch (e: Exception) { vm.say("تعذرت الطباعة: " + friendlyError(e)) }
                vm.say("تم حفظ الفاتورة")
            }
        } else {
            val s = supplier
            vm.run {
                vm.repo.finishPurchase(lines, s?.id, s?.name ?: "", parseAmount(paid) ?: 0.0)
                vm.say("تم حفظ فاتورة الشراء")
            }
        }
        cart.clear(); discount = ""; credit = false; customer = null; supplier = null; paid = ""; q = ""
    }

    Scaffold(
        topBar = {
            PosBar(if (sale) (if (scan) "بيع بجهاز الباركود" else "بيع سريع") else "فاتورة شراء", onBack) {
                IconButton(onClick = { camScan() }) { Icon(Icons.Default.QrCodeScanner, "قراءة بالكاميرا") }
                if (sale) IconButton(onClick = { scan = !scan; q = "" }) { Icon(Icons.Default.QrCodeScanner, "وضع الباركود", tint = if (scan) Green else MaterialTheme.colorScheme.onSurface) }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                q, { q = it; if (it.length >= 8 && tryBarcode(it)) q = "" },
                singleLine = true,
                placeholder = { Text(if (scan) "امسح الباركود بالجهاز..." else "ابحث عن منتج بالاسم أو الباركود") },
                leadingIcon = { Icon(if (scan) Icons.Default.QrCodeScanner else Icons.Default.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (tryBarcode(q)) q = "" }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (prods.isEmpty()) item { Text("لا توجد منتجات بعد، أضفها من واجهة المنتجات", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.id }) { p ->
                    Card(Modifier.clickable { add(p) }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.Medium)
                                Text("المتوفر: ${fmtQty(p.qty)}", style = MaterialTheme.typography.bodySmall, color = if (p.qty <= 0) DebtRed else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("${fmtMoney(if (sale) p.sell else p.buy)} $cur", color = Blue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الفاتورة (${cart.size})", fontWeight = FontWeight.Bold)
                    LazyColumn(Modifier.heightIn(max = 150.dp)) {
                        items(cart.toList(), key = { it.pid }) { l ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(l.name, Modifier.weight(1f), maxLines = 1)
                                IconButton(onClick = { val i = cart.indexOfFirst { it.pid == l.pid }; if (i >= 0) { if (cart[i].qty <= 1) cart.removeAt(i) else cart[i] = cart[i].copy(qty = cart[i].qty - 1) } }, Modifier.size(34.dp)) { Icon(Icons.Default.Remove, "نقص") }
                                Text(fmtQty(l.qty), Modifier.padding(horizontal = 4.dp))
                                IconButton(onClick = { val i = cart.indexOfFirst { it.pid == l.pid }; if (i >= 0) cart[i] = cart[i].copy(qty = cart[i].qty + 1) }, Modifier.size(34.dp)) { Icon(Icons.Default.Add, "زيادة") }
                                Text(fmtMoney(l.price * l.qty), Modifier.padding(start = 6.dp), fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    if (sale) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(discount, { discount = it }, label = { Text("خصم") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            FilterChip(!credit, { credit = false }, label = { Text("نقدي") })
                            FilterChip(credit, { credit = true }, label = { Text("آجل") })
                        }
                        if (credit) {
                            Box {
                                OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) { Text(customer?.name ?: "اختر الزبون") }
                                DropdownMenu(pick, { pick = false }) {
                                    debtors.forEach { d -> DropdownMenuItem(text = { Text(d.name) }, onClick = { customer = d; pick = false }) }
                                }
                            }
                        }
                    } else if (shop?.suppliersEnabled != false) {
                        Box {
                            OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) { Text(supplier?.name ?: "المورد (اختياري)") }
                            DropdownMenu(pick, { pick = false }) {
                                DropdownMenuItem(text = { Text("بدون مورد") }, onClick = { supplier = null; pick = false })
                                suppliers.forEach { s -> DropdownMenuItem(text = { Text(s.name) }, onClick = { supplier = s; pick = false }) }
                            }
                        }
                        if (supplier != null) OutlinedTextField(paid, { paid = it }, label = { Text("المدفوع للمورد الآن") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    }
                    Text("الإجمالي: ${fmtMoney(total)} $cur", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Blue)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { finish(false) }, modifier = Modifier.weight(1f)) { Text(if (sale) "إنهاء فقط" else "حفظ الفاتورة") }
                        if (sale) OutlinedButton(onClick = { finish(true) }, modifier = Modifier.weight(1f)) { Text("إنهاء وطباعة") }
                    }
                }
            }
        }
    }
}

// ---------------- قوائم الفواتير (مبيعات / مشتريات) ----------------

@Composable
fun InvoicesScreen(vm: AppVm, kind: String, onBack: () -> Unit, onNew: () -> Unit) {
    val recs by vm.recs(kind).collectAsStateWithLifecycle(emptyList())
    val shop by vm.shop.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    val sale = kind == "sale"
    var show by remember { mutableStateOf<RecE?>(null) }
    var del by remember { mutableStateOf<RecE?>(null) }
    val todayStart = periodStart("DAY")
    val todayTotal = remember(recs) { recs.filter { it.inPeriod(todayStart) }.sumOf { parseObj(it.data).d("total") ?: 0.0 } }
    Scaffold(
        topBar = { PosBar(if (sale) "المبيعات" else "المشتريات", onBack) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Default.Add, null) }, text = { Text(if (sale) "بيع جديد" else "فاتورة شراء") }) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { StatTile("${fmtMoney(todayTotal)} $cur", if (sale) "مبيعات اليوم" else "مشتريات اليوم", if (sale) Icons.Default.Receipt else Icons.Default.ShoppingCart, false, Modifier.fillMaxWidth()) }
            if (recs.isEmpty()) item { Text("لا توجد فواتير بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(recs, key = { it.id }) { r ->
                val o = parseObj(r.data)
                val who = if (sale) o.s("customerName") else o.s("supplierName")
                Card(Modifier.clickable { show = r }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${fmtMoney(o.d("total") ?: 0.0)} $cur", fontWeight = FontWeight.Bold, color = Blue)
                            Text(fmtDateTime(r.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val sub = listOf(if (who.isNotBlank()) who else "", if (sale && o.b("credit")) "آجل" else "").filter { it.isNotEmpty() }.joinToString(" • ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { del = r }) { Icon(Icons.Default.Delete, "حذف") }
                    }
                }
            }
        }
    }
    show?.let { r ->
        val o = parseObj(r.data)
        AlertDialog(
            onDismissRequest = { show = null }, title = { Text(fmtDateTime(r.createdAt)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    (o["items"] as? JsonArray)?.forEach { e ->
                        val it2 = e.jsonObject
                        Text("${it2.s("name")} × ${fmtQty(it2.d("qty") ?: 0.0)} = ${fmtMoney((it2.d("price") ?: 0.0) * (it2.d("qty") ?: 0.0))} $cur")
                    }
                    HorizontalDivider()
                    if ((o.d("discount") ?: 0.0) > 0) Text("الخصم: ${fmtMoney(o.d("discount") ?: 0.0)} $cur")
                    Text("الإجمالي: ${fmtMoney(o.d("total") ?: 0.0)} $cur", fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = { TextButton(onClick = { show = null }) { Text("إغلاق") } },
        )
    }
    del?.let { r ->
        ConfirmDialog("حذف الفاتورة", "ستُحذف الفاتورة ويُعاد المخزون كما كان. أما دين الزبون أو فاتورة المورد فاحذفهما من صفحته إن لزم.", "حذف", { del = null }) {
            del = null
            vm.run { vm.repo.trashInvoice(r.id) }
        }
    }
}

// ---------------- الصرفيات ----------------

private val EXPENSE_CATS = listOf("إيجار", "كهرباء", "رواتب", "نقل", "صيانة", "أخرى")

@Composable
fun ExpensesScreen(vm: AppVm, onBack: () -> Unit) {
    val recs by vm.recs("expense").collectAsStateWithLifecycle(emptyList())
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var adding by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<RecE?>(null) }
    val day = periodStart("DAY"); val month = periodStart("MONTH")
    val amounts = remember(recs) { recs.map { it to (parseObj(it.data).d("amount") ?: 0.0) } }
    fun tot(s: Instant?) = amounts.filter { it.first.inPeriod(s) }.sumOf { it.second }
    Scaffold(
        topBar = { PosBar("الصرفيات", onBack) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { if (lic.active) adding = true else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("صرفية جديدة") }) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("${fmtMoney(tot(day))}", "اليوم", Icons.Default.Payments, false, Modifier.weight(1f))
                    StatTile("${fmtMoney(tot(month))}", "آخر 30 يوم", Icons.Default.Payments, false, Modifier.weight(1f))
                }
            }
            if (recs.isEmpty()) item { Text("لا توجد صرفيات", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(recs, key = { it.id }) { r ->
                val o = parseObj(r.data)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(o.s("title").ifBlank { o.s("category") }, fontWeight = FontWeight.Medium)
                            Text(listOf(o.s("category"), fmtDateTime(r.createdAt)).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${fmtMoney(o.d("amount") ?: 0.0)} $cur", color = DebtRed, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { del = r }) { Icon(Icons.Default.Delete, "حذف") }
                    }
                }
            }
        }
    }
    if (adding) {
        var title by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var cat by remember { mutableStateOf("أخرى") }
        AlertDialog(
            onDismissRequest = { adding = false }, title = { Text("صرفية جديدة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(title, { title = it }, label = { Text("البيان") }, singleLine = true)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        EXPENSE_CATS.chunked(3).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { row.forEach { c -> FilterChip(cat == c, { cat = c }, label = { Text(c) }) } } }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val v = parseAmount(amount)
                    if (v == null || v <= 0) { vm.say("أدخل مبلغاً صحيحاً"); return@Button }
                    adding = false
                    vm.run { vm.repo.addRec("expense", buildJsonObject { put("title", title.trim()); put("amount", v); put("category", cat) }); vm.say("تمت إضافة الصرفية") }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("إلغاء") } },
        )
    }
    del?.let { r -> ConfirmDialog("حذف الصرفية", "ستُحذف هذه الصرفية.", "حذف", { del = null }) { del = null; vm.run { vm.repo.trashRec(r.id) } } }
}

// ---------------- الملاحظات ----------------

@Composable
fun NotesScreen(vm: AppVm, onBack: () -> Unit) {
    val recs by vm.recs("note").collectAsStateWithLifecycle(emptyList())
    val lic by vm.license.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<RecE?>(null) }
    var adding by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf<RecE?>(null) }
    Scaffold(
        topBar = { PosBar("الملاحظات", onBack) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { if (lic.active) adding = true else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("ملاحظة جديدة") }) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (recs.isEmpty()) item { Text("لا توجد ملاحظات", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(recs, key = { it.id }) { r ->
                val o = parseObj(r.data)
                Card(Modifier.clickable { if (lic.active) edit = r }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(o.s("title").ifBlank { "بدون عنوان" }, fontWeight = FontWeight.Bold)
                            if (o.s("body").isNotBlank()) Text(o.s("body"), style = MaterialTheme.typography.bodyMedium, maxLines = 4)
                            Text(fmtDateTime(r.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { del = r }) { Icon(Icons.Default.Delete, "حذف") }
                    }
                }
            }
        }
    }
    if (adding || edit != null) {
        val cur0 = edit
        val o0 = cur0?.let { parseObj(it.data) }
        var title by remember(cur0) { mutableStateOf(o0?.s("title") ?: "") }
        var body by remember(cur0) { mutableStateOf(o0?.s("body") ?: "") }
        AlertDialog(
            onDismissRequest = { adding = false; edit = null }, title = { Text(if (cur0 == null) "ملاحظة جديدة" else "تعديل الملاحظة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("العنوان") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("النص") }, minLines = 4)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isBlank() && body.isBlank()) { vm.say("اكتب شيئاً أولاً"); return@Button }
                    val d = buildJsonObject { put("title", title.trim()); put("body", body.trim()) }
                    adding = false; edit = null
                    if (cur0 == null) vm.run { vm.repo.addRec("note", d) } else vm.run { vm.repo.updateRec(cur0.id, d) }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { adding = false; edit = null }) { Text("إلغاء") } },
        )
    }
    del?.let { r -> ConfirmDialog("حذف الملاحظة", "ستُحذف هذه الملاحظة.", "حذف", { del = null }) { del = null; vm.run { vm.repo.trashRec(r.id) } } }
}

// ---------------- مركز التقارير ----------------

@Composable
fun ReportsScreen(vm: AppVm, onBack: () -> Unit) {
    val sales by vm.recs("sale").collectAsStateWithLifecycle(emptyList())
    val purchases by vm.recs("purchase").collectAsStateWithLifecycle(emptyList())
    val expenses by vm.recs("expense").collectAsStateWithLifecycle(emptyList())
    val prods by vm.products.collectAsStateWithLifecycle()
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val suppliers by vm.suppliers.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var period by remember { mutableStateOf("DAY") }
    val s = periodStart(period)
    val rep = remember(sales, purchases, expenses, prods, period) {
        val ps = sales.filter { it.inPeriod(s) }.map { parseObj(it.data) }
        val revenue = ps.sumOf { it.d("total") ?: 0.0 }
        val cost = ps.sumOf { o -> (o["items"] as? JsonArray)?.sumOf { e -> val i = e.jsonObject; (i.d("cost") ?: 0.0) * (i.d("qty") ?: 0.0) } ?: 0.0 }
        val spent = expenses.filter { it.inPeriod(s) }.sumOf { parseObj(it.data).d("amount") ?: 0.0 }
        val bought = purchases.filter { it.inPeriod(s) }.sumOf { parseObj(it.data).d("total") ?: 0.0 }
        val top = ps.flatMap { o -> (o["items"] as? JsonArray)?.map { it.jsonObject } ?: emptyList() }
            .groupBy { it.s("name") }.map { (n, l) -> n to l.sumOf { it.d("qty") ?: 0.0 } }.sortedByDescending { it.second }.take(5)
        val low = prods.map { it.prod() }.filter { it.qty <= 0 }.take(10)
        RepData(ps.size, revenue, cost, spent, bought, top, low)
    }
    val revenue = rep.revenue; val spent = rep.spent; val bought = rep.bought; val top = rep.top; val low = rep.low
    val profit = revenue - rep.cost - spent
    Scaffold(topBar = { PosBar("مركز التقارير", onBack) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("DAY" to "اليوم", "WEEK" to "7 أيام", "MONTH" to "30 يوم", "ALL" to "الكل").forEach { (k, l) -> FilterChip(period == k, { period = k }, label = { Text(l) }) }
                }
            }
            item { StatTile("${fmtMoney(revenue)} $cur", "المبيعات (${rep.count} فاتورة)", Icons.Default.Receipt, false, Modifier.fillMaxWidth()) }
            item { StatTile("${fmtMoney(profit)} $cur", "صافي الربح التقريبي", Icons.Default.Assessment, false, Modifier.fillMaxWidth()) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(fmtMoney(bought), "المشتريات", Icons.Default.ShoppingCart, false, Modifier.weight(1f))
                    StatTile(fmtMoney(spent), "الصرفيات", Icons.Default.Payments, false, Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(fmtMoney(debtors.sumOf { if (it.balance > 0) it.balance else 0.0 }), "ديون الزبائن", Icons.Default.Person, false, Modifier.weight(1f))
                    if (shop?.suppliersEnabled != false) StatTile(fmtMoney(suppliers.sumOf { if (it.balance > 0) it.balance else 0.0 }), "ديون الموردين", Icons.Default.LocalShipping, false, Modifier.weight(1f))
                }
            }
            item { Text("الأكثر مبيعاً", style = MaterialTheme.typography.titleMedium) }
            if (top.isEmpty()) item { Text("لا توجد مبيعات في هذه الفترة", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(top.size) { i -> Text("${top[i].first}  —  ${fmtQty(top[i].second)}") }
            item { Text("منتجات نافدة", style = MaterialTheme.typography.titleMedium) }
            if (low.isEmpty()) item { Text("لا توجد منتجات نافدة", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(low.size) { i -> Text(low[i].name, color = DebtRed) }
        }
    }
}

private class RepData(val count: Int, val revenue: Double, val cost: Double, val spent: Double, val bought: Double, val top: List<Pair<String, Double>>, val low: List<Prod>)
