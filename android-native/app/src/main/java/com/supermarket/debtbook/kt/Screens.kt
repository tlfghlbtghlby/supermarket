@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val DebtRed = Color(0xFFDC2626)
private val PaidGreen = Color(0xFF16A34A)

private val METHODS = listOf("CASH" to "نقدي", "TRANSFER" to "تحويل", "CARD" to "بطاقة", "OTHER" to "أخرى")

private fun methodLabel(m: String) = METHODS.firstOrNull { it.first == m }?.second ?: ""

@Composable
private fun StatusBanner(vm: AppVm) {
    val lic by vm.license.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val code = vm.shop.collectAsStateWithLifecycle().value?.shopCode ?: ""
    Column(Modifier.fillMaxWidth()) {
        if (lic.known && !lic.active) {
            Row(Modifier.fillMaxWidth().clickable { renewIntent(ctx, code) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = DebtRed)
                Text(
                    "  انتهى الاشتراك. التطبيق بوضع المعاينة فقط، تواصل معنا للتجديد",
                    color = DebtRed, style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else if (lic.known && (lic.daysLeft ?: 99) <= 3) {
            Text(
                "  تنبيه: يتبقى ${lic.daysLeft} يوم على انتهاء الاشتراك",
                color = DebtRed, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun TabsScreen(vm: AppVm, onOpen: (String) -> Unit, onTrash: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val shopName = vm.shop.collectAsStateWithLifecycle().value?.storeName?.ifBlank { null } ?: "دفتر الديون"
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("الرئيسية") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Person, null) }, label = { Text("الزبائن") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) }, label = { Text("الإعدادات") })
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            AppHeader(vm, when (tab) { 0 -> shopName; 1 -> "الزبائن"; else -> "الإعدادات" })
            StatusBanner(vm)
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> HomeTab(vm, onOpen)
                    1 -> CustomersTab(vm, onOpen)
                    else -> SettingsTab(vm, onTrash)
                }
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, color: Color, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TxLine(row: TxRow, cur: String, onClick: (() -> Unit)? = null) {
    val t = row.tx
    val isDebt = t.type == "DEBT"
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(row.debtorName ?: "")
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(row.debtorName ?: "", fontWeight = FontWeight.Medium)
            Text(
                listOf(if (isDebt) "دين" else "دفعة", methodLabel(t.paymentMethod), fmtDateTime(t.occurredAt)).filter { it.isNotEmpty() }.joinToString(" • "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("${if (isDebt) "+" else "-"}${fmtMoney(t.amount)} $cur", color = if (isDebt) DebtRed else PaidGreen, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HomeTab(vm: AppVm, onOpen: (String) -> Unit) {
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val paid by vm.paidToday.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    val total = debtors.sumOf { if (it.balance > 0) it.balance else 0.0 }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Box(
                Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF14B8A6)))).padding(20.dp),
            ) {
                Column {
                    Text("إجمالي الديون على الزبائن", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                    Text("${fmtMoney(total)} $cur", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Text("مسدَّد اليوم: ${fmtMoney(paid)} $cur", color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard("عدد الزبائن", "${debtors.size}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatCard("عليهم دين", "${debtors.count { it.balance > 0 }}", DebtRed, Modifier.weight(1f))
                StatCard("تجاوزوا الحد", "${debtors.count { it.overLimit }}", DebtRed, Modifier.weight(1f))
            }
        }
        item { Text("آخر الحركات", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        if (recent.isEmpty()) {
            item { Text("لا توجد حركات بعد", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(recent, key = { it.tx.id }) { r ->
            TxLine(r, cur) { onOpen(r.tx.debtorId) }
            HorizontalDivider()
        }
    }
}

@Composable
private fun CustomersTab(vm: AppVm, onOpen: (String) -> Unit) {
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var q by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var sort by rememberSaveable { mutableStateOf("HIGHEST") }
    var sortMenu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }

    val sorts = listOf("HIGHEST" to "الأعلى دَيناً", "LOWEST" to "الأقل دَيناً", "RECENT" to "آخر نشاط", "NAME" to "الاسم")
    val list = debtors.asSequence()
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
        ).toList()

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
            LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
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
                            if (d.overLimit) Text("تجاوز الحد", style = MaterialTheme.typography.labelSmall, color = DebtRed)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { if (lic.active) adding = true else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("زبون جديد") },
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
        )
    }
    if (adding) {
        DebtorDialog(null, { adding = false }) { n, p, a, nt, c ->
            adding = false
            vm.run { vm.repo.addDebtor(n, p, a, nt, c) }
        }
    }
}

@Composable
private fun DebtorDialog(initial: DebtorE?, onDismiss: () -> Unit, onSave: (String, String, String, String, Double?) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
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
                onSave(name.trim(), phone.trim(), address.trim(), notes.trim(), lim?.takeIf { it > 0 })
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun TxDialog(isDebt: Boolean, onDismiss: () -> Unit, onSave: (Double, String, String, String) -> Unit) {
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("CASH") }
    var desc by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isDebt) "تسجيل دين" else "تسجيل دفعة") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(amount, { amount = it }, label = { Text("المبلغ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    METHODS.forEach { (k, label) -> FilterChip(method == k, { method = k }, label = { Text(label, style = MaterialTheme.typography.labelSmall) }) }
                }
                OutlinedTextField(desc, { desc = it }, label = { Text("البيان (اختياري)") }, singleLine = true)
                OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات (اختياري)") }, singleLine = true)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val v = parseAmount(amount)
                if (v == null || v <= 0) { err = "أدخل مبلغاً صحيحاً أكبر من صفر"; return@Button }
                onSave(v, method, desc.trim(), notes.trim())
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { Button(onClick = onOk) { Text(ok) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

private fun openWhatsApp(ctx: android.content.Context, phone: String, msg: String): Boolean {
    val num = whatsappNumber(phone)
    if (num.length < 8) return false
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=${Uri.encode(msg)}")))
        true
    } catch (e: Exception) {
        false
    }
}

@Composable
fun DebtorScreen(vm: AppVm, id: String, onBack: () -> Unit) {
    val row = vm.debtors.collectAsStateWithLifecycle().value.firstOrNull { it.id == id }
    val entity by vm.debtorFlow(id).collectAsStateWithLifecycle(null)
    val txs by vm.txOf(id).collectAsStateWithLifecycle(emptyList())
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val cur = currencyLabel(shop?.currency ?: "")
    var dialog by remember { mutableStateOf<String?>(null) }
    var delTx by remember { mutableStateOf<TxE?>(null) }

    // إذا نُقل الزبون للسلة من جهاز آخر نعود للقائمة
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
                    IconButton(onClick = { guard { dialog = "edit" } }) { Icon(Icons.Default.Edit, "تعديل") }
                    IconButton(onClick = { guard { dialog = "trash" } }) { Icon(Icons.Default.Delete, "نقل إلى السلة") }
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
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("إجمالي الديون: ${fmtMoney(row?.totalDebt ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                            Text("المسدّد: ${fmtMoney(row?.totalPaid ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (e.phone.isNotBlank()) Text("الهاتف: ${e.phone}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        if (e.creditLimit != null) Text("حد الدين: ${fmtMoney(e.creditLimit)} $cur", style = MaterialTheme.typography.bodySmall, color = if (row?.overLimit == true) DebtRed else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (e.notes.isNotBlank()) Text(e.notes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { guard { dialog = "debt" } }, modifier = Modifier.weight(1f)) { Text("+ دين") }
                    Button(onClick = { guard { dialog = "pay" } }, modifier = Modifier.weight(1f)) { Text("+ دفعة") }
                    OutlinedButton(
                        onClick = {
                            val tpl = shop?.whatsappMessage?.takeIf { it.isNotBlank() }
                                ?: "السلام عليكم {NAME}، نذكّركم بأن المبلغ المستحق عليكم في {STORE} هو {AMOUNT} {CURRENCY}. شكراً لكم."
                            val msg = tpl.replace("{NAME}", e.name).replace("{STORE}", shop?.storeName ?: "")
                                .replace("{AMOUNT}", fmtMoney(balance)).replace("{CURRENCY}", cur)
                            if (!openWhatsApp(ctx, e.phone, msg)) vm.say("أضف رقم هاتف صحيحاً للزبون أولاً")
                        },
                    ) { Icon(Icons.AutoMirrored.Filled.Send, null); Text(" واتساب") }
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
                        Text(fmtDateTime(t.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${if (isDebt) "+" else "-"}${fmtMoney(t.amount)}", color = if (isDebt) DebtRed else PaidGreen, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { guard { delTx = t } }) { Icon(Icons.Default.Delete, "حذف") }
                }
                HorizontalDivider()
            }
        }
    }

    when (dialog) {
        "edit" -> DebtorDialog(e, { dialog = null }) { n, p, a, nt, c ->
            dialog = null
            vm.run { vm.repo.updateDebtor(id, n, p, a, nt, c) }
        }
        "debt", "pay" -> {
            val isDebt = dialog == "debt"
            TxDialog(isDebt, { dialog = null }) { amount, method, desc, notes ->
                val limit = e.creditLimit
                if (isDebt && limit != null && limit > 0 && balance + amount > limit) {
                    if (shop?.strictCreditLimit == true) {
                        vm.say("لا يمكن التسجيل: سيتجاوز الزبون حد الدين المسموح")
                        return@TxDialog
                    }
                    vm.say("تنبيه: الزبون تجاوز حد الدين")
                }
                dialog = null
                vm.run { vm.repo.addTx(id, if (isDebt) "DEBT" else "PAYMENT", amount, method, desc, notes) }
            }
        }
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

@Composable
fun TrashScreen(vm: AppVm, onBack: () -> Unit) {
    val debtors by vm.trashedDebtors.collectAsStateWithLifecycle()
    val txs by vm.trashedTx.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("سلة المحذوفات") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } })
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            item { Text("تُحذف العناصر نهائياً بعد ${Config.TRASH_DAYS} يوماً.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (debtors.isEmpty() && txs.isEmpty()) item { Text("السلة فارغة", modifier = Modifier.padding(16.dp)) }
            if (debtors.isNotEmpty()) item { Text("الزبائن", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            items(debtors, key = { "d" + it.id }) { d ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name, fontWeight = FontWeight.Medium)
                        Text("حُذف ${fmtDate(d.deletedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { vm.run { vm.repo.restoreDebtor(d.id) } }) { Icon(Icons.Default.Refresh, null); Text(" استرجاع") }
                }
                HorizontalDivider()
            }
            if (txs.isNotEmpty()) item { Text("الحركات", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            items(txs, key = { "t" + it.tx.id }) { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { TxLine(r, cur) }
                    OutlinedButton(onClick = { vm.run { vm.repo.restoreTx(r.tx.id) } }, modifier = Modifier.padding(end = 12.dp)) { Text("استرجاع") }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: AppVm, onTrash: () -> Unit) {
    val shop by vm.shop.collectAsStateWithLifecycle()
    val theme by vm.theme.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    var store by remember(shop?.storeName) { mutableStateOf(shop?.storeName ?: "") }
    var currency by remember(shop?.currency) { mutableStateOf(shop?.currency ?: "دينار عراقي") }
    var strict by remember(shop?.strictCreditLimit) { mutableStateOf(shop?.strictCreditLimit ?: false) }
    var wa by remember(shop?.whatsappMessage) { mutableStateOf(shop?.whatsappMessage ?: "") }
    var confirmLogout by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("بيانات المحل", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(store, { store = it }, label = { Text("اسم المحل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(currency, { currency = it }, label = { Text("العملة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(wa, { wa = it }, label = { Text("نص رسالة التذكير بواتساب") }, supportingText = { Text("يمكنك استخدام: {NAME} {STORE} {AMOUNT} {CURRENCY}") }, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(strict, { strict = it })
            Text("  منع تجاوز حد الدين بشكل صارم")
        }
        Button(
            onClick = { vm.run(onDone = { vm.say("تم الحفظ") }) { vm.repo.updateShop(store.trim(), currency.trim().ifEmpty { "دينار عراقي" }, strict, wa.trim()) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("حفظ الإعدادات") }

        HorizontalDivider()
        Text("المظهر", style = MaterialTheme.typography.titleMedium)
        listOf("system" to "حسب الجهاز", "light" to "فاتح", "dark" to "داكن").forEach { (k, label) ->
            Row(Modifier.fillMaxWidth().clickable { vm.setTheme(k) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(theme == k, { vm.setTheme(k) })
                Text(label)
            }
        }

        HorizontalDivider()
        Text("المزامنة", style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                sync.running -> "جارٍ المزامنة…"
                sync.offline -> "بدون إنترنت"
                sync.lastSyncAt != null -> "آخر مزامنة: " + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(sync.lastSyncAt ?: 0L))
                else -> "لم تتم المزامنة بعد"
            },
        )
        if (pending > 0) Text("بانتظار الإرسال: $pending")
        if (failed > 0) Text("عمليات لم تُقبل: $failed (اضغط مزامنة لإعادة المحاولة)", color = DebtRed)
        sync.error?.let { Text(it, color = DebtRed) }
        Button(onClick = { vm.forceSync() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Text(" مزامنة الآن") }

        HorizontalDivider()
        LicenseCard(vm)
        TelegramCard(vm)
        OutlinedButton(onClick = onTrash, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Delete, null); Text(" سلة المحذوفات") }
        OutlinedButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل الخروج") }
    }
    if (confirmLogout) {
        ConfirmDialog(
            "تسجيل الخروج",
            if (pending > 0) "تنبيه: يوجد $pending عملية لم تُرسل بعد وستضيع إذا خرجت الآن. اتصل بالإنترنت واضغط مزامنة أولاً." else "سيتم حذف نسخة البيانات من هذا الجهاز ويمكنك الدخول لاحقاً لاستعادتها.",
            "خروج", { confirmLogout = false },
        ) { confirmLogout = false; vm.logout() }
    }
}
