@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// ---------------- آلة حاسبة بسيطة ----------------

fun evalExpr(src: String): Double? {
    val s = src.replace("×", "*").replace("÷", "/").replace(" ", "")
    var i = 0
    fun peek(): Char = if (i < s.length) s[i] else '\u0000'
    fun number(): Double? {
        val st = i
        while (peek().isDigit() || peek() == '.') i++
        return s.substring(st, i).toDoubleOrNull()
    }
    fun factor(): Double? {
        if (peek() == '-') { i++; return factor()?.let { -it } }
        return number()
    }
    fun term(): Double? {
        var v = factor() ?: return null
        while (peek() == '*' || peek() == '/') {
            val op = peek(); i++
            val r = factor() ?: return null
            v = if (op == '*') v * r else if (r == 0.0) return null else v / r
        }
        return v
    }
    fun expr(): Double? {
        var v = term() ?: return null
        while (peek() == '+' || peek() == '-') {
            val op = peek(); i++
            val r = term() ?: return null
            v = if (op == '+') v + r else v - r
        }
        return v
    }
    val r = expr()
    return if (i == s.length) r else null
}

@Composable
fun CalcDialog(initial: String, onDismiss: () -> Unit, onResult: (Double) -> Unit) {
    var e by remember { mutableStateOf(normalizeDigits(initial)) }
    val result = evalExpr(e)
    val rows = listOf(
        listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"), listOf("1", "2", "3", "-"), listOf("0", ".", "⌫", "+"),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الحاسبة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(e.ifEmpty { "0" }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                Text(if (result != null) "= ${fmtMoney(result)}" else "", color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End)
                rows.forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        r.forEach { k ->
                            OutlinedButton(
                                onClick = { e = if (k == "⌫") e.dropLast(1) else e + k },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(0.dp),
                            ) { Text(k) }
                        }
                    }
                }
                OutlinedButton(onClick = { e = "" }, modifier = Modifier.fillMaxWidth()) { Text("مسح") }
            }
        },
        confirmButton = { Button(onClick = { result?.let { if (it > 0) onResult(it) } }, enabled = result != null && result > 0) { Text("استخدام الناتج") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

// ---------------- نوافذ الزبون ----------------

@Composable
fun DebtorDialog(
    initial: DebtorE?, showPhone2: Boolean, onDismiss: () -> Unit,
    onSave: (String, String, String, String, Double?, String) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
    var phone2 by remember { mutableStateOf(initial?.phone2 ?: "") }
    var address by remember { mutableStateOf(initial?.address ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var limit by remember { mutableStateOf(initial?.creditLimit?.let { fmtMoney(it).replace(",", "") } ?: "") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "زبون جديد" else "تعديل الزبون") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("الهاتف") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                if (showPhone2 || phone2.isNotBlank()) OutlinedTextField(phone2, { phone2 = it }, label = { Text("هاتف ثانٍ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(address, { address = it }, label = { Text("العنوان") }, singleLine = true)
                OutlinedTextField(limit, { limit = it }, label = { Text("حد الدين (اختياري)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات") })
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) { err = "أدخل اسم الزبون"; return@Button }
                val lim = if (limit.isBlank()) null else parseAmount(limit)
                if (limit.isNotBlank() && (lim == null || lim < 0)) { err = "حد الدين غير صحيح"; return@Button }
                onSave(name.trim(), phone.trim(), address.trim(), notes.trim(), lim?.takeIf { it > 0 }, phone2.trim())
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** نافذة تسجيل حركة (دين/دفعة للزبون أو فاتورة/تسديد للمورد) */
@Composable
fun TxDialog(
    title: String, defaultNote: String, openCalc: Boolean, onDismiss: () -> Unit,
    shopCurrency: String = "",
    onSave: (Double, String, String, String, String) -> Unit,
) {
    var currency by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("CASH") }
    var desc by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(defaultNote) }
    var err by remember { mutableStateOf<String?>(null) }
    var calc by remember { mutableStateOf(openCalc) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    trailingIcon = { IconButton(onClick = { calc = true }) { Icon(Icons.Default.Calculate, "حاسبة") } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    METHODS.forEach { (k, label) -> FilterChip(method == k, { method = k }, label = { Text(label, style = MaterialTheme.typography.labelSmall) }) }
                }
                CurrencyPicker(shopCurrency, currency) { currency = it }
                OutlinedTextField(desc, { desc = it }, label = { Text("البيان (اختياري)") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات (اختياري)") }, singleLine = true)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val v = parseAmount(amount)
                if (v == null || v <= 0) { err = "أدخل مبلغاً صحيحاً أكبر من صفر"; return@Button }
                onSave(v, method, desc.trim(), notes.trim(), if (currency == currencyLabel(shopCurrency)) "" else currency)
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
    if (calc) CalcDialog(amount, { calc = false }) { amount = if (it % 1.0 == 0.0) it.toLong().toString() else it.toString(); calc = false }
}

/** اختيار عملة الحركة. القيمة الفارغة تعني عملة المحل الأساسية */
@Composable
fun CurrencyPicker(shopCurrency: String, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    val base = currencyLabel(shopCurrency)
    val shown = value.ifBlank { base }
    val name = CURRENCY_LIST.firstOrNull { it.first == shown }?.second ?: ""
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("العملة: $shown ${if (name.isNotEmpty()) "($name)" else ""}") }
    DropdownMenu(open, { open = false }) {
        CURRENCY_LIST.forEach { (sym, nm) ->
            DropdownMenuItem(text = { Text("$sym  —  $nm") }, onClick = { open = false; custom = false; onChange(if (sym == base) "" else sym) })
        }
        DropdownMenuItem(text = { Text("عملة أخرى…") }, onClick = { open = false; custom = true })
    }
    if (custom) {
        var t by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { custom = false }, title = { Text("عملة أخرى") },
            text = { OutlinedTextField(t, { t = it }, label = { Text("اسم أو رمز العملة") }, singleLine = true) },
            confirmButton = { Button(onClick = { if (t.isNotBlank()) onChange(t.trim()); custom = false }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("إلغاء") } },
        )
    }
}

/** أرصدة العملات الأخرى تحت الرصيد الأساسي */
@Composable
fun ExtraBalances(list: List<CurBal>, positive: androidx.compose.ui.graphics.Color, negative: androidx.compose.ui.graphics.Color) {
    list.filter { Math.round(it.balance) != 0L }.forEach {
        Text("${fmtMoney(it.balance)} ${it.currency}", color = if (it.balance > 0) positive else negative, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { Button(onClick = onOk) { Text(ok) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

fun openWhatsApp(ctx: android.content.Context, phone: String, msg: String): Boolean = WaSender.send(ctx, phone, msg)

// ---------------- قائمة الزبائن ----------------

@Composable
fun CustomersTab(vm: AppVm, onOpen: (String) -> Unit) {
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val curBals by vm.debtorCur.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var q by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var sort by rememberSaveable { mutableStateOf("HIGHEST") }
    var sortMenu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var quick by remember { mutableStateOf<DebtorRow?>(null) }

    val sorts = listOf("HIGHEST" to "الأعلى دَيناً", "LOWEST" to "الأقل دَيناً", "RECENT" to "آخر نشاط", "NAME" to "الاسم")
    val curByOwner = remember(curBals) { curBals.groupBy { it.ownerKey } }
    val list = remember(debtors, q, filter, sort) { debtors.asSequence()
        .filter { q.isBlank() || it.name.contains(q.trim(), true) || normalizePhone(it.phone).contains(normalizePhone(q)) && normalizePhone(q).isNotEmpty() }
        .filter {
            when (filter) {
                "DEBT" -> it.balance > 0
                "SETTLED" -> it.balance <= 0
                "OVER" -> it.overLimit
                else -> true
            }
        }
        .sortedWith(
            when (sort) {
                "LOWEST" -> compareBy<DebtorRow> { it.balance }
                "RECENT" -> compareByDescending<DebtorRow> { it.lastActivity ?: it.createdAt }
                "NAME" -> compareBy<DebtorRow> { it.name }
                else -> compareByDescending<DebtorRow> { it.balance }
            }
        ).toList() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                q, { q = it }, singleLine = true, placeholder = { Text("بحث بالاسم أو الهاتف") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("ALL" to "الكل", "DEBT" to "عليهم دين", "SETTLED" to "مسدّدون", "OVER" to "تجاوزوا الحد").forEach { (k, label) ->
                    FilterChip(filter == k, { filter = k }, label = { Text(label, style = MaterialTheme.typography.labelSmall) })
                }
            }
            Box(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { sortMenu = true }) { Text("الترتيب: ${sorts.first { it.first == sort }.second}") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    sorts.forEach { (k, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { sort = k; sortMenu = false }) }
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                if (list.isEmpty()) item { Text("لا يوجد زبائن مطابقون", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.id }) { d ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(d.id) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(d.name)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(d.name, fontWeight = FontWeight.Medium)
                            if (d.phone.isNotBlank()) Text(d.phone, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${fmtMoney(d.balance)} $cur", color = if (d.balance > 0) DebtRed else PaidGreen, fontWeight = FontWeight.Bold)
                            ExtraBalances(curByOwner[d.id] ?: emptyList(), DebtRed, PaidGreen)
                            if (d.overLimit) Text("تجاوز الحد", style = MaterialTheme.typography.labelSmall, color = DebtRed)
                        }
                        if (ps.bool(K.QUICK_PAY) && d.balance > 0 && vm.api.can("debt_pay")) {
                            OutlinedButton(onClick = { if (lic.active) quick = d else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }, modifier = Modifier.padding(start = 8.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { Text("تسديد", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        if (vm.api.can("parties")) ExtendedFloatingActionButton(
            onClick = { if (lic.active) adding = true else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("زبون جديد") },
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp),
        )
    }
    if (adding) {
        DebtorDialog(null, ps.bool(K.SECOND_PHONE), { adding = false }) { n, p, a, nt, c, p2 ->
            adding = false
            vm.run { vm.repo.addDebtor(n, p, a, nt, c, p2) }
        }
    }
    quick?.let { d ->
        TxDialog("تسديد من ${d.name}", ps.str(K.NOTE_PAY), ps.bool(K.CALC_ON_ADD), { quick = null }, shop?.currency ?: "") { amount, method, desc, notes, currency ->
            quick = null
            vm.run { vm.addDebtorTxWithMessage(d.id, "PAYMENT", amount, method, desc, notes, currency) }
        }
    }
}

// ---------------- صفحة الزبون ----------------

@Composable
fun DebtorScreen(vm: AppVm, id: String, onBack: () -> Unit) {
    val row = vm.debtors.collectAsStateWithLifecycle().value.firstOrNull { it.id == id }
    val entity by vm.debtorFlow(id).collectAsStateWithLifecycle(null)
    val txs by vm.txOf(id).collectAsStateWithLifecycle(emptyList())
    val allCur by vm.debtorCur.collectAsStateWithLifecycle()
    val extraCur = allCur.filter { it.ownerKey == id }
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val cur = currencyLabel(shop?.currency ?: "")
    var dialog by remember { mutableStateOf<String?>(null) }
    var delTx by remember { mutableStateOf<TxE?>(null) }

    val pdfPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val en = entity
        if (uri != null && en != null) vm.run(onDone = { vm.say("تم حفظ الملف") }) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri)?.use { o ->
                    Pdf.statement(o, shop?.storeName ?: "", ps.str(K.INVOICE_PHONE).ifBlank { shop?.phone ?: "" }, "الزبون", en.name, cur,
                        txs.map { Triple(fmtDate(it.occurredAt), (if (it.type == "DEBT") "دين" else "تسديد") + (if (it.description.isNotBlank()) " - " + it.description else ""), fmtMoney(it.amount) + " " + txCur(it.currency, shop?.currency ?: "")) },
                        "الرصيد المستحق", row?.balance ?: 0.0, vm.pdfLogo(),
                        extra = extraCur.filter { Math.round(it.balance) != 0L }.map { "الرصيد المستحق: ${fmtMoney(it.balance)} ${it.currency}" })
                }
            }
        }
    }
    LaunchedEffect(entity?.deletedAt) { if (entity?.deletedAt != null) onBack() }
    val e = entity
    if (e == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } }) }) { }
        return
    }
    val balance = row?.balance ?: 0.0
    fun guard(block: () -> Unit) { if (lic.active) block() else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(e.name) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
                actions = {
                    IconButton(onClick = { pdfPicker.launch("statement-${e.name}.pdf") }) { Icon(Icons.Default.PictureAsPdf, "PDF") }
                    IconButton(onClick = { vm.run { vm.printStatement(e, txs, balance); vm.say("تمت الطباعة") } }) { Icon(Icons.Default.Print, "طباعة") }
                    if (vm.api.can("parties")) IconButton(onClick = { guard { dialog = "edit" } }) { Icon(Icons.Default.Edit, "تعديل") }
                    if (vm.api.can("del_customer")) IconButton(onClick = { guard { dialog = if (ps.bool(K.PW_DEL_CUSTOMER) && vm.prefs.hasPassword("customer")) "trashpw" else "trash" } }) { Icon(Icons.Default.Delete, "نقل إلى السلة") }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("الرصيد المستحق", style = MaterialTheme.typography.labelMedium)
                        Text("${fmtMoney(balance)} $cur", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = if (balance > 0) DebtRed else PaidGreen)
                        ExtraBalances(extraCur, DebtRed, PaidGreen)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("إجمالي الديون: ${fmtMoney(row?.totalDebt ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                            Text("المسدّد: ${fmtMoney(row?.totalPaid ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (e.phone.isNotBlank()) Text("الهاتف: ${e.phone}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        if (e.phone2.isNotBlank()) Text("هاتف ثانٍ: ${e.phone2}", style = MaterialTheme.typography.bodySmall)
                        if (e.creditLimit != null) Text("حد الدين: ${fmtMoney(e.creditLimit)} $cur", style = MaterialTheme.typography.bodySmall, color = if (row?.overLimit == true) DebtRed else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e.notes.isNotBlank()) Text(e.notes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.api.can("debt_pay")) Button(onClick = { guard { dialog = "debt" } }, modifier = Modifier.weight(1f)) { Text("+ دين") }
                    if (vm.api.can("debt_pay")) Button(onClick = { guard { dialog = "pay" } }, modifier = Modifier.weight(1f)) { Text("+ دفعة") }
                    OutlinedButton(
                        onClick = {
                            val tpl = shop?.whatsappMessage?.takeIf { it.isNotBlank() } ?: DEF_MSG_REMIND
                            val msg = fillTemplate(tpl, e.name, shop?.storeName ?: "", balance, cur, balance, null, false)
                            when (dispatchMessage(ctx, ps, e.phone, msg)) {
                                "queued" -> vm.say("أُضيفت الرسالة للإرسال عبر واتساب")
                                "opened" -> { }
                                else -> vm.say("أضف رقم هاتف صحيحاً للزبون أولاً")
                            }
                        },
                    ) { Icon(Icons.AutoMirrored.Filled.Send, null); Text(" تذكير") }
                }
            }
            item { Text("كشف الحساب", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
            if (txs.isEmpty()) item { Text("لا توجد حركات", modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(txs, key = { it.id }) { t ->
                val isDebt = t.type == "DEBT"
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOf(if (isDebt) "دين" else "دفعة", methodLabel(t.paymentMethod), t.description).filter { it.isNotEmpty() }.joinToString(" • "),
                            fontWeight = FontWeight.Medium,
                        )
                        Text(fmtDateTime(t.occurredAt) + (vm.whoDid(t.createdBy)?.let { " • $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${if (isDebt) "+" else "-"}${fmtMoney(t.amount)} ${txCur(t.currency, shop?.currency ?: "")}", color = if (isDebt) DebtRed else PaidGreen, fontWeight = FontWeight.Bold)
                    if (ps.bool(K.SHOW_DEL_TX) && vm.api.can(if (isDebt) "del_debt" else "del_payment")) IconButton(onClick = { guard { delTx = t } }) { Icon(Icons.Default.Delete, "حذف") }
                }
                HorizontalDivider()
            }
        }
    }

    when (dialog) {
        "edit" -> DebtorDialog(e, ps.bool(K.SECOND_PHONE), { dialog = null }) { n, p, a, nt, c, p2 ->
            dialog = null
            vm.run { vm.repo.updateDebtor(id, n, p, a, nt, c, p2) }
        }
        "debt", "pay" -> {
            val isDebt = dialog == "debt"
            TxDialog(if (isDebt) "تسجيل دين" else "تسجيل دفعة", ps.str(if (isDebt) K.NOTE_DEBT else K.NOTE_PAY), ps.bool(K.CALC_ON_ADD), { dialog = null }, shop?.currency ?: "") { amount, method, desc, notes, currency ->
                val limit = e.creditLimit
                if (isDebt && currency.isBlank() && limit != null && limit > 0 && balance + amount > limit) {
                    if (shop?.strictCreditLimit == true) {
                        vm.say("لا يمكن التسجيل: سيتجاوز الزبون حد الدين المسموح")
                        return@TxDialog
                    }
                    vm.say("تنبيه: الزبون تجاوز حد الدين")
                }
                dialog = null
                vm.run(onDone = { if (ps.bool(K.BACK_AFTER_ADD, true)) onBack() }) {
                    vm.addDebtorTxWithMessage(id, if (isDebt) "DEBT" else "PAYMENT", amount, method, desc, notes, currency)
                }
            }
        }
        "trashpw" -> AskPasswordDialog("كلمة مرور حذف الزبون", { vm.prefs.checkPassword("customer", it) }, { dialog = null }) { dialog = "trash" }
        "trash" -> ConfirmDialog("نقل إلى السلة", "سيُنقل الزبون وكل حركاته إلى سلة المحذوفات ويمكن استرجاعه خلال ${Config.TRASH_DAYS} يوماً.", "نقل", { dialog = null }) {
            dialog = null
            vm.run(onDone = onBack) { vm.repo.trashDebtor(id) }
        }
    }
    delTx?.let { t ->
        ConfirmDialog("حذف الحركة", "ستُنقل هذه الحركة إلى سلة المحذوفات ويمكن استرجاعها.", "حذف", { delTx = null }) {
            delTx = null
            vm.run { vm.repo.trashTx(t.id) }
        }
    }
}
