package com.supermarket.debtbook.kt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var ticker: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AppVm = viewModel()
            val theme by vm.theme.collectAsStateWithLifecycle()
            AppTheme(theme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Root(vm)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as App
        if (app.api.userId != null) {
            app.realtime.start()
            app.engine.kick()
        }
        ticker = lifecycleScope.launch {
            while (true) {
                delay(30_000)
                if (app.api.userId != null) app.engine.kick()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        ticker?.cancel()
        (application as App).realtime.stop()
    }
}

@Composable
fun AppTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dark) {
        darkColorScheme(
            primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF00201C),
            primaryContainer = Color(0xFF134E4A), onPrimaryContainer = Color(0xFFCCFBF1),
            background = Color(0xFF0B1211), surface = Color(0xFF0B1211),
            surfaceVariant = Color(0xFF1B2927), onSurfaceVariant = Color(0xFFB8C7C4),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF0F766E), onPrimary = Color.White,
            primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF042F2E),
            background = Color(0xFFF6FAF9), surface = Color(0xFFF6FAF9),
            surfaceVariant = Color(0xFFE3EEEC), onSurfaceVariant = Color(0xFF3F4F4C),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

sealed interface Route {
    data object Tabs : Route
    data class Debtor(val id: String) : Route
    data object Trash : Route
}

@Composable
fun Root(vm: AppVm) {
    val uid by vm.uid.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    Box(Modifier.fillMaxSize()) {
        if (uid == null) AuthScreen(vm) else MainShell(vm)
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
    }
}

@Composable
fun MainShell(vm: AppVm) {
    var stack by remember { mutableStateOf<List<Route>>(listOf(Route.Tabs)) }
    BackHandler(enabled = stack.size > 1) { stack = stack.dropLast(1) }
    when (val r = stack.last()) {
        Route.Tabs -> TabsScreen(vm, onOpen = { stack = stack + Route.Debtor(it) }, onTrash = { stack = stack + Route.Trash })
        is Route.Debtor -> DebtorScreen(vm, r.id) { stack = stack.dropLast(1) }
        Route.Trash -> TrashScreen(vm) { stack = stack.dropLast(1) }
    }
}

@Composable
fun AuthScreen(vm: AppVm) {
    var register by remember { mutableStateOf(false) }
    var id by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var store by remember { mutableStateOf("") }
    var owner by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        err = null
        if (id.isBlank() || pw.isBlank()) { err = "أدخل رقم الهاتف وكلمة المرور"; return }
        if (register) {
            if (store.isBlank()) { err = "أدخل اسم المحل"; return }
            if (pw.length < 6) { err = "كلمة المرور قصيرة، استخدم 6 أحرف على الأقل"; return }
            if (pw != pw2) { err = "كلمتا المرور غير متطابقتين"; return }
        }
        busy = true
        scope.launch {
            try {
                if (register) vm.register(id, pw, store.trim(), owner.trim()) else vm.login(id, pw)
            } catch (e: Exception) {
                err = friendlyError(e)
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("دفتر ديون السوبرماركت", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Text(
            if (register) "إنشاء حساب جديد" else "تسجيل الدخول",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), textAlign = TextAlign.Center,
        )
        if (register) {
            OutlinedTextField(store, { store = it }, label = { Text("اسم المحل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(owner, { owner = it }, label = { Text("اسم صاحب المحل") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        OutlinedTextField(
            id, { id = it }, label = { Text("رقم الهاتف") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        OutlinedTextField(
            pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        if (register) {
            OutlinedTextField(
                pw2, { pw2 = it }, label = { Text("تأكيد كلمة المرور") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        Button(onClick = { submit() }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
            if (busy) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text(if (register) "إنشاء الحساب" else "دخول")
        }
        TextButton(onClick = { register = !register; err = null }, modifier = Modifier.fillMaxWidth()) {
            Text(if (register) "لدي حساب، تسجيل الدخول" else "ليس لدي حساب، إنشاء حساب جديد")
        }
    }
}
