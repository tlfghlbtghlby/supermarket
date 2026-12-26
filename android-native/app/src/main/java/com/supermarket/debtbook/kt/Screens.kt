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
import androidx.compose.material3.ButtonDefaults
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

val DebtRed = Color(0xFFDC2626)
val PaidGreen = Color(0xFF16A34A)

val METHODS = listOf("CASH" to "نقدي", "TRANSFER" to "تحويل", "CARD" to "بطاقة", "OTHER" to "أخرى")

fun methodLabel(m: String) = METHODS.firstOrNull { it.first == m }?.second ?: ""

@Composable
fun StatusBanner(vm: AppVm) {
    val lic by vm.license.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val code = vm.shop.collectAsStateWithLifecycle().value?.shopCode ?: ""
    val emp = vm.api.isEmployee
    val expired = lic.known && !lic.active
    val soon = lic.known && lic.active && (lic.daysLeft ?: 99) <= 10
    if (!expired && !soon) return
    val color = if (expired) DebtRed else Orange
    val text = when {
        expired && emp -> "انتهى الاشتراك، التطبيق للتصفح فقط. أخبر صاحب المحل بالتجديد"
        expired -> "انتهى الاشتراك. التطبيق للتصفح فقط، تواصل معنا لتجديد الاشتراك"
        emp -> "يتبقى ${lic.daysLeft} يوم على انتهاء الاشتراك، أخبر صاحب المحل"
        else -> "يتبقى ${lic.daysLeft} يوم على انتهاء الاشتراك، تواصل معنا للتسديد"
    }
    Row(
        Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, null, tint = color)
        Text("  $text", color = color, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (!emp) {
            Button(
                onClick = { if (!renewIntent(ctx, code)) vm.say("تعذر فتح واتساب") },
                colors = ButtonDefaults.buttonColors(containerColor = color),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            ) { Text("تواصل معنا", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
fun TxLine(row: TxRow, cur: String, onClick: (() -> Unit)? = null) {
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
        Text("${if (isDebt) "+" else "-"}${fmtMoney(t.amount)} ${if (t.currency.isBlank()) cur else t.currency}", color = if (isDebt) DebtRed else PaidGreen, fontWeight = FontWeight.Bold)
    }
}

