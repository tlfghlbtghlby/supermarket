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
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.material3.Icon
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
import kotlinx.serialization.json.jsonObject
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
    private var stoppedAt = 0L
    private var lockVm: AppVm? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: AppVm = viewModel()
            lockVm = vm
            val ps by vm.ps.collectAsStateWithLifecycle()
            AppTheme(ps.bool(K.DARK, true), ps.str(K.FONT, "tajawal")) {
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
        if (stoppedAt != 0L && System.currentTimeMillis() - stoppedAt > 15_000) lockVm?.unlocked?.value = false
        if (app.api.userId != null) {
            app.realtime.start()
            app.engine.kick()
            lockVm?.deviceHeartbeat()
            lifecycleScope.launch { try { WaManager.init(app); if (WaManager.linked.value) WaManager.start(app) } catch (_: Throwable) { } }
        }
        ticker = lifecycleScope.launch {
            while (true) {
                delay(90_000)
                if (app.api.userId != null) app.engine.kick()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
        ticker?.cancel()
        (application as App).realtime.stop()
    }
}

@Composable
fun AppTheme(dark: Boolean, font: String, content: @Composable () -> Unit) {
    val scheme = if (dark) {
        darkColorScheme(
            primary = Color(0xFF3B82F6), onPrimary = Color.White,
            primaryContainer = Color(0xFF1E3A8A), onPrimaryContainer = Color(0xFFDBEAFE),
            background = Color(0xFF0B0D14), onBackground = Color(0xFFE6E9F2),
            surface = Color(0xFF111522), onSurface = Color(0xFFE6E9F2),
            surfaceVariant = Color(0xFF181D2B), onSurfaceVariant = Color(0xFF9AA4B8),
            outline = Color(0xFF2A3350), error = Color(0xFFEF4444),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF2563EB), onPrimary = Color.White,
            primaryContainer = Color(0xFFDBEAFE), onPrimaryContainer = Color(0xFF1E3A8A),
            background = Color(0xFFF4F6FB), surface = Color.White,
            surfaceVariant = Color(0xFFE9EDF7), onSurfaceVariant = Color(0xFF4A5468),
            outline = Color(0xFFC5CCDD),
        )
    }
    MaterialTheme(colorScheme = scheme, typography = typographyFor(font), content = content)
}


@Composable
fun Root(vm: AppVm) {
    val uid by vm.uid.collectAsStateWithLifecycle()
    val ps by vm.ps.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.pendingMessage.collect { (phone, text, _) ->
            val p = vm.ps.value
            if (phone.isNotBlank()) {
                if (p.bool(K.WA_ENABLED, true) || p.bool(K.SMS_ENABLED)) dispatchMessage(ctx, p, phone, text)
            }
        }
    }
    val locked = uid != null && ps.bool(K.APP_LOCK) && !unlocked
    val shop by vm.shop.collectAsStateWithLifecycle()
    // نحفظ اسم المحل وأسماء الموظفين على الهاتف لتظهر في شاشة الحسابات بعد تسجيل الخروج (بلا كلمات سر)
    LaunchedEffect(uid, shop?.storeName) {
        val o = vm.api.ownerId
        if (uid != null && o != null) shop?.storeName?.let { SavedAccounts.setStore(ctx, o, it) }
    }
    LaunchedEffect(uid) {
        val o = vm.api.ownerId
        if (uid != null && o != null && vm.api.isManager) try {
            val l = vm.api.listEmployees().map { it.jsonObject }.filter { it.b("active") }
                .map { SavedEmp(it.s("employee_id"), it.s("name"), it.s("phone")) }
            SavedAccounts.setEmployees(ctx, o, l)
        } catch (_: Exception) { }
    }
    var other by remember(uid) { mutableStateOf(false) }
    val hasSaved = uid == null && SavedAccounts.all(ctx).isNotEmpty()
    BackHandler(enabled = hasSaved && other) { other = false }
    Box(Modifier.fillMaxSize()) {
        if (uid == null) { if (hasSaved && !other) SavedAccountsScreen(vm) { other = true } else AuthScreen(vm) } else if (locked) LockScreen(vm) else MainShell(vm)
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
    }
}

@Composable
fun LockScreen(vm: AppVm) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) vm.unlocked.value = true
    }
    fun ask() {
        val km = ctx.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (!km.isDeviceSecure) { vm.unlocked.value = true; return }
        @Suppress("DEPRECATION")
        val i = km.createConfirmDeviceCredentialIntent("فتح التطبيق", "أدخل رقم القفل أو البصمة")
        if (i != null) launcher.launch(i) else vm.unlocked.value = true
    }
    LaunchedEffect(Unit) { ask() }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Default.Lock, null, tint = Blue, modifier = Modifier.size(72.dp))
        Text("التطبيق مقفل", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(16.dp))
        Button(onClick = { ask() }) { Text("فتح القفل") }
    }
}

@Composable
fun MainShell(vm: AppVm) {
    var stack by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = routeStackSaver) { mutableStateOf<List<Route>>(listOf(Route.Main(0))) }
    val pop = { stack = stack.dropLast(1) }
    val push = { r: Route -> stack = stack + r }
    val askNotif = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        vm.registerPush(); vm.loadNotes()
        if (android.os.Build.VERSION.SDK_INT >= 33 && Push.available(vm.getApplication<android.app.Application>())) askNotif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    BackHandler(enabled = stack.size > 1) { pop() }
    when (val r = stack.last()) {
        is Route.Main -> MainScreen(vm, r.tab, push)
        is Route.Debtor -> DebtorScreen(vm, r.id, pop)
        is Route.Supplier -> SupplierScreen(vm, r.id, pop)
        is Route.AllTx -> TxListScreen(vm, r.suppliers, pop, push)
        Route.Settings -> SettingsScreen(vm, pop, push)
        is Route.Trash -> TrashScreen(vm, r.kind, pop)
        is Route.Page -> SettingsPage(vm, r.key, pop)
        is Route.Pos -> PosHost(vm, r.key, pop, push)
        Route.Inbox -> InboxScreen(vm, pop)
    }
}

@Composable
fun AuthScreen(vm: AppVm) {
    var register by remember { mutableStateOf(false) }
    var emp by remember { mutableStateOf(false) }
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
            painterResource(R.drawable.app_logo), null,
            Modifier.size(104.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f)).padding(4.dp),
        )
        Text("VIP Market", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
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
              if (emp) EmployeeLogin(vm) { emp = false } else {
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
                if (GoogleAuth.enabled) {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            err = null; busy = true
                            scope.launch {
                                try {
                                    GoogleAuth.pick(ctx)?.let { vm.loginGoogle(it.idToken, it.rawNonce) }
                                } catch (e: Exception) {
                                    err = friendlyError(e)
                                } finally { busy = false }
                            }
                        },
                        enabled = !busy, shape = shape, modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) { Text("المتابعة بحساب Google") }
                }
                if (register) {
                    Text(
                        "تجربة مجانية 10 أيام بعد إنشاء الحساب",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(onClick = { emp = true; err = null }, modifier = Modifier.fillMaxWidth()) { Text("أنا موظف") }
              }
            }
        }
    }
}

/** شاشة دخول الموظف: بالرمز الدائم، أو برقم الهاتف وكلمة السر */
@Composable
fun EmployeeLogin(vm: AppVm, onBack: () -> Unit) {
    var byCode by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(16.dp)
    Text("دخول الموظف", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(true to "بالرمز", false to "بالهاتف وكلمة المرور").forEach { (isCode, label) ->
            val sel = byCode == isCode
            Surface(
                onClick = { byCode = isCode; err = null }, shape = RoundedCornerShape(11.dp),
                color = if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, modifier = Modifier.weight(1f),
            ) {
                Text(
                    label, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium,
                    color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            }
        }
    }
    if (byCode) {
        OutlinedTextField(
            code, { code = it.uppercase() }, label = { Text("رمز الموظف") }, singleLine = true, shape = shape,
            leadingIcon = { Icon(Icons.Default.Lock, null) }, modifier = Modifier.fillMaxWidth(),
        )
    } else {
        OutlinedTextField(
            phone, { phone = normalizeDigits(it) }, label = { Text("رقم الهاتف") }, singleLine = true, shape = shape,
            leadingIcon = { Icon(Icons.Default.Person, null) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            pw, { pw = it }, label = { Text("كلمة المرور") }, singleLine = true, shape = shape,
            leadingIcon = { Icon(Icons.Default.Lock, null) },
            trailingIcon = { TextButton(onClick = { showPw = !showPw }) { Text(if (showPw) "إخفاء" else "إظهار", style = MaterialTheme.typography.labelSmall) } },
            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
        )
    }
    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    Button(
        onClick = {
            err = null
            if (byCode && code.isBlank()) { err = "أدخل رمز الموظف"; return@Button }
            if (!byCode && (phone.isBlank() || pw.isBlank())) { err = "أدخل رقم الهاتف وكلمة المرور"; return@Button }
            busy = true
            scope.launch {
                try { if (byCode) vm.loginEmployee(code, null, null) else vm.loginEmployee(null, phone, pw) }
                catch (e: Exception) { err = friendlyError(e) } finally { busy = false }
            }
        },
        enabled = !busy, shape = shape, modifier = Modifier.fillMaxWidth().height(54.dp).padding(top = 4.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        else Text("دخول", style = MaterialTheme.typography.titleMedium)
    }
    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("رجوع لتسجيل دخول صاحب المحل") }
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun familyFor(font: String): FontFamily = when (font) {
    "rubik" -> FontFamily(
        Font(R.font.rubik, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.rubik, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.rubik, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )
    "notokufi" -> FontFamily(
        Font(R.font.notokufi, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.notokufi, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.notokufi, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )
    else -> FontFamily(
        Font(R.font.tajawal_regular, FontWeight.Normal),
        Font(R.font.tajawal_medium, FontWeight.Medium),
        Font(R.font.tajawal_bold, FontWeight.Bold),
    )
}

private fun typographyFor(font: String): Typography {
    val f = familyFor(font)
    val t = Typography()
    return Typography(
        displayLarge = t.displayLarge.copy(fontFamily = f), displayMedium = t.displayMedium.copy(fontFamily = f),
        displaySmall = t.displaySmall.copy(fontFamily = f), headlineLarge = t.headlineLarge.copy(fontFamily = f),
        headlineMedium = t.headlineMedium.copy(fontFamily = f), headlineSmall = t.headlineSmall.copy(fontFamily = f),
        titleLarge = t.titleLarge.copy(fontFamily = f), titleMedium = t.titleMedium.copy(fontFamily = f),
        titleSmall = t.titleSmall.copy(fontFamily = f), bodyLarge = t.bodyLarge.copy(fontFamily = f),
        bodyMedium = t.bodyMedium.copy(fontFamily = f), bodySmall = t.bodySmall.copy(fontFamily = f),
        labelLarge = t.labelLarge.copy(fontFamily = f), labelMedium = t.labelMedium.copy(fontFamily = f),
        labelSmall = t.labelSmall.copy(fontFamily = f),
    )
}

private fun Route.enc(): String = when (this) {
    is Route.Main -> "m:$tab"
    is Route.Debtor -> "d:$id"
    is Route.Supplier -> "s:$id"
    is Route.AllTx -> "a:$suppliers"
    Route.Settings -> "set:"
    is Route.Trash -> "t:$kind"
    is Route.Page -> "p:$key"
    is Route.Pos -> "x:$key"
    Route.Inbox -> "i:"
}

private fun decRoute(s: String): Route {
    val v = s.substringAfter(":")
    return when (s.substringBefore(":")) {
        "m" -> Route.Main(v.toIntOrNull() ?: 0)
        "d" -> Route.Debtor(v)
        "s" -> Route.Supplier(v)
        "a" -> Route.AllTx(v == "true")
        "t" -> Route.Trash(v.toIntOrNull() ?: 0)
        "p" -> Route.Page(v)
        "x" -> Route.Pos(v)
        "i" -> Route.Inbox
        else -> Route.Settings
    }
}

/** يحفظ مسار الشاشات حتى لا يعود التطبيق للرئيسية إذا أُعيد إنشاء النافذة (مثلاً بعد الكاميرا) */
val routeStackSaver = androidx.compose.runtime.saveable.Saver<List<Route>, ArrayList<String>>(
    save = { st -> ArrayList(st.map { it.enc() }) },
    restore = { l -> l.map { decRoute(it) }.ifEmpty { listOf(Route.Main(0)) } },
)
