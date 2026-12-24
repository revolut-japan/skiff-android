package dev.skiff.ssh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// One page per server. The five readings at the top are the navigation: each opens what explains it.

private const val CPU = 0
private const val MEM = 1
private const val DISK = 2
private const val NET = 3
private const val SYS = 4
private val SIDE = 18.dp
private val ONLINE = Color(0xFF2FA84F)

private fun setAlert(id: String, f: (AlertCfg) -> AlertCfg) = Store.update { d -> d.copy(servers = d.servers.map { if (it.id == id) it.copy(alert = f(it.alert)) else it }) }

/** Short enough for a tab: "1.2M". */
fun brief(v: Double): String {
    var x = v
    var i = 0
    while (x >= 1000 && i < 4) { x /= 1024; i++ }
    return String.format(java.util.Locale.ROOT, if (i > 0 && x < 10) "%.1f" else "%.0f", x) + "BKMGT"[i]
}

@Composable
fun ServerScreen(data: AppData, states: Map<String, ServerState>, page: Screen.Detail) {
    val s = data.servers.find { it.id == page.id } ?: return Page("") {}
    val st = states[s.id] ?: ServerState()
    val wide = LocalWide.current
    val dark = isDark(data.settings)
    val pager = rememberPagerState(page.tab.coerceIn(CPU, SYS)) { SYS + 1 }
    val scope = rememberCoroutineScope()
    val live = st.status == Status.ONLINE
    val hot = above(s, st)
    val seas = seas(dark, dark && data.settings.amoled, st.status == Status.OFFLINE, hot)
    val ink by animateColorAsState(seas[pager.targetPage].ink, Motion.effects(), label = "ink")
    val abyss by animateColorAsState(seas[pager.targetPage].abyss, Motion.effects(), label = "abyss")
    val hull = MaterialTheme.colorScheme.primary
    // on wide screens the floating bar stays, so the page ends above it
    val end = if (wide) bottomInset() + 76.dp * LocalBar.current.value.coerceIn(0f, 1f) else 0.dp
    val shape = if (wide) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp) else RoundedCornerShape(0.dp)
    BoxWithConstraints(Modifier.fillMaxSize().clip(shape).background(abyss)) {
        // beside the floating bar, and on a phone on its side, there is no room for a second bar
        val low = wide || maxHeight < 480.dp
        val off = st.status == Status.OFFLINE
        Sky(seas, pager, dark, live, off, topInset() + if (off) 220.dp else 148.dp, Modifier.fillMaxSize().padding(bottom = end))
        Column(Modifier.fillMaxSize().padding(top = topInset(), bottom = end)) {
            CompositionLocalProvider(LocalContentColor provides ink) {
                Header(data, states, s, st, low, ink) { Nav.push(Screen.Detail(it, pager.currentPage)) }
                Readings(st, seas, hot, dark, ink, pager) { scope.launch { pager.animateScrollToPage(it) } }
            }
            AnimatedVisibility(st.status == Status.OFFLINE, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) { Trouble(s, st) }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().drawWithContent {
                drawContent()
                val edge = 18.dp.toPx()
                if (!low) drawRect(Brush.verticalGradient(listOf(abyss.copy(alpha = 0f), abyss), size.height - edge, size.height), Offset(0f, size.height - edge), Size(size.width, edge))
            }, key = { it }) { i ->
                val sea = seas[i]
                val list = rememberLazyListState()
                val rise = if (live) rememberInfiniteTransition(label = "air").animateFloat(0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "rise") else null
                SeaTheme(sea, dark) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                    LazyColumn(
                        // everything below the first item, which holds the surface, is under water
                        Modifier.fillMaxSize().drawWithContent {
                            val floor = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { (it.offset + it.size).toFloat() } ?: 0f
                            if (floor < size.height) {
                                drawRect(Brush.verticalGradient(listOf(sea.deep, sea.abyss), floor, size.height), Offset(0f, floor), Size(size.width, size.height - floor))
                                bubbles(floor, rise?.value ?: .4f, sea.foam)
                            }
                            drawContent()
                            // scrolled under water, the bar with the readings floats on the surface
                            if (floor <= 0f) drawRect(sea.foam, size = Size(size.width, 3.dp.toPx()))
                        }, list, PaddingValues(bottom = 20.dp + if (low && !wide) bottomInset() else 0.dp)
                    ) {
                        val m = st.metrics
                        val look = Look(sea, hull, dark, live)
                        when {
                            i == SYS -> system(data, s, st, look)
                            m == null -> {
                                item { if (off) Harbour(tr("离线", "Offline"), tr("没有读数", "No readings"), tr("连上以后这里会显示水位", "The water level appears once it is connected"), false, sea, hull, dark) else Harbour(tr("正在连接", "Connecting"), tr("马上就好", "One moment"), "${s.host}:${s.port}", true, sea, hull, dark) }
                                if (i != NET) item { AlertCard(data, s) }
                            }
                            i == CPU -> cpu(data, s, st, m, look)
                            i == MEM -> memory(data, s, st, m, look)
                            i == DISK -> disk(data, s, st, m, look)
                            else -> network(data, st, m, look)
                        }
                    }
                } }
            }
            if (!low) Actions(s, st, abyss)
        }
    }
}

private class Look(val sea: Sea, val hull: Color, val dark: Boolean, val live: Boolean)

/** Which readings are above their alert level. */
private fun above(s: Server, st: ServerState): List<Boolean> {
    val m = st.metrics
    val a = s.alert
    if (m == null || !a.enabled || st.status != Status.ONLINE) return List(SYS + 1) { false }
    return listOf(m.cpu >= a.cpu, m.mem >= a.mem, m.disk >= a.disk, false, false)
}

// ---- frame ----
@Composable
private fun Header(data: AppData, states: Map<String, ServerState>, s: Server, st: ServerState, low: Boolean, ink: Color, switch: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var servers by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val many = data.servers.size > 1
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton(ink)
        Box(Modifier.weight(1f)) {
            Column(Modifier.clip(RoundedCornerShape(12.dp)).then(if (many) Modifier.clickable { servers = true } else Modifier).semantics { heading() }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.title, Modifier.weight(1f, false), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (many) Icon(Icons.Default.UnfoldMore, tr("切换服务器", "Switch server"), Modifier.padding(start = 4.dp).size(20.dp), tint = ink.copy(alpha = .8f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (word, dot) = when (st.status) {
                        Status.ONLINE -> tr("在线", "Online") to ONLINE
                        Status.OFFLINE -> tr("离线", "Offline") to cs.error
                        else -> tr("连接中", "Connecting") to cs.outline
                    }
                    Box(Modifier.size(9.dp).background(dot, CircleShape))
                    val more = if (st.status == Status.ONLINE) listOfNotNull(st.latencyMs?.let { "$it ms" }, st.metrics?.let { tr("运行 ", "up ") + uptime(it.uptimeSec) }) else emptyList()
                    Text((listOf(word) + more).joinToString("  ·  "), Modifier.padding(start = 6.dp), color = ink.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            DropdownMenu(servers, { servers = false }, shape = RoundedCornerShape(16.dp), containerColor = cs.surfaceContainerHigh) {
                data.servers.forEach { x ->
                    val xs = states[x.id] ?: ServerState()
                    DropdownMenuItem(
                        { Column { Text(x.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (xs.status == Status.ONLINE && xs.metrics != null) "CPU ${percent(xs.metrics.cpu)} · " + summary(xs) else summary(xs), color = if (xs.status == Status.OFFLINE) cs.error else cs.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                        { servers = false; if (x.id != s.id) switch(x.id) }, Modifier.widthIn(min = 240.dp),
                        leadingIcon = { Box(Modifier.size(10.dp).background(when (xs.status) { Status.ONLINE -> ONLINE; Status.OFFLINE -> cs.error; else -> cs.outline }, CircleShape)) },
                        trailingIcon = { if (x.id == s.id) Icon(Icons.Default.Check, tr("当前", "Current"), tint = cs.primary) }
                    )
                }
            }
        }
        if (low) {
            SpringIconButton({ Nav.terminal(s) }, tonal = true) { Icon(Icons.Default.Terminal, tr("打开终端", "Open terminal")) }
            SpringIconButton({ Nav.push(Screen.Docker(s.id)) }, Modifier.padding(start = 6.dp)) { Icon(Icons.Default.ViewInAr, "Docker") }
        }
        Box {
            SpringIconButton({ menu = true }) { Icon(Icons.Default.MoreVert, tr("更多操作", "More actions")) }
            ServerMenu(s, menu, inPage = true) { menu = false }
        }
    }
}

/** Five little tanks, each filled to its level with its own sea; the frame around them follows the finger while pages are swiped. */
@Composable
private fun Readings(st: ServerState, seas: List<Sea>, hot: List<Boolean>, dark: Boolean, ink: Color, pager: PagerState, go: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
    val m = st.metrics
    val cell = ((maxWidth - 16.dp) / 5).coerceAtLeast(70.dp)
    val px = with(LocalDensity.current) { cell.toPx() }
    val scroll = rememberScrollState()
    LaunchedEffect(pager.targetPage, px) { scroll.animateScrollTo(((pager.targetPage - 1.5f) * px).roundToInt().coerceAtLeast(0)) }
    class Cell(val name: String, val value: String, val fill: Float?)
    fun gauge(name: String, v: Float?) = Cell(name, v?.let { "${it.roundToInt()}%" } ?: "–", v?.div(100))
    val cells = listOf(
        gauge("CPU", m?.cpu?.takeIf { st.history.isNotEmpty() }), gauge(tr("内存", "Memory"), m?.mem), gauge(tr("磁盘", "Disk"), m?.disk),
        Cell(tr("网络", "Network"), m?.let { "↓" + brief(it.rxRate) } ?: "–", null), Cell(tr("系统", "System"), st.info?.os?.substringBefore(' ')?.ifBlank { null } ?: "Linux", null),
    )
    CapType { Box(Modifier.horizontalScroll(scroll).padding(horizontal = 8.dp)) {
        Row(Modifier.selectableGroup().drawWithContent {
            drawContent()
            val x = (pager.currentPage + pager.currentPageOffsetFraction) * px
            val t = 3.dp.toPx()
            val gap = 3.dp.toPx() - t / 2
            drawRoundRect(ink, Offset(x + gap, t / 2), Size(px - 2 * gap, size.height - t), CornerRadius(18.dp.toPx()), Stroke(t))
        }) {
            cells.forEachIndexed { i, c ->
                val on = pager.targetPage == i
                val src = remember { MutableInteractionSource() }
                val press = springy(src, true, 18.dp, 24.dp, 1.04f, .92f)
                val level by animateFloatAsState(c.fill ?: .22f, Motion.slow(), label = "level")
                val sea = seas[i]
                Column(
                    press.modifier.width(cell).padding(horizontal = 3.dp).height(68.dp).clip(press.shape).drawBehind {
                        drawRect(if (dark) Color.White.copy(alpha = .13f) else Color.White.copy(alpha = .72f))
                        // the filling stays pale enough for the text on it
                        val y = size.height * (1 - level.coerceIn(0f, 1f))
                        val a = 3.dp.toPx() * (if (level > .97f) 0f else 1f)
                        val top = Path().apply {
                            moveTo(0f, y); cubicTo(size.width * .3f, y - 2 * a, size.width * .6f, y + 2 * a, size.width, y - a * .3f)
                            lineTo(size.width, size.height); lineTo(0f, size.height); close()
                        }
                        drawPath(top, sea.surface.copy(alpha = if (dark) .75f else .5f))
                    }.selectable(on, src, ripple(), role = Role.Tab) { go(i) }, Arrangement.Center, Alignment.CenterHorizontally
                ) {
                    // the same height for Latin and Chinese names
                    Box(Modifier.height(20.dp), Alignment.Center) { Text(c.name, color = sea.ink.copy(alpha = if (on) 1f else .85f), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                    Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (hot[i]) Icon(Icons.Default.Warning, tr("超过告警线", "Above the alert level"), Modifier.padding(end = 2.dp).size(14.dp), tint = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E))
                        Text(c.value, color = sea.ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    } }
}

@Composable
private fun Trouble(s: Server, st: ServerState) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(24.dp)).background(cs.errorContainer).padding(start = SIDE, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(st.error ?: tr("连接已断开", "Disconnected"), color = cs.onErrorContainer, style = MaterialTheme.typography.titleSmall)
            if (st.metrics != null) Text(tr("下面是断开前的数据", "Showing the last known values"), color = cs.onErrorContainer.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall)
        }
        SpringButton({ Monitor.retry(s.id) }) { Text(tr("重新连接", "Reconnect")) }
    }
}

/** Always in reach of the thumb and never on top of the content. */
@Composable
private fun Actions(s: Server, st: ServerState, back: Color) {
    val cs = MaterialTheme.colorScheme
    val bright = if (isDark(Store.now.settings)) cs.primary else cs.inversePrimary
    val running = Sessions.list.lastOrNull { it.server.id == s.id && it.status != Status.OFFLINE }
    CapType { Row(Modifier.fillMaxWidth().background(back).padding(horizontal = 12.dp, vertical = 10.dp).padding(bottom = bottomInset()).height(58.dp), Arrangement.spacedBy(10.dp)) {
        BarButton(Icons.Default.Terminal, if (running != null) tr("回到终端", "Back to terminal") else tr("终端", "Terminal"), tr("打开终端", "Open terminal"), bright, FEATHERY, Modifier.weight(1.7f)) {
            if (running != null) Nav.resume(running) else Nav.terminal(s)
        }
        BarButton(Icons.Default.ViewInAr, "Docker" + (st.info?.docker?.let { "  $it" } ?: ""), "Docker", Color.White.copy(alpha = .2f), Color.White, Modifier.weight(1f)) { Nav.push(Screen.Docker(s.id)) }
    } }
}

private val FEATHERY = Color(0xFF1B1210)

@Composable
private fun BarButton(icon: ImageVector, label: String, desc: String, color: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, 24.dp, 14.dp, 1.03f, .92f)
    Surface(rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), modifier.then(s.modifier).fillMaxHeight().semantics { contentDescription = desc }, shape = s.shape, color = color, contentColor = ink, interactionSource = src) {
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
        }
    }
}

// ---- pages ----
@Composable
private fun Basin(data: AppData, s: Server, st: ServerState, look: Look, name: String, mark: Int, of: (Point) -> Float, set: (AlertCfg, Int) -> AlertCfg) {
    val act = LocalContext.current as? MainActivity
    WaterLevel(
        st.history, listOf(Series(name, of)), 100f, data.settings.interval, look.live, look.sea, look.hull, look.dark, ::percent,
        FloodMark(tr("$name 告警线", "$name alert level"), mark, s.alert.enabled, { Nav.alertFor = s.id }) { v -> setAlert(s.id) { set(it, v).copy(enabled = true) }; act?.requestNotifications() }
    )
}

private fun LazyListScope.cpu(data: AppData, s: Server, st: ServerState, m: Metrics, look: Look) {
    item { Basin(data, s, st, look, "CPU", s.alert.cpu, { it.cpu }) { a, v -> a.copy(cpu = v) } }
    item { AlertCard(data, s) }
    item {
        val load = m.load.trim().split(Regex("\\s+"))
        Board(Icons.Default.Speed, tr("负载", "Load"), st.info?.cores?.takeIf { it > 0 }?.let { tr("$it 核，长期高于 $it 说明在排队", if (it == 1) "1 core; queueing if above 1 for long" else "$it cores; queueing if above $it for long") }) {
            Stats(tr("1 分钟", "1 min") to (load.getOrNull(0) ?: "–"), tr("5 分钟", "5 min") to (load.getOrNull(1) ?: "–"), tr("15 分钟", "15 min") to (load.getOrNull(2) ?: "–"))
        }
    }
    if (m.procs.isNotEmpty()) item { Processes(s.id, m.procs, false) }
}

private fun LazyListScope.memory(data: AppData, s: Server, st: ServerState, m: Metrics, look: Look) {
    item { Basin(data, s, st, look, tr("内存", "Memory"), s.alert.mem, { it.mem }) { a, v -> a.copy(mem = v) } }
    item { AlertCard(data, s) }
    item { Board(Icons.Default.Memory, tr("用量", "Usage")) {
        Stats(tr("已用", "Used") to bytes(m.memUsedKb * 1024.0), tr("可用", "Available") to bytes((m.memTotalKb - m.memUsedKb) * 1024.0), tr("共", "Total") to bytes(m.memTotalKb * 1024.0))
        Entry("Swap", null, if (m.swapTotalKb == 0L) tr("未启用", "None") else "${bytes(m.swapUsedKb * 1024.0)} / ${bytes(m.swapTotalKb * 1024.0)}", if (m.swapTotalKb == 0L) null else m.swapUsedKb.toFloat() / m.swapTotalKb)
    } }
    if (m.memProcs.isNotEmpty()) item { Processes(s.id, m.memProcs, true) }
}

private fun LazyListScope.disk(data: AppData, s: Server, st: ServerState, m: Metrics, look: Look) {
    item { Basin(data, s, st, look, tr("磁盘", "Disk"), s.alert.disk, { it.disk }) { a, v -> a.copy(disk = v) } }
    item { AlertCard(data, s) }
    item { Board(Icons.Default.Storage, tr("挂载点", "Mounts"), m.rootDisk?.let { tr("上图为 ${it.path}", "Chart shows ${it.path}") }) {
        m.mounts.forEach { d ->
            Entry(d.path, d.fs, "${bytes(d.usedKb * 1024.0)} / ${bytes(d.totalKb * 1024.0)}", d.pct / 100, tr("可用 ${bytes((d.totalKb - d.usedKb) * 1024.0)} · 已用 ${d.pct.roundToInt()}%", "${bytes((d.totalKb - d.usedKb) * 1024.0)} free · ${d.pct.roundToInt()}% used"), d.pct >= if (s.alert.enabled) s.alert.disk else 90, true)
        }
    } }
}

private fun LazyListScope.network(data: AppData, st: ServerState, m: Metrics, look: Look) {
    item { WaterLevel(st.history, listOf(Series(tr("↓ 下载", "↓ Download")) { it.rx }, Series(tr("↑ 上传", "↑ Upload")) { it.tx }), null, data.settings.interval, look.live, look.sea, look.hull, look.dark, ::rate) }
    item { Board(Icons.Default.SwapVert, tr("流量", "Traffic"), tr("开机以来，所有网卡合计", "Since boot, all interfaces")) {
        val sum = listOf(tr("已下载", "Received") to bytes(m.nics.sumOf { it.rx.toDouble() }), tr("已上传", "Sent") to bytes(m.nics.sumOf { it.tx.toDouble() }))
        val conns = if ("conns" in data.settings.badges) st.info?.conns else null
        Stats(*(sum + listOfNotNull(conns?.let { tr("TCP 连接", "TCP conns") to "$it" })).toTypedArray())
    } }
    item { Board(Icons.Default.Lan, tr("网卡", "Interfaces")) {
        m.nics.forEach { n -> Entry(n.name, tr("累计 ↓ ${bytes(n.rx.toDouble())}   ↑ ${bytes(n.tx.toDouble())}", "Total ↓ ${bytes(n.rx.toDouble())}   ↑ ${bytes(n.tx.toDouble())}"), "↓ ${bytes(n.rxRate)}/s", null, "↑ ${bytes(n.txRate)}/s", mono = true) }
    } }
}

private fun LazyListScope.system(data: AppData, s: Server, st: ServerState, look: Look) {
    val on = data.settings.badges
    val i = st.info
    val e = st.exit
    item {
        Harbour(tr("已连续运行", "Up for"), st.metrics?.let { uptime(it.uptimeSec) } ?: "–", i?.os.orEmpty(), look.live, look.sea, look.hull, look.dark)
    }
    item { Board(Icons.Default.Dns, tr("这台服务器", "This server"), tr("点一行即可复制", "Tap a row to copy it")) {
        Fact(Icons.Default.Place, tr("地址", "Address"), "${s.user}@${s.host}:${s.port}", true)
        if (i != null) {
            if ("os" in on) Fact(Icons.Default.Album, tr("系统版本", "OS"), i.os)
            if ("kernel" in on) Fact(Icons.Default.Settings, tr("内核", "Kernel"), i.kernel, true)
            if ("arch" in on) Fact(Icons.Default.Straighten, tr("架构", "Architecture"), i.arch, true)
            Fact(Icons.Default.Memory, tr("处理器", "Processor"), listOf(i.cpuModel, if (i.cores > 0) tr("${i.cores} 核", if (i.cores == 1) "1 core" else "${i.cores} cores") else "").filter { it.isNotBlank() }.joinToString(" · "))
        }
        if ("latency" in on) st.latencyMs?.let { Fact(Icons.Default.Bolt, tr("响应", "Response"), "$it ms") }
        if ("updates" in on) i?.updates?.let { Fact(Icons.Default.SystemUpdateAlt, tr("可用更新", "Updates"), if (it == 0) tr("没有", "None") else tr("$it 个", "$it")) }
        if ("docker" in on) i?.docker?.let { Fact(Icons.Default.ViewInAr, tr("运行中的容器", "Running containers"), "$it", open = { Nav.push(Screen.Docker(s.id)) }) }
        if (i == null && st.status != Status.OFFLINE) Box(Modifier.padding(SIDE)) { WavyLine() }
    } }
    if ("region" in on || "org" in on || "unlock" in on) item { Board(Icons.Default.Public, tr("网络出口", "Exit network"), if (e?.unlock.isNullOrEmpty()) null else tr("可用性为估计值", "Availability is an estimate")) {
        if (!data.settings.probes) Text(tr("检测地区、归属和流媒体可用性的功能没有开启，可在 设置 → 出口检测 打开。", "Checks of region, provider and streaming availability are off. Turn them on in Settings → Exit IP checks."), Modifier.padding(horizontal = SIDE, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        else if (e == null) Box(Modifier.padding(SIDE)) { if (st.status != Status.OFFLINE) WavyLine() }
        if (e != null) {
            if ("region" in on && e.country.isNotBlank()) Fact(Icons.Default.Flag, tr("地区", "Region"), "${flag(e.country)} ${e.country}")
            if ("org" in on && e.org.isNotBlank()) Fact(Icons.Default.Business, tr("归属", "Provider"), e.org)
            if ("unlock" in on && e.unlock.isNotEmpty()) FlowRow(Modifier.padding(horizontal = SIDE, vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { e.unlock.forEach { (n, ok) -> Access(n, ok) } }
        }
    } }
}

// ---- cards ----
@Composable
private fun Badge(icon: ImageVector, color: Color, ink: Color) = Box(Modifier.size(38.dp).background(color, RoundedCornerShape(13.dp)), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), tint = ink) }

/** A card that lies in the water. */
@Composable
private fun Board(icon: ImageVector, title: String, note: String? = null, trailing: @Composable () -> Unit = {}, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(28.dp)).background(if (cs.surface.luminance() < .3f) cs.surfaceContainer else cs.surface).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(top = 14.dp, bottom = 14.dp)) {
        Row(Modifier.padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
            Badge(icon, cs.primary, cs.onPrimary)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (note != null) Text(note, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            trailing()
        }
        content()
    }
}

@Composable
private fun Rule(f: Float?, color: Color = MaterialTheme.colorScheme.primary) {
    val back = MaterialTheme.colorScheme.primaryContainer
    if (f == null) return Spacer(Modifier.height(2.dp))
    val x by animateFloatAsState(f.coerceIn(0f, 1f), Motion.slow(), label = "rule")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = SIDE).height(9.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(back, cornerRadius = r)
        if (x > .002f) drawRoundRect(Brush.horizontalGradient(listOf(color.copy(alpha = .65f), color)), size = Size((size.width * x).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

@Composable
private fun Stats(vararg v: Pair<String, String>) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        v.forEachIndexed { i, (k, x) ->
            val (bg, fg) = when (i) { 0 -> cs.primaryContainer to cs.onPrimaryContainer; 1 -> cs.secondaryContainer to cs.onSecondaryContainer; else -> cs.tertiaryContainer to cs.onTertiaryContainer }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 11.dp, vertical = 12.dp)) {
                CapType { Text(x, color = fg, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp), maxLines = 1, softWrap = false) }
                Text(k, color = fg.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Entry(name: String, sub: String?, value: String, gauge: Float?, valueSub: String? = null, hot: Boolean = false, mono: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = 14.dp, bottom = 7.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontFamily = if (mono) FontFamily.Monospace else null)
            if (sub != null) Text(sub, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, color = if (hot) cs.error else cs.onSurface, style = MaterialTheme.typography.titleSmall)
            if (valueSub != null) Text(valueSub, color = if (hot) cs.error else cs.onSurfaceVariant, style = if (gauge == null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall)
        }
    }
    Rule(gauge, if (hot) cs.error else cs.primary)
}

@Composable
private fun AlertCard(data: AppData, s: Server) {
    val cs = MaterialTheme.colorScheme
    val act = LocalContext.current as? MainActivity
    val a = s.alert
    Board(
        if (a.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, tr("告警提醒", "Alerts"),
        if (!a.enabled) tr("拖动图上的铃铛标签，设好位置就会开启", "Drag the bell on the chart to set a level and turn them on")
        else tr("CPU ${a.cpu}% · 内存 ${a.mem}% · 磁盘 ${a.disk}%", "CPU ${a.cpu}% · RAM ${a.mem}% · Disk ${a.disk}%") + if (a.offline) tr(" · 离线", " · Offline") else "",
        { Box(Modifier.padding(start = 12.dp)) { SpringSwitch(a.enabled, { on -> setAlert(s.id) { it.copy(enabled = on) }; if (on) act?.requestNotifications() }) } }, { Nav.alertFor = s.id }
    ) {
        if (a.enabled && !data.settings.background) Text(tr("后台监控没有开启，离开 App 后不会提醒", "Background monitoring is off, so alerts stop when you leave the app"), Modifier.padding(start = SIDE, end = SIDE, top = 8.dp), color = cs.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Processes(id: String, list: List<Proc>, byMem: Boolean) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable(id, byMem) { mutableStateOf<String?>(null) }
    Board(Icons.Default.Apps, tr("进程", "Processes"), if (byMem) tr("占用内存最多的在前，点开看详情", "Largest first; tap for details") else tr("启动以来的平均 CPU 占用，点开看详情", "Average CPU since each one started; tap for details")) {
        list.take(15).forEach { p ->
            key(p.pid) {
                val on = open == p.pid
                Column(Modifier.fillMaxWidth().clickable { open = if (on) null else p.pid }.padding(top = 12.dp)) {
                    Row(Modifier.padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
                        val c = artColor(p.name)
                        Box(Modifier.size(38.dp).background(c, RoundedCornerShape(13.dp)), Alignment.Center) { CapType { Text(p.name.trimStart('(', '[').take(1).uppercase(), color = c.ink(), style = MaterialTheme.typography.titleMedium) } }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = if (on) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.user} · ${p.pid}", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (byMem) bytes(p.rssKb * 1024.0) else "${p.cpu}%", style = MaterialTheme.typography.titleMedium)
                    }
                    AnimatedVisibility(on, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) { ProcessMore(id, p) }
                    Spacer(Modifier.height(8.dp))
                    Rule(if (byMem) p.mem / 100 else p.cpu / 100)
                }
            }
        }
    }
}

@Composable
private fun ProcessMore(id: String, p: Proc) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    // how long it has been running, and the whole command line
    val more by produceState<Pair<String, String>?>(null, id, p.pid) {
        value = try {
            val o = Monitor.withLink(id) { it.exec("ps -o etime= -o args= -p ${p.pid}") }.trim()
            if (o.isEmpty()) "–" to tr("进程已经结束", "The process has ended") else o.split(Regex("\\s+"), 2).let { it[0] to (it.getOrNull(1) ?: p.name) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { "–" to SshLink.explain(e) }
    }
    Column(Modifier.padding(start = SIDE, end = SIDE, top = 10.dp), Arrangement.spacedBy(8.dp)) {
        Text(tr("CPU ${p.cpu}%  ·  内存 ${p.mem}%（${bytes(p.rssKb * 1024.0)}）  ·  已运行 ${more?.first ?: "…"}", "CPU ${p.cpu}%  ·  RAM ${p.mem}% (${bytes(p.rssKb * 1024.0)})  ·  running ${more?.first ?: "…"}"), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(more?.second ?: "…", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF14181D)).padding(12.dp), color = Color(0xFFD7F5DD), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            SpringAssistChip({ ctx.copy(more?.second ?: p.name) }, { Text(tr("复制命令", "Copy command")) })
            SpringAssistChip({ ctx.copy(p.pid) }, { Text(tr("复制 PID", "Copy PID")) })
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, k: String, v: String, mono: Boolean = false, open: (() -> Unit)? = null) {
    if (v.isBlank()) return
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open == null) tr("复制", "Copy") else tr("打开", "Open")) { if (open != null) open() else ctx.copy(v) }.padding(horizontal = SIDE, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(icon, cs.primaryContainer, cs.onPrimaryContainer)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(k, color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(v, style = MaterialTheme.typography.titleMedium, fontFamily = if (mono) FontFamily.Monospace else null)
        }
        Icon(if (open != null) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.ContentCopy, null, Modifier.size(if (open != null) 22.dp else 16.dp), tint = cs.primary)
    }
}

@Composable
private fun Access(name: String, ok: Boolean?) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (ok) { true -> cs.primary to cs.onPrimary; false -> cs.errorContainer to cs.onErrorContainer; null -> cs.surfaceContainerHighest to cs.onSurfaceVariant }
    Row(Modifier.clip(CircleShape).background(bg).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(when (ok) { true -> Icons.Default.CheckCircle; false -> Icons.Default.Block; null -> Icons.AutoMirrored.Filled.HelpOutline }, null, Modifier.size(18.dp), tint = fg)
        Text(name + " " + when (ok) { true -> tr("可用", "available"); false -> tr("不可用", "blocked"); null -> tr("不确定", "unclear") }, color = fg, style = MaterialTheme.typography.labelLarge)
    }
}
