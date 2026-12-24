package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// The home page: the servers are a fleet on one sea, and the waves under them are as high as their load.

/** Sections that take half of the width when there is room for two columns. */
private val HALF = setOf("servers", "heat", "cards", "procs", "sessions", "groups")

fun homeSection(id: String) = when (id) {
    "active" -> tr("船队", "Fleet"); "servers" -> tr("我的服务器", "My Servers"); "heat" -> tr("近期负载", "Recent load"); "tools" -> tr("工具箱", "Toolbox")
    "cards" -> tr("命令卡片", "Command cards"); "procs" -> tr("占用最高", "Busiest processes"); "sessions" -> tr("终端会话", "Terminal sessions"); else -> tr("分组", "Groups")
}

@Composable
fun HomeScreen(data: AppData, states: Map<String, ServerState>) {
    var editing by remember { mutableStateOf(false) }
    val procs = remember(states) { data.servers.flatMap { s -> states[s.id]?.metrics?.procs.orEmpty().take(8).map { s to it } }.filter { it.second.cpu > 0f }.sortedByDescending { it.second.cpu }.take(6) }
    fun has(id: String) = when (id) {
        // the fleet is the scene on top, not one of the cards
        "active" -> false
        "heat" -> data.servers.any { states[it.id]?.history?.isNotEmpty() == true }
        "procs" -> procs.isNotEmpty()
        "sessions" -> Sessions.list.isNotEmpty()
        "groups" -> data.servers.any { it.group.isNotBlank() }
        else -> true
    }
    val order = data.settings.home.filter { it in HOME_SECTIONS }.let { if ("servers" in it) it else listOf("servers") + it }.filter(::has)
    val sea = themeSea()

    @Composable
    fun section(id: String, modifier: Modifier) = when (id) {
        "servers" -> Servers(data, states, modifier)
        "heat" -> Tides(data.servers, states, modifier)
        "tools" -> ToolShelf(modifier)
        "cards" -> Cards(modifier)
        "procs" -> Procs(procs, modifier)
        "sessions" -> SessionList(modifier)
        else -> Groups(data, modifier)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val two = maxWidth >= 600.dp
        // neighbours that both fit into half of the width share a row
        val rows = remember(order, two) {
            buildList<List<String>> { var i = 0; while (i < order.size) { val b = order.getOrNull(i + 1); if (two && order[i] in HALF && b in HALF) { add(listOf(order[i], b!!)); i += 2 } else { add(listOf(order[i])); i++ } } }
        }
        SeaPage(
            tr("首页", "Home"), sea, false, actions = {
                SpringIconButton({ Nav.stack.clear(); Nav.tab = 3 }, Modifier.size(48.dp), spin = 90f) { Icon(Icons.Default.Settings, tr("设置", "Settings"), tint = sea.ink) }
            }, stage = { Fleet(data.servers.takeIf { "active" in data.settings.home }.orEmpty(), data.servers, states, sea) }
        ) {
            rows.forEachIndexed { i, r ->
                item(r.joinToString()) { if (r.size == 1) section(r[0], Modifier.appear(i)) else Row { r.forEach { Box(Modifier.weight(1f)) { section(it, Modifier.appear(i)) } } } }
            }
            item("edit") {
                Submerged(sea, true) { Box(Modifier.fillMaxWidth().padding(top = 6.dp), Alignment.Center) {
                    SpringTonalButton({ editing = true }) { Icon(Icons.Default.Edit, null, Modifier.size(16.dp)); Text(tr("  编辑首页", "  Edit home")) }
                } }
            }
        }
    }
    if (editing) EditHome(data) { editing = false }
}

private fun state(st: ServerState) = when (st.status) {
    Status.OFFLINE -> tr("离线", "Offline")
    Status.CONNECTING -> tr("连接中", "Connecting")
    else -> st.metrics?.let { tr("已运行 ", "Up ") + uptime(it.uptimeSec) } ?: tr("在线", "Online")
}

/**
 * One skiff per server on a shared sea. The water stands as high as the CPU load under each of them, so the busy one rides on a wave;
 * one that is offline has lost its bird and lists to the side. [all] is what the words in the sky count.
 */
@Composable
fun Fleet(servers: List<Server>, all: List<Server>, states: Map<String, ServerState>, sea: Sea) {
    fun st(s: Server) = states[s.id] ?: ServerState()
    val on = all.count { st(it).status == Status.ONLINE }
    val off = all.count { st(it).status == Status.OFFLINE }
    val words = @Composable {
        if (all.isEmpty()) Words(sea, tr("欢迎", "Welcome"), tr("准备出海", "Ready to sail"), tr("加一台服务器，它就会出现在海上", "Add a server and it appears on the water"))
        else Words(sea, tr("共 ${all.size} 台", "${all.size} in total"), if (off > 0) tr("$off 台离线", "$off offline") else tr("$on 台在线", "$on online"),
            tr("合计 ", "Total ") + "↓ ${bytes(all.sumOf { st(it).metrics?.rxRate ?: 0.0 })}/s   ↑ ${bytes(all.sumOf { st(it).metrics?.txRate ?: 0.0 })}/s", line = true)
    }
    if (servers.isEmpty()) return Stage(sea, true, 268.dp, 74.dp, scene = { w ->
        val x = size.width * .72f
        skiff(Offset(x, w.y + w.wave(x)), 4f * sin(2 * PI * w.t).toFloat(), w.t * 2, Color(0xFFE4572E), sea.night, 1.25f)
    }) { words() }

    val load = servers.map { s -> key(s.id) { animateFloatAsState(st(s).metrics?.cpu?.takeIf { st(s).status != Status.OFFLINE && st(s).history.isNotEmpty() }?.div(100) ?: 0f, Motion.slow(), label = "load") } }
    val lost = servers.map { s -> key(s.id) { animateFloatAsState(if (st(s).status == Status.OFFLINE) 1f else 0f, Motion.slow(), label = "lost") } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val slot = (maxWidth / servers.size).coerceAtLeast(118.dp)
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Box(Modifier.width(slot * servers.size).height(312.dp)) {
                val phase = rememberClock(3000)
                Canvas(Modifier.matchParentSize()) {
                    val t = phase.value
                    val cell = size.width / servers.size
                    val calm = size.height - 88.dp.toPx()
                    // a full load still leaves the flags below the text
                    val high = 62.dp.toPx()
                    fun level(i: Int) = load[i.coerceIn(0, load.lastIndex)].value
                    fun y(x: Float): Float {
                        // eases from one server's level to the next
                        val k = x / cell - .5f
                        val i = kotlin.math.floor(k).toInt()
                        val f = (1 - cos(PI * (k - i))).toFloat() / 2
                        return calm - high * (level(i) + (level(i + 1) - level(i)) * f) + 3.dp.toPx() * sin(2 * PI * (x / 64.dp.toPx() - t)).toFloat()
                    }
                    servers.forEachIndexed { i, s ->
                        val x = cell * (i + .5f)
                        val gone = lost[i].value
                        val hull = lerp(artColor(s.id), Color(0xFF8A9099), gone * .75f)
                        skiff(Offset(x, y(x) + gone * 3.dp.toPx()), (1 - gone) * (3f + 5f * level(i)) * sin(2 * PI * (t + i * .23f)).toFloat() + gone * 21f, t * 2 + i * .3f, hull, sea.night, 1.12f, gone < .5f)
                    }
                    val line = Path().apply { moveTo(0f, y(0f)) }
                    var x = 0f
                    while (x < size.width) { x = minOf(x + 6f, size.width); line.lineTo(x, y(x)) }
                    water(line, 0f, size.width, calm - high * .6f, size.height, sea)
                }
                Row(Modifier.matchParentSize()) { servers.forEach { s -> key(s.id) { Berth(s, st(s), Modifier.weight(1f).fillMaxHeight()) } } }
            }
        }
        words()
    }
}

@Composable
private fun Berth(s: Server, st: ServerState, modifier: Modifier) = ServerLink(s, modifier) { m ->
    Column(m.padding(horizontal = 6.dp, vertical = 12.dp), Arrangement.Bottom, Alignment.CenterHorizontally) {
        CapType { Text(s.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Text(
            when { st.status == Status.OFFLINE -> tr("离线", "Offline"); st.metrics == null || st.history.isEmpty() -> tr("连接中", "Connecting"); else -> "CPU ${st.metrics.cpu.roundToInt()}%" },
            color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium, maxLines = 1
        )
    }
}

/** Opens the page of a server on a tap and its menu on a long press. */
@Composable
private fun ServerLink(s: Server, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val view = LocalView.current
    val src = remember { MutableInteractionSource() }
    val sp = springy(src, true, 22.dp, 14.dp, .97f, .96f)
    Box(modifier, propagateMinConstraints = true) {
        content(sp.modifier.clip(sp.shape).combinedClickable(src, ripple(), onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = true }) { Nav.push(Screen.Detail(s.id)) })
        ServerMenu(s, menu) { menu = false }
    }
}

@Composable
private fun Servers(data: AppData, states: Map<String, ServerState>, modifier: Modifier) = Board(
    Icons.Default.Dns, homeSection("servers"), modifier = modifier,
    trailing = { SpringIconButton({ Nav.push(Screen.Edit(null)) }, tonal = true, spin = 90f) { Icon(Icons.Default.Add, tr("添加服务器", "Add server")) } }
) {
    if (data.servers.isEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = SIDE).padding(top = 14.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp)) {
        Text(tr("还没有服务器", "No servers yet"), style = MaterialTheme.typography.titleMedium)
        Text(tr("填写 SSH 地址即可开始监控，服务器上无需安装任何东西。", "Enter an SSH address to start. Nothing to install on the server."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        SpringButton({ Nav.push(Screen.Edit(null)) }, Modifier.fillMaxWidth(), burst = true) { Text(tr("添加服务器", "Add server")) }
    } else Tanks(data.servers, states)
}

/** Servers as tanks that are filled up to their CPU load. */
@Composable
fun Tanks(servers: List<Server>, states: Map<String, ServerState>) = BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
    val n = (maxWidth / 164.dp).toInt().coerceIn(1, 5)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        servers.chunked(n).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                row.forEach { s -> key(s.id) { Tank(s, states[s.id] ?: ServerState(), Modifier.weight(1f).fillMaxHeight()) } }
                repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tank(s: Server, st: ServerState, modifier: Modifier) = ServerLink(s, modifier) { m ->
    val cs = MaterialTheme.colorScheme
    val off = st.status == Status.OFFLINE
    val x = st.metrics.takeIf { !off }
    val (back, water) = tints(if (off) cs.error else artColor(s.id))
    val level by animateFloatAsState(if (x == null || st.history.isEmpty()) 0f else x.cpu / 100, Motion.slow(), label = "level")
    val a = s.alert
    val hot = x != null && a.enabled && (x.cpu >= a.cpu || x.mem >= a.mem || x.disk >= a.disk)
    Column(m.drawBehind { tank(level, back, water) }.heightIn(min = 124.dp).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(st.status)
            Text(state(st), Modifier.weight(1f).padding(start = 6.dp), color = cs.onSurface.copy(alpha = .8f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hot) Icon(Icons.Default.Warning, tr("超过告警线", "Above the alert level"), Modifier.size(16.dp), tint = cs.error)
        }
        Text(s.title, Modifier.padding(top = 2.dp), color = cs.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f).heightIn(min = 8.dp))
        if (off) Text(st.error.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else Row(verticalAlignment = Alignment.Bottom) {
            CapType { Text(if (x == null || st.history.isEmpty()) "–" else "${x.cpu.roundToInt()}%", Modifier.weight(1f), color = cs.onSurface, style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false) }
            if (x != null) Column(horizontalAlignment = Alignment.End) {
                Text(tr("内存 ", "RAM ") + "${x.mem.roundToInt()}%", color = cs.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(tr("磁盘 ", "Disk ") + "${x.disk.roundToInt()}%", color = cs.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

/** The CPU history of every server as a small tide chart. */
@Composable
private fun Tides(servers: List<Server>, states: Map<String, ServerState>, modifier: Modifier) {
    val with = servers.filter { states[it.id]?.history?.isNotEmpty() == true }
    val cs = MaterialTheme.colorScheme
    val avg = with.map { s -> states[s.id]!!.history.map { it.cpu }.average() }
    Board(Icons.Default.Waves, homeSection("heat"), tr("平均 CPU ", "Average CPU ") + percent(avg.average().toFloat()), modifier = modifier, badge = Color(0xFF17A2A2)) {
        with.forEachIndexed { k, s ->
            key(s.id) {
                val h = states[s.id]!!.history.takeLast(120)
                val c = artColor(s.id)
                val (back, water) = tints(c)
                ServerLink(s, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)) { m ->
                    Row(m.background(back).drawBehind {
                        val n = h.size
                        // the lower half belongs to the text
                        fun y(v: Float) = size.height * (.5f - .42f * (v / 100).coerceIn(0f, 1f))
                        val line = Path().apply { h.forEachIndexed { i, p -> val x = if (n == 1) 0f else size.width * i / (n - 1); if (i == 0) moveTo(x, y(p.cpu)) else lineTo(x, y(p.cpu)) }; if (n == 1) lineTo(size.width, y(h[0].cpu)) }
                        val body = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                        drawPath(body, water); drawPath(line, c, style = Stroke(2.5f.dp.toPx(), join = StrokeJoin.Round))
                    }.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.Bottom) {
                        Text(s.title, Modifier.weight(1f), color = cs.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(percent(avg[k].toFloat()), color = cs.onSurface, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolShelf(modifier: Modifier) = Board(
    Icons.Default.Handyman, homeSection("tools"), modifier = modifier, badge = Color(0xFF2E9E6B),
    trailing = { SpringIconButton({ Nav.stack.clear(); Nav.tab = 2 }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("全部工具", "All tools")) } }
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 12.dp), Arrangement.spacedBy(4.dp)) { tools().forEach { Buoy(it, Modifier.width(88.dp)) } }
}

@Composable
private fun Line(badge: @Composable () -> Unit, title: String, sub: String, value: String?, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().bouncy(onClick).padding(horizontal = SIDE, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val cs = MaterialTheme.colorScheme
    badge()
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (value != null) Text(value, style = MaterialTheme.typography.titleMedium) else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = cs.primary)
}

@Composable
private fun SessionList(modifier: Modifier) = Board(Icons.Default.Terminal, homeSection("sessions"), modifier = modifier, badge = Color(0xFF8E5BD6)) {
    Spacer(Modifier.height(6.dp))
    Sessions.list.forEach { t ->
        val sub = when (t.status) { Status.ONLINE -> tr("已连接", "Connected"); Status.OFFLINE -> tr("已断开", "Closed"); else -> tr("连接中", "Connecting") }
        Line({ Badge(Icons.Default.Terminal, artColor(t.server.id), artColor(t.server.id).ink()) }, t.server.title, sub, null) { Nav.resume(t) }
    }
}

@Composable
private fun Groups(data: AppData, modifier: Modifier) = Board(Icons.Default.Flag, homeSection("groups"), modifier = modifier, badge = Color(0xFFF2A541)) {
    Spacer(Modifier.height(6.dp))
    data.servers.filter { it.group.isNotBlank() }.groupBy { it.group }.forEach { (g, l) ->
        Line({ Monogram(g, artColor(g)) }, g, tr("${l.size} 台", if (l.size == 1) "1 server" else "${l.size} servers"), null) { Nav.push(Screen.Group(g)) }
    }
}

@Composable
fun GroupScreen(data: AppData, states: Map<String, ServerState>, name: String) {
    val sea = themeSea()
    val members = data.servers.filter { it.group == name }
    SeaPage(name, sea, true, stage = { Fleet(members, members, states, sea) }) {
        item { Board(Icons.Default.Dns, tr("服务器", "Servers")) { Tanks(members, states) } }
    }
}

private val PAPER = Color(0xFFFFEBC2)
private val WRITING = Color(0xFF4A2E12)

/** A handful of commands a day, each on a letter that came in a bottle; one tap copies it. */
@Composable
private fun Cards(modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val five = remember { val d = (System.currentTimeMillis() / 86_400_000L).toInt(); List(5) { LINUX_COMMANDS[(d * 5 + it) % LINUX_COMMANDS.size] } }
    val pager = rememberPagerState { five.size }
    val cs = MaterialTheme.colorScheme
    val dim = if (themeIsDark()) .16f else 0f
    Board(Icons.Default.AutoAwesome, homeSection("cards"), tr("每天五条，点按复制", "Five a day, tap to copy"), modifier = modifier, badge = Color(0xFFE4572E), trailing = {
        SpringIconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) { Icon(Icons.Default.ChevronLeft, tr("上一张", "Previous card")) }
        SpringIconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < five.lastIndex) { Icon(Icons.Default.ChevronRight, tr("下一张", "Next card")) }
    }) {
        val tall = 196.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        HorizontalPager(pager, Modifier.padding(top = 12.dp), contentPadding = PaddingValues(horizontal = 12.dp), pageSpacing = 8.dp) { i ->
            val e = five[i]
            val src = remember { MutableInteractionSource() }
            val sp = springy(src, true, 22.dp, 12.dp, .97f, .97f)
            Column(Modifier.fillMaxWidth().height(tall).then(sp.modifier).clip(sp.shape).combinedClickable(src, ripple()) { ctx.copy(e.example) }.drawBehind {
                drawRect(Brush.verticalGradient(listOf(lerp(PAPER, Color.Black, dim), lerp(Color(0xFFFFD898), Color.Black, dim))))
                // the tide has just left the bottle on the paper's edge
                val y = size.height - 30.dp.toPx()
                val w = Path().apply { moveTo(0f, y); var x = 0f; while (x < size.width) { x += 8f; lineTo(x, y + 4.dp.toPx() * sin(2 * PI * x / 90.dp.toPx()).toFloat()) }; lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                bottle(Offset(size.width - 66.dp.toPx(), y - 4.dp.toPx()))
                drawPath(w, Color(0xFF3FA7D6).copy(alpha = .55f))
            }.padding(18.dp)) {
                Text(tr(e.zh, e.en), color = WRITING, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(e.example, Modifier.padding(top = 8.dp), color = WRITING, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text(e.name, Modifier.padding(bottom = 22.dp), color = WRITING.copy(alpha = .75f), style = MaterialTheme.typography.titleSmall)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.Center) {
            five.indices.forEach { i ->
                val c by animateColorAsState(if (i == pager.currentPage) cs.primary else cs.primary.copy(alpha = .25f), Motion.effects(), label = "dot")
                Box(Modifier.padding(horizontal = 3.dp).size(7.dp).background(c, CircleShape))
            }
        }
    }
}

@Composable
private fun Procs(list: List<Pair<Server, Proc>>, modifier: Modifier) = Board(Icons.Default.LocalFireDepartment, homeSection("procs"), modifier = modifier, badge = Color(0xFFD6457A)) {
    Spacer(Modifier.height(6.dp))
    list.forEach { (s, p) -> Line({ Monogram(p.name, artColor(p.name)) }, p.name, s.title, "${p.cpu}%") { Nav.push(Screen.Detail(s.id)) } }
}

@Composable
private fun EditHome(data: AppData, close: () -> Unit) {
    // the fleet always comes first: it is the scene at the top
    val on = data.settings.home.filter { it in HOME_SECTIONS }.sortedBy { it != "active" }
    fun set(l: List<String>) = Store.settings { it.copy(home = l) }
    SpringDialog(close, { SpringTextButton(close) { Text(tr("完成", "Done")) } }, title = { Text(tr("编辑首页", "Edit home")) }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            (on + HOME_SECTIONS.filter { it !in on }).forEach { id ->
                val i = on.indexOf(id)
                key(id) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpringIconButton({ set(on.toMutableList().also { it.removeAt(i); it.add(i - 1, id) }) }, enabled = i > 0 && id != "active" && on[i - 1] != "active") { Icon(Icons.Default.ArrowUpward, tr("上移", "Move up")) }
                        Text(homeSection(id), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        // without its servers the home page would be a dead end
                        SpringSwitch(i >= 0 || id == "servers", { v -> set(if (!v) on - id else if (id == "active") listOf(id) + on else on + id) }, enabled = id != "servers")
                    }
                }
            }
        }
    }
}
