package dev.skiff.ssh

import android.Manifest
import android.graphics.Color as AColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialkolor.rememberDynamicColorScheme

sealed interface Screen {
    data class Detail(val id: String) : Screen
    /** The draft lives as long as the page is on the stack, so visiting the key list doesn't lose input. */
    data class Edit(val id: String?) : Screen {
        val draft = mutableStateOf<Server?>(null)
        val port = mutableStateOf("")
        val byKey = mutableStateOf(false)
    }
    data class Docker(val id: String) : Screen
    data class Logs(val id: String, val container: String, val name: String) : Screen
    data class Tool(val key: String) : Screen
    data object TunnelList : Screen
    data object KeyList : Screen
}

object Nav {
    var tab by mutableIntStateOf(0)
    val stack = mutableStateListOf<Screen>()
    fun push(s: Screen) { stack += s }
    fun pop() { stack.removeLastOrNull2() }
    private fun <T> MutableList<T>.removeLastOrNull2() { if (isNotEmpty()) removeAt(size - 1) }
}

val SEEDS = listOf("FF0B6E8F", "FF3F6837", "FF8C4F12", "FF7B4397", "FFB3315F", "FF3F51B5")

@Composable
fun isDark(s: Settings) = when (s.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }

@Composable
fun SkiffTheme(s: Settings, content: @Composable () -> Unit) {
    val dark = isDark(s)
    val ctx = LocalContext.current
    val wantDynamic = s.palette == "dynamic"
    val seed = Color((s.palette.takeUnless { wantDynamic } ?: SEEDS[0]).toLong(16))
    val generated = rememberDynamicColorScheme(seed, dark, false)
    var scheme = when {
        wantDynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        else -> generated
    }
    if (dark && s.amoled) scheme = scheme.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
    MaterialTheme(colorScheme = scheme, content = content)
}

class MainActivity : ComponentActivity() {
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun requestNotifications() { if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.applyLang()
        enableEdgeToEdge()
        setContent {
            val data by Store.data.collectAsStateWithLifecycle()
            val dark = isDark(data.settings)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT) else SystemBarStyle.light(AColor.TRANSPARENT, AColor.argb(90, 0, 0, 0))
                enableEdgeToEdge(style, style)
            }
            LaunchedEffect(data.settings.privacy) {
                if (data.settings.privacy) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            SkiffTheme(data.settings) { Surface(Modifier.fillMaxSize()) { Root(data) } }
        }
    }
}

private data class Route(val screen: Screen?, val depth: Int)

@Composable
private fun Root(data: AppData) {
    BackHandler(Nav.stack.isNotEmpty() || Nav.tab != 0) { if (Nav.stack.isNotEmpty()) Nav.pop() else Nav.tab = 0 }
    // keeps scroll positions while another page covers this one
    val holder = rememberSaveableStateHolder()
    Box {
        AnimatedContent(Route(Nav.stack.lastOrNull(), Nav.stack.size), transitionSpec = { slideBy(targetState.depth >= initialState.depth) }, contentKey = { it.screen }, label = "page") { (s, _) ->
            Surface(Modifier.fillMaxSize()) {
                holder.SaveableStateProvider(s?.toString() ?: "tabs") {
                    when (s) {
                        null -> Tabs(data)
                        is Screen.Detail -> DetailScreen(data, s.id)
                        is Screen.Edit -> EditScreen(data, s)
                        is Screen.Docker -> DockerScreen(data, s.id)
                        is Screen.Logs -> LogsScreen(s)
                        is Screen.Tool -> ToolScreen(s.key)
                        Screen.TunnelList -> TunnelScreen(data)
                        Screen.KeyList -> KeysScreen(data)
                    }
                }
            }
        }
        AskDialog()
        BurstHost()
    }
}

@Composable
private fun Tabs(data: AppData) {
    val tabs = listOf(
        tr("仪表盘", "Dashboard") to Icons.Default.Dashboard,
        tr("终端", "Terminal") to Icons.Default.Terminal,
        tr("工具", "Tools") to Icons.Default.Handyman,
        tr("设置", "Settings") to Icons.Default.Settings,
    )
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    // the bar would eat half of the space left above the keyboard
    val typing = Nav.tab == 1 && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val holder = rememberSaveableStateHolder()
    Row {
        if (wide) PillRail(tabs, Nav.tab) { Nav.tab = it }
        Scaffold(
            contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).let { if (wide) it.only(WindowInsetsSides.Vertical + WindowInsetsSides.End) else it },
            bottomBar = { if (!wide && !typing) PillBar(tabs, Nav.tab) { Nav.tab = it } }
        ) { p ->
            AnimatedContent(Nav.tab, Modifier.padding(p).consumeWindowInsets(p).fillMaxSize(), transitionSpec = { slideBy(targetState > initialState) }, label = "tab") { tab ->
                holder.SaveableStateProvider(tab) {
                    when (tab) {
                        0 -> DashboardScreen(data)
                        1 -> TerminalScreen(data)
                        2 -> ToolsScreen()
                        else -> SettingsScreen(data)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(title: String, actions: @Composable RowScope.() -> Unit = {}, fab: @Composable () -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(title, maxLines = 1) },
                navigationIcon = { SpringIconButton({ Nav.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) } },
                actions = actions
            )
        },
        floatingActionButton = fab,
    ) { p -> Box(Modifier.padding(p).consumeWindowInsets(p).imePadding().fillMaxSize(), content = content) }
}
