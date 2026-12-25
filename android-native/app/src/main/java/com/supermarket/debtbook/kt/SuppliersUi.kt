@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SupplierDialog(initial: SupplierE?, showPhone2: Boolean, onDismiss: () -> Unit, onSave: (SupplierE) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var company by remember { mutableStateOf(initial?.companyName ?: "") }
    var phone by remember { mutableStateOf(initial?.phone ?: "") }
    var phone2 by remember { mutableStateOf(initial?.phone2 ?: "") }
    var category by remember { mutableStateOf(initial?.category ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var limit by remember { mutableStateOf(initial?.creditLimit?.let { fmtMoney(it).replace(",", "") } ?: "") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "مورد جديد" else "تعديل المورد") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("اسم المورد") }, singleLine = true)
                OutlinedTextField(company, { company = it }, label = { Text("اسم الشركة") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("الهاتف") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                if (showPhone2 || phone2.isNotBlank()) OutlinedTextField(phone2, { phone2 = it }, label = { Text("هاتف ثانٍ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(category, { category = it }, label = { Text("التصنيف (مواد غذائية، مشروبات…)") }, singleLine = true)
                OutlinedTextField(limit, { limit = it }, label = { Text("حد الدين (اختياري)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(notes, { notes = it }, label = { Text("ملاحظات") })
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) { err = "أدخل اسم المورد"; return@Button }
                val lim = if (limit.isBlank()) null else parseAmount(limit)
                if (limit.isNotBlank() && (lim == null || lim < 0)) { err = "حد الدين غير صحيح"; return@Button }
                onSave(
                    (initial ?: SupplierE("", "", createdAt = "")).copy(
                        name = name.trim(), companyName = company.trim(), phone = phone.trim(), phone2 = phone2.trim(),
                        category = category.trim(), notes = notes.trim(), creditLimit = lim?.takeIf { it > 0 },
                    )
                )
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
fun SuppliersTab(vm: AppVm, onOpen: (String) -> Unit) {
    val list0 by vm.suppliers.collectAsStateWithLifecycle()
    val supCurAll by vm.supplierCur.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var q by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val supByOwner = remember(supCurAll) { supCurAll.groupBy { it.ownerKey } }
    val list = remember(list0, q) { list0.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.companyName.contains(q.trim(), true) }
        .sortedByDescending { it.balance } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                q, { q = it }, singleLine = true, placeholder = { Text("بحث بالاسم أو الشركة") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                if (list.isEmpty()) item { Text("لا يوجد موردون بعد", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.id }) { s ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(s.id) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(s.name)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(s.name, fontWeight = FontWeight.Medium)
                            val sub = listOf(s.companyName, s.category).filter { it.isNotBlank() }.joinToString(" • ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${fmtMoney(s.balance)} $cur", color = if (s.balance > 0) Orange else PaidGreen, fontWeight = FontWeight.Bold)
                            ExtraBalances(supByOwner[s.id] ?: emptyList(), Orange, PaidGreen)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        if (vm.api.can("parties")) ExtendedFloatingActionButton(
            onClick = { if (lic.active) adding = true else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") },
            icon = { Icon(Icons.Default.Add, null) }, text = { Text("مورد جديد") },
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp),
        )
    }
    if (adding) {
        SupplierDialog(null, ps.bool(K.SECOND_PHONE), { adding = false }) { s ->
            adding = false
            vm.run { vm.repo.addSupplier(s.name, s.companyName, s.phone, s.phone2, s.category, s.notes, s.creditLimit) }
        }
    }
}

@Composable
fun SupplierScreen(vm: AppVm, id: String, onBack: () -> Unit) {
    val row = vm.suppliers.collectAsStateWithLifecycle().value.firstOrNull { it.id == id }
    val supCurAll by vm.supplierCur.collectAsStateWithLifecycle()
    val entity by vm.supplierFlow(id).collectAsStateWithLifecycle(null)
    val txs by vm.txOfSupplier(id).collectAsStateWithLifecycle(emptyList())
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    var dialog by remember { mutableStateOf<String?>(null) }
    var delTx by remember { mutableStateOf<SupplierTxE?>(null) }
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
                    if (vm.api.can("parties")) IconButton(onClick = { guard { dialog = "edit" } }) { Icon(Icons.Default.Edit, "تعديل") }
                    if (vm.api.can("del_supplier")) IconButton(onClick = { guard { dialog = if (ps.bool(K.PW_DEL_SUPPLIER) && vm.prefs.hasPassword("supplier")) "trashpw" else "trash" } }) { Icon(Icons.Default.Delete, "نقل إلى السلة") }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("المستحق للمورد", style = MaterialTheme.typography.labelMedium)
                        Text("${fmtMoney(balance)} $cur", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = if (balance > 0) Orange else PaidGreen)
                        ExtraBalances(supCurAll.filter { it.ownerKey == id }, Orange, PaidGreen)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("إجمالي الفواتير: ${fmtMoney(row?.totalBills ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                            Text("المسدّد: ${fmtMoney(row?.totalPaid ?: 0.0)}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (e.companyName.isNotBlank()) Text("الشركة: ${e.companyName}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        if (e.category.isNotBlank()) Text("التصنيف: ${e.category}", style = MaterialTheme.typography.bodySmall)
                        if (e.phone.isNotBlank()) Text("الهاتف: ${e.phone}", style = MaterialTheme.typography.bodySmall)
                        if (e.phone2.isNotBlank()) Text("هاتف ثانٍ: ${e.phone2}", style = MaterialTheme.typography.bodySmall)
                        if (e.notes.isNotBlank()) Text(e.notes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.api.can("supplier_tx")) Button(onClick = { guard { dialog = "bill" } }, modifier = Modifier.weight(1f)) { Text("+ فاتورة") }
                    if (vm.api.can("supplier_tx")) Button(onClick = { guard { dialog = "pay" } }, modifier = Modifier.weight(1f)) { Text("+ تسديد") }
                }
            }
            item { Text("كشف الحساب", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp)) }
            if (txs.isEmpty()) item { Text("لا توجد حركات", modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(txs, key = { it.id }) { t ->
                val bill = t.type == "SUPPLY_BILL"
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(listOf(if (bill) "فاتورة" else "تسديد", methodLabel(t.paymentMethod), t.description).filter { it.isNotEmpty() }.joinToString(" • "), fontWeight = FontWeight.Medium)
                        Text(fmtDateTime(t.occurredAt) + (vm.whoDid(t.createdBy)?.let { " • $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (t.notes.isNotBlank()) Text(t.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${if (bill) "+" else "-"}${fmtMoney(t.amount)} ${txCur(t.currency, shop?.currency ?: "")}", color = if (bill) Orange else PaidGreen, fontWeight = FontWeight.Bold)
                    if (ps.bool(K.SHOW_DEL_SUP_TX) && vm.api.can(if (bill) "del_supplier_debt" else "del_payment")) IconButton(onClick = { guard { delTx = t } }) { Icon(Icons.Default.Delete, "حذف") }
                }
                HorizontalDivider()
            }
        }
    }
    when (dialog) {
        "edit" -> SupplierDialog(e, ps.bool(K.SECOND_PHONE), { dialog = null }) { s ->
            dialog = null
            vm.run { vm.repo.updateSupplier(id, s.name, s.companyName, s.phone, s.phone2, s.category, s.notes, s.creditLimit) }
        }
        "bill", "pay" -> {
            val bill = dialog == "bill"
            TxDialog(if (bill) "تسجيل فاتورة" else "تسجيل تسديد", ps.str(if (bill) K.NOTE_SUP_BILL else K.NOTE_SUP_PAY), ps.bool(K.CALC_ON_ADD), { dialog = null }, shop?.currency ?: "") { amount, method, desc, notes, currency ->
                dialog = null
                vm.run(onDone = { if (ps.bool(K.BACK_AFTER_ADD, true)) onBack() }) {
                    vm.repo.addSupplierTx(id, if (bill) "SUPPLY_BILL" else "SUPPLY_PAYMENT", amount, method, desc, notes, currency = currency)
                }
            }
        }
        "trashpw" -> AskPasswordDialog("كلمة مرور حذف المورد", { vm.prefs.checkPassword("supplier", it) }, { dialog = null }) { dialog = "trash" }
        "trash" -> ConfirmDialog("نقل إلى السلة", "سيُنقل المورد وكل حركاته إلى سلة المحذوفات ويمكن استرجاعه خلال ${Config.TRASH_DAYS} يوماً.", "نقل", { dialog = null }) {
            dialog = null
            vm.run(onDone = onBack) { vm.repo.trashSupplier(id) }
        }
    }
    delTx?.let { t ->
        ConfirmDialog("حذف الحركة", "ستُنقل هذه الحركة إلى سلة المحذوفات ويمكن استرجاعها.", "حذف", { delTx = null }) {
            delTx = null
            vm.run { vm.repo.trashSupplierTx(t.id) }
        }
    }
}
