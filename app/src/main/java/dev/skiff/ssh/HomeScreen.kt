package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Sections that take half of the width when there is room for two columns. */
private val HALF = setOf("active", "servers", "cards", "procs")

fun homeSection(id: String) = when (id) {
    "active" -> tr("动态", "Activity"); "servers" -> tr("我的服务器", "My Servers"); "heat" -> tr("近期负载", "Recent load"); "tools" -> tr("工具箱", "Toolbox")
    "cards" -> tr("命令卡片", "Command cards"); "procs" -> tr("占用最高", "Busiest processes"); "sessions" -> tr("终端会话", "Terminal sessions"); else -> tr("分组", "Groups")
}

@Composable
fun HomeScreen(data: AppData, states: Map<String, ServerState>) {
    var editing by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val procs = remember(states) { data.servers.flatMap { s -> states[s.id]?.metrics?.procs.orEmpty().take(8).map { s to it } }.filter { it.second.cpu > 0f }.sortedByDescending { it.second.cpu }.take(8) }
    fun has(id: String) = when (id) {
        "active", "servers" -> true
        "heat" -> data.servers.any { states[it.id]?.history?.isNotEmpty() == true }
        "procs" -> procs.isNotEmpty()
        "sessions" -> Sessions.list.isNotEmpty()
        "groups" -> data.servers.any { it.group.isNotBlank() }
        else -> true
    }
    val order = data.settings.home.filter { it in HOME_SECTIONS }.let { if ("servers" in it) it else listOf("servers") + it }.filter(::has).filter { it != "active" || data.servers.isNotEmpty() }

    @Composable
    fun section(id: String, columns: Int) = Column(Modifier.fillMaxWidth()) {
        when (id) {
            "active" -> { Heading(homeSection(id)); Activity(data, states) }
            "servers" -> Servers(data, states, columns)
            "heat" -> { Heading(homeSection(id)); Heat(data, states) }
            "tools" -> { Heading(homeSection(id)); ToolShelf() }
            "cards" -> Cards()
            "procs" -> { Heading(homeSection(id)); Procs(procs, states) }
            "sessions" -> { Heading(homeSection(id)); SessionShelf(states) }
            "groups" -> { Heading(homeSection(id)); GroupShelf(data) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val two = maxWidth >= 600.dp
        LazyColumn(
            Modifier.fillMaxSize().melt(topInset() + 2.dp) { list.firstVisibleItemScrollOffset * .35f }, list,
            PaddingValues(18.dp, topInset() + 8.dp, 18.dp, barSpace() + 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item("title") {
                BigTitle(tr("首页", "Home")) {
                    SpringIconButton({ Nav.stack.clear(); Nav.tab = 3 }, Modifier.size(48.dp), spin = 90f) { Icon(Icons.Default.Settings, tr("设置", "Settings"), tint = MaterialTheme.colorScheme.primary) }
                }
            }
            item("body") {
                AnimatedContent(two, transitionSpec = { fadeIn(Motion.default()) togetherWith fadeOut(Motion.effects()) }, label = "columns") { pair ->
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        var i = 0
                        while (i < order.size) {
                            val a = order[i]
                            val b = order.getOrNull(i + 1)
                            key(a) {
                                if (pair && a in HALF && b in HALF) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                    Box(Modifier.weight(1f)) { section(a, 3) }
                                    Box(Modifier.weight(1f)) { section(b!!, 3) }
                                } else section(a, if (pair) 6 else 3)
                            }
                            i += if (pair && a in HALF && b in HALF) 2 else 1
                        }
                    }
                }
            }
            item("edit") {
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    SpringTextButton({ editing = true }) { Icon(Icons.Default.Edit, null, Modifier.size(16.dp)); Text(tr("  编辑首页", "  Edit home")) }
                }
            }
        }
    }
    if (editing) EditHome(data) { editing = false }
}

@Composable
private fun Heading(t: String, trailing: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(t, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    trailing()
}

/** Card surface in the colour of the server, or red when it is down. */
@Composable
private fun tint(s: Server, st: ServerState): Color {
    val cs = MaterialTheme.colorScheme
    val c by animateColorAsState(if (st.status == Status.OFFLINE) cs.errorContainer else lerp(cardTint(), artColor(s.id), .3f), Motion.effects(), label = "tint")
    return c
}

/** Grows with its text: a fixed height cuts off the last line when the phone uses larger or taller type. */
@Composable
private fun ServerSurface(s: Server, color: Color, modifier: Modifier, corner: Dp = 20.dp, content: @Composable (Boolean) -> Unit) {
    val src = remember { MutableInteractionSource() }
    val sp = springy(src, true, corner, corner / 2, .97f, .96f)
    var menu by remember { mutableStateOf(false) }
    val view = LocalView.current
    Box(modifier, propagateMinConstraints = true) {
        Box(Modifier.fillMaxSize().then(sp.modifier).clip(sp.shape).background(color)
            .combinedClickable(src, ripple(), onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); menu = true }) { Nav.push(Screen.Detail(s.id)) }, propagateMinConstraints = true) { content(held(src)) }
        ServerMenu(s, menu) { menu = false }
    }
}

private fun when_(st: ServerState) = when (st.status) {
    Status.OFFLINE -> tr("离线", "Offline")
    Status.CONNECTING -> tr("连接中", "Connecting")
    else -> st.metrics?.let { tr("已运行 ", "Up ") + uptime(it.uptimeSec) } ?: tr("在线", "Online")
}

/** Up to three servers that deserve attention first, plus a one-line summary. */
@Composable
private fun Activity(data: AppData, states: Map<String, ServerState>) {
    fun st(s: Server) = states[s.id] ?: ServerState()
    // ranked by load once, not on every reading: cards that trade places under a finger open the wrong server
    val offline = data.servers.filter { st(it).status == Status.OFFLINE }.map { it.id }
    val loaded = data.servers.all { st(it).metrics != null || it.id in offline }
    val order = remember(data.servers.map { it.id }, offline, loaded) {
        data.servers.sortedByDescending { s -> val x = st(s); if (x.status == Status.OFFLINE) 1000 else x.metrics?.let { (maxOf(it.cpu, it.mem, it.disk) / 25).toInt() } ?: -1 }.map { it.id }
    }
    val top = order.take(3).mapNotNull { id -> data.servers.find { it.id == id } }
    val on = data.servers.count { st(it).status == Status.ONLINE }
    val off = data.servers.count { st(it).status == Status.OFFLINE }
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        top.getOrNull(0)?.let { s ->
            val x = st(s)
            ServerSurface(s, tint(s, x), Modifier.fillMaxWidth().heightIn(min = 116.dp).appear(0)) { p ->
                Row(Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeArt(artShape(s.id), artColor(s.id), 86.dp, pressed = p) { Cover(s, x, Modifier.fillMaxSize()) }
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        Text(when_(x), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                        Text(s.title, Modifier.basicMarquee(iterations = 2).padding(vertical = 2.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        if (x.status == Status.OFFLINE) Text(x.error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = cs.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        else {
                            Text(x.info?.os.orEmpty(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            x.metrics?.let { Facts("${it.cpu.toInt()}%" to "CPU", "${it.mem.toInt()}%" to tr("内存", "RAM"), "${it.disk.toInt()}%" to tr("磁盘", "disk")) }
                        }
                    }
                }
            }
        }
        if (top.size > 1) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            top.getOrNull(2)?.let { s ->
                val x = st(s)
                ServerSurface(s, tint(s, x), Modifier.weight(1f).fillMaxHeight().heightIn(min = 108.dp).appear(1)) { _ ->
                    Column(Modifier.fillMaxSize().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cover(s, x, Modifier.size(40.dp).clip(CircleShape))
                            Text(when_(x), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 2)
                        }
                        Spacer(Modifier.weight(1f))
                        Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            top[1].let { s ->
                val x = st(s)
                ServerSurface(s, tint(s, x), Modifier.weight(2f).fillMaxHeight().heightIn(min = 108.dp).appear(2)) { p ->
                    Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ShapeArt(artShape(s.id), artColor(s.id), 70.dp, pressed = p) { Cover(s, x, Modifier.fillMaxSize()) }
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(when_(x), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                            Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(x.metrics?.let { "${tr("负载", "Load")} ${it.load.substringBefore(' ')}" } ?: x.info?.os.orEmpty(), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).appear(3).clip(CircleShape).background(if (off > 0) cs.errorContainer else lerp(cardTint(), accents().teal, .16f)).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (off > 0) tr("$off 台离线", "$off offline") else tr("$on 台在线", "$on online"), style = MaterialTheme.typography.labelLarge, color = if (off > 0) cs.onErrorContainer else cs.onSurface)
            Text(tr("  共 ${data.servers.size} 台", "  of ${data.servers.size}"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            data.servers.sumOf { st(it).metrics?.rxRate ?: 0.0 }.let { Text("↓ ${bytes(it)}/s", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant) }
        }
    }
}

/** Bold numbers with quieter units: "34% CPU  61% RAM". */
@Composable
fun Facts(vararg f: Pair<String, String>, modifier: Modifier = Modifier) {
    val quiet = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f)
    Text(buildAnnotatedString {
        f.forEachIndexed { i, (v, u) -> if (i > 0) append("   "); append(v); withStyle(SpanStyle(quiet)) { append(" $u") } }
    }, modifier, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Servers(data: AppData, states: Map<String, ServerState>, columns: Int) {
    Heading(homeSection("servers")) {
        SpringIconButton({ Nav.push(Screen.Edit(null)) }, tonal = true, spin = 90f) { Icon(Icons.Default.Add, tr("添加服务器", "Add server")) }
    }
    if (data.servers.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        ShapeArt(Clover, artColor("skiff"), 120.dp, Modifier.appear(0)) { IconCover(Icons.Default.Dns, artColor("skiff")) }
        Text(tr("还没有服务器", "No servers yet"), style = MaterialTheme.typography.titleLarge)
        Text(tr("填写 SSH 地址即可开始监控，服务器上无需安装任何东西。", "Enter an SSH address to start. Nothing to install on the server."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        SpringButton({ Nav.push(Screen.Edit(null)) }, burst = true) { Text(tr("添加服务器", "Add server")) }
    } else ServerGrid(data.servers, states, columns)
}

@Composable
private fun ServerGrid(servers: List<Server>, states: Map<String, ServerState>, columns: Int) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    servers.chunked(columns).forEachIndexed { r, row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEachIndexed { c, s -> key(s.id) { ServerTile(s, states[s.id] ?: ServerState(), Modifier.weight(1f).appear(r * columns + c)) } }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Shape art with two lines below; used for servers, tools, sessions and groups alike. */
@Composable
fun ArtTile(title: String, sub: String?, modifier: Modifier, subColor: Color = MaterialTheme.colorScheme.onSurfaceVariant, onLong: (() -> Unit)? = null, onClick: () -> Unit, art: @Composable (Dp, Boolean) -> Unit) {
    val src = remember { MutableInteractionSource() }
    val p = held(src)
    val view = LocalView.current
    BoxWithConstraints(modifier.combinedClickable(src, null, onLongClick = onLong?.let { { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); it() } }) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }) {
        val size = minOf(maxWidth, 104.dp)
        Column {
            art(size, p)
            Text(title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.labelSmall, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ServerTile(s: Server, st: ServerState, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val sub = when (st.status) { Status.ONLINE -> st.metrics?.let { tr("内存 ${it.mem.toInt()}%", "RAM ${it.mem.toInt()}%") } ?: tr("在线", "Online"); Status.OFFLINE -> tr("离线", "Offline"); else -> tr("连接中", "Connecting") }
    Box(modifier) {
        ArtTile(s.title, sub, Modifier.fillMaxWidth(), if (st.status == Status.OFFLINE) cs.error else cs.onSurfaceVariant, { menu = true }, { Nav.push(Screen.Detail(s.id)) }) { size, p ->
            ShapeArt(artShape(s.id), artColor(s.id), size, pressed = p) { Cover(s, st, Modifier.fillMaxSize()) }
        }
        ServerMenu(s, menu) { menu = false }
    }
}

/** Eight averaged slices of the recent CPU history per server. */
@Composable
private fun Heat(data: AppData, states: Map<String, ServerState>) {
    val cs = MaterialTheme.colorScheme
    val with = data.servers.filter { states[it.id]?.history?.isNotEmpty() == true }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        with.forEach { s ->
            val h = states[s.id]!!.history
            val bin = (h.size + 7) / 8
            val v = h.reversed().chunked(bin.coerceAtLeast(1)).map { c -> c.map { it.cpu }.average().toFloat() }.reversed()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                for (r in 0..1) Row(Modifier.padding(bottom = 3.dp), Arrangement.spacedBy(3.dp)) {
                    for (c in 0..3) {
                        val x = v.getOrNull(r * 4 + c - (8 - v.size))
                        val col by animateColorAsState(if (x == null) cs.onSurface.copy(alpha = .07f) else lerp(cardTint(), accents().plum, (x / 60f).coerceIn(.08f, 1f)), Motion.effects(), label = "heat")
                        Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(col))
                    }
                }
                Text(s.title, Modifier.widthIn(max = 90.dp).padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val avg = with.mapNotNull { states[it.id]?.metrics?.cpu }.average()
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text("${if (avg.isNaN()) 0 else avg.toInt()}%", style = MaterialTheme.typography.headlineSmall)
        Text(tr("  平均 CPU", "  average CPU"), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun Shelf(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp), content = content)

@Composable
private fun ToolShelf() = Shelf {
    tools().forEach { t -> ArtTile(t.title, null, Modifier.width(84.dp), onClick = { Nav.push(Screen.Tool(t.key)) }) { size, p -> ToolArt(t, size, p) } }
}

@Composable
private fun SessionShelf(states: Map<String, ServerState>) = Shelf {
    Sessions.list.forEach { t ->
        val sub = when (t.status) { Status.ONLINE -> tr("已连接", "Connected"); Status.OFFLINE -> tr("已断开", "Closed"); else -> tr("连接中", "Connecting") }
        ArtTile(t.server.title, sub, Modifier.width(84.dp), onClick = { Sessions.current = t; Nav.stack.clear(); Nav.tab = 1 }) { size, p ->
            ShapeArt(artShape(t.server.id), artColor(t.server.id), size, pressed = p) { IconCover(Icons.Default.Terminal, artColor(t.server.id)) }
        }
    }
}

@Composable
private fun GroupShelf(data: AppData) = Shelf {
    data.servers.filter { it.group.isNotBlank() }.groupBy { it.group }.forEach { (g, l) ->
        ArtTile(g, tr("${l.size} 台", if (l.size == 1) "1 server" else "${l.size} servers"), Modifier.width(84.dp), onClick = { Nav.push(Screen.Group(g)) }) { size, p ->
            ShapeArt(Arch, artColor(g), size, pressed = p) { IconCover(Icons.Default.Folder, artColor(g)) }
        }
    }
}

@Composable
fun GroupScreen(data: AppData, states: Map<String, ServerState>, name: String) = Page(name) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val n = if (maxWidth > 560.dp) 5 else 3
        Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) { ServerGrid(data.servers.filter { it.group == name }, states, n) }
    }
}

/** A handful of commands a day, one tap to copy. */
@Composable
private fun Cards() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val five = remember { val d = (System.currentTimeMillis() / 86_400_000L).toInt(); List(5) { LINUX_COMMANDS[(d * 5 + it) % LINUX_COMMANDS.size] } }
    val pager = rememberPagerState { five.size }
    val cs = MaterialTheme.colorScheme
    Heading(homeSection("cards")) {
        five.indices.forEach { i ->
            val c by animateColorAsState(if (i == pager.currentPage) cs.primary else cs.primary.copy(alpha = .25f), Motion.effects(), label = "dot")
            Box(Modifier.padding(horizontal = 3.dp).size(6.dp).background(c, CircleShape))
        }
        SpringIconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) { Icon(Icons.Default.ChevronLeft, tr("上一张", "Previous card")) }
        SpringIconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < five.lastIndex) { Icon(Icons.Default.ChevronRight, tr("下一张", "Next card")) }
    }
    val tall = 212.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    HorizontalPager(pager, pageSpacing = 10.dp) { i ->
        val e = five[i]
        val c = artColor(e.name)
        SpringCard({ ctx.copy(e.example) }, Modifier.fillMaxWidth().height(tall), 22.dp) {
            Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(lerp(cardTint(), c, .28f), lerp(cardTint(), accents().plum, .34f)))).padding(20.dp)) {
                Text(tr(e.zh, e.en), style = MaterialTheme.typography.titleLarge, maxLines = 2)
                Text(e.example, Modifier.padding(top = 10.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text(e.name, style = MaterialTheme.typography.titleSmall)
                Text(tr("点按复制", "Tap to copy"), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Procs(list: List<Pair<Server, Proc>>, states: Map<String, ServerState>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    list.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (s, p) ->
                Row(Modifier.weight(1f).bouncy { Nav.push(Screen.Detail(s.id)) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(s, states[s.id] ?: ServerState(), Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(p.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("CPU ${p.cpu}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun EditHome(data: AppData, close: () -> Unit) {
    val on = data.settings.home.filter { it in HOME_SECTIONS }
    fun set(l: List<String>) = Store.settings { it.copy(home = l) }
    SpringDialog(close, { SpringTextButton(close) { Text(tr("完成", "Done")) } }, title = { Text(tr("编辑首页", "Edit home")) }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            (on + HOME_SECTIONS.filter { it !in on }).forEach { id ->
                val i = on.indexOf(id)
                key(id) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpringIconButton({ set(on.toMutableList().also { it.removeAt(i); it.add(i - 1, id) }) }, enabled = i > 0) { Icon(Icons.Default.ArrowUpward, tr("上移", "Move up")) }
                        Text(homeSection(id), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        // without its servers the home page would be a dead end
                        SpringSwitch(i >= 0 || id == "servers", { v -> set(if (v) on + id else on - id) }, enabled = id != "servers")
                    }
                }
            }
        }
    }
}
