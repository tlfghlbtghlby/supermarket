package com.supermarket.debtbook.kt

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

const val SUPPORT_WHATSAPP = "9647723489319"

private val AvatarColors = listOf(
    Color(0xFF0F766E), Color(0xFF2563EB), Color(0xFF7C3AED), Color(0xFFDB2777),
    Color(0xFFEA580C), Color(0xFF0891B2), Color(0xFF65A30D), Color(0xFFB45309),
)

@Composable
fun Avatar(name: String, size: Int = 44) {
    val c = AvatarColors[(name.hashCode() and 0x7fffffff) % AvatarColors.size]
    Box(Modifier.size(size.dp).clip(CircleShape).background(c.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).ifEmpty { "؟" }, color = c, fontWeight = FontWeight.Bold)
    }
}

fun syncText(sync: SyncState, pending: Int): String = when {
    sync.running -> "جارٍ المزامنة…"
    sync.offline && pending > 0 -> "بدون إنترنت — $pending عملية محفوظة وستُرسل تلقائياً"
    sync.offline -> "بدون إنترنت — يعمل من بيانات الجهاز"
    sync.error != null -> sync.error
    pending > 0 -> "$pending عملية بانتظار الإرسال"
    sync.lastSyncAt != null -> "تمت المزامنة ✓"
    else -> "اضغط للمزامنة"
}

@Composable
fun AppHeader(vm: AppVm, title: String) {
    val sync by vm.sync.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val spin = rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "rot",
    )
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(Color(0xFF0B3B36), Color(0xFF0F766E), Color(0xFF14B8A6))))
            .statusBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(syncText(sync, pending) ?: "", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
            }
            Box {
                IconButton(onClick = { vm.forceSync() }) {
                    Icon(Icons.Default.Refresh, "مزامنة الآن", tint = Color.White, modifier = Modifier.rotate(if (sync.running) spin.value else 0f))
                }
                if (pending > 0) Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp)) { Text("$pending") }
            }
        }
    }
}

fun renewIntent(ctx: Context, code: String): Boolean {
    val msg = "السلام عليكم، أرغب بتفعيل أو تجديد اشتراك تطبيق دفتر ديون السوبرماركت.\nرمز حسابي: $code"
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$SUPPORT_WHATSAPP?text=${Uri.encode(msg)}")))
        true
    } catch (e: Exception) {
        false
    }
}

/** بطاقة الاشتراك: رمز الحساب + المدة المتبقية + زر التجديد */
@Composable
fun LicenseCard(vm: AppVm) {
    val lic by vm.license.collectAsStateWithLifecycle()
    val shop by vm.shop.collectAsStateWithLifecycle()
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    val code = shop?.shopCode?.takeIf { it.isNotBlank() } ?: "—"
    val ok = !lic.known || lic.active
    val accent = if (ok) Color(0xFF16A34A) else Color(0xFFDC2626)
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("الاشتراك", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("رمز حسابك (أعطه عند التفعيل أو التجديد)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
            )
            if (lic.known) {
                Text(
                    if (lic.active) "فعّال" + (lic.daysLeft?.let { " — يتبقى $it يوم" } ?: "") else "انتهى الاشتراك",
                    color = accent, fontWeight = FontWeight.Medium,
                )
                lic.daysLeft?.let { d ->
                    LinearProgressIndicator(progress = { (d / 30f).coerceIn(0f, 1f) }, color = accent, modifier = Modifier.fillMaxWidth())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clip.setText(AnnotatedString(code)); vm.say("تم نسخ الرمز") }, modifier = Modifier.weight(1f)) { Text("نسخ الرمز") }
                Button(onClick = { if (!renewIntent(ctx, code)) vm.say("تعذر فتح واتساب") }, modifier = Modifier.weight(1f)) { Text("تفعيل / تجديد") }
            }
        }
    }
}

@Composable
fun TelegramCard(vm: AppVm) {
    val shop by vm.shop.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var code by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val linked = shop?.telegramLinked == true
    androidx.compose.runtime.LaunchedEffect(code, linked) {
        if (code != null && !linked) {
            repeat(40) { kotlinx.coroutines.delay(3000); vm.forceSync() }
        }
        if (linked) code = null
    }
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("تنبيهات تلغرام", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (linked) {
                Text("مربوط" + (shop?.telegramOwner?.takeIf { it.isNotBlank() }?.let { " بحساب $it" } ?: ""), color = Color(0xFF16A34A))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(shop?.telegramAlerts == true, { vm.run { vm.repo.setTelegramAlerts(it) } })
                    Text("  إرسال إشعار عند كل دين أو دفعة")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(shop?.dailyReport != false, { vm.run { vm.repo.setDailyReport(it) } })
                    Text("  تقرير يومي في الساعة 9 مساءً")
                }
                OutlinedButton(onClick = { vm.run { vm.repo.telegramUnlink() } }, modifier = Modifier.fillMaxWidth()) { Text("إلغاء الربط") }
            } else if (code == null) {
                Text("اربط تلغرام ليصلك إشعار فوري بكل دين أو دفعة تُسجَّل.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(
                    onClick = { busy = true; vm.run(onDone = { busy = false }) { code = vm.repo.telegramLinkCode() } },
                    enabled = !busy, modifier = Modifier.fillMaxWidth(),
                ) { Text("ربط تلغرام") }
            } else {
                Text("اضغط الزر لفتح البوت وأرسل له الرمز (صالح 10 دقائق):", style = MaterialTheme.typography.bodySmall)
                Text(
                    code ?: "", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
                )
                Button(
                    onClick = {
                        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/deptstbot?start=$code"))) } catch (e: Exception) { vm.say("تعذر فتح تلغرام") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("فتح البوت") }
                Text("بعد الإرسال سيظهر الربط هنا تلقائياً", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
