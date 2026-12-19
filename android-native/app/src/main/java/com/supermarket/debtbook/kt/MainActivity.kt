package com.supermarket.debtbook.kt

import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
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
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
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
    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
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
    var showPw by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        err = null
        if (id.isBlank() || pw.isBlank()) { err = "أدخل رقم الهاتف أو البريد وكلمة المرور"; return }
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

    val brush = Brush.verticalGradient(listOf(Color(0xFF0B3B36), Color(0xFF0F766E), Color(0xFF14B8A6)))
    Column(
        Modifier.fillMaxSize().background(brush).verticalScroll(rememberScrollState()).statusBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Image(
            painterResource(R.drawable.ic_launcher), null,
            Modifier.size(104.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).padding(4.dp),
        )
        Text("دفتر ديون السوبرماركت", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Text(
            "سجّل ديون زبائنك بسهولة، وبياناتك محفوظة وآمنة",
            color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(24.dp))
        Surface(
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().weight(1f, fill = true),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(false to "تسجيل الدخول", true to "حساب جديد").forEach { (isReg, label) ->
                        val sel = register == isReg
                        Surface(
                            onClick = { register = isReg; err = null },
                            shape = RoundedCornerShape(11.dp),
                            color = if (sel) MaterialTheme.colorScheme.primary else Color.Transparent,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                label, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium,
                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }
                val shape = RoundedCornerShape(16.dp)
                if (register) {
                    OutlinedTextField(store, { store = it }, label = { Text("اسم المحل") }, leadingIcon = { Icon(Icons.Default.Home, null) }, singleLine = true, shape = shape, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(owner, { owner = it }, label = { Text("اسم صاحب المحل") }, leadingIcon = { Icon(Icons.Default.Person, null) }, singleLine = true, shape = shape, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(
                    id, { id = it }, label = { Text("رقم الهاتف أو البريد الإلكتروني") }, singleLine = true, shape = shape,
                    leadingIcon = { Icon(Icons.Default.Email, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true, shape = shape,
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    trailingIcon = { TextButton(onClick = { showPw = !showPw }) { Text(if (showPw) "إخفاء" else "إظهار", style = MaterialTheme.typography.labelSmall) } },
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (register) {
                    OutlinedTextField(
                        pw2, { pw2 = it }, label = { Text("تأكيد كلمة المرور") }, singleLine = true, shape = shape,
                        leadingIcon = { Icon(Icons.Default.Lock, null) },
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Button(
                    onClick = { submit() }, enabled = !busy, shape = shape,
                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 4.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Text(if (register) "إنشاء الحساب" else "دخول", style = MaterialTheme.typography.titleMedium)
                }
                if (register) {
                    Text(
                        "تجربة مجانية 10 أيام بعد إنشاء الحساب",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private val AppFont = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal),
    Font(R.font.plex_medium, FontWeight.Medium),
    Font(R.font.plex_bold, FontWeight.Bold),
)

private val AppTypography: Typography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = AppFont), displayMedium = t.displayMedium.copy(fontFamily = AppFont),
        displaySmall = t.displaySmall.copy(fontFamily = AppFont), headlineLarge = t.headlineLarge.copy(fontFamily = AppFont),
        headlineMedium = t.headlineMedium.copy(fontFamily = AppFont), headlineSmall = t.headlineSmall.copy(fontFamily = AppFont),
        titleLarge = t.titleLarge.copy(fontFamily = AppFont), titleMedium = t.titleMedium.copy(fontFamily = AppFont),
        titleSmall = t.titleSmall.copy(fontFamily = AppFont), bodyLarge = t.bodyLarge.copy(fontFamily = AppFont),
        bodyMedium = t.bodyMedium.copy(fontFamily = AppFont), bodySmall = t.bodySmall.copy(fontFamily = AppFont),
        labelLarge = t.labelLarge.copy(fontFamily = AppFont), labelMedium = t.labelMedium.copy(fontFamily = AppFont),
        labelSmall = t.labelSmall.copy(fontFamily = AppFont),
    )
}
