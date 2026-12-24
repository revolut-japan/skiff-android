package dev.skiff.ssh

import kotlin.math.sin
import kotlin.math.PI
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun Context.copy(t: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("skiff", t))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this, tr("已复制", "Copied"), Toast.LENGTH_SHORT).show()
}

@Composable
fun TerminalScreen(data: AppData, states: Map<String, ServerState>) {
    val cur = Sessions.current
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    var hit by remember { mutableStateOf<Hit?>(null) }
    var sel by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<TerminalView?>(null) }
    if (cur == null) { SessionPicker(data, states); return }
    val sea = pageSea(DISK)
    Box(Modifier.fillMaxSize().background(sea.sand)) {
        Sky(listOf(sea), { 0f }, true, topInset() + 24.dp, Modifier.fillMaxSize(), noon = .55f)
        Submerged(sea) {
            val cs = MaterialTheme.colorScheme
            val dark = sea.night
            val term = if (sea.abyss == Color.Black) Color.Black else card()
            val colors = remember(cs, dark) { TermColors(cs.onSurface.toArgb(), term.toArgb(), cs.primary.toArgb(), cs.primaryContainer.toArgb(), cs.primary.toArgb(), dark) }
            Column(Modifier.fillMaxSize().windowInsetsPadding(screenInsets.only(WindowInsetsSides.Top)).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))) {
                CompositionLocalProvider(LocalContentColor provides sea.ink) { Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackButton(sea.ink) { Nav.tab = 0 }
                    Text(cur.server.title, Modifier.weight(1f).padding(horizontal = 8.dp), color = sea.ink, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sel != null) SpringIconButton({ ctx.copy(sel!!); view?.clearSelection() }) { Icon(Icons.Default.ContentCopy, tr("复制", "Copy")) }
                    SpringIconButton({
                        ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.let { cur.paste(it.toString()) }
                    }) { Icon(Icons.Default.ContentPaste, tr("粘贴", "Paste")) }
                    if (cur.status == Status.OFFLINE) SpringIconButton({ cur.connect() }, spin = 360f) { Icon(Icons.Default.Refresh, tr("重连", "Reconnect")) }
                    SpringIconButton({ Sessions.close(cur) }) { Icon(Icons.Default.LinkOff, tr("关闭会话", "Close session"), tint = cs.error) }
                    Box {
                        SpringIconButton({ pick = true }) { Icon(Icons.Default.Add, tr("新会话", "New session")) }
                        DropdownMenu(pick, { pick = false }) {
                            data.servers.forEach { s -> DropdownMenuItem({ Text(s.title) }, { pick = false; Sessions.open(s) }) }
                            if (data.servers.isEmpty()) DropdownMenuItem({ Text(tr("请先添加服务器", "Add a server first")) }, { pick = false; Nav.push(Screen.Edit(null)) })
                        }
                    }
                } }
                if (Sessions.list.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Sessions.list.forEachIndexed { i, s -> SpringChip(s === cur, { Sessions.current = s }, { Text("${i + 1} ${s.server.title}") }) }
                }
                Stage(sea, true, 16.dp, 10.dp, scene = {})
                Column(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(listOf(sea.deep, sea.sand)))) {
                    Submerged(sea, true) {
                        if (cur.status == Status.CONNECTING) WavyLine(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        cur.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    }
                    AndroidView(
                        { TerminalView(it).also { v -> view = v } },
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(22.dp)),
                        update = { v ->
                            v.onHit = { hit = it }
                            v.onSelected = { sel = it }
                            v.style(colors, data.settings.termFont)
                            v.bind(cur)
                        }
                    )
                    Submerged(sea, true) { KeyBar(cur) }
                }
            }
        }
    }
    hit?.let { LensSheet(it) { hit = null } }
}

@Composable
private fun SessionPicker(data: AppData, states: Map<String, ServerState>) {
    val sea = pageSea(DISK)
    val on = data.servers.count { states[it.id]?.status == Status.ONLINE }
    SeaPage(tr("终端", "Terminal"), sea, false, stage = {
        Stage(sea, true, 252.dp, 58.dp, scene = { w -> lighthouse(Offset(size.width - 78.dp.toPx(), w.y), w.t, sea.night) }) {
            if (data.servers.isEmpty()) Words(sea, tr("还没有服务器", "No servers yet"), tr("请先添加", "Add one first"))
            else Words(sea, tr("选择服务器打开终端", "Pick a server to open a terminal"), tr("$on 台可连接", "$on ready"), tr("共 ${data.servers.size} 台", "${data.servers.size} in total"))
        }
    }) {
        if (data.servers.isEmpty()) item {
            Board(Icons.Default.Dns, tr("添加服务器", "Add server"), tr("填好 SSH 地址就能打开终端", "All it takes is an SSH address"), onClick = { Nav.push(Screen.Edit(null)) }, trailing = { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary) })
        }
        itemsIndexed(data.servers, key = { _, s -> s.id }) { i, s ->
            Board(
                Icons.Default.Terminal, s.title, when (states[s.id]?.status) { Status.ONLINE -> tr("在线", "Online") + (states[s.id]?.latencyMs?.let { " · $it ms" } ?: ""); Status.OFFLINE -> tr("离线", "Offline"); else -> tr("连接中", "Connecting") },
                { SpringButton({ Nav.terminal(s) }, burst = true) { Text(tr("连接", "Connect")) } }, { Nav.terminal(s) }, Modifier.appear(i), artColor(s.id)
            ) { Prompt("ssh " + (if (s.port == 22) "" else "-p ${s.port} ") + "${s.user}@${s.host}") }
        }
    }
}

/** A small terminal window showing the command that is about to run. */
@Composable
private fun Prompt(cmd: String) {
    val blink = rememberClock(1100)
    Column(Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF14181D)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf(0xFFFF5F57, 0xFFFEBC2E, 0xFF28C840).forEach { Box(Modifier.size(8.dp).background(Color(it), CircleShape)) } }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(buildAnnotatedString { withStyle(SpanStyle(Color(0xFF7EE787))) { append("$ ") }; append(cmd) }, Modifier.weight(1f, false), color = Color(0xFFE6EDF3), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.padding(start = 6.dp).size(8.dp, 16.dp).graphicsLayer { alpha = if (blink.value < .55f) 1f else 0f }.background(Color(0xFF7EE787)))
        }
    }
}

@Composable
private fun KeyBar(s: TermSession) {
    fun k(t: String, on: Boolean = false, f: () -> Unit) = Triple(t, on, f)
    KeyRow(
        listOf(
            k("Tab") { s.send("\t") }, k("Esc") { s.send("\u001b") }, k("Ctrl", s.ctrl) { s.ctrl = !s.ctrl }, k("Alt", s.alt) { s.alt = !s.alt }, k("^C") { s.send("\u0003") },
            k("↑") { s.arrow('A') }, k("↓") { s.arrow('B') }, k("←") { s.arrow('D') }, k("→") { s.arrow('C') },
            k("/") { s.type("/") }, k("-") { s.type("-") }, k("|") { s.type("|") }, k("~") { s.type("~") },
            k("Home") { s.arrow('H') }, k("End") { s.arrow('F') }, k("PgUp") { s.send("\u001b[5~") }, k("PgDn") { s.send("\u001b[6~") }, k("^D") { s.send("\u0004") }, k("^Z") { s.send("\u001a") },
        ), Modifier.horizontalScroll(rememberScrollState()).padding(8.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LensSheet(h: Hit, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var out by remember(h) { mutableStateOf<String?>(null) }
    var busy by remember(h) { mutableStateOf(false) }
    fun run(f: () -> String) {
        busy = true; out = null
        scope.launch {
            out = withContext(Dispatchers.IO) { runCatching(f).getOrElse { SshLink.explain(it) } }
            busy = false
        }
    }
    ModalBottomSheet(dismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text(h.value, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, maxLines = 3, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val host = Lens.host(h)
                SpringAssistChip({ ctx.copy(h.value) }, { Text(tr("复制", "Copy")) })
                if (h.kind == Kind.URL) SpringAssistChip({ runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.value))) } }, { Text(tr("浏览器打开", "Open")) })
                if (h.kind == Kind.DOMAIN || h.kind == Kind.URL) {
                    SpringAssistChip({ run { Net.dns(host) } }, { Text("DNS") }, enabled = !busy)
                    SpringAssistChip({ run { Net.tls(host) } }, { Text(tr("TLS 证书", "TLS certificate")) }, enabled = !busy)
                }
                if (h.kind == Kind.IP) SpringAssistChip({ run { Net.ip(h.value) } }, { Text(tr("IP 归属", "IP lookup")) }, enabled = !busy)
                if (h.kind != Kind.PERM) SpringAssistChip({ run { Net.whois(host) } }, { Text("WHOIS") }, enabled = !busy)
            }
            if (h.kind == Kind.PERM) KV(tr("八进制", "Octal"), Perm.octal(h.value).orEmpty())
            if (busy) WavyLine()
            out?.let { Output(it) }
            Text(tr("相关命令（点按复制，不会自动执行）", "Related commands (tap to copy; nothing runs)"), style = MaterialTheme.typography.labelLarge)
            Lens.commands(h).forEach { c ->
                Surface(Modifier.fillMaxWidth().bouncy { ctx.copy(c) }, RoundedCornerShape(12.dp), MaterialTheme.colorScheme.surfaceContainerHighest) {
                    Text(c, Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun Output(t: String) = Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainerHighest) {
    SelectionContainer { Text(t, Modifier.padding(14.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
}

// ---- docker ----
private class Container(val id: String, val name: String, val image: String, val state: String, val status: String, val ports: String)

private const val DOCKER = "D=docker; docker ps >/dev/null 2>&1 || D='sudo -n docker'; "

@Composable
fun DockerScreen(data: AppData, id: String) {
    val s = data.servers.find { it.id == id } ?: return
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Container>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var stopping by remember { mutableStateOf<Pair<Container, String>?>(null) }

    suspend fun load() {
        try {
            val out = Monitor.withLink(id) {
                it.script("command -v docker >/dev/null 2>&1 || { echo NODOCKER; exit 0; }\n$DOCKER\n\$D ps -a --format '{{.ID}}\t{{.Names}}\t{{.Image}}\t{{.State}}\t{{.Status}}\t{{.Ports}}' 2>&1 && echo DONE")
            }.trim().lines()
            if (out.last() != "DONE") {
                error = if (out.last() == "NODOCKER") tr("这台服务器没有安装 Docker", "Docker is not installed on this server") else out.last()
                list = null
            } else {
                error = null
                list = out.dropLast(1).map { it.split('\t') }.filter { it.size >= 5 }.map { Container(it[0], it[1], it[2], it[3], it[4], it.getOrElse(5) { "" }) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = SshLink.explain(e) }
    }
    fun act(c: Container, verb: String) {
        busy = c.id
        scope.launch {
            try {
                val o = Monitor.withLink(id) { it.exec("sh", "$DOCKER\n\$D $verb ${c.id} 2>&1 && echo DONE\n", 60_000) }.trim()
                load()
                if (!o.endsWith("DONE")) error = o
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = SshLink.explain(e) }
            busy = null
        }
    }
    LaunchedEffect(id) { while (true) { load(); delay(8000) } }
    val sea = pageSea(CPU)
    val boxes = list.orEmpty().sortedByDescending { it.state == "running" }
    val up = boxes.count { it.state == "running" }
    fun paint(c: Container) = CARGO[boxes.indexOf(c).coerceAtLeast(0) % CARGO.size]
    SeaPage("Docker · ${s.title}", sea, true, actions = { SpringIconButton({ scope.launch { load() } }, spin = 360f) { Icon(Icons.Default.Refresh, tr("刷新", "Refresh"), tint = sea.ink) } }, stage = {
        Stage(sea, true, 256.dp, 60.dp, scene = { w -> cargo(Offset(size.width - 118.dp.toPx(), w.y), 1.2f * sin(2 * PI * w.t).toFloat(), boxes.map { if (it.state == "running") paint(it) else Color(0xFFA6AEB8) }, sea.night) }) {
            if (list == null) Words(sea, "Docker", if (error == null) tr("正在清点", "Counting") else tr("看不到容器", "Out of sight"))
            else Words(sea, tr("容器", "Containers"), if (boxes.isEmpty()) tr("没有容器", "None") else tr("$up 个运行中", "$up running"), if (boxes.isEmpty()) "" else tr("共 ${boxes.size} 个", "${boxes.size} in total"))
        }
    }) {
        if (list == null && error == null) item { Submerged(sea, true) { WavyLine(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) } }
        error?.let { e -> item { Board(Icons.Default.ErrorOutline, tr("出错了", "Something went wrong"), e, badge = MaterialTheme.colorScheme.error) } }
        items(boxes, key = { it.id }) { c ->
            val on = c.state == "running"
            Board(Icons.Default.ViewInAr, c.name, c.image, modifier = Modifier.animateItem(), badge = if (on) paint(c) else Color(0xFF87909B)) {
                Row(Modifier.padding(start = SIDE, end = SIDE, top = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(if (on) ONLINE else Color(0xFF9AA3AD), CircleShape))
                    Text(c.status, style = MaterialTheme.typography.labelLarge)
                }
                if (c.ports.isNotBlank()) FlowRow(Modifier.padding(start = SIDE, end = SIDE, top = 8.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
                    c.ports.split(", ").forEach { Text(it, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 12.dp, vertical = 5.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
                if (busy == c.id) WavyLine(Modifier.padding(start = SIDE, end = SIDE, top = 10.dp))
                Row(Modifier.padding(start = 10.dp, end = SIDE, top = 8.dp), Arrangement.spacedBy(2.dp)) {
                    if (on) {
                        SpringTextButton({ stopping = c to "stop" }, enabled = busy == null) { Text(tr("停止", "Stop"), color = MaterialTheme.colorScheme.error) }
                        SpringTextButton({ stopping = c to "restart" }, enabled = busy == null) { Text(tr("重启", "Restart")) }
                    } else SpringTextButton({ act(c, "start") }, enabled = busy == null) { Text(tr("启动", "Start")) }
                    Spacer(Modifier.weight(1f))
                    SpringTonalButton({ Nav.push(Screen.Logs(id, c.id, c.name)) }) { Text(tr("日志", "Logs")) }
                }
            }
        }
    }
    stopping?.let { (c, v) ->
        Confirm(if (v == "stop") tr("停止 ${c.name}？", "Stop ${c.name}?") else tr("重启 ${c.name}？", "Restart ${c.name}?"), tr("容器里的服务会中断。", "Its service will be interrupted."), { stopping = null }) { act(c, v) }
    }
}

private val ANSI = Regex("\u001b\\[[0-9;?]*[ -/]*[@-~]|\u001b\\][^\u0007]*\u0007|\r")

@Composable
fun LogsScreen(s: Screen.Logs) {
    val lines = remember { mutableStateListOf<Pair<Long, String>>() }
    var error by remember { mutableStateOf<String?>(null) }
    var hit by remember { mutableStateOf<Hit?>(null) }
    var follow by remember { mutableStateOf(true) }
    val state = rememberLazyListState()
    DisposableEffect(s) {
        val box = java.util.concurrent.atomic.AtomicReference<SshLink?>()
        val job = appScope.launch(Dispatchers.IO) {
            var l: SshLink? = null
            try {
                val server = Store.now.servers.find { it.id == s.id } ?: return@launch
                l = SshLink.open(server)
                box.set(l)
                require(s.container.all { it.isLetterOrDigit() })
                val (_, ins) = l.follow("sh -c \"docker ps >/dev/null 2>&1 && exec docker logs --tail 500 -f ${s.container} 2>&1 || exec sudo -n docker logs --tail 500 -f ${s.container} 2>&1\"")
                val r = ins.bufferedReader()
                var n = 0L
                while (true) {
                    val batch = ArrayList<Pair<Long, String>>()
                    batch += n++ to (r.readLine() ?: break).replace(ANSI, "")
                    while (batch.size < 500 && ins.available() > 0) batch += n++ to (r.readLine() ?: break).replace(ANSI, "")
                    withContext(Dispatchers.Main) {
                        lines += batch
                        if (lines.size > 5000) lines.removeRange(0, lines.size - 4000)
                    }
                }
                withContext(Dispatchers.Main) { error = tr("日志流已结束", "Log stream ended") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { error = SshLink.explain(e) }
            } finally { l?.close() }
        }
        onDispose { job.cancel(); appScope.launch(Dispatchers.IO) { box.get()?.close() } }
    }
    LaunchedEffect(lines.lastOrNull()?.first, follow) { if (follow && lines.isNotEmpty()) state.scrollToItem(lines.size - 1) }
    LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) follow = !state.canScrollForward }
    Page(s.name, pageSea(CPU), actions = { SpringIconButton({ follow = !follow }) { MorphIcon(if (follow) Icons.Default.VerticalAlignBottom else Icons.Default.SwapVert, tr("自动滚动", "Follow")) } }) {
        Column {
            error?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), color = MaterialTheme.colorScheme.error) }
            LazyColumn(state = state, contentPadding = PaddingValues(14.dp)) {
                items(lines, key = { it.first }) { (_, t) -> LogLine(t) { hit = it } }
            }
        }
    }
    hit?.let { LensSheet(it) { hit = null } }
}

@Composable
private fun LogLine(t: String, onHit: (Hit) -> Unit) {
    val link = MaterialTheme.colorScheme.primary
    val a = remember(t, link) {
        buildAnnotatedString {
            var p = 0
            for (h in Lens.find(t.take(2000))) {
                append(t.substring(p, h.start))
                withLink(LinkAnnotation.Clickable("lens", TextLinkStyles(SpanStyle(link, textDecoration = TextDecoration.Underline))) { onHit(h) }) { append(h.value) }
                p = h.end
            }
            append(t.substring(p))
        }
    }
    val c = when {
        Regex("(?i)\\b(error|fatal|panic|fail(ed)?)\\b").containsMatchIn(t) -> MaterialTheme.colorScheme.error
        Regex("(?i)\\bwarn(ing)?\\b").containsMatchIn(t) -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(a, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, color = c)
}
