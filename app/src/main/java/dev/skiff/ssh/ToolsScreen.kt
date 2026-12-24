package dev.skiff.ssh

import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class ToolDef(val key: String, val title: String, val icon: ImageVector) { val color get() = CARGO[TOOL_KEYS.indexOf(key).coerceAtLeast(0) % CARGO.size] }

private val TOOL_KEYS = listOf("dns", "whois", "tls", "ip", "subnet", "cron", "regex", "base", "time", "perm", "linux", "c")

fun tools() = listOf(
    ToolDef("dns", tr("DNS 查询", "DNS lookup"), Icons.Default.Dns),
    ToolDef("whois", "WHOIS", Icons.Default.Badge),
    ToolDef("tls", tr("TLS 证书", "TLS certificate"), Icons.Default.Lock),
    ToolDef("ip", tr("IP 归属", "IP lookup"), Icons.Default.Public),
    ToolDef("subnet", tr("子网计算", "Subnet calculator"), Icons.Default.Hub),
    ToolDef("cron", tr("Cron 生成", "Cron generator"), Icons.Default.Schedule),
    ToolDef("regex", tr("正则测试", "Regex tester"), Icons.Default.Search),
    ToolDef("base", tr("进制转换", "Base converter"), Icons.Default.Numbers),
    ToolDef("time", tr("时间戳", "Timestamp"), Icons.Default.AccessTime),
    ToolDef("perm", tr("权限计算", "Permissions"), Icons.Default.Key),
    ToolDef("linux", tr("Linux 命令", "Linux commands"), Icons.Default.Terminal),
    ToolDef("c", tr("C 标准库", "C standard library"), Icons.Default.Code),
)

@Composable
fun ToolsScreen() {
    val sea = pageSea(NET)
    val all = tools()
    @Composable
    fun shelf(icon: ImageVector, title: String, note: String, from: Int, to: Int, c: Color) = Board(icon, title, note, badge = c) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 10.dp)) {
            val n = (maxWidth / 104.dp).toInt().coerceIn(2, 7)
            Column { all.subList(from, to).chunked(n).forEach { row -> Row { row.forEach { Buoy(it, Modifier.weight(1f)) }; repeat(n - row.size) { Spacer(Modifier.weight(1f)) } } } }
        }
    }
    SeaPage(tr("工具", "Tools"), sea, false, stage = {
        Stage(sea, true, 240.dp, 62.dp, scene = { w -> island(Offset(size.width - 104.dp.toPx(), w.y), w.t) { toolbox() } }) { Words(sea, tr("查询、计算、速查", "Look up, work out, find"), tr("${all.size} 件工具", "${all.size} tools")) }
    }) {
        item { shelf(Icons.Default.TravelExplore, tr("网络查询", "Network"), tr("域名、证书和地址", "Names, certificates and addresses"), 0, 5, Color(0xFF2F80ED)) }
        item { shelf(Icons.Default.Calculate, tr("计算与转换", "Work out"), tr("在手机上完成，不联网", "Done on the phone, offline"), 5, 10, Color(0xFFF2A541)) }
        item { shelf(Icons.AutoMirrored.Filled.MenuBook, tr("速查手册", "Reference"), tr("可搜索，点按复制示例", "Searchable, tap to copy an example"), 10, 12, Color(0xFFE4572E)) }
    }
}

@Composable
fun ToolScreen(key: String) = Page(tools().find { it.key == key }?.title.orEmpty(), pageSea(NET), tools().find { it.key == key }?.color ?: CARGO[0]) {
    if (key == "linux" || key == "c") { Reference(if (key == "c") C_FUNCTIONS else LINUX_COMMANDS); return@Page }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(12.dp)) {
        when (key) {
            "dns" -> Query(tr("域名", "Domain"), tr("通过 Cloudflare DNS-over-HTTPS 查询", "Resolved through Cloudflare DNS-over-HTTPS")) { Net.dns(it) }
            "whois" -> Query(tr("域名或 IP", "Domain or IP"), null) { Net.whois(it) }
            "tls" -> Query(tr("主机名[:端口]", "Host[:port]"), null) { Net.tls(it.substringBefore(':'), it.substringAfter(':', "443").toIntOrNull() ?: 443) }
            "ip" -> Query(tr("IP（留空查本机出口）", "IP (blank for your own)"), tr("由 ipinfo.io 提供", "Provided by ipinfo.io")) { Net.ip(it) }
            "subnet" -> SubnetTool()
            "cron" -> CronTool()
            "regex" -> RegexTool()
            "base" -> BaseTool()
            "time" -> TimeTool()
            "perm" -> PermTool()
        }
    }
}

@Composable
private fun Query(label: String, note: String?, f: (String) -> String) {
    var q by rememberSaveable { mutableStateOf("") }
    var out by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Field(label, q, type = KeyboardType.Uri) { q = it }
    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SpringButton({
        busy = true; out = null
        scope.launch { out = withContext(Dispatchers.IO) { runCatching { f(q.trim()) }.getOrElse { SshLink.explain(it) } }; busy = false }
    }, enabled = !busy) { Text(tr("查询", "Look up")) }
    if (busy) WavyLine()
    out?.let { Output(it) }
}

@Composable
private fun Bad() = Text(tr("输入格式不对", "Invalid input"), color = MaterialTheme.colorScheme.error)

@Composable
private fun SubnetTool() {
    var q by rememberSaveable { mutableStateOf("192.168.1.10/24") }
    Field("IPv4/CIDR", q, type = KeyboardType.Uri) { q = it }
    Subnet.calc(q)?.let { r -> Section(tr("结果", "Result")) { r.forEach { KV(it.first, it.second) } } } ?: Bad()
}

@Composable
private fun CronTool() {
    val ctx = LocalContext.current
    var e by rememberSaveable { mutableStateOf("*/5 * * * *") }
    var cmd by rememberSaveable { mutableStateOf("") }
    val names = listOf(tr("分", "Min"), tr("时", "Hour"), tr("日", "Day"), tr("月", "Mon"), tr("周", "Week"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(tr("每 5 分钟", "Every 5 min") to "*/5 * * * *", tr("每小时", "Hourly") to "0 * * * *", tr("每天 3 点", "Daily 03:00") to "0 3 * * *",
            tr("工作日 9 点", "Weekdays 09:00") to "0 9 * * 1-5", tr("每周日", "Sundays") to "0 0 * * 0", tr("每月 1 日", "Monthly") to "0 0 1 * *")
            .forEach { (t, v) -> SpringChip(e == v, { e = v }, { Text(t) }) }
    }
    val p = e.split(' ').let { x -> List(5) { x.getOrElse(it) { "*" } } }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        p.forEachIndexed { i, v -> Field(names[i], v, Modifier.weight(1f), KeyboardType.Uri) { n -> e = p.toMutableList().also { it[i] = n.replace(" ", "") }.joinToString(" ") } }
    }
    Field(tr("命令（可选）", "Command (optional)"), cmd) { cmd = it }
    val line = "$e $cmd".trim()
    Output(line)
    val c = Cron.parse(e)
    if (c == null) Bad() else {
        val f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        Section(tr("接下来的执行时间（按手机时区）", "Next runs (phone time zone)")) {
            val n = remember(e) { c.next(LocalDateTime.now(), 5) }
            if (n.isEmpty()) Text(tr("永远不会执行", "Never runs")) else n.forEach { Text(it.format(f)) }
        }
        SpringButton({ ctx.copy(line) }) { Text(tr("复制", "Copy")) }
    }
}

@Composable
private fun RegexTool() {
    var r by rememberSaveable { mutableStateOf("\\b\\w+@\\w+\\.\\w+\\b") }
    var t by rememberSaveable { mutableStateOf("hello@example.com, test@skiff.dev") }
    var ci by rememberSaveable { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<IntRange>>(emptyList()) }
    var err by remember { mutableStateOf<String?>(null) }
    Field(tr("正则表达式", "Pattern"), r, type = KeyboardType.Uri) { r = it }
    OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), shape = FieldShape, label = { Text(tr("测试文本", "Text")) }, minLines = 4)
    Toggle(tr("忽略大小写", "Ignore case"), null, ci) { ci = it }
    LaunchedEffect(r, t, ci) {
        // A hostile pattern can backtrack for ages; the interruptible text lets the timeout win.
        val text = object : CharSequence by t {
            override fun get(index: Int): Char { if (Thread.interrupted()) throw InterruptedException(); return t[index] }
            override fun toString() = t
        }
        try {
            hits = withTimeout(1500) {
                runInterruptible(Dispatchers.Default) {
                    val m = java.util.regex.Pattern.compile(r, if (ci) 66 else 0).matcher(text)
                    buildList { while (size < 1000 && m.find()) if (m.end() > m.start()) add(m.start() until m.end()) }
                }
            }
            err = null
        } catch (e: TimeoutCancellationException) { hits = emptyList(); err = tr("匹配超时，表达式回溯过多", "Timed out: too much backtracking") }
        catch (e: java.util.regex.PatternSyntaxException) { hits = emptyList(); err = e.description }
    }
    err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val bg = MaterialTheme.colorScheme.primaryContainer
    val fg = MaterialTheme.colorScheme.onPrimaryContainer
    Section(tr("${hits.size} 处匹配", "${hits.size} matches")) {
        Text(buildAnnotatedString {
            append(t)
            hits.filter { it.last < t.length }.forEach { addStyle(SpanStyle(fg, background = bg), it.first, it.last + 1) }
        }, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun BaseTool() {
    var v by rememberSaveable { mutableStateOf("255") }
    var b by rememberSaveable { mutableIntStateOf(10) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(2, 8, 10, 16).forEach { x -> SpringChip(b == x, { b = x }, { Text("$x") }) } }
    Field(tr("数值", "Value"), v, type = KeyboardType.Uri) { v = it }
    Bases.convert(v, b)?.let { r -> Section(tr("结果", "Result")) { r.forEach { KV(it.first, it.second) } } } ?: Bad()
}

@Composable
private fun TimeTool() {
    var v by rememberSaveable { mutableStateOf((System.currentTimeMillis() / 1000).toString()) }
    val f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    Field(tr("时间戳（秒/毫秒）或 yyyy-MM-dd HH:mm:ss", "Timestamp (s/ms) or yyyy-MM-dd HH:mm:ss"), v) { v = it }
    SpringTextButton({ v = (System.currentTimeMillis() / 1000).toString() }) { Text(tr("现在", "Now")) }
    val t = v.trim()
    val i = runCatching {
        t.toLongOrNull()?.let { if (it > 99_999_999_999 || it < -99_999_999_999) Instant.ofEpochMilli(it) else Instant.ofEpochSecond(it) }
            ?: LocalDateTime.parse(t, f).atZone(ZoneId.systemDefault()).toInstant()
    }.getOrNull()
    val rows = i?.let {
        runCatching {
            listOf(tr("本地时间", "Local") to it.atZone(ZoneId.systemDefault()).format(f), "UTC" to it.atZone(ZoneOffset.UTC).format(f),
                tr("秒", "Seconds") to "${it.epochSecond}", tr("毫秒", "Milliseconds") to "${it.toEpochMilli()}")
        }.getOrNull()
    }
    if (rows == null) Bad() else Section(tr("结果", "Result")) { rows.forEach { KV(it.first, it.second) } }
}

@Composable
private fun PermTool() {
    var o by rememberSaveable { mutableStateOf("644") }
    Field(tr("八进制", "Octal"), o, type = KeyboardType.Number) { o = it.take(4) }
    val sym = Perm.symbolic(o)
    if (sym == null) { Bad(); return }
    Output("$sym\nchmod $o FILE")
    val digits = o.takeLast(3)
    listOf(tr("所有者", "Owner"), tr("用户组", "Group"), tr("其他人", "Others")).forEachIndexed { g, n ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n, Modifier.weight(1f))
            listOf(4 to tr("读", "Read"), 2 to tr("写", "Write"), 1 to tr("执行", "Exec")).forEach { (bit, t) ->
                val d = digits[g] - '0'
                SpringChip(d and bit != 0, { o = o.dropLast(3) + digits.replaceRange(g, g + 1, "${d xor bit}") }, { Text(t) }, Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun Reference(all: List<Entry>) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    val shown = remember(q, all) { all.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.zh.contains(q.trim(), true) || it.en.contains(q.trim(), true) } }
    Column {
        Field(tr("搜索", "Search"), q, Modifier.fillMaxWidth().padding(16.dp)) { q = it }
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            items(shown, key = { it.name }) { e ->
                ListItem({ Text(e.name, fontFamily = FontFamily.Monospace) },
                    supportingContent = { Column { Text(tr(e.zh, e.en)); Text(e.example, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary) } },
                    trailingContent = { SpringIconButton({ ctx.copy(e.example) }) { Icon(Icons.Default.ContentCopy, tr("复制", "Copy")) } }, colors = ListItemDefaults.colors(Color.Transparent))
            }
        }
    }
}
