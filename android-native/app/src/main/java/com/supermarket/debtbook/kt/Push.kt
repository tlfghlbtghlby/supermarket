package com.supermarket.debtbook.kt

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** إشعارات من إدارة التطبيق (Firebase Cloud Messaging). تعمل فقط إن أُضيف ملف إعداد Firebase للبناء */
object Push {
    const val CHANNEL = "admin_notes"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun available(ctx: Context): Boolean = try { FirebaseApp.getApps(ctx).isNotEmpty() } catch (_: Throwable) { false }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "إشعارات التطبيق", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** يجلب رمز هذا الجهاز ويسجّله في حساب المستخدم الحالي */
    fun register(app: App, deviceId: String) {
        if (!available(app) || app.api.userId == null) return
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { tok -> send(app, deviceId, tok) }
        } catch (_: Throwable) { }
    }

    fun send(app: App, deviceId: String, token: String) {
        scope.launch {
            try { app.api.registerPushToken(deviceId, token) } catch (_: Exception) { }
        }
    }

    fun show(ctx: Context, title: String, body: String, id: Int) {
        ensureChannel(ctx)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(ctx.applicationInfo.icon)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(open).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}

class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        val app = application as? App ?: return
        val dev = getSharedPreferences("ui", MODE_PRIVATE).getString("device_id", null) ?: return
        Push.send(app, dev, token)
    }

    override fun onMessageReceived(m: RemoteMessage) {
        val title = m.data["title"] ?: m.notification?.title ?: return
        val body = m.data["body"] ?: m.notification?.body ?: ""
        Push.show(this, title, body, (m.data["id"]?.hashCode() ?: System.currentTimeMillis().toInt()))
    }
}

data class NoteItem(val id: String, val title: String, val body: String, val at: String)

@Composable
fun InboxScreen(vm: AppVm, onBack: () -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.loadNotes(); vm.markNotesSeen() }
    SubScreenList("الإشعارات", onBack) {
        if (notes.isEmpty()) item {
            Text("لا توجد إشعارات", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(32.dp))
        }
        items(notes, key = { it.id }) { n ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(n.title, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(n.body, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(fmtDateTime(n.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
