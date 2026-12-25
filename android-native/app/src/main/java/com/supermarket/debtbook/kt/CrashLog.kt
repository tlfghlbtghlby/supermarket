package com.supermarket.debtbook.kt

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** يسجّل سبب أي إغلاق مفاجئ للتطبيق، ويرسله في المرة التالية لحساب المحل ليُعرف الخلل ويُصلح */
object CrashLog {
    private fun pending(ctx: Context) = File(ctx.filesDir, "crash_pending.txt")
    private fun sp(ctx: Context) = ctx.getSharedPreferences("crashlog", Context.MODE_PRIVATE)

    fun install(app: Application) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val f = pending(app)
                if (f.exists() && f.length() > 30_000) f.delete()
                f.appendText("== ${nowIso()} thread=${t.name}\n${Log.getStackTraceString(e)}\n")
            } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
    }

    /** أسباب إغلاق النظام للتطبيق (انهيار داخلي، تعليق، نفاد ذاكرة، قتل من النظام...) منذ آخر فحص */
    private fun exitReasons(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        val last = sp(ctx).getLong("last_exit_ts", 0L)
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val list = try { am.getHistoricalProcessExitReasons(ctx.packageName, 0, 12) } catch (_: Throwable) { emptyList() }
        var newest = last
        val sb = StringBuilder()
        for (i in list) {
            if (i.timestamp <= last) continue
            if (i.timestamp > newest) newest = i.timestamp
            if (i.reason == ApplicationExitInfo_USER_REQUESTED || i.reason == ApplicationExitInfo_USER_STOPPED) continue
            sb.append("== exit ${java.time.Instant.ofEpochMilli(i.timestamp)} reason=${i.reason} status=${i.status} importance=${i.importance} desc=${i.description}\n")
            if (i.reason == 4 || i.reason == 5 || i.reason == 6) { // انهيار / انهيار أصلي / تعليق
                try { sb.append(i.traceInputStream?.bufferedReader()?.readText()?.take(6000) ?: "").append('\n') } catch (_: Throwable) { }
            }
        }
        sp(ctx).edit().putLong("last_exit_ts", newest).apply()
        return sb.toString()
    }
    private const val ApplicationExitInfo_USER_REQUESTED = 10
    private const val ApplicationExitInfo_USER_STOPPED = 11

    /** يُرسل التقرير المعلّق إن وُجد وكان الحساب مسجّلاً */
    suspend fun flush(app: App) {
        val f = pending(app)
        val reasons = exitReasons(app)
        if (reasons.isNotBlank()) try { f.appendText(reasons) } catch (_: Throwable) { }
        val text = if (f.exists()) f.readText() else ""
        if (text.isBlank() || app.api.userId == null) return
        val ver = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "" } catch (_: Throwable) { "" }
        app.api.insert("crash_logs", buildJsonObject {
            put("id", UUID.randomUUID().toString()); put("owner_id", app.api.userId!!)
            put("app_version", ver); put("device", "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
            put("details", text.take(38_000))
        })
        f.delete()
    }
}
