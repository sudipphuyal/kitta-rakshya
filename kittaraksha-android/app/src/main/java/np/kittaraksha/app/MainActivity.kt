package np.kittaraksha.app

import android.Manifest
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private var unlocked by mutableStateOf(false)
    private var leftAt = 0L
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == RESULT_OK) unlocked = true }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private fun locked() = App.of(this).db.kv("lock") == "1"
    fun requestUnlock() { val i = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("KittaRaksha", "Unlock to see your portfolio"); if (i != null) unlock.launch(i) else unlocked = true }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s); enableEdgeToEdge(); val app = App.of(this); unlocked = !locked()
        if (locked()) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33 && s == null) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { var theme by remember { mutableStateOf(app.db.kv("theme") ?: "Dark") }
            val dark = when (theme) { "Light" -> false; "System" -> isSystemInDarkTheme(); else -> true }
            LaunchedEffect(dark) { val clear = android.graphics.Color.TRANSPARENT; val st = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear); enableEdgeToEdge(st, st); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false }
            KittaTheme(dark) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (unlocked) Root(app, theme) { theme = it; app.db.kv("theme", it) } else Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) { Text("KittaRaksha is locked", style = MaterialTheme.typography.titleLarge); Spacer(Modifier.height(16.dp)); Button({ requestUnlock() }) { Text("Unlock") } } } } }
        if (!unlocked) requestUnlock()
    }
    override fun onStop() { super.onStop(); leftAt = SystemClock.elapsedRealtime() }
    override fun onStart() { super.onStart(); if (leftAt > 0 && locked() && SystemClock.elapsedRealtime() - leftAt > 60_000) unlocked = false; val app = App.of(this); if (leftAt > 0) app.edit {} }
}

enum class Tab(val label: String) { HOME("Home"), SCANNER("Scanner"), PORTFOLIO("Portfolio"), MARKET("Market"), MORE("More") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Root(app: App, theme: String, setTheme: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }; var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    val s by app.state.collectAsState(); val prog by app.progress.collectAsState(); val msg by app.message.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current; val snack = remember { SnackbarHostState() }; var lastBack by remember { mutableLongStateOf(0L) }
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it, withDismissAction = true); app.message.value = null } }
    val open: (String) -> Unit = { stack = stack + it }
    fun back() { if (stack.isNotEmpty()) stack = stack.dropLast(1) else if (tab != Tab.HOME) tab = Tab.HOME else { val t = SystemClock.elapsedRealtime(); if (t - lastBack < 2000) (ctx as? ComponentActivity)?.finish() else { lastBack = t; Toast.makeText(ctx, "Press back again to exit", Toast.LENGTH_SHORT).show() } } }
    BackHandler { back() }
    val route = stack.lastOrNull()
    BoxWithConstraints { val wide = maxWidth >= 700.dp
        val icons = mapOf(Tab.HOME to Icons.Default.Home, Tab.SCANNER to Icons.Default.Search, Tab.PORTFOLIO to Icons.Default.AccountBox, Tab.MARKET to Icons.AutoMirrored.Filled.List, Tab.MORE to Icons.Default.Menu)
        fun go(t: Tab) { tab = t; stack = emptyList() }
        Row { if (wide) NavigationRail(Modifier.fillMaxHeight()) { Tab.entries.forEach { t -> NavigationRailItem(tab == t, { go(t) }, { Icon(icons.getValue(t), null) }, label = { Text(t.label) }) } }
            Scaffold(Modifier.weight(1f), topBar = { Column { TopAppBar({ Text(route?.substringAfter(':') ?: if (tab == Tab.HOME) "KittaRaksha" else tab.label) }, navigationIcon = { if (route != null) IconButton({ back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = { IconButton({ app.syncNow() }, enabled = prog == null) { Icon(Icons.Default.Refresh, "Update prices") } }); prog?.let { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = dim, style = MaterialTheme.typography.bodySmall) } } },
                bottomBar = { if (!wide) NavigationBar { Tab.entries.forEach { t -> NavigationBarItem(tab == t, { go(t) }, { Icon(icons.getValue(t), null) }, label = { Text(t.label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }) } } }, snackbarHost = { SnackbarHost(snack) }) { p ->
                Box(Modifier.padding(p).consumeWindowInsets(p).fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) { key(tab, route) {
                    if (s.loading) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    else if (route != null) Detail(app, s, route, open, theme, setTheme) else when (tab) { Tab.HOME -> HomeScreen(app, s, open) { go(it) }; Tab.SCANNER -> ScannerScreen(s, open); Tab.PORTFOLIO -> PortfolioScreen(app, s, open); Tab.MARKET -> MarketScreen(app, s, open); Tab.MORE -> MoreScreen(open) } } } } } } }
}
@Composable fun Page(content: LazyListScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
