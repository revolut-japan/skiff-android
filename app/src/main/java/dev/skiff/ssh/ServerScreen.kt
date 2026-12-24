package dev.skiff.ssh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// One page per server. The five readings at the top are the navigation: each opens what explains it.

private const val CPU = 0
private const val MEM = 1
private const val DISK = 2
private const val NET = 3
private const val SYS = 4
private val SIDE = 20.dp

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
    val cs = MaterialTheme.colorScheme
    val wide = LocalWide.current
    val pager = rememberPagerState(page.tab.coerceIn(CPU, SYS)) { SYS + 1 }
    val scope = rememberCoroutineScope()
    // on wide screens the floating bar stays, so the page ends above it
    val end = if (wide) bottomInset() + 76.dp * LocalBar.current.value.coerceIn(0f, 1f) else 0.dp
    CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().clip(if (wide) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp) else RoundedCornerShape(0.dp)).background(cs.surface).padding(top = topInset(), bottom = end)) {
            // a phone on its side has no height to spare for a second bar, and beside the floating bar it takes more
            val low = maxHeight < if (wide) 680.dp else 440.dp
            Column(Modifier.fillMaxSize()) {
                Header(data, states, s, st, low) { Nav.push(Screen.Detail(it, pager.currentPage)) }
                Readings(s, st, pager) { scope.launch { pager.animateScrollToPage(it) } }
                AnimatedVisibility(st.status == Status.OFFLINE, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) { Trouble(s, st) }
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { it }) { i ->
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp + if (low && !wide) bottomInset() else 0.dp)) {
                        val m = st.metrics
                        when {
                            i == SYS -> system(data, s, st)
                            m == null -> item { if (st.status != Status.OFFLINE) Box(Modifier.padding(SIDE, 40.dp)) { WavyLine() } }
                            i == CPU -> cpu(data, s, st, m)
                            i == MEM -> memory(data, s, st, m)
                            i == DISK -> disk(data, s, st, m)
                            else -> network(data, st, m)
                        }
                    }
                }
                if (!low) Actions(s, st, wide)
            }
        }
    }
}

// ---- frame ----
@Composable
private fun Header(data: AppData, states: Map<String, ServerState>, s: Server, st: ServerState, low: Boolean, switch: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var servers by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val many = data.servers.size > 1
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BackButton()
        Box(Modifier.weight(1f)) {
            Column(Modifier.clip(RoundedCornerShape(12.dp)).then(if (many) Modifier.clickable { servers = true } else Modifier).semantics { heading() }.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.title, Modifier.weight(1f, false), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (many) Icon(Icons.Default.UnfoldMore, tr("切换服务器", "Switch server"), Modifier.padding(start = 4.dp).size(20.dp), tint = cs.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (word, dot) = when (st.status) {
                        Status.ONLINE -> tr("在线", "Online") to sea()
                        Status.OFFLINE -> tr("离线", "Offline") to cs.error
                        else -> tr("连接中", "Connecting") to cs.outline
                    }
                    Box(Modifier.size(8.dp).background(dot, CircleShape))
                    val more = if (st.status == Status.ONLINE) listOfNotNull(st.latencyMs?.let { "$it ms" }, st.metrics?.let { tr("运行 ", "up ") + uptime(it.uptimeSec) }) else emptyList()
                    Text((listOf(word) + more).joinToString("  ·  "), Modifier.padding(start = 6.dp), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            DropdownMenu(servers, { servers = false }, shape = RoundedCornerShape(16.dp), containerColor = cs.surfaceContainerHigh) {
                data.servers.forEach { x ->
                    val xs = states[x.id] ?: ServerState()
                    DropdownMenuItem(
                        { Column { Text(x.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (xs.status == Status.ONLINE && xs.metrics != null) "CPU ${percent(xs.metrics.cpu)} · " + summary(xs) else summary(xs), color = if (xs.status == Status.OFFLINE) cs.error else cs.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                        { servers = false; if (x.id != s.id) switch(x.id) }, Modifier.widthIn(min = 240.dp),
                        leadingIcon = { Box(Modifier.size(10.dp).background(when (xs.status) { Status.ONLINE -> sea(); Status.OFFLINE -> cs.error; else -> cs.outline }, CircleShape)) },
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

/** Five readings side by side; the marker under them follows the finger while pages are swiped. */
@Composable
private fun Readings(s: Server, st: ServerState, pager: PagerState, go: (Int) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val cs = MaterialTheme.colorScheme
    val m = st.metrics
    val a = s.alert
    val cell = ((maxWidth - 16.dp) / 5).coerceAtLeast(68.dp)
    val px = with(LocalDensity.current) { cell.toPx() }
    val scroll = rememberScrollState()
    LaunchedEffect(pager.targetPage, px) { scroll.animateScrollTo(((pager.targetPage - 1.5f) * px).roundToInt().coerceAtLeast(0)) }
    fun pct(v: Float?) = v?.let { "${it.roundToInt()}%" } ?: "–"
    val cells = listOf(
        Triple("CPU", pct(m?.cpu?.takeIf { st.history.isNotEmpty() }), m != null && a.enabled && m.cpu >= a.cpu),
        Triple(tr("内存", "Memory"), pct(m?.mem), m != null && a.enabled && m.mem >= a.mem),
        Triple(tr("磁盘", "Disk"), pct(m?.disk), m != null && a.enabled && m.disk >= a.disk),
        Triple(tr("网络", "Network"), m?.let { "↓" + brief(it.rxRate) } ?: "–", false),
        Triple(tr("系统", "System"), st.info?.os?.substringBefore(' ')?.ifBlank { null } ?: "Linux", false),
    )
    CapType { Column {
        Box(Modifier.horizontalScroll(scroll).padding(horizontal = 8.dp)) {
            Row(Modifier.selectableGroup().drawBehind {
                val x = (pager.currentPage + pager.currentPageOffsetFraction) * px
                val pad = 12.dp.toPx()
                val t = 4.dp.toPx()
                drawRoundRect(cs.primary, Offset(x + pad, size.height - t), Size(px - 2 * pad, t), CornerRadius(t / 2))
            }) {
                cells.forEachIndexed { i, (name, value, hot) ->
                    val on = pager.targetPage == i
                    val src = remember { MutableInteractionSource() }
                    val press = springy(src, true, 12.dp, 12.dp, 1.04f, .92f)
                    Column(press.modifier.width(cell).clip(press.shape).selectable(on, src, ripple(), role = Role.Tab) { go(i) }.padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // the same height for Latin and Chinese names
                        Box(Modifier.height(19.dp), Alignment.Center) { Text(name, color = if (on) cs.primary else cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                        Row(Modifier.height(27.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (hot) Icon(Icons.Default.Warning, tr("超过告警线", "Above the alert level"), Modifier.padding(end = 2.dp).size(13.dp), tint = cs.error)
                            Text(value, color = if (hot) cs.error else if (on) cs.onSurface else cs.onSurface.copy(alpha = .75f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = cs.outlineVariant)
    } }
}

@Composable
private fun Trouble(s: Server, st: ServerState) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(cs.errorContainer).padding(start = SIDE, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(st.error ?: tr("连接已断开", "Disconnected"), color = cs.onErrorContainer, style = MaterialTheme.typography.titleSmall)
            if (st.metrics != null) Text(tr("下面是断开前的数据", "Showing the last known values"), color = cs.onErrorContainer.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall)
        }
        SpringButton({ Monitor.retry(s.id) }) { Text(tr("重新连接", "Reconnect")) }
    }
}

/** Always in reach of the thumb and never on top of the content. */
@Composable
private fun Actions(s: Server, st: ServerState, wide: Boolean) {
    val cs = MaterialTheme.colorScheme
    val running = Sessions.list.lastOrNull { it.server.id == s.id && it.status != Status.OFFLINE }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = cs.outlineVariant)
        CapType { Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).padding(bottom = if (wide) 0.dp else bottomInset()).height(54.dp), Arrangement.spacedBy(10.dp)) {
            BarButton(Icons.Default.Terminal, if (running != null) tr("回到终端", "Back to terminal") else tr("终端", "Terminal"), tr("打开终端", "Open terminal"), true, Modifier.weight(1.7f)) {
                if (running != null) Nav.resume(running) else Nav.terminal(s)
            }
            BarButton(Icons.Default.ViewInAr, "Docker" + (st.info?.docker?.let { "  $it" } ?: ""), "Docker", false, Modifier.weight(1f)) { Nav.push(Screen.Docker(s.id)) }
        } }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, desc: String, strong: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, 16.dp, 26.dp, 1.03f, .92f)
    Surface(rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), modifier.then(s.modifier).fillMaxHeight().semantics { contentDescription = desc }, shape = s.shape, color = if (strong) cs.primary else cs.surface,
        contentColor = if (strong) cs.onPrimary else cs.primary, border = if (strong) null else BorderStroke(1.5.dp, cs.outlineVariant), interactionSource = src) {
        Row(Modifier.padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(21.dp))
            Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
        }
    }
}

// ---- pages ----
@Composable
private fun Basin(data: AppData, s: Server, st: ServerState, name: String, mark: Int, of: (Point) -> Float, set: (AlertCfg, Int) -> AlertCfg) {
    val act = LocalContext.current as? MainActivity
    WaterLevel(
        st.history, listOf(Series(name, sea(), of)), 100f, data.settings.interval, st.status == Status.ONLINE, ::percent,
        FloodMark(tr("$name 告警线", "$name alert level"), mark, s.alert.enabled, { Nav.alertFor = s.id }) { v -> setAlert(s.id) { set(it, v).copy(enabled = true) }; act?.requestNotifications() }
    )
    AlertRow(data, s)
}

private fun LazyListScope.cpu(data: AppData, s: Server, st: ServerState, m: Metrics) {
    item { Basin(data, s, st, "CPU", s.alert.cpu, { it.cpu }) { a, v -> a.copy(cpu = v) } }
    item {
        val load = m.load.trim().split(Regex("\\s+"))
        Head(tr("负载", "Load"), st.info?.cores?.takeIf { it > 0 }?.let { tr("$it 核，长期高于 $it 说明在排队", if (it == 1) "1 core; queueing if above 1 for long" else "$it cores; queueing if above $it for long") })
        Stats(tr("1 分钟", "1 min") to (load.getOrNull(0) ?: "–"), tr("5 分钟", "5 min") to (load.getOrNull(1) ?: "–"), tr("15 分钟", "15 min") to (load.getOrNull(2) ?: "–"))
    }
    if (m.procs.isNotEmpty()) item { Processes(s.id, m.procs, false) }
}

private fun LazyListScope.memory(data: AppData, s: Server, st: ServerState, m: Metrics) {
    item { Basin(data, s, st, tr("内存", "Memory"), s.alert.mem, { it.mem }) { a, v -> a.copy(mem = v) } }
    item {
        Head(tr("用量", "Usage"))
        Stats(tr("已用", "Used") to bytes(m.memUsedKb * 1024.0), tr("可用", "Available") to bytes((m.memTotalKb - m.memUsedKb) * 1024.0), tr("共", "Total") to bytes(m.memTotalKb * 1024.0))
        Entry("Swap", null, if (m.swapTotalKb == 0L) tr("未启用", "None") else "${bytes(m.swapUsedKb * 1024.0)} / ${bytes(m.swapTotalKb * 1024.0)}", if (m.swapTotalKb == 0L) null else m.swapUsedKb.toFloat() / m.swapTotalKb)
    }
    if (m.memProcs.isNotEmpty()) item { Processes(s.id, m.memProcs, true) }
}

private fun LazyListScope.disk(data: AppData, s: Server, st: ServerState, m: Metrics) {
    item { Basin(data, s, st, tr("磁盘", "Disk"), s.alert.disk, { it.disk }) { a, v -> a.copy(disk = v) } }
    item {
        Head(tr("挂载点", "Mounts"), m.rootDisk?.let { tr("上图为 ${it.path}", "Chart shows ${it.path}") })
        m.mounts.forEach { d ->
            Entry(d.path, d.fs, "${bytes(d.usedKb * 1024.0)} / ${bytes(d.totalKb * 1024.0)}", d.pct / 100, tr("可用 ${bytes((d.totalKb - d.usedKb) * 1024.0)} · 已用 ${d.pct.roundToInt()}%", "${bytes((d.totalKb - d.usedKb) * 1024.0)} free · ${d.pct.roundToInt()}% used"), d.pct >= if (s.alert.enabled) s.alert.disk else 90, true)
        }
    }
}

private fun LazyListScope.network(data: AppData, st: ServerState, m: Metrics) {
    item {
        val c = sea()
        WaterLevel(st.history, listOf(Series(tr("↓ 下载", "↓ Download"), c) { it.rx }, Series(tr("↑ 上传", "↑ Upload"), c) { it.tx }), null, data.settings.interval, st.status == Status.ONLINE, ::rate)
    }
    item {
        Head(tr("网卡", "Interfaces"), if ("conns" in data.settings.badges) st.info?.conns?.let { tr("$it 个 TCP 连接", "$it TCP connections") } else null)
        m.nics.forEach { n -> Entry(n.name, tr("累计 ↓ ${bytes(n.rx.toDouble())}   ↑ ${bytes(n.tx.toDouble())}", "Total ↓ ${bytes(n.rx.toDouble())}   ↑ ${bytes(n.tx.toDouble())}"), "↓ ${bytes(n.rxRate)}/s", null, "↑ ${bytes(n.txRate)}/s", mono = true) }
    }
}

private fun LazyListScope.system(data: AppData, s: Server, st: ServerState) {
    val on = data.settings.badges
    val i = st.info
    val e = st.exit
    item {
        Text(tr("点一行即可复制", "Tap a row to copy it"), Modifier.padding(start = SIDE, end = SIDE, top = 16.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Fact(tr("地址", "Address"), "${s.user}@${s.host}:${s.port}", true)
        if (i != null) {
            if ("os" in on) Fact(tr("系统", "OS"), i.os)
            if ("kernel" in on) Fact(tr("内核", "Kernel"), i.kernel, true)
            if ("arch" in on) Fact(tr("架构", "Architecture"), i.arch, true)
            Fact(tr("处理器", "Processor"), listOf(i.cpuModel, if (i.cores > 0) tr("${i.cores} 核", if (i.cores == 1) "1 core" else "${i.cores} cores") else "").filter { it.isNotBlank() }.joinToString(" · "))
        }
        if ("uptime" in on) st.metrics?.let { Fact(tr("运行时间", "Uptime"), uptime(it.uptimeSec)) }
        if ("latency" in on) st.latencyMs?.let { Fact(tr("响应", "Response"), "$it ms") }
        if ("updates" in on) i?.updates?.let { Fact(tr("可用更新", "Updates"), if (it == 0) tr("没有", "None") else tr("$it 个", "$it")) }
        if ("docker" in on) i?.docker?.let { Fact(tr("运行中的容器", "Running containers"), "$it", open = { Nav.push(Screen.Docker(s.id)) }) }
        if (i == null && st.status != Status.OFFLINE) Box(Modifier.padding(SIDE)) { WavyLine() }
    }
    if ("region" in on || "org" in on || "unlock" in on) item {
        Head(tr("网络出口", "Exit network"), if (e?.unlock.isNullOrEmpty()) null else tr("可用性为估计值", "Availability is an estimate"))
        if (!data.settings.probes) Text(tr("检测地区、归属和流媒体可用性的功能没有开启，可在 设置 → 出口检测 打开。", "Checks of region, provider and streaming availability are off. Turn them on in Settings → Exit IP checks."), Modifier.padding(horizontal = SIDE, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        else if (e == null) Box(Modifier.padding(SIDE)) { if (st.status != Status.OFFLINE) WavyLine() }
        if (e != null) {
            if ("region" in on && e.country.isNotBlank()) Fact(tr("地区", "Region"), "${flag(e.country)} ${e.country}")
            if ("org" in on && e.org.isNotBlank()) Fact(tr("归属", "Provider"), e.org)
            if ("unlock" in on) e.unlock.forEach { (n, ok) -> Access(n, ok) }
        }
    }
}

// ---- rows ----
@Composable
private fun Head(title: String, note: String? = null) = Column(Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = 26.dp, bottom = 4.dp)) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

/** The line that ends a row; it doubles as the row's gauge. */
@Composable
private fun Rule(f: Float?, color: Color = sea()) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val x by animateFloatAsState((f ?: 0f).coerceIn(0f, 1f), Motion.slow(), label = "rule")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = SIDE).height(4.dp)) {
        drawLine(line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
        if (x > .002f) drawLine(color, Offset(2.dp.toPx(), size.height / 2), Offset((size.width * x).coerceAtLeast(2.dp.toPx()), size.height / 2), size.height, StrokeCap.Round)
    }
}

@Composable
private fun Stats(vararg v: Pair<String, String>) = Row(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp)) {
    v.forEach { (k, x) -> Column(Modifier.weight(1f)) {
        Text(x, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    } }
}

@Composable
private fun Entry(name: String, sub: String?, value: String, gauge: Float?, valueSub: String? = null, hot: Boolean = false, mono: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 11.dp), Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontFamily = if (mono) FontFamily.Monospace else null)
            if (sub != null) Text(sub, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(value, color = if (hot) cs.error else cs.onSurface, style = MaterialTheme.typography.titleSmall)
            if (valueSub != null) Text(valueSub, color = if (hot) cs.error else cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    Rule(gauge, if (hot) cs.error else sea())
}

@Composable
private fun AlertRow(data: AppData, s: Server) {
    val cs = MaterialTheme.colorScheme
    val act = LocalContext.current as? MainActivity
    val a = s.alert
    HorizontalDivider(color = cs.outlineVariant)
    Row(Modifier.fillMaxWidth().clickable { Nav.alertFor = s.id }.padding(horizontal = SIDE, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(tr("告警提醒", "Alerts"), style = MaterialTheme.typography.titleMedium)
            Text(
                if (!a.enabled) tr("拖动图上的铃铛标签，设好位置就会开启", "Drag the bell on the chart to set a level and turn them on")
                else tr("CPU ${a.cpu}% · 内存 ${a.mem}% · 磁盘 ${a.disk}%", "CPU ${a.cpu}% · RAM ${a.mem}% · Disk ${a.disk}%") + if (a.offline) tr(" · 离线", " · Offline") else "",
                color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall
            )
            if (a.enabled && !data.settings.background) Text(tr("后台监控没有开启，离开 App 后不会提醒", "Background monitoring is off, so alerts stop when you leave the app"), color = cs.error, style = MaterialTheme.typography.bodySmall)
        }
        SpringSwitch(a.enabled, { on -> setAlert(s.id) { it.copy(enabled = on) }; if (on) act?.requestNotifications() })
    }
    HorizontalDivider(color = cs.outlineVariant)
}

@Composable
private fun Processes(id: String, list: List<Proc>, byMem: Boolean) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable(id, byMem) { mutableStateOf<String?>(null) }
    Head(tr("进程", "Processes"), if (byMem) tr("占用内存最多的在前，点开看详情", "Largest first; tap for details") else tr("进程启动以来的平均 CPU 占用，点开看详情", "Average CPU since each process started; tap for details"))
    list.take(15).forEach { p ->
        key(p.pid) {
            val on = open == p.pid
            Column(Modifier.fillMaxWidth().clickable { open = if (on) null else p.pid }.padding(horizontal = SIDE, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = if (on) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.user} · ${p.pid}", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(if (byMem) bytes(p.rssKb * 1024.0) else "${p.cpu}%", style = MaterialTheme.typography.titleMedium)
                }
                AnimatedVisibility(on, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) { ProcessMore(id, p) }
            }
            Rule(if (byMem) p.mem / 100 else p.cpu / 100)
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
    Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
        Text(tr("CPU ${p.cpu}%  ·  内存 ${p.mem}%（${bytes(p.rssKb * 1024.0)}）  ·  已运行 ${more?.first ?: "…"}", "CPU ${p.cpu}%  ·  RAM ${p.mem}% (${bytes(p.rssKb * 1024.0)})  ·  running ${more?.first ?: "…"}"), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(more?.second ?: "…", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainerHigh).padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            SpringAssistChip({ ctx.copy(more?.second ?: p.name) }, { Text(tr("复制命令", "Copy command")) })
            SpringAssistChip({ ctx.copy(p.pid) }, { Text(tr("复制 PID", "Copy PID")) })
        }
    }
}

@Composable
private fun Fact(k: String, v: String, mono: Boolean = false, open: (() -> Unit)? = null) {
    if (v.isBlank()) return
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open == null) tr("复制", "Copy") else tr("打开", "Open")) { if (open != null) open() else ctx.copy(v) }.padding(horizontal = SIDE, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(k, color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(v, style = MaterialTheme.typography.titleMedium, fontFamily = if (mono) FontFamily.Monospace else null)
        }
        Icon(if (open != null) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.ContentCopy, null, Modifier.size(if (open != null) 22.dp else 16.dp), tint = cs.onSurfaceVariant.copy(alpha = .7f))
    }
    Rule(null)
}

@Composable
private fun Access(name: String, ok: Boolean?) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(when (ok) { true -> Icons.Default.CheckCircle; false -> Icons.Default.Block; null -> Icons.AutoMirrored.Filled.HelpOutline }, null, Modifier.size(18.dp), tint = when (ok) { true -> sea(); false -> cs.error; null -> cs.outline })
        Text(when (ok) { true -> tr("可用", "Available"); false -> tr("不可用", "Blocked"); null -> tr("不确定", "Unclear") }, Modifier.padding(start = 6.dp), color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
    }
    Rule(null)
}
