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

    val debtors = dao.debtorRows().hot(emptyList())
    val shop = dao.shopFlow().hot(null)
    val recent = dao.recentTx().hot(emptyList())
    val trashedDebtors = dao.trashedDebtors().hot(emptyList())
    val trashedTx = dao.trashedTx().hot(emptyList())
    val paidToday = dao.paidSince(
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toString()
    ).hot(0.0)
    val pending = dao.pendingCount().hot(0)
    val failed = dao.failedCount().hot(0)
    val sync = engine.state
    val license = engine.license

    val theme = MutableStateFlow(ui.getString("theme", "system") ?: "system")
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

    suspend fun login(id: String, pw: String) {
        api.signIn(authEmail(id), pw)
        afterAuth()
    }

    suspend fun register(id: String, pw: String, store: String, owner: String) {
        api.signUp(authEmail(id), pw, store, owner)
        afterAuth()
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
    }

    fun logout() {
        viewModelScope.launch {
            a.realtime.stop()
            api.signOut()
            withContext(Dispatchers.IO) { a.db.clearAllTables() }
            engine.resetForNewAccount()
            ui.edit().remove("dbOwner").apply()
        }
    }
}
