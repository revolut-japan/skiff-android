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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialkolor.rememberDynamicColorScheme

sealed interface Screen {
    /** [tab] is the reading that is open at first; it carries over when switching to another server. */
    data class Detail(val id: String, val tab: Int = 0) : Screen
    /** The draft lives as long as the page is on the stack, so visiting the key list doesn't lose input. */
    data class Edit(val id: String?) : Screen {
        val draft = mutableStateOf<Server?>(null)
        val port = mutableStateOf("")
        val byKey = mutableStateOf(false)
    }
    data class Docker(val id: String) : Screen
    data class Logs(val id: String, val container: String, val name: String) : Screen
    data class Tool(val key: String) : Screen
    data class Group(val name: String) : Screen
    data object TunnelList : Screen
    data object KeyList : Screen
}

object Nav {
    /** 0 home, 1 terminal, 2 tools, 3 settings */
    var tab by mutableIntStateOf(0)
    val stack = mutableStateListOf<Screen>()
    /** Server shown in the floating bar. */
    var focus by mutableStateOf<String?>(null)
    var alertFor by mutableStateOf<String?>(null)
    var deleting by mutableStateOf<String?>(null)

    fun push(s: Screen) {
        if (s is Screen.Detail) {
            focus = s.id
            (stack.lastOrNull() as? Screen.Detail)?.let { if (it.id == s.id) return; pop() }
        }
        stack += s
    }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) }
    fun terminal(s: Server) { focus = s.id; stack.clear(); Sessions.open(s); tab = 1 }
    fun resume(t: TermSession) { focus = t.server.id; stack.clear(); Sessions.current = t; tab = 1 }
    fun focused(data: AppData, states: Map<String, ServerState>): Server? =
        data.servers.find { it.id == focus } ?: data.servers.find { states[it.id]?.status == Status.ONLINE } ?: data.servers.firstOrNull()
}

@Composable
fun isDark(s: Settings) = when (s.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }

private val Rounded = FontFamily(Font(R.font.rounded_500, FontWeight.Medium), Font(R.font.rounded_700, FontWeight.Bold), Font(R.font.rounded_800, FontWeight.ExtraBold))

/** Heavy, rounded type throughout; characters outside Latin fall back to the system font at the same weight. */
private val Type = Typography().run {
    fun TextStyle.w(w: FontWeight) = copy(fontFamily = Rounded, fontWeight = w, letterSpacing = 0.sp)
    val x = FontWeight.ExtraBold; val b = FontWeight.Bold; val m = FontWeight.Medium
    copy(displayLarge.w(x), displayMedium.w(x), displaySmall.w(x), headlineLarge.w(x), headlineMedium.w(x), headlineSmall.w(x), titleLarge.w(x), titleMedium.w(b), titleSmall.w(b),
        bodyLarge.w(m), bodyMedium.w(m), bodySmall.w(m), labelLarge.w(b), labelMedium.w(b), labelSmall.w(b))
}

class Accents(val plum: Color, val teal: Color, val sky: Color)

/** Three contrasting accents at fixed hue distances from the theme colour. */
@Composable
fun accents(): Accents {
    val p = MaterialTheme.colorScheme.primary
    val dark = MaterialTheme.colorScheme.surface.luminance() < .3f
    return remember(p, dark) {
        val h = FloatArray(3)
        ColorUtils.colorToHSL(p.toArgb(), h)
        fun at(turn: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf((h[0] + turn + 360) % 360, s, l)))
        if (dark) Accents(at(-42f, .45f, .72f), at(184f, .45f, .42f), at(188f, .75f, .72f)) else Accents(at(-42f, .42f, .40f), at(184f, .85f, .24f), at(188f, .95f, .72f))
    }
}

/** For the few places whose height is set by the design: type follows the system size only up to [max]. */
@Composable
fun CapType(max: Float = 1.15f, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (d.fontScale > max) Density(d.density, max) else d, content = content)
}

@Composable
fun cardTint(): Color = MaterialTheme.colorScheme.let { lerp(it.surface, it.primaryContainer, if (it.surface.luminance() < .3f) .3f else .5f) }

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
    // text takes on the theme colour instead of neutral grey
    if (!dark) {
        val ink = lerp(scheme.primary, Color.Black, .55f)
        scheme = scheme.copy(onSurface = ink, onBackground = ink, onSurfaceVariant = lerp(scheme.primary, scheme.onSurfaceVariant, .55f), onPrimaryContainer = ink)
    }
    if (dark && s.amoled) scheme = scheme.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
    MaterialTheme(colorScheme = scheme, typography = Type, content = content)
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
    val states by Monitor.states.collectAsStateWithLifecycle()
    val page = Nav.stack.lastOrNull()
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    BackHandler(Nav.stack.isNotEmpty() || Nav.tab != 0) { if (Nav.stack.isNotEmpty()) Nav.pop() else Nav.tab = 0 }
    LaunchedEffect(page, Nav.tab, Sessions.current == null) { Chrome.visible = true }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val inShell = Nav.tab == 1 && Sessions.current != null
    val show = Chrome.visible && !typing && !inShell && (page == null || wide)
    val bar = animateFloatAsState(if (show) 1f else 0f, if (show) Motion.default() else Motion.effects(), label = "bar")
    CompositionLocalProvider(LocalBar provides bar, LocalWide provides wide) {
        Box(Modifier.fillMaxSize().backdrop().nestedScroll(Chrome.scroll)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(screenInsets.only(WindowInsetsSides.Horizontal))) {
                if (wide) Panes(page) { s -> if (s == null) Tabs(data, states) else PageOf(data, states, s) }
                else Pages(page, { s -> if (s == null) Tabs(data, states) else PageOf(data, states, s) })
                FloatingBar(data, states, bar, Modifier.align(Alignment.BottomCenter))
            }
            Nav.alertFor?.let { id -> data.servers.find { it.id == id }?.let { AlertDialogFor(it) { Nav.alertFor = null } } }
            Nav.deleting?.let { id -> data.servers.find { it.id == id }?.let { DeleteServer(data, it) { Nav.deleting = null } } }
            AskDialog()
            BurstHost()
        }
    }
}

@Composable
private fun Pages(page: Screen?, content: @Composable (Screen?) -> Unit) {
    // keeps scroll positions while another page covers this one
    val holder = rememberSaveableStateHolder()
    val open = Nav.stack.map { it.toString() }
    val seen = remember { mutableSetOf<String>() }
    // a page that was closed starts afresh the next time
    LaunchedEffect(open) { (seen - open.toSet()).forEach { holder.removeState(it); seen -= it }; seen += open }
    AnimatedContent(Route(page, Nav.stack.size), Modifier.fillMaxSize(), transitionSpec = { slideBy(targetState.depth >= initialState.depth) }, contentKey = { it.screen }, label = "page") { (s, _) ->
        Box(Modifier.fillMaxSize()) { holder.SaveableStateProvider(s?.toString() ?: "tabs") { content(s) } }
    }
}

/** List and detail side by side; the handle between them can be dragged. */
@Composable
private fun Panes(page: Screen?, content: @Composable (Screen?) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    var split by rememberSaveable { mutableFloatStateOf(.46f) }
    var dragging by remember { mutableStateOf(false) }
    val full = constraints.maxWidth.toFloat()
    val total = maxWidth
    val f by animateFloatAsState(if (page != null) split else 1f, if (dragging) snap() else Motion.default(), label = "split")
    val left = f.coerceIn(.2f, 1f)
    Box(Modifier.fillMaxHeight().width(total * left)) { content(null) }
    if (left < .995f || page != null) Box(Modifier.fillMaxHeight().offset(x = total * left).width(total * (1 - split)).clipToBounds()) {
        Pages(page) { s -> if (s != null) Box(Modifier.fillMaxSize().padding(start = 14.dp)) { content(s) } }
        val grow by animateDpAsState(if (dragging) 64.dp else 44.dp, Motion.fast(), label = "grow")
        Box(
            Modifier.align(Alignment.CenterStart).width(18.dp).fillMaxHeight().draggable(rememberDraggableState { split = (split + it / full).coerceIn(.34f, .62f) }, Orientation.Horizontal,
                onDragStarted = { dragging = true }, onDragStopped = { dragging = false }), Alignment.Center
        ) { Box(Modifier.size(if (dragging) 6.dp else 4.dp, grow.coerceAtLeast(20.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = .7f), CircleShape)) }
    }
}

@Composable
private fun PageOf(data: AppData, states: Map<String, ServerState>, s: Screen) = when (s) {
    is Screen.Detail -> ServerScreen(data, states, s)
    is Screen.Edit -> EditScreen(data, s)
    is Screen.Docker -> DockerScreen(data, s.id)
    is Screen.Logs -> LogsScreen(s)
    is Screen.Tool -> ToolScreen(s.key)
    is Screen.Group -> GroupScreen(data, states, s.name)
    Screen.TunnelList -> TunnelScreen(data)
    Screen.KeyList -> KeysScreen(data)
}

@Composable
private fun Tabs(data: AppData, states: Map<String, ServerState>) {
    val holder = rememberSaveableStateHolder()
    AnimatedContent(Nav.tab, Modifier.fillMaxSize(), transitionSpec = { slideBy(targetState > initialState) }, label = "tab") { tab ->
        Box(Modifier.fillMaxSize()) {
            holder.SaveableStateProvider(tab) {
                when (tab) {
                    0 -> HomeScreen(data, states)
                    1 -> TerminalScreen(data, states)
                    2 -> ToolsScreen()
                    else -> SettingsScreen(data)
                }
            }
        }
    }
}

/** Heading of a top-level page; it scrolls away with the content. */
@Composable
fun BigTitle(t: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) = Row(modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(t, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
    trailing()
}

@Composable
fun BackButton(tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit = { Nav.pop() }) =
    SpringIconButton(onClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back"), tint = tint) }

@Composable
fun Page(title: String, actions: @Composable RowScope.() -> Unit = {}, fab: @Composable () -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    // on wide screens the bar stays, so pages end above it
    val end = if (LocalWide.current) 76.dp * LocalBar.current.value.coerceIn(0f, 1f) else 0.dp
    Box(Modifier.fillMaxSize().windowInsetsPadding(screenInsets.only(WindowInsetsSides.Top)).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)).padding(bottom = end)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton()
                Text(title, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() }, color = accents().plum, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions()
            }
            Box(Modifier.weight(1f).fillMaxWidth(), content = content)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { fab() }
    }
}
