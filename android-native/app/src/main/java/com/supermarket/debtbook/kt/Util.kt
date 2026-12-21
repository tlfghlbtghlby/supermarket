package com.supermarket.debtbook.kt

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

object Config {
    const val URL = "https://ltfekivqzjedoucollpq.supabase.co"
    // المفتاح العام المخصص للتطبيقات (آمن للتضمين؛ الحماية الفعلية في قواعد الوصول على الخادم)
    const val KEY = "sb_publishable_M02jt_oulzj8I5d3Cuxf6Q_-g11loly"
    const val TRASH_DAYS = 30L
    // معرّف عميل Google من نوع «ويب» (غير سري). فارغ = يختفي زر الدخول بحساب Google
    const val GOOGLE_WEB_CLIENT_ID = ""
}

fun nowIso(): String = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()

fun normTs(s: String?): String? = s?.let { if (it.endsWith("+00:00")) it.removeSuffix("+00:00") + "Z" else it }

fun parseInstant(s: String?): Instant? = try {
    if (s == null) null else Instant.parse(normTs(s))
} catch (e: Exception) {
    null
}

fun fmtDateTime(s: String?): String {
    val i = parseInstant(s) ?: return ""
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US).withZone(ZoneId.systemDefault()).format(i)
}

fun fmtDate(s: String?): String {
    val i = parseInstant(s) ?: return ""
    return DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(ZoneId.systemDefault()).format(i)
}

fun fmtMoney(v: Double): String {
    val df = DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US))
    return df.format(Math.round(v))
}

/** العملات المتاحة: الرمز المخزَّن ثم الاسم */
val CURRENCY_LIST = listOf(
    "د.ع" to "دينار عراقي", "$" to "دولار أمريكي", "€" to "يورو", "£" to "جنيه إسترليني",
    "ر.س" to "ريال سعودي", "د.إ" to "درهم إماراتي", "د.ك" to "دينار كويتي", "ر.ق" to "ريال قطري",
    "د.ب" to "دينار بحريني", "ر.ع" to "ريال عماني", "د.أ" to "دينار أردني", "ج.م" to "جنيه مصري",
    "ل.ل" to "ليرة لبنانية", "ل.س" to "ليرة سورية", "ر.ي" to "ريال يمني", "د.ل" to "دينار ليبي",
    "د.ت" to "دينار تونسي", "د.ج" to "دينار جزائري", "د.م" to "درهم مغربي", "ج.س" to "جنيه سوداني",
    "ل.ت" to "ليرة تركية", "ر.إ" to "ريال إيراني", "₹" to "روبية هندية", "¥" to "ين / يوان",
    "₽" to "روبل روسي", "CHF" to "فرنك سويسري", "CAD" to "دولار كندي", "AUD" to "دولار أسترالي",
)

/** رمز العملة المعروض للحركة: الفارغ = عملة المحل الأساسية */
fun txCur(txCurrency: String, shopCurrency: String): String =
    if (txCurrency.isBlank()) currencyLabel(shopCurrency) else txCurrency.trim()

fun currencyLabel(c: String): String = if (c.trim() == "دينار عراقي" || c.isBlank()) "د.ع" else c.trim()

fun normalizeDigits(s: String): String {
    val sb = StringBuilder()
    for (ch in s) {
        when (ch) {
            in '\u0660'..'\u0669' -> sb.append('0' + (ch - '\u0660'))
            in '\u06F0'..'\u06F9' -> sb.append('0' + (ch - '\u06F0'))
            '٬', '،' -> sb.append(',')
            '٫' -> sb.append('.')
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

fun parseAmount(s: String): Double? {
    val t = normalizeDigits(s).replace(",", "").replace(" ", "").trim()
    return t.toDoubleOrNull()
}

/** رقم الهاتف بصيغة موحدة بدون مفتاح الدولة والصفر الأول */
fun normalizePhone(input: String): String {
    var d = normalizeDigits(input).filter { it.isDigit() }
    if (d.startsWith("00964")) d = d.drop(5) else if (d.startsWith("964")) d = d.drop(3)
    if (d.startsWith("0")) d = d.drop(1)
    return d
}

/** رقم واتساب الدولي (للعراق) */
fun whatsappNumber(input: String): String {
    var d = normalizeDigits(input).filter { it.isDigit() }
    if (d.startsWith("00")) d = d.drop(2)
    if (d.startsWith("0")) d = "964" + d.drop(1)
    else if (d.length == 10 && d.startsWith("7")) d = "964$d" // رقم عراقي بدون الصفر ولا رمز الدولة
    return d
}

fun authEmail(input: String): String {
    val t = normalizeDigits(input.trim())
    if (t.contains("@")) return t.lowercase()
    val digits = normalizePhone(t)
    return if (digits.length >= 6) "phone_${digits}@supermarket.app" else "${t.filter { it.isLetterOrDigit() }.lowercase().ifEmpty { "user" }}@supermarket.app"
}

fun JsonObject.s(k: String): String {
    val v = this[k]
    return if (v is JsonPrimitive && v !is JsonNull) v.content else ""
}

fun JsonObject.sn(k: String): String? {
    val v = this[k]
    return if (v is JsonPrimitive && v !is JsonNull) v.content else null
}

fun JsonObject.d(k: String): Double? {
    val v = this[k]
    return if (v is JsonPrimitive && v !is JsonNull) v.doubleOrNull else null
}

fun JsonObject.b(k: String): Boolean {
    val v = this[k]
    return v is JsonPrimitive && v !is JsonNull && v.content == "true"
}

fun JsonObjectBuilder.putNotEmpty(k: String, v: String) {
    if (v.isNotEmpty()) put(k, JsonPrimitive(v))
}
