package com.supermarket.debtbook.kt

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

const val DEF_MSG_DEBT = "السلام عليكم {NAME}، تم تسجيل دين بمبلغ {AMOUNT} {CURRENCY} في {STORE}.\n{PREVIOUS_LINE}إجمالي المستحق: {BALANCE} {CURRENCY}"
const val DEF_MSG_PAY = "السلام عليكم {NAME}، شكراً لكم، تم استلام دفعة بمبلغ {AMOUNT} {CURRENCY} في {STORE}.\n{PREVIOUS_LINE}المتبقي عليكم: {BALANCE} {CURRENCY}"
const val DEF_MSG_REMIND = "السلام عليكم {NAME}، نذكّركم بأن المبلغ المستحق عليكم في {STORE} هو {BALANCE} {CURRENCY}. شكراً لكم."

fun fillTemplate(tpl: String, name: String, store: String, amount: Double, cur: String, balance: Double, previous: Double?, showPrev: Boolean): String {
    val prevLine = if (showPrev && previous != null) "الدين السابق: ${fmtMoney(previous)} $cur\n" else ""
    return tpl.replace("{PREVIOUS_LINE}", prevLine)
        .replace("{NAME}", name).replace("{STORE}", store)
        .replace("{AMOUNT}", fmtMoney(amount)).replace("{CURRENCY}", cur)
        .replace("{BALANCE}", fmtMoney(balance)).replace("{PREVIOUS}", fmtMoney(previous ?: 0.0))
        .replace("{DATE}", fmtDate(nowIso()))
}

/** يرسل الرسالة حسب إعدادات الجهاز. يعيد true إن فُتح مسار الإرسال */
fun sendMessage(ctx: Context, ps: PrefState, phone: String, text: String): Boolean {
    if (phone.isBlank()) return false
    return try {
        if (ps.bool(K.SMS_ENABLED)) {
            val num = normalizeDigits(phone).filter { it.isDigit() || it == '+' }
            ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$num")).putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } else if (ps.bool(K.WA_ENABLED, true)) {
            WaSender.send(ctx, phone, text)
        } else false
    } catch (e: Exception) {
        false
    }
}

/** يرسل عبر واتساب الداخلي إن كان مربوطاً، وإلا يفتح واتساب (أو الرسائل) بالنص جاهزاً. يعيد queued / opened / failed */
fun dispatchMessage(ctx: Context, ps: PrefState, phone: String, text: String): String {
    if (phone.isBlank() || whatsappNumber(phone).length < 8) return "failed"
    // الموظف لا يرسل من جهازه: يضع طلب إرسال نصي في الطابور ويرسله هاتف صاحب المحل المربوط بواتساب
    val app = ctx.applicationContext as? App
    if (app != null && app.api.isEmployee) {
        if (!ps.bool(K.WA_ENABLED, true)) return "failed"
        val owner = app.api.ownerId ?: return "failed"
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                app.api.insert("wa_outbox", kotlinx.serialization.json.buildJsonObject {
                    put("owner_id", owner); put("phone", whatsappNumber(phone)); put("text", text)
                })
            } catch (_: Exception) { }
        }
        return "queued"
    }
    if (!ps.bool(K.SMS_ENABLED) && ps.bool(K.WA_ENABLED, true) && WaManager.linked.value) { WaManager.enqueue(ctx, phone, text); return "queued" }
    return if (sendMessage(ctx, ps, phone, text)) "opened" else "failed"
}

/** قناة إرسال واتساب. الآن: فتح واتساب بالنص جاهزاً (سيُضاف الإرسال الداخلي لاحقاً) */
object WaSender {
    fun send(ctx: Context, phone: String, text: String): Boolean {
        val num = whatsappNumber(phone)
        if (num.length < 8) return false
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=${Uri.encode(text)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }
}
