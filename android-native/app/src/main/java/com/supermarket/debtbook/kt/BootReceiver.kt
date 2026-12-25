package com.supermarket.debtbook.kt

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** بعد إعادة تشغيل الهاتف أو تحديث التطبيق: إن كانت هناك رسائل واتساب منتظرة يُستأنف إرسالها تلقائياً */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try { WaManager.init(ctx); if (WaManager.queue(ctx).isNotEmpty() || WaManager.linked.value) WaManager.start(ctx) } catch (_: Throwable) { }
    }
}
