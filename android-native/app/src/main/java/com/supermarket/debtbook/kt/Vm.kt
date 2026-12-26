package com.supermarket.debtbook.kt

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppVm(app: Application) : AndroidViewModel(app) {
    private val a = app as App
    val api = a.api
    val repo = a.repo
    private val engine = a.engine
    private val dao = repo.dao
    private val ui = app.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)

    val uid: StateFlow<String?> = api.uidFlow

    private fun <T> Flow<T>.hot(init: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.Eagerly, init)
    /** تعمل فقط والشاشة تعرضها: توفّر معالجاً وبطارية */
    private fun <T> Flow<T>.warm(init: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(8000), init)
    /** يدمج التحديثات المتتالية (مثل المزامنة) في تحديث واحد */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun <T> Flow<T>.calm(init: T): StateFlow<T> = debounce(90).hot(init)

    val debtors = dao.debtorRows().calm(emptyList())
    val shop = dao.shopFlow().hot(null)
    val recent = dao.recentTx().calm(emptyList())
    fun recs(kind: String) = dao.recs(kind)
    val trashedRecs = dao.trashedRecs().warm(emptyList())
    val products = dao.recs("product").warm(emptyList())
    val debtorCur = dao.debtorCurBalances().hot(emptyList())
    val supplierCur = dao.supplierCurBalances().hot(emptyList())
    val trashedDebtors = dao.trashedDebtors().warm(emptyList())
    val trashedTx = dao.trashedTx().warm(emptyList())
    val paidToday = dao.paidSince(
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toString()
    ).hot(0.0)
    val pending = dao.pendingCount().hot(0)
    val failed = dao.failedCount().hot(0)
    val sync = engine.state
    val license = engine.license

    val prefs = a.prefs
    val ps = prefs.state
    val suppliers = dao.supplierRows().calm(emptyList())
    val recentSupplierTx = dao.recentSupplierTx().calm(emptyList())
    val trashedSuppliers = dao.trashedSuppliers().warm(emptyList())
    val trashedSupplierTx = dao.trashedSupplierTx().warm(emptyList())
    private val dayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toString()
    val custTxToday = dao.txCountSince(dayStart).hot(0)
    val supTxToday = dao.supplierTxCountSince(dayStart).hot(0)
    val unlocked = MutableStateFlow(false)
    fun supplierFlow(id: String) = dao.supplierFlow(id)
    fun txOfSupplier(id: String) = dao.txOfSupplier(id)

    val theme = MutableStateFlow(ui.getString("theme", "dark") ?: "dark")
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    fun setTheme(t: String) {
        ui.edit().putString("theme", t).apply()
        theme.value = t
    }

    fun say(m: String) { _messages.tryEmit(m) }

    fun debtorFlow(id: String) = dao.debtorFlow(id)
    fun txOf(id: String) = dao.txOfDebtor(id)

    /** تشغيل عملية مع عرض رسالة مفهومة عند الفشل */
    fun run(onDone: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                onDone()
            } catch (e: Exception) {
                say(friendlyError(e))
            }
        }
    }

    fun forceSync() = engine.kick(true)

    val notes = MutableStateFlow<List<NoteItem>>(emptyList())
    private val notesSeen = MutableStateFlow(ui.getString("notes_seen", "") ?: "")
    val unreadNotes: StateFlow<Int> = kotlinx.coroutines.flow.combine(notes, notesSeen) { l, seen -> l.count { it.at > seen } }.hot(0)
    fun loadNotes() { viewModelScope.launch { try { notes.value = api.myNotifications() } catch (_: Exception) { } } }
    fun markNotesSeen() { notes.value.maxOfOrNull { it.at }?.let { ui.edit().putString("notes_seen", it).apply(); notesSeen.value = it } }
    fun registerPush() { Push.register(a, deviceId()) }

    fun deviceId(): String = ui.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { ui.edit().putString("device_id", it).apply() }

    /** تسجيل هذا الجهاز وتحديث آخر نشاط، وتسجيل الخروج إن أُنهيت جلسته من جهاز آخر */
    fun deviceHeartbeat(fresh: Boolean = false) {
        viewModelScope.launch {
            try {
                val name = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                if (!fresh && repo.isThisDeviceTerminated(deviceId())) { say("تم إنهاء جلسة هذا الجهاز من جهاز آخر"); logout(); return@launch }
                repo.registerDevice(deviceId(), name, "Android ${android.os.Build.VERSION.RELEASE}", fresh)
            } catch (_: Exception) { }
        }
    }

    private fun ctx() = getApplication<Application>()

    private fun thermalLogo() = if (ps.value.bool(K.THERMAL_LOGO)) Logo.load(ctx()) else null

    fun pdfLogo() = if (ps.value.bool(K.PDF_LOGO)) Logo.load(ctx()) else null

    private fun widthPx() = if (ps.value.str(K.PRINTER_TYPE, "58") == "80") Printer.WIDTH_80 else Printer.WIDTH_58

    private suspend fun printBitmap(b: android.graphics.Bitmap) {
        val addr = ps.value.str(K.PRINTER_ADDR)
        if (addr.isEmpty()) throw PrinterException("اختر الطابعة أولاً من الإعدادات")
        Printer.print(ctx(), addr, b, ps.value.bool(K.BATCH_PRINT))
    }

    suspend fun printTest() {
        val sh = shop.value
        printBitmap(Printer.renderReceipt(sh?.storeName ?: "المحل", "طباعة تجريبية", listOf(ReceiptLine("الحالة", "الطابعة تعمل ✓")), "", widthPx(), ps.value.bool(K.FIX_ORIENTATION), logo = thermalLogo()))
    }

    /** وصل حركة زبون */
    suspend fun printCustomerTx(tx: TxE, balanceAfter: Double, customer: String) {
        val sh = shop.value
        val cur = txCur(tx.currency, sh?.currency ?: "")
        val lines = listOf(
            ReceiptLine("الزبون", customer, true),
            ReceiptLine("النوع", if (tx.type == "DEBT") "دين" else "تسديد"),
            ReceiptLine("المبلغ", "${fmtMoney(tx.amount)} $cur", true),
            ReceiptLine("الرصيد بعد الحركة", "${fmtMoney(balanceAfter)} $cur", true),
            ReceiptLine("التاريخ", fmtDateTime(tx.occurredAt)),
        ) + (if (tx.notes.isNotBlank()) listOf(ReceiptLine("ملاحظة", tx.notes)) else emptyList())
        val phone = ps.value.str(K.INVOICE_PHONE).ifBlank { sh?.phone ?: "" }
        printBitmap(Printer.renderReceipt(sh?.storeName ?: "", if (phone.isNotBlank()) "هاتف: $phone" else "", lines, "شكراً لكم", widthPx(), ps.value.bool(K.FIX_ORIENTATION), logo = thermalLogo()))
    }

    /** وصل فاتورة بيع */
    suspend fun printSale(lines: List<CartLine>, discount: Double, total: Double, customer: String) {
        val sh = shop.value
        val cur = currencyLabel(sh?.currency ?: "")
        val rows = ArrayList<ReceiptLine>()
        if (customer.isNotBlank()) rows += ReceiptLine("الزبون", customer, true)
        lines.forEach { rows += ReceiptLine("${it.name} × ${fmtQty(it.qty)}", fmtMoney(it.price * it.qty)) }
        if (discount > 0) rows += ReceiptLine("الخصم", "-${fmtMoney(discount)} $cur")
        rows += ReceiptLine("الإجمالي", "${fmtMoney(total)} $cur", true)
        rows += ReceiptLine("التاريخ", fmtDateTime(nowIso()))
        val phone = ps.value.str(K.INVOICE_PHONE).ifBlank { sh?.phone ?: "" }
        printBitmap(Printer.renderReceipt(sh?.storeName ?: "", if (phone.isNotBlank()) "هاتف: $phone" else "", rows, "شكراً لكم", widthPx(), ps.value.bool(K.FIX_ORIENTATION), logo = thermalLogo()))
    }

    /** كشف حساب زبون */
    suspend fun printStatement(d: DebtorE, txs: List<TxE>, balance: Double) {
        val sh = shop.value
        val cur = currencyLabel(sh?.currency ?: "")
        val lines = ArrayList<ReceiptLine>()
        lines += ReceiptLine("الزبون", d.name, true)
        lines += ReceiptLine("الرصيد المستحق", "${fmtMoney(balance)} $cur", true)
        debtorCur.value.filter { it.ownerKey == d.id }.forEach { lines += ReceiptLine("الرصيد (${it.currency})", "${fmtMoney(it.balance)} ${it.currency}", true) }
        txs.take(25).forEach { lines += ReceiptLine(fmtDate(it.occurredAt) + (if (it.type == "DEBT") " دين" else " تسديد"), fmtMoney(it.amount) + (if (it.currency.isNotBlank()) " " + it.currency else "")) }
        val phone = ps.value.str(K.INVOICE_PHONE).ifBlank { sh?.phone ?: "" }
        printBitmap(Printer.renderReceipt(sh?.storeName ?: "", if (phone.isNotBlank()) "هاتف: $phone" else "", lines, "", widthPx(), ps.value.bool(K.FIX_ORIENTATION), logo = thermalLogo()))
    }

    /** يسجّل حركة للزبون ثم يرسل الرسالة حسب الإعدادات */
    suspend fun addDebtorTxWithMessage(debtorId: String, type: String, amount: Double, method: String, desc: String, notes: String, currency: String = "") {
        val row = debtors.value.firstOrNull { it.id == debtorId }
        val before = if (currency.isBlank()) (row?.balance ?: 0.0) else (debtorCur.value.firstOrNull { it.ownerKey == debtorId && it.currency == currency }?.balance ?: 0.0)
        repo.addTx(debtorId, type, amount, method, desc, notes, currency)
        val d = dao.debtor(debtorId) ?: return
        val sh = shop.value
        val p = ps.value
        val after = if (type == "DEBT") before + amount else before - amount
        val tpl = p.str(if (type == "DEBT") K.MSG_DEBT else K.MSG_PAY).ifBlank { if (type == "DEBT") DEF_MSG_DEBT else DEF_MSG_PAY }
        val text = fillTemplate(tpl, d.name, sh?.storeName ?: "", amount, txCur(currency, sh?.currency ?: ""), after, before, p.bool(K.SHOW_PREV_DEBT, true))
        pendingMessage.tryEmit(Triple(d.phone, text, d.id))
        if (p.bool(K.PRINT_AFTER_ADD) && p.str(K.PRINTER_ADDR).isNotEmpty()) {
            val t = dao.txOfDebtorOnce(debtorId).firstOrNull()
            if (t != null) try { printCustomerTx(t, after, d.name) } catch (e: Exception) { say("تعذرت الطباعة: " + friendlyError(e)) }
        }
    }
    val pendingMessage = MutableSharedFlow<Triple<String, String, String>>(extraBufferCapacity = 4)

    suspend fun login(id: String, pw: String) {
        api.signIn(authEmail(id), pw)
        val admin = try { api.isAdmin() } catch (e: Exception) { false }
        if (admin) { api.signOut(); throw AuthException("الحساب أو كلمة المرور غير صحيحة") }
        afterAuth()
        api.userId?.let { SavedAccounts.rememberOwner(a, it, id.trim(), false) }
    }

    suspend fun loginGoogle(idToken: String, nonce: String) {
        api.signInWithGoogle(idToken, nonce)
        val admin = try { api.isAdmin() } catch (e: Exception) { false }
        if (admin) { api.signOut(); throw AuthException("الحساب أو كلمة المرور غير صحيحة") }
        afterAuth()
        api.userId?.let { SavedAccounts.rememberOwner(a, it, "", true) }
    }

    /** أسماء من سجّلوا الحركات (للعرض بجانب كل حركة) */
    val staff = MutableStateFlow<Map<String, String>>(emptyMap())
    fun loadStaff() { viewModelScope.launch(Dispatchers.IO) { try { staff.value = api.staffNames() } catch (_: Exception) { } } }
    fun whoDid(createdBy: String): String? = when {
        createdBy.isBlank() -> null
        createdBy == api.ownerId -> "المدير"
        else -> staff.value[createdBy] ?: "موظف"
    }

    /** دخول موظف: بالرمز الدائم، أو برقم الهاتف وكلمة السر */
    suspend fun loginEmployee(code: String?, phone: String?, pw: String?) {
        api.employeeLogin(code, phone, pw)
        afterAuth()
        val o = api.ownerId; val u = api.userId
        if (o != null && u != null) SavedAccounts.rememberEmployee(a, o, u, api.empName, if (code.isNullOrBlank()) (phone ?: "").trim() else "")
    }

    suspend fun register(id: String, pw: String, store: String, owner: String) {
        api.signUp(authEmail(id), pw, store, owner)
        afterAuth()
        api.userId?.let { SavedAccounts.rememberOwner(a, it, id.trim(), false); SavedAccounts.setStore(a, it, store) }
    }

    private suspend fun afterAuth() {
        val prev = ui.getString("dbOwner", null)
        val now = api.userId
        if (prev != now) {
            withContext(Dispatchers.IO) { a.db.clearAllTables() }
            engine.resetForNewAccount()
            ui.edit().putString("dbOwner", now).apply()
        }
        a.realtime.start()
        engine.kick(true)
        deviceHeartbeat(fresh = true)
        registerPush(); loadNotes()
    }

    fun logout() {
        viewModelScope.launch {
            a.realtime.stop()
            try { api.unregisterPushToken(deviceId()) } catch (_: Exception) { }
            notes.value = emptyList()
            api.signOut()
            withContext(Dispatchers.IO) { a.db.clearAllTables() }
            engine.resetForNewAccount()
            ui.edit().remove("dbOwner").apply()
        }
    }
}
