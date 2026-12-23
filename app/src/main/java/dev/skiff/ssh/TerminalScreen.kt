package dev.skiff.ssh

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
fun TerminalScreen(data: AppData) {
    val cur = Sessions.current
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    var hit by remember { mutableStateOf<Hit?>(null) }
    var sel by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<TerminalView?>(null) }
    val cs = MaterialTheme.colorScheme
    val dark = isDark(data.settings)
    val colors = remember(cs, dark) { TermColors(cs.onSurface.toArgb(), cs.surfaceContainerLow.toArgb(), cs.primary.toArgb(), cs.primaryContainer.toArgb(), cs.primary.toArgb(), dark) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(cur?.server?.title ?: tr("终端", "Terminal"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sel != null) IconButton({ ctx.copy(sel!!); view?.clearSelection() }) { Icon(Icons.Default.ContentCopy, tr("复制", "Copy")) }
            if (cur != null) {
                IconButton({
                    ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.let { cur.paste(it.toString()) }
                }) { Icon(Icons.Default.ContentPaste, tr("粘贴", "Paste")) }
                if (cur.status == Status.OFFLINE) IconButton({ cur.connect() }) { Icon(Icons.Default.Refresh, tr("重连", "Reconnect")) }
                IconButton({ Sessions.close(cur) }) { Icon(Icons.Default.LinkOff, tr("关闭会话", "Close session"), tint = cs.error) }
            }
            Box {
                IconButton({ pick = true }) { Icon(Icons.Default.Add, tr("新会话", "New session")) }
                DropdownMenu(pick, { pick = false }) {
                    data.servers.forEach { s -> DropdownMenuItem({ Text(s.title) }, { pick = false; Sessions.open(s) }) }
                    if (data.servers.isEmpty()) DropdownMenuItem({ Text(tr("请先添加服务器", "Add a server first")) }, { pick = false; Nav.push(Screen.Edit(null)) })
                }
            }
        }
        if (Sessions.list.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
            Sessions.list.forEachIndexed { i, s -> FilterChip(s === cur, { Sessions.current = s }, { Text("${i + 1} ${s.server.title}") }) }
        }
        if (cur == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
                Text(tr("选择服务器打开终端", "Pick a server to open a terminal"), color = cs.onSurfaceVariant)
                data.servers.forEach { s ->
                    ListItem({ Text(s.title) }, Modifier.clip(RoundedCornerShape(20.dp)), supportingContent = { Text("${s.user}@${s.host}") },
                        leadingContent = { Icon(Icons.Default.Terminal, null) }, trailingContent = { FilledTonalButton({ Sessions.open(s) }) { Text(tr("连接", "Connect")) } },
                        colors = ListItemDefaults.colors(cs.surfaceContainerLow))
                }
            }
            return@Column
        }
        if (cur.status == Status.CONNECTING) LinearProgressIndicator(Modifier.fillMaxWidth())
        cur.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = cs.error, style = MaterialTheme.typography.bodySmall) }
        AndroidView(
            { TerminalView(it).also { v -> view = v } },
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)),
            update = { v ->
                v.onHit = { hit = it }
                v.onSelected = { sel = it }
                v.style(colors, data.settings.termFont)
                v.bind(cur)
            }
        )
        KeyBar(cur)
    }
    hit?.let { LensSheet(it) { hit = null } }
}

@Composable
private fun KeyBar(s: TermSession) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(6.dp)) {
        @Composable
        fun key(t: String, on: Boolean = false, f: () -> Unit) = Surface(
            f, shape = RoundedCornerShape(50), color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
        ) { Text(t, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge) }
        key("Tab") { s.send("\t") }
        key("Esc") { s.send("\u001b") }
        key("Ctrl", s.ctrl) { s.ctrl = !s.ctrl }
        key("Alt", s.alt) { s.alt = !s.alt }
        key("^C") { s.send("\u0003") }
        key("↑") { s.arrow('A') }
        key("↓") { s.arrow('B') }
        key("←") { s.arrow('D') }
        key("→") { s.arrow('C') }
        listOf("/", "-", "|", "~").forEach { c -> key(c) { s.type(c) } }
        key("Home") { s.arrow('H') }
        key("End") { s.arrow('F') }
        key("PgUp") { s.send("\u001b[5~") }
        key("PgDn") { s.send("\u001b[6~") }
        key("^D") { s.send("\u0004") }
        key("^Z") { s.send("\u001a") }
    }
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
                AssistChip({ ctx.copy(h.value) }, { Text(tr("复制", "Copy")) })
                if (h.kind == Kind.URL) AssistChip({ runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.value))) } }, { Text(tr("浏览器打开", "Open")) })
                if (h.kind == Kind.DOMAIN || h.kind == Kind.URL) {
                    AssistChip({ run { Net.dns(host) } }, { Text("DNS") }, enabled = !busy)
                    AssistChip({ run { Net.tls(host) } }, { Text(tr("TLS 证书", "TLS certificate")) }, enabled = !busy)
                }
                if (h.kind == Kind.IP) AssistChip({ run { Net.ip(h.value) } }, { Text(tr("IP 归属", "IP lookup")) }, enabled = !busy)
                if (h.kind != Kind.PERM) AssistChip({ run { Net.whois(host) } }, { Text("WHOIS") }, enabled = !busy)
            }
            if (h.kind == Kind.PERM) KV(tr("八进制", "Octal"), Perm.octal(h.value).orEmpty())
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            out?.let { Output(it) }
            Text(tr("相关命令（点按复制，不会自动执行）", "Related commands (tap to copy; nothing runs)"), style = MaterialTheme.typography.labelLarge)
            Lens.commands(h).forEach { c ->
                Surface({ ctx.copy(c) }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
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
    val s = data.servers.find { it.id == id } ?: return Page("Docker") {}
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
    Page("Docker · ${s.title}", { IconButton({ scope.launch { load() } }) { Icon(Icons.Default.Refresh, tr("刷新", "Refresh")) } }) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list == null && error == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (list?.isEmpty() == true) item { Text(tr("没有容器", "No containers")) }
            items(list.orEmpty(), key = { it.id }) { c ->
                val on = c.state == "running"
                Section(c.name) {
                    Text(c.image, style = MaterialTheme.typography.bodyMedium)
                    Text(c.status, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (c.ports.isNotBlank()) Text(c.ports, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (busy == c.id) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (on) {
                            TextButton({ stopping = c to "stop" }, enabled = busy == null) { Text(tr("停止", "Stop"), color = MaterialTheme.colorScheme.error) }
                            TextButton({ stopping = c to "restart" }, enabled = busy == null) { Text(tr("重启", "Restart")) }
                        } else TextButton({ act(c, "start") }, enabled = busy == null) { Text(tr("启动", "Start")) }
                        Spacer(Modifier.weight(1f))
                        FilledTonalButton({ Nav.push(Screen.Logs(id, c.id, c.name)) }) { Text(tr("日志", "Logs")) }
                    }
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
    Page(s.name, { IconButton({ follow = !follow }) { Icon(if (follow) Icons.Default.PauseCircle else Icons.Default.VerticalAlignBottom, tr("自动滚动", "Follow")) } }) {
        Column {
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
            LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 12.dp)) {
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
