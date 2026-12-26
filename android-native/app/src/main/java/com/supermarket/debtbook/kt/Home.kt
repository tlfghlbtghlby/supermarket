@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun StatTile(value: String, label: String, icon: ImageVector, hidden: Boolean, modifier: Modifier, onClick: (() -> Unit)? = null) {
    Card(
        modifier.then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, BlueBorder),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (hidden) "••••" else value, color = Blue, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(icon, null, tint = Blue, modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
fun TxCard(
    who: String, whoLabel: String, positive: Boolean, badge: String, amount: Double, occurredAt: String,
    balanceAfter: Double, notes: String, cur: String, onClick: (() -> Unit)? = null,
) {
    val c = if (positive) Green else Orange
    Card(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(c.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(if (positive) Icons.Default.KeyboardDoubleArrowDown else Icons.Default.KeyboardDoubleArrowUp, null, tint = c, modifier = Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(fmtMoney(amount), color = c, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                    Text(fmtDate(occurredAt), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(c.copy(alpha = 0.16f)).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(badge, color = c, style = MaterialTheme.typography.titleSmall)
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(whoLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(who, style = MaterialTheme.typography.titleMedium)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("وقت الإضافة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(fmtDateTime(occurredAt), style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AccountBalanceWallet, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text("  الرصيد بعد الحركة: ${fmtMoney(balanceAfter)} $cur", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NoteAlt, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text("  الملاحظة: ${notes.ifBlank { "لا يوجد ملاحظات" }}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun HomeTab(vm: AppVm, push: (Route) -> Unit) {
    val debtors by vm.debtors.collectAsStateWithLifecycle()
    val suppliers by vm.suppliers.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val recentS by vm.recentSupplierTx.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val custToday by vm.custTxToday.collectAsStateWithLifecycle()
    val supToday by vm.supTxToday.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    val hidden = ps.str(K.HIDE_HOME).split(",").toSet()
    val supOn = shop?.suppliersEnabled != false
    var q by rememberSaveable { mutableStateOf("") }
    val custDebt = remember(debtors) { debtors.sumOf { if (it.balance > 0) it.balance else 0.0 } }
    val supDebt = remember(suppliers) { suppliers.sumOf { if (it.balance > 0) it.balance else 0.0 } }
    val custCur by vm.debtorCur.collectAsStateWithLifecycle()
    val supCur by vm.supplierCur.collectAsStateWithLifecycle()
    fun sumCur(l: List<CurBal>) = l.filter { it.balance > 0 }.groupBy { it.currency }.map { (c, v) -> "${fmtMoney(v.sumOf { it.balance })} $c" }.joinToString("  •  ")
    val custExtra = remember(custCur) { sumCur(custCur) }
    val supExtra = remember(supCur) { sumCur(supCur) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("${debtors.size}", "الزبائن", Icons.Default.Person, "customers" in hidden, Modifier.weight(1f)) { push(Route.Main(1)) }
                if (supOn) StatTile("${suppliers.size}", "الموردين", Icons.Default.Groups, "suppliers" in hidden, Modifier.weight(1f)) { push(Route.Main(2)) }
                else StatTile("$custToday", "حركات الزبائن اليوم", Icons.Default.Person, "cust_today" in hidden, Modifier.weight(1f)) { push(Route.AllTx(false)) }
            }
        }
        item { StatTile(fmtMoney(custDebt), "ديون الزبائن", Icons.Default.Download, "cust_debt" in hidden, Modifier.fillMaxWidth()) { push(Route.Main(1)) } }
        if (supOn) item { StatTile(fmtMoney(supDebt), "ديون الموردين", Icons.Default.Download, "sup_debt" in hidden, Modifier.fillMaxWidth()) { push(Route.Main(2)) } }
        if (custExtra.isNotEmpty() && "cust_debt" !in hidden) item { Text("ديون الزبائن بعملات أخرى: $custExtra", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (supOn && supExtra.isNotEmpty() && "sup_debt" !in hidden) item { Text("ديون الموردين بعملات أخرى: $supExtra", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (supOn) item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("$custToday", "حركات الزبائن اليوم", Icons.Default.Person, "cust_today" in hidden, Modifier.weight(1f)) { push(Route.AllTx(false)) }
                if (supOn) StatTile("$supToday", "حركات الموردين اليوم", Icons.Default.LocalShipping, "sup_today" in hidden, Modifier.weight(1f)) { push(Route.AllTx(true)) }
            }
        }
        if (ps.bool(K.SEARCH_CUSTOMERS_HOME)) {
            item {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("ابحث عن زبون") }, leadingIcon = { Icon(Icons.Default.Search, null) }, modifier = Modifier.fillMaxWidth())
            }
            if (q.isNotBlank()) {
                items(debtors.filter { it.name.contains(q.trim(), true) || normalizePhone(it.phone).contains(normalizePhone(q)) && normalizePhone(q).isNotEmpty() }.take(8), key = { "s" + it.id }) { d ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { push(Route.Debtor(d.id)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(d.name)
                        Text(d.name, Modifier.weight(1f).padding(horizontal = 12.dp))
                        Text("${fmtMoney(d.balance)} $cur", color = if (d.balance > 0) DebtRed else PaidGreen)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().clickable { push(Route.AllTx(false)) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("اخر حركات الزبائن", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ChevronLeft, null, tint = Blue)
            }
        }
        if (recent.isEmpty()) item { Text("لا توجد حركات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(recent.take(8), key = { "c" + it.tx.id }) { r ->
            val debt = r.tx.type == "DEBT"
            TxCard(r.debtorName ?: "", "الزبون", !debt, if (debt) "دين" else "تسديد", r.tx.amount, r.tx.occurredAt, r.balanceAfter, r.tx.notes, if (r.tx.currency.isBlank()) cur else r.tx.currency) { push(Route.Debtor(r.tx.debtorId)) }
        }
        if (supOn) item {
            Row(Modifier.fillMaxWidth().clickable { push(Route.AllTx(true)) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("اخر حركات الموردين", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ChevronLeft, null, tint = Blue)
            }
        }
        if (supOn && recentS.isEmpty()) item { Text("لا توجد حركات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(if (supOn) recentS.take(8) else emptyList(), key = { "s" + it.tx.id }) { r ->
            val bill = r.tx.type == "SUPPLY_BILL"
            TxCard(r.supplierName ?: "", "المورد", !bill, if (bill) "فاتورة" else "تسديد", r.tx.amount, r.tx.occurredAt, r.balanceAfter, r.tx.notes, if (r.tx.currency.isBlank()) cur else r.tx.currency) { push(Route.Supplier(r.tx.supplierId)) }
        }
    }
}

@Composable
fun TxListScreen(vm: AppVm, suppliers: Boolean, onBack: () -> Unit, push: (Route) -> Unit) {
    val recent by vm.recent.collectAsStateWithLifecycle()
    val recentS by vm.recentSupplierTx.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    SubScreenList(if (suppliers) "حركات الموردين" else "حركات الزبائن", onBack) {
        if (suppliers) {
            if (recentS.isEmpty()) item { Text("لا توجد حركات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(recentS, key = { it.tx.id }) { r ->
                val bill = r.tx.type == "SUPPLY_BILL"
                TxCard(r.supplierName ?: "", "المورد", !bill, if (bill) "فاتورة" else "تسديد", r.tx.amount, r.tx.occurredAt, r.balanceAfter, r.tx.notes, if (r.tx.currency.isBlank()) cur else r.tx.currency) { push(Route.Supplier(r.tx.supplierId)) }
            }
        } else {
            if (recent.isEmpty()) item { Text("لا توجد حركات بعد", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(recent, key = { it.tx.id }) { r ->
                val debt = r.tx.type == "DEBT"
                TxCard(r.debtorName ?: "", "الزبون", !debt, if (debt) "دين" else "تسديد", r.tx.amount, r.tx.occurredAt, r.balanceAfter, r.tx.notes, if (r.tx.currency.isBlank()) cur else r.tx.currency) { push(Route.Debtor(r.tx.debtorId)) }
            }
        }
    }
}

@Composable
fun SubScreenList(title: String, onBack: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Medium) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun MainScreen(vm: AppVm, initialTab: Int, push: (Route) -> Unit) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var menu by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf(false) }
    val sync by vm.sync.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val unread by vm.unreadNotes.collectAsStateWithLifecycle()
    val spin = rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "rot",
    )
    LaunchedEffect(Unit) { vm.loadStaff() }
    val shopMain by vm.shop.collectAsStateWithLifecycle()
    val supOnMain = shopMain?.suppliersEnabled != false
    LaunchedEffect(supOnMain, tab) { if (!supOnMain && tab == 2) tab = 0 }
    val title = when (tab) { 0 -> "الصفحة الرئيسية"; 1 -> "الزبائن"; else -> "الموردون" }
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0)) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                        Box {
                            IconButton(onClick = { vm.forceSync() }) {
                                Icon(Icons.Default.Refresh, "مزامنة الآن", modifier = Modifier.rotate(if (sync.running) spin.value else 0f))
                            }
                            if (pending > 0) Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) { Text("$pending") }
                        }
                        Box {
                            IconButton(onClick = { push(Route.Inbox) }) { Icon(Icons.Default.Notifications, "الإشعارات") }
                            if (unread > 0) Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) { Text("$unread") }
                        }
                        IconButton(onClick = { plan = true }) { Icon(Icons.Default.Shield, "الاشتراك") }
                        IconButton(onClick = { push(Route.Settings) }) { Icon(Icons.Default.Settings, "الإعدادات") }
                    }
                    Text(syncText(sync, pending) ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                }
                StatusBanner(vm)
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> HomeTab(vm, push)
                        1 -> CustomersTab(vm) { push(Route.Debtor(it)) }
                        else -> SuppliersTab(vm) { push(Route.Supplier(it)) }
                    }
                }
            }
            SmallFloatingActionButton(
                onClick = { menu = true }, containerColor = Blue, contentColor = Color.White, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 22.dp),
            ) { Icon(Icons.Default.Menu, "القائمة") }
        }
    }
    if (menu) {
        ModalBottomSheet(onDismissRequest = { menu = false }) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAccessGrid(push, { tab = it }, { menu = false }, { if (it == "_sup") supOnMain else vm.api.can(it) })
                SettingNav(Icons.Default.Home, "الصفحة الرئيسية") { tab = 0; menu = false }
                SettingNav(Icons.Default.DeleteSweep, "الحركات والمحذوفات", Orange.let { "استرجاع ما حُذف خلال ${Config.TRASH_DAYS} يوماً" }, Green) { menu = false; push(Route.Trash(0)) }
                SettingNav(Icons.Default.Refresh, "مزامنة الآن", "") { menu = false; vm.forceSync() }
                SettingNav(Icons.Default.Settings, "الإعدادات") { menu = false; push(Route.Settings) }
            }
        }
    }
    if (plan) {
        AlertDialog(
            onDismissRequest = { plan = false }, title = { Text("الاشتراك والحساب") },
            text = { PlanCard(vm) }, confirmButton = { TextButton(onClick = { plan = false }) { Text("إغلاق") } },
        )
    }
}
