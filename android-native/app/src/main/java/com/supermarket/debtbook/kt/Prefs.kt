package com.supermarket.debtbook.kt

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** إعدادات خاصة بهذا الجهاز فقط (لا تُرفع للخادم) */
class PrefState(private val m: Map<String, Any?>) {
    fun bool(k: String, def: Boolean = false): Boolean = m[k] as? Boolean ?: def
    fun str(k: String, def: String = ""): String = m[k] as? String ?: def
}

object K {
    const val DARK = "dark"
    const val FONT = "font"
    const val APP_LOCK = "app_lock"
    const val SHOW_DEL_TX = "show_del_tx"
    const val PW_DEL_CUSTOMER = "pw_del_customer"
    const val SHOW_DEL_SUP_TX = "show_del_sup_tx"
    const val PW_DEL_SUPPLIER = "pw_del_supplier"

    const val BARCODE_SOUND = "barcode_sound"
    const val CALC_ON_ADD = "calc_on_add"
    const val NOTE_DEBT = "note_debt"
    const val NOTE_PAY = "note_pay"
    const val NOTE_SUP_BILL = "note_sup_bill"
    const val NOTE_SUP_PAY = "note_sup_pay"
    const val SEARCH_CUSTOMERS_HOME = "search_customers_home"
    const val SEARCH_PRODUCTS_HOME = "search_products_home"
    const val BACK_AFTER_ADD = "back_after_add"
    const val HIDE_HOME = "hide_home"
    const val HIDE_ADD_LOADING = "hide_add_loading"
    const val QUICK_PAY = "quick_pay"
    const val SECOND_PHONE = "second_phone"

    const val BATCH_PRINT = "batch_print"
    const val PRINTER_ADDR = "printer_addr"
    const val PRINTER_NAME = "printer_name"
    const val PRINTER_TYPE = "printer_type"
    const val LIVE_PREVIEW = "live_preview"
    const val FIX_ORIENTATION = "fix_orientation"
    const val AUTO_CONNECT = "auto_connect"
    const val PRINT_AFTER_ADD = "print_after_add"
    const val INVOICE_PHONE = "invoice_phone"
    const val PDF_LOGO = "pdf_logo"
    const val THERMAL_LOGO = "thermal_logo"

    const val WA_ENABLED = "wa_enabled"
    const val SMS_ENABLED = "sms_enabled"
    const val SHOW_PREV_DEBT = "show_prev_debt"
    const val MSG_DEBT = "msg_debt"
    const val MSG_PAY = "msg_pay"
}

val HOME_CARDS = listOf(
    "suppliers" to "الموردين", "customers" to "الزبائن", "cust_debt" to "ديون الزبائن",
    "sup_debt" to "ديون الموردين", "sup_today" to "حركات الموردين اليوم", "cust_today" to "حركات الزبائن اليوم",
)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _s = MutableStateFlow(PrefState(sp.all.toMap()))
    val state: StateFlow<PrefState> = _s

    private fun refresh() { _s.value = PrefState(sp.all.toMap()) }

    fun set(k: String, v: Boolean) { sp.edit().putBoolean(k, v).apply(); refresh() }
    fun set(k: String, v: String) { sp.edit().putString(k, v).apply(); refresh() }
    fun remove(k: String) { sp.edit().remove(k).apply(); refresh() }

    fun hidden(): Set<String> = state.value.str(K.HIDE_HOME).split(",").filter { it.isNotEmpty() }.toSet()
    fun setHidden(s: Set<String>) = set(K.HIDE_HOME, s.joinToString(","))

    // ---- كلمات المرور المحلية (تُخزَّن مجزّأة بملح) ----
    fun hasPassword(slot: String): Boolean = sp.getString("pwh_$slot", null) != null

    fun setPassword(slot: String, pw: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit().putString("pws_$slot", salt.toHex()).putString("pwh_$slot", hash(salt, pw)).apply()
        refresh()
    }

    fun checkPassword(slot: String, pw: String): Boolean {
        val salt = sp.getString("pws_$slot", null)?.fromHex() ?: return false
        return hash(salt, pw) == sp.getString("pwh_$slot", null)
    }

    fun clearPassword(slot: String) { sp.edit().remove("pws_$slot").remove("pwh_$slot").apply(); refresh() }

    private fun hash(salt: ByteArray, pw: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        var d = md.digest(pw.toByteArray())
        repeat(20_000) { d = MessageDigest.getInstance("SHA-256").digest(d + salt) }
        return d.toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
