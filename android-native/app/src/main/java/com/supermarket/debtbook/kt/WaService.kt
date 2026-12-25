package com.supermarket.debtbook.kt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/** خدمة تعمل بالخلفية: تُبقي واتساب متصلاً وترسل الرسائل المنتظرة بفواصل زمنية طبيعية */
class WaService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("wa", "الإرسال التلقائي", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = Notification.Builder(this, "wa").setContentTitle("الإرسال التلقائي عبر واتساب يعمل").setContentText("يرسل رسائل الزبائن تلقائياً").setSmallIcon(R.drawable.ic_launcher).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(7, n)
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        val ctx = applicationContext
        try { WaManager.init(ctx) } catch (e: Throwable) { WaManager.lastError.value = e.message; stopSelf(); return }
        var idle = 0
        var waited = 0
        while (scope.isActive) {
            if (!wa.Wa.isLinked()) {
                if (WaManager.pairing && waited < 200) { delay(2_000); waited += 2; continue }
                WaManager.pairing = false; stopSelf(); return
            }
            val m = WaManager.peek(ctx)
            if (m == null) {
                // لا شيء للإرسال: أبقِ الاتصال حياً، وأغلق الخدمة إن طال الخمول بدون حاجة
                if (!wa.Wa.isConnected()) try { wa.Wa.connect() } catch (_: Exception) { }
                try { WaManager.pullCloud(ctx) } catch (_: Exception) { }
                delay(8_000); idle++
                continue
            }
            idle = 0
            try {
                wa.Wa.send(m.s("phone"), m.s("text"))
                WaManager.done(ctx)
                WaManager.lastError.value = null
                delay(Random.nextLong(3_000, 7_000))
            } catch (e: Exception) {
                val msg = e.message ?: ""
                if (msg.contains("not on WhatsApp", true) || msg.contains("no LID", true)) {
                    WaManager.done(ctx) // الرقم غير مسجل في واتساب: لا فائدة من التكرار
                    WaManager.lastError.value = "تعذر الإرسال: الرقم ${m.s("phone")} غير مسجل في واتساب"
                    delay(3_000)
                } else {
                    WaManager.lastError.value = "تعذر الإرسال، ستتم إعادة المحاولة"
                    WaManager.failed(ctx)
                    delay(15_000)
                }
            }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
