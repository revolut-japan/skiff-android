package dev.skiff.ssh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DashboardScreen(data: AppData) {
    val states by Monitor.states.collectAsStateWithLifecycle()
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var alertFor by remember { mutableStateOf<Server?>(null) }
    var deleting by remember { mutableStateOf<Server?>(null) }
    val groups = data.servers.map { it.group }.filter { it.isNotBlank() }.distinct()
    if (group !in groups) group = null
    val shown = data.servers.filter { group == null || it.group == group }
    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = full) { Overview(data, states) }
        item(span = full) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("我的服务器", "My Servers"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    SpringIconButton({ Nav.push(Screen.Edit(null)) }, tonal = true, spin = 90f) { Icon(Icons.Default.Add, tr("添加服务器", "Add server")) }
                }
                if (groups.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringChip(group == null, { group = null }, { Text(tr("全部", "All")) })
                    groups.forEach { g -> SpringChip(group == g, { group = g }, { Text(g) }) }
                }
            }
        }
        if (data.servers.isEmpty()) item(span = full) {
            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Dns, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                Text(tr("还没有服务器", "No servers yet"), style = MaterialTheme.typography.titleMedium)
                Text(tr("填写 SSH 地址即可开始监控，服务器上无需安装任何东西。", "Enter an SSH address to start. Nothing to install on the server."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                SpringButton({ Nav.push(Screen.Edit(null)) }) { Text(tr("添加服务器", "Add server")) }
            }
        }
        itemsIndexed(shown, key = { _, s -> s.id }) { i, s -> ServerCard(Modifier.animateItem(Motion.effects(), Motion.default(), Motion.effects()).appear(i), s, states[s.id] ?: ServerState(), data.settings.badges, { alertFor = s }, { deleting = s }) }
    }
    alertFor?.let { AlertDialogFor(it) { alertFor = null } }
    deleting?.let { s ->
        Confirm(tr("删除 ${s.title}？", "Delete ${s.title}?"), tr("会同时删除它的密码和隧道配置，密钥列表里的密钥会保留。", "Its password and tunnels are deleted too. Keys in the key list stay."), { deleting = null }) {
            data.tunnels.filter { it.serverId == s.id }.forEach { Tunnels.stop(it.id) }
            Store.update { d ->
                d.copy(
                    servers = d.servers.filter { it.id != s.id }.map { if (it.bastionId == s.id) it.copy(bastionId = null) else it },
                    tunnels = d.tunnels.filter { it.serverId != s.id }, hostKeys = d.hostKeys - s.hostAlias
                )
            }
        }
    }
}

@Composable
fun Confirm(title: String, text: String, dismiss: () -> Unit, ok: () -> Unit) = SpringDialog(
    dismiss, { SpringTextButton({ ok(); dismiss() }) { Text(tr("确定", "OK"), color = MaterialTheme.colorScheme.error) } },
    dismissButton = { SpringTextButton(dismiss) { Text(tr("取消", "Cancel")) } }, title = { Text(title) }, danger = true) { Text(text) }

@Composable
private fun Overview(data: AppData, states: Map<String, ServerState>) {
    val online = data.servers.count { states[it.id]?.status == Status.ONLINE }
    val offline = data.servers.count { states[it.id]?.status == Status.OFFLINE }
    Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("概览", "Overview"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(Icons.Default.CheckCircle, online, tr("在线", "Online"), MaterialTheme.colorScheme.primary)
                Tile(Icons.Default.CloudOff, offline, tr("离线", "Offline"), if (offline > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RowScope.Tile(icon: ImageVector, n: Int, label: String, tint: Color) {
    Surface(Modifier.weight(1f), RoundedCornerShape(20.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = tint)
            RollingNumber(n, MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold), tint)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ServerCard(mod: Modifier, s: Server, st: ServerState, badges: Set<String>, onAlert: () -> Unit, onDelete: () -> Unit) {
    val m = st.metrics
    SpringCard({ Nav.push(Screen.Detail(s.id)) }, mod) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SpringIconButton({ Nav.push(Screen.Docker(s.id)) }) { Icon(Icons.Default.ViewInAr, "Docker", tint = MaterialTheme.colorScheme.primary) }
                SpringIconButton({ Sessions.open(s); Nav.tab = 1 }, burst = true) { Icon(Icons.Default.Terminal, tr("打开终端", "Open terminal"), tint = MaterialTheme.colorScheme.primary) }
                StatusPill(st.status)
            }
            if (st.status == Status.OFFLINE) st.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Badges(st, badges)
            if (m != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Gauge("CPU", m.cpu, st.info?.cores?.takeIf { it > 0 }?.let { tr("$it 核", "$it cores") } ?: m.load, MaterialTheme.colorScheme.primary)
                    Gauge(tr("内存", "Memory"), m.mem, "${gb(m.memUsedKb)}/${gb(m.memTotalKb)} GB", MaterialTheme.colorScheme.tertiary)
                    Gauge(tr("磁盘", "Disk"), m.disk, m.rootDisk?.let { "${gb(it.usedKb)}/${gb(it.totalKb)} GB" }.orEmpty(), MaterialTheme.colorScheme.secondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Speed(Icons.Default.Upload, tr("上传", "Upload"), m.txRate, m.tx)
                    Speed(Icons.Default.Download, tr("下载", "Download"), m.rxRate, m.rx)
                }
            } else if (st.status == Status.CONNECTING) WavyLine()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringTonalButton(onAlert, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    MorphIcon(if (s.alert.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("告警", "Alert"))
                }
                Spacer(Modifier.weight(1f))
                SpringIconButton({ Nav.push(Screen.Edit(s.id)) }) { Icon(Icons.Default.Edit, tr("编辑", "Edit")) }
                DeleteButton(onDelete)
            }
        }
    }
}

private fun gb(kb: Long) = (kb / 1048576.0).let { if (it >= 10) "%.0f".format(it) else "%.1f".format(it) }

@Composable
fun StatusPill(s: Status) {
    val (t, c, on) = when (s) {
        Status.ONLINE -> Triple(tr("在线", "Online"), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        Status.OFFLINE -> Triple(tr("离线", "Offline"), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        else -> Triple(tr("连接中", "Connecting"), MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(shape = RoundedCornerShape(50), color = c) { Text("● $t", Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = on, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
}

@Composable
private fun RowScope.Gauge(label: String, pct: Float, sub: String, color: Color) = Column(Modifier.weight(1f)) {
    val c = if (pct >= 90) MaterialTheme.colorScheme.error else color
    Row {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text("${pct.toInt()}%", style = MaterialTheme.typography.labelLarge, color = c)
    }
    SpringBar(pct / 100f, c, Modifier.fillMaxWidth().padding(vertical = 4.dp).height(8.dp))
    Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

@Composable
private fun RowScope.Speed(icon: ImageVector, label: String, rate: Double, total: Long) =
    Surface(Modifier.weight(1f), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(" $label", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(bytes(total.toDouble()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(bytes(rate) + "/s", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }

@Composable
private fun Badges(st: ServerState, on: Set<String>) {
    val i = st.info
    val e = st.exit
    val list = buildList<Triple<String, String, ImageVector>> {
        fun put(k: String, t: String?, ic: ImageVector) { if (k in on && !t.isNullOrBlank()) add(Triple(k, t, ic)) }
        put("region", e?.country?.takeIf { it.isNotBlank() }?.let { "${flag(it)} $it" }, Icons.Default.Public)
        put("os", i?.os, Icons.Default.Code)
        put("arch", i?.arch, Icons.Default.Memory)
        put("kernel", i?.kernel?.substringBefore('-'), Icons.Default.Build)
        put("org", e?.org, Icons.Default.Business)
        if ("unlock" in on) e?.unlock?.forEach { (n, ok) -> if (ok != null) add(Triple(if (ok) "yes" else "no", n, if (ok) Icons.Default.Check else Icons.Default.Close)) }
        put("docker", i?.docker?.let { tr("$it 个容器", "$it running") }, Icons.Default.ViewInAr)
        put("conns", i?.conns?.let { tr("$it 连接", "$it conns") }, Icons.Default.Cable)
        put("updates", i?.updates?.takeIf { it > 0 }?.let { tr("$it 个更新", "$it updates") }, Icons.Default.SystemUpdate)
        put("uptime", st.metrics?.uptimeSec?.let(::uptime), Icons.Default.Schedule)
        put("latency", st.latencyMs?.let { "$it ms" }, Icons.Default.Bolt)
    }
    if (list.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { (k, t, ic) ->
            val c = when (k) { "yes" -> cs.primary; "no" -> cs.error; "os", "region" -> cs.tertiary; else -> cs.onSurfaceVariant }
            Surface(shape = RoundedCornerShape(50), color = c.copy(alpha = .10f), border = BorderStroke(1.dp, c.copy(alpha = .35f))) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ic, null, Modifier.size(13.dp), tint = c)
                    Text(" $t", style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                }
            }
        }
    }
}

@Composable
private fun AlertDialogFor(s: Server, dismiss: () -> Unit) {
    var a by remember { mutableStateOf(s.alert) }
    val act = LocalContext.current as? MainActivity
    SpringDialog(
        dismiss, {
            SpringButton({
                Store.update { d -> d.copy(servers = d.servers.map { if (it.id == s.id) it.copy(alert = a) else it }) }
                if (a.enabled) act?.requestNotifications()
                dismiss()
            }) { Text(tr("保存", "Save")) }
        },
        dismissButton = { SpringTextButton(dismiss) { Text(tr("取消", "Cancel")) } },
        icon = { Icon(Icons.Default.Notifications, null) }, title = { Text(tr("告警设置", "Alert settings")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Toggle(tr("启用告警", "Enable alerts"), s.title, a.enabled) { a = a.copy(enabled = it) }
                Limit("CPU", a.cpu, a.enabled) { a = a.copy(cpu = it) }
                Limit(tr("内存", "Memory"), a.mem, a.enabled) { a = a.copy(mem = it) }
                Limit(tr("磁盘", "Disk"), a.disk, a.enabled) { a = a.copy(disk = it) }
                Toggle(tr("离线与恢复", "Offline and recovery"), null, a.offline, a.enabled) { a = a.copy(offline = it) }
                if (!Store.now.settings.background) Text(
                    tr("提示：后台监控未开启，退出 App 后不会告警。可在设置里打开。", "Background monitoring is off, so alerts stop when you leave the app. Turn it on in Settings."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
                )
            }
        })
}

@Composable
private fun Limit(label: String, v: Int, on: Boolean, set: (Int) -> Unit) {
    Text(tr("$label 高于 $v% 时提醒", "$label above $v%"), style = MaterialTheme.typography.labelLarge)
    Slider(v.toFloat(), { set(it.toInt()) }, enabled = on, valueRange = 10f..99f)
}

@Composable
fun Toggle(title: String, sub: String?, on: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(title)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SpringSwitch(on, set, enabled)
}

// ---- detail ----
@Composable
fun DetailScreen(data: AppData, id: String) {
    val s = data.servers.find { it.id == id } ?: return Page("") {}
    val states by Monitor.states.collectAsStateWithLifecycle()
    val st = states[id] ?: ServerState()
    val m = st.metrics
    Page(s.title, actions = {
        SpringIconButton({ Monitor.retry(id) }, spin = 360f) { Icon(Icons.Default.Refresh, tr("重新连接", "Reconnect")) }
        SpringIconButton({ Nav.push(Screen.Docker(id)) }) { Icon(Icons.Default.ViewInAr, "Docker") }
        SpringIconButton({ Sessions.open(s); Nav.stack.clear(); Nav.tab = 1 }) { Icon(Icons.Default.Terminal, tr("终端", "Terminal")) }
    }) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusPill(st.status)
                    Text("${s.user}@${s.host}:${s.port}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                }
                st.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            if (m != null) {
                item {
                    Section(tr("系统", "System")) {
                        st.info?.let { i -> KV(tr("系统", "OS"), i.os); KV(tr("内核", "Kernel"), "${i.kernel} · ${i.arch}"); KV(tr("处理器", "CPU"), "${i.cpuModel} × ${i.cores}") }
                        KV(tr("运行时间", "Uptime"), uptime(m.uptimeSec)); KV(tr("负载", "Load"), m.load)
                        KV("Swap", if (m.swapTotalKb == 0L) tr("未启用", "None") else "${bytes(m.swapUsedKb * 1024.0)} / ${bytes(m.swapTotalKb * 1024.0)}")
                    }
                }
                item { ChartCard("CPU", "%.1f%%".format(m.cpu), st.history.map { it.cpu }, 100f, MaterialTheme.colorScheme.primary) { "${it.toInt()}%" } }
                item { ChartCard(tr("内存", "Memory"), "%.1f%%".format(m.mem), st.history.map { it.mem }, 100f, MaterialTheme.colorScheme.tertiary) { "${it.toInt()}%" } }
                item { ChartCard(tr("下载", "Download"), bytes(m.rxRate) + "/s", st.history.map { it.rx }, null, MaterialTheme.colorScheme.primary) { bytes(it.toDouble()) + "/s" } }
                item { ChartCard(tr("上传", "Upload"), bytes(m.txRate) + "/s", st.history.map { it.tx }, null, MaterialTheme.colorScheme.tertiary) { bytes(it.toDouble()) + "/s" } }
                if (m.procs.isNotEmpty()) item {
                    Section(tr("进程（按 CPU）", "Processes (by CPU)")) {
                        m.procs.take(12).forEach { p ->
                            Row {
                                Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text("${p.pid}  CPU ${p.cpu}%  MEM ${p.mem}%", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
                item {
                    Section(tr("挂载点", "Mounts")) {
                        m.mounts.forEach { d ->
                            KV(d.path, "${bytes(d.usedKb * 1024.0)} / ${bytes(d.totalKb * 1024.0)} · ${d.pct.toInt()}%")
                            SpringBar(d.pct / 100, MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth())
                        }
                    }
                }
                item {
                    Section(tr("网络接口", "Interfaces")) {
                        m.nics.forEach { n -> KV(n.name, "↓ ${bytes(n.rxRate)}/s  ↑ ${bytes(n.txRate)}/s\n${tr("累计", "Total")} ↓ ${bytes(n.rx.toDouble())}  ↑ ${bytes(n.tx.toDouble())}") }
                    }
                }
            }
        }
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        content()
    }
}

@Composable
fun KV(k: String, v: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(k, Modifier.weight(.35f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Text(v, Modifier.weight(.65f), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ChartCard(title: String, now: String, v: List<Float>, max: Float?, color: Color, label: (Float) -> String) = Section(title) {
    val hi = max ?: (v.maxOrNull() ?: 0f).coerceAtLeast(1024f) * 1.15f
    val grid = MaterialTheme.colorScheme.outlineVariant
    Text(now, style = MaterialTheme.typography.headlineSmall)
    Row(Modifier.height(110.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            for (i in 0..2) (size.height * i / 2).let { drawLine(grid, Offset(0f, it), Offset(size.width, it), 1f) }
            if (v.size < 2) return@Canvas
            val step = size.width / (v.size - 1)
            val line = Path()
            v.forEachIndexed { i, y -> val p = Offset(i * step, size.height * (1 - (y / hi).coerceIn(0f, 1f))); if (i == 0) line.moveTo(p.x, p.y) else line.lineTo(p.x, p.y) }
            val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, color.copy(alpha = .12f))
            drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Column(Modifier.fillMaxHeight().padding(start = 6.dp), Arrangement.SpaceBetween) {
            listOf(hi, hi / 2, 0f).forEach { Text(label(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

// ---- edit ----
@Composable
fun EditScreen(data: AppData, page: Screen.Edit) {
    val original = remember(page) { data.servers.find { it.id == page.id } }
    remember(page) {
        if (page.draft.value == null) (original ?: Server()).let { page.draft.value = it; page.port.value = it.port.toString(); page.byKey.value = it.keyId != null }
        true
    }
    val s = page.draft.value!!
    fun edit(n: Server) { page.draft.value = n }
    var port by page.port
    var byKey by page.byKey
    val keyId = data.keys.find { it.id == s.keyId }?.id ?: data.keys.singleOrNull()?.id
    var show by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val import = rememberKeyImporter { edit(page.draft.value!!.copy(keyId = it.id)); byKey = true }
    val ready = s.copy(host = s.host.trim(), user = s.user.trim(), port = port.toIntOrNull() ?: 0, keyId = keyId.takeIf { byKey })
    val valid = ready.host.isNotEmpty() && ready.user.isNotEmpty() && ready.port in 1..65535 && (!byKey || ready.keyId != null)
    Page(if (original == null || copied) tr("添加服务器", "Add server") else tr("编辑服务器", "Edit server"), actions = {
        if (original != null && !copied) SpringIconButton({ edit(s.copy(id = newId(), name = s.title + tr(" 副本", " copy"))); copied = true }) { Icon(Icons.Default.ContentCopy, tr("复制为新服务器", "Duplicate")) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(tr("名称（可选）", "Name (optional)"), s.name) { edit(s.copy(name = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(tr("主机", "Host"), s.host, Modifier.weight(2f), KeyboardType.Uri) { v ->
                    // only a paste can be a whole ssh command; typing must not be rewritten
                    val p = if (v.length - s.host.length > 3) parseTarget(v, s.copy(port = port.toIntOrNull() ?: 22)) else null
                    edit(p ?: s.copy(host = v))
                    if (p != null) port = p.port.toString()
                }
                Field(tr("端口", "Port"), port, Modifier.weight(1f), KeyboardType.Number) { port = it }
            }
            Text(tr("可直接粘贴 ssh -p 22 root@1.2.3.4，会自动拆分", "Paste \"ssh -p 22 root@1.2.3.4\" and it is split up for you"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Field(tr("用户名", "Username"), s.user, type = KeyboardType.Uri) { edit(s.copy(user = it)) }
            SegmentedPill(listOf(tr("密码登录", "Password"), tr("密钥登录", "SSH key")), if (byKey) 1 else 0, { byKey = it == 1 })
            OutlinedTextField(s.password, { edit(s.copy(password = it)) }, Modifier.fillMaxWidth(),
                label = { Text(if (byKey) tr("密码（备用，可选）", "Password (fallback, optional)") else tr("密码（留空则打开终端时询问）", "Password (blank: ask when opening a terminal)")) }, singleLine = true,
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { SpringIconButton({ show = !show }) { MorphIcon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, tr("显示或隐藏", "Show or hide")) } })
            AnimatedVisibility(byKey, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (data.keys.isNotEmpty()) Pick(if (keyId == null) tr("请选择密钥", "Choose a key") else tr("使用密钥", "Key"), data.keys.map<SshKey, Pair<String?, String>> { it.id to "${it.name} · ${it.type.removePrefix("ssh-")}" }, keyId) { edit(s.copy(keyId = it)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpringTonalButton(import) { Icon(Icons.Default.FileOpen, null, Modifier.size(18.dp)); Text(tr(" 导入密钥文件", " Import key file")) }
                        SpringTextButton({ Nav.push(Screen.KeyList) }) { Text(tr("管理密钥", "Manage keys")) }
                    }
                }
            }
            Field(tr("分组（可选）", "Group (optional)"), s.group) { edit(s.copy(group = it.trim())) }
            Pick(tr("跳板机", "Bastion"), listOf<Pair<String?, String>>(null to tr("直接连接", "Direct")) + data.servers.filter { it.id != s.id }.map { it.id to it.title }, s.bastionId) { edit(s.copy(bastionId = it)) }
            Field(tr("终端启动命令（可选）", "Terminal startup command (optional)"), s.startup, type = KeyboardType.Uri) { edit(s.copy(startup = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpringOutlinedButton({
                    testing = true; result = null
                    scope.launch {
                        result = withContext(Dispatchers.IO) {
                            runCatching { SshLink.open(ready, interactive = true).let { l -> try { l.exec("uname -srm").trim() } finally { l.close() } } }
                                .fold({ true to tr("连接成功：$it", "Connected: $it") }, { false to SshLink.explain(it) })
                        }
                        testing = false
                    }
                }, Modifier.weight(1f), enabled = valid && !testing) { Text(if (testing) tr("连接中…", "Connecting…") else tr("测试连接", "Test")) }
                SpringButton({
                    Store.update { d -> d.copy(servers = if (d.servers.any { it.id == ready.id }) d.servers.map { if (it.id == ready.id) ready.copy(alert = it.alert) else it } else d.servers + ready) }
                    Nav.pop()
                }, Modifier.weight(1f), enabled = valid, burst = true) { Text(tr("保存", "Save")) }
            }
            if (testing) WavyLine()
            result?.let { (ok, t) -> Text(t, Modifier.appear(0), color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
            data.hostKeys[ready.hostAlias]?.let { k ->
                Section(tr("主机指纹", "Host key")) {
                    Text(fingerprint(k), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    SpringTextButton({ Store.update { it.copy(hostKeys = it.hostKeys - ready.hostAlias) } }) { Text(tr("清除（重装系统后使用）", "Clear (after a reinstall)")) }
                }
            }
        }
    }
}

@Composable
fun Field(label: String, v: String, mod: Modifier = Modifier.fillMaxWidth(), type: KeyboardType = KeyboardType.Text, set: (String) -> Unit) =
    OutlinedTextField(v, set, mod, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Pick(label: String, options: List<Pair<T, String>>, value: T, set: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(options.find { it.first == value }?.second.orEmpty(), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        ExposedDropdownMenu(open, { open = false }) { options.forEach { (v, t) -> DropdownMenuItem({ Text(t) }, { set(v); open = false }) } }
    }
}
