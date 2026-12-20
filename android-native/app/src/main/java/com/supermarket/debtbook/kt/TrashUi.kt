@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.supermarket.debtbook.kt

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** kind: 0 = الحركات المحذوفة، 1 = الزبائن المحذوفون، 2 = الموردون المحذوفون */
@Composable
fun TrashScreen(vm: AppVm, kind0: Int, onBack: () -> Unit) {
    var kind by rememberSaveable { mutableIntStateOf(kind0) }
    val tx by vm.trashedTx.collectAsStateWithLifecycle()
    val stx by vm.trashedSupplierTx.collectAsStateWithLifecycle()
    val debtors by vm.trashedDebtors.collectAsStateWithLifecycle()
    val sups by vm.trashedSuppliers.collectAsStateWithLifecycle()
    val recsT by vm.trashedRecs.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val lic by vm.license.collectAsStateWithLifecycle()
    val cur = currencyLabel(shop?.currency ?: "")
    val titles = listOf("الحركات المحذوفة", "الزبائن المحذوفون", "الموردون المحذوفون", "المنتجات والفواتير")
    fun guard(b: () -> Unit) { if (lic.active) b() else vm.say("انتهى الاشتراك، التطبيق بوضع المعاينة فقط") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("سلة المحذوفات") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ScrollableTabRow(kind, edgePadding = 8.dp) {
                titles.forEachIndexed { i, t -> Tab(kind == i, { kind = i }, text = { Text(t) }) }
            }
            Text(
                when (kind) {
                    0 -> "استرجاع حركات الزبائن أو الموردين المحذوفة خلال آخر ${Config.TRASH_DAYS} يوماً."
                    1 -> "استرجاع الزبون والحركات التي حُذفت معه خلال ${Config.TRASH_DAYS} يوماً."
                    3 -> "استرجاع المنتجات والفواتير والصرفيات والملاحظات المحذوفة خلال ${Config.TRASH_DAYS} يوماً."
                    else -> "استرجاع المورد والحركات التي حُذفت معه خلال ${Config.TRASH_DAYS} يوماً."
                },
                modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                when (kind) {
                    0 -> {
                        if (tx.isEmpty() && stx.isEmpty()) item { Empty() }
                        items(tx, key = { "t" + it.tx.id }) { r ->
                            val debt = r.tx.type == "DEBT"
                            Item(
                                "${r.debtorName ?: ""} — ${if (debt) "دين" else "تسديد"} ${fmtMoney(r.tx.amount)} ${if (r.tx.currency.isBlank()) cur else r.tx.currency}",
                                "حُذف ${fmtDate(r.tx.deletedAt)}",
                            ) { guard { vm.run { vm.repo.restoreTx(r.tx.id) } } }
                        }
                        items(stx, key = { "s" + it.tx.id }) { r ->
                            val bill = r.tx.type == "SUPPLY_BILL"
                            Item(
                                "${r.supplierName ?: ""} — ${if (bill) "فاتورة" else "تسديد"} ${fmtMoney(r.tx.amount)} ${if (r.tx.currency.isBlank()) cur else r.tx.currency}",
                                "حُذف ${fmtDate(r.tx.deletedAt)}",
                            ) { guard { vm.run { vm.repo.restoreSupplierTx(r.tx.id) } } }
                        }
                    }
                    1 -> {
                        if (debtors.isEmpty()) item { Empty() }
                        items(debtors, key = { "d" + it.id }) { d ->
                            Item(d.name, "حُذف ${fmtDate(d.deletedAt)}") { guard { vm.run { vm.repo.restoreDebtor(d.id) } } }
                        }
                    }
                    3 -> {
                        if (recsT.isEmpty()) item { Empty() }
                        items(recsT, key = { "r" + it.id }) { r ->
                            val o = parseObj(r.data)
                            val label = when (r.kind) {
                                "product" -> "منتج: " + o.s("name")
                                "sale" -> "فاتورة بيع ${fmtMoney(o.d("total") ?: 0.0)} $cur"
                                "purchase" -> "فاتورة شراء ${fmtMoney(o.d("total") ?: 0.0)} $cur"
                                "expense" -> "صرفية: " + o.s("title").ifBlank { o.s("category") } + " ${fmtMoney(o.d("amount") ?: 0.0)} $cur"
                                else -> "ملاحظة: " + o.s("title").ifBlank { o.s("body").take(30) }
                            }
                            Item(label, "حُذف ${fmtDate(r.deletedAt)}") { guard { vm.run { vm.repo.restoreRec(r.id) } } }
                        }
                    }
                    else -> {
                        if (sups.isEmpty()) item { Empty() }
                        items(sups, key = { "p" + it.id }) { s ->
                            Item(s.name, "حُذف ${fmtDate(s.deletedAt)}") { guard { vm.run { vm.repo.restoreSupplier(s.id) } } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty() {
    Text("لا يوجد شيء هنا", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Item(title: String, sub: String, onRestore: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onRestore) { Icon(Icons.Default.Refresh, null); Text(" استرجاع") }
    }
    HorizontalDivider()
}
