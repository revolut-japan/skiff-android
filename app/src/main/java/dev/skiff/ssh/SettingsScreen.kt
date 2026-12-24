package dev.skiff.ssh

import kotlin.math.sin
import kotlin.math.PI
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(data: AppData) {
    val s = data.settings
    val ctx = LocalContext.current
    val act = ctx as? MainActivity
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = password; password = ""
        if (uri != null) scope.launch {
            msg = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.seal(Store.now, pw)) } }
                    .fold({ tr("备份完成", "Backup saved") }, { tr("备份失败：", "Backup failed: ") + it.message })
            }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pw = password; password = ""
        if (uri != null) scope.launch {
            msg = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }.let { Backup.open(it, pw) } }.fold({ d ->
                    Tunnels.states.value.keys.forEach { Tunnels.stop(it) }
                    Store.update { Store.upgrade(d) }
                    tr("已恢复 ${d.servers.size} 台服务器", "Restored ${d.servers.size} servers")
                }, { if (it is javax.crypto.AEADBadTagException) tr("密码错误或文件损坏", "Wrong password or damaged file") else it.message ?: "?" })
            }
        }
    }

    val sea = themeSea()
    SeaPage(tr("设置", "Settings"), sea, false, stage = {
        Stage(sea, true, 240.dp, 62.dp, scene = { w -> helm(Offset(size.width - 96.dp.toPx(), w.y - 22.dp.toPx()), 9f * sin(2 * PI * w.t).toFloat()) }) {
            Words(sea, tr("当前版本", "Version"), BuildConfig.VERSION_NAME, tr("${data.servers.size} 台服务器 · ${themeName(s.theme)}", "${data.servers.size} servers · ${themeName(s.theme)}"))
        }
    }) {
        item { Group(Icons.Default.Palette, Color(0xFFD6457A), tr("外观", "Appearance")) {
            Item(Icons.Default.BrightnessMedium, tr("主题模式", "Theme mode"), themeName(s.theme)) { dialog = "theme" }
            ListItem({ Text(tr("主题配色", "Colour palette")) }, leadingContent = { Tile(Icons.Default.ColorLens) }, supportingContent = {
                FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) {
                    if (Build.VERSION.SDK_INT >= 31) SpringChip(s.palette == "dynamic", { Store.settings { it.copy(palette = "dynamic") } }, { Text(tr("壁纸取色", "Wallpaper")) })
                    SEEDS.forEach { c ->
                        val on = s.palette == c
                        val depth by animateFloatAsState(if (on) .08f else 0f, Motion.fast(), label = "depth")
                        val size by animateDpAsState(if (on) 36.dp else 28.dp, Motion.fast(), label = "size")
                        Box(Modifier.size(size).clip(CookieShape(depth.coerceAtLeast(0f))).background(Color(c.toLong(16))).clickable { Store.settings { it.copy(palette = c) } }, Alignment.Center) {
                            if (on) Icon(Icons.Default.Check, null, Modifier.size(18.dp).appear(0), tint = Color.White)
                        }
                    }
                }
            }, colors = clear())
            SwitchItem(Icons.Default.DarkMode, tr("纯黑背景", "Pure black"), tr("深色模式下使用，适合 OLED 屏", "In dark mode, for OLED screens"), s.amoled) { v -> Store.settings { it.copy(amoled = v) } }
            Item(Icons.AutoMirrored.Filled.Label, tr("服务器信息", "Server facts"), tr("选择详情页显示的信息", "Choose what the server page shows")) { dialog = "badges" }
            Item(Icons.Default.Translate, tr("语言", "Language"), langName(s.lang)) { dialog = "lang" }
        } }
        item { Group(Icons.Default.Sensors, Color(0xFF17A2A2), tr("监控", "Monitoring")) {
            Item(Icons.Default.Timer, tr("刷新间隔", "Refresh interval"), tr("${s.interval} 秒", "${s.interval} s")) { dialog = "interval" }
            SwitchItem(Icons.Default.NotificationsActive, tr("后台监控", "Background monitoring"), tr("退出后继续监控并告警，每分钟一次，会增加耗电", "Keep monitoring and alerting once a minute after you leave; uses more battery"), s.background) { v ->
                Store.settings { it.copy(background = v) }
                if (v) act?.requestNotifications()
        }
        SwitchItem(Icons.Default.TravelExplore, tr("出口检测", "Exit IP checks"), tr("由服务器访问 ipinfo、Netflix、YouTube、Claude、Gemini、ChatGPT 判断地区与可用性，结果仅供参考", "The server contacts ipinfo, Netflix, YouTube, Claude, Gemini and ChatGPT; results are estimates"), s.probes) { v -> Store.settings { it.copy(probes = v) } }
        } }
        item { Group(Icons.Default.Shield, Color(0xFFF2A541), tr("连接与安全", "Connections and security")) {
            Item(Icons.Default.Key, tr("SSH 密钥", "SSH keys"), tr("导入密钥文件、生成密钥、安装公钥到服务器", "Import key files, generate keys, install them on servers")) { Nav.push(Screen.KeyList) }
            Item(Icons.Default.SwapHoriz, tr("SSH 隧道", "SSH tunnels"), tr("本地与远程端口转发", "Local and remote port forwarding")) { Nav.push(Screen.TunnelList) }
            SwitchItem(Icons.Default.VisibilityOff, tr("隐私模式", "Privacy mode"), tr("禁止截屏、录屏和最近任务预览", "Block screenshots, recording and recents previews"), s.privacy) { v -> Store.settings { it.copy(privacy = v) } }
            Item(Icons.Default.Backup, tr("加密备份", "Encrypted backup"), tr("可保存到本机或 Google Drive", "Save to this device or Google Drive")) { dialog = "backup" }
            Item(Icons.Default.Restore, tr("恢复备份", "Restore backup"), tr("会替换当前全部数据", "Replaces all current data")) { dialog = "restore" }
            Item(Icons.Default.DeleteForever, tr("清除敏感数据", "Clear secure data"), tr("删除所有密码与私钥", "Delete all passwords and private keys"), true) { dialog = "clear" }
        } }
        item { Group(Icons.Default.Terminal, Color(0xFF8E5BD6), tr("终端", "Terminal")) {
            Item(Icons.Default.FormatSize, tr("终端字号", "Terminal font size"), "${s.termFont} sp") { dialog = "font" }
        } }
    }

    val close = { dialog = null }
    when (dialog) {
        "theme" -> Choose(tr("主题模式", "Theme mode"), listOf("system", "light", "dark").map { it to themeName(it) }, s.theme, close) { v -> Store.settings { it.copy(theme = v) } }
        "lang" -> Choose(tr("语言", "Language"), listOf("system", "zh", "en").map { it to langName(it) }, s.lang, close) { v -> Store.settings { it.copy(lang = v) } }
        "interval" -> Choose(tr("刷新间隔", "Refresh interval"), listOf(1, 2, 3, 5, 10, 30, 60).map { it to tr("$it 秒", "$it s") }, s.interval, close) { v -> Store.settings { it.copy(interval = v) } }
        "font" -> Choose(tr("终端字号", "Terminal font size"), listOf(8, 9, 10, 11, 12, 13, 14, 16, 18, 20).map { it to "$it sp" }, s.termFont, close) { v -> Store.settings { it.copy(termFont = v) } }
        "badges" -> SpringDialog(close, { SpringTextButton(close) { Text(tr("完成", "Done")) } }, title = { Text(tr("服务器信息", "Server facts")) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ALL_BADGES.forEach { b -> Toggle(badgeName(b), null, b in s.badges) { on -> Store.settings { it.copy(badges = if (on) it.badges + b else it.badges - b) } } }
            }
        })
        "clear" -> Confirm(tr("清除所有密码与私钥？", "Clear all credentials?"), tr("服务器列表会保留，但需要重新填写密码才能连接。", "Servers stay listed, but you must re-enter credentials to connect."), close) {
            Store.update { d -> d.copy(servers = d.servers.map { it.copy(password = "", privateKey = "", passphrase = "", keyId = null) }, keys = emptyList())
            }
            Ask.passwords.clear()
        }
        "backup", "restore" -> {
            val backup = dialog == "backup"
            var pw by remember { mutableStateOf("") }
            val ok = if (backup) pw.length >= 8 else pw.isNotEmpty()
            SpringDialog(close, {
                SpringTextButton({ password = pw; close(); if (backup) save.launch("skiff-backup.skiff") else load.launch(arrayOf("*/*")) }, enabled = ok) { Text(tr("继续", "Continue")) }
            }, dismissButton = { SpringTextButton(close) { Text(tr("取消", "Cancel")) } }, title = { Text(if (backup) tr("加密备份", "Encrypted backup") else tr("恢复备份", "Restore backup")) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (backup) tr("设置至少 8 位的备份密码。忘记密码将无法恢复。", "Choose a password of 8+ characters. It cannot be recovered.") else tr("输入备份密码。恢复会替换当前全部数据。", "Enter the backup password. All current data is replaced."))
                    OutlinedTextField(pw, { pw = it }, singleLine = true, label = { Text(tr("密码", "Password")) }, visualTransformation = PasswordVisualTransformation())
                }
            })
        }
    }
    msg?.let { SpringDialog({ msg = null }, { SpringTextButton({ msg = null }) { Text(tr("好", "OK")) } }, text = { Text(it) }) }
}

private fun themeName(t: String) = when (t) { "light" -> tr("浅色", "Light"); "dark" -> tr("深色", "Dark"); else -> tr("跟随系统", "System") }
private fun langName(t: String) = when (t) { "zh" -> "简体中文"; "en" -> "English"; else -> tr("跟随系统", "System") }
private fun badgeName(b: String) = when (b) {
    "region" -> tr("地区", "Region"); "os" -> tr("系统", "OS"); "arch" -> tr("架构", "Architecture"); "kernel" -> tr("内核", "Kernel")
    "org" -> tr("运营商 / ASN", "Provider / ASN"); "unlock" -> tr("流媒体与 AI 可用性", "Streaming and AI availability"); "docker" -> "Docker"
    "conns" -> tr("TCP 连接数", "TCP connections"); "updates" -> tr("可用更新", "Updates"); "uptime" -> tr("运行时间", "Uptime"); else -> tr("响应耗时", "Response time")
}

@Composable
private fun Group(icon: ImageVector, c: Color, t: String, content: @Composable ColumnScope.() -> Unit) = Board(icon, t, badge = c) { Spacer(Modifier.height(4.dp)); content() }

@Composable
private fun Tile(ic: ImageVector, danger: Boolean = false) = MaterialTheme.colorScheme.let { Badge(ic, if (danger) it.errorContainer else it.primaryContainer, if (danger) it.onErrorContainer else it.onPrimaryContainer) }

@Composable
private fun clear() = ListItemDefaults.colors(Color.Transparent, leadingIconColor = MaterialTheme.colorScheme.primary)

@Composable
private fun Item(ic: ImageVector, t: String, sub: String, danger: Boolean = false, f: () -> Unit) {
    val c = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified
    ListItem({ Text(t, color = c) }, Modifier.bouncy(f), supportingContent = { Text(sub) }, leadingContent = { Tile(ic, danger) }, colors = clear())
}

@Composable
private fun SwitchItem(ic: ImageVector, t: String, sub: String, on: Boolean, set: (Boolean) -> Unit) =
    ListItem({ Text(t) }, Modifier.bouncy { set(!on) }, supportingContent = { Text(sub) }, leadingContent = { Tile(ic) }, trailingContent = { SpringSwitch(on, set, burst = true) }, colors = clear())

@Composable
private fun <T> Choose(title: String, opts: List<Pair<T, String>>, cur: T, close: () -> Unit, set: (T) -> Unit) = SpringDialog(close, { SpringTextButton(close) { Text(tr("取消", "Cancel")) } }, title = { Text(title) }, text = {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        opts.forEach { (v, t) ->
            Row(Modifier.fillMaxWidth().bouncy { set(v); close() }, verticalAlignment = Alignment.CenterVertically) { RadioButton(v == cur, { set(v); close() }); Text(t) }
        }
    }
})

@Composable
fun TunnelScreen(data: AppData) {
    val states by Tunnels.states.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Tunnel?>(null) }
    val sea = pageSea(MEM)
    val up = data.tunnels.count { it.id in states && states[it.id].let { e -> e != null && e.isEmpty() } }
    SeaPage(tr("SSH 隧道", "SSH tunnels"), sea, true, fab = {
        if (data.servers.isNotEmpty()) SpringFab({ edit = Tunnel(serverId = data.servers.first().id) }) { Icon(Icons.Default.Add, tr("添加隧道", "Add tunnel")) }
    }, stage = {
        Stage(sea, true, 284.dp, 146.dp, under = { w ->
            val y = w.y + 74.dp.toPx() + 4.dp.toPx() * sin(2 * PI * w.t).toFloat()
            submarine(Offset(size.width - 104.dp.toPx(), y), w.t, y - w.y, sea.night)
        }, scene = {}) {
            Words(sea, tr("从水下连到服务器的内网", "Below the surface to private ports"), if (data.tunnels.isEmpty()) tr("还没有隧道", "No tunnels") else tr("$up 条运行中", "$up running"), if (data.tunnels.isEmpty()) "" else tr("共 ${data.tunnels.size} 条", "${data.tunnels.size} in total"))
        }
    }) {
        if (data.tunnels.isEmpty()) item {
            Board(Icons.Default.SwapHoriz, tr("隧道是什么", "What tunnels do"), if (data.servers.isEmpty()) tr("请先添加服务器", "Add a server first") else tr("本地转发可以在手机上访问服务器内网的端口，点右下角添加。", "A local forward opens a server-side port on your phone. Add one with the button below."))
        }
        items(data.tunnels, key = { it.id }) { t ->
            val known = t.id in states
            val err = states[t.id]
            val on = known && err.isNullOrEmpty()
            val server = data.servers.find { it.id == t.serverId }
            val phone = tr("手机", "Phone")
            Board(
                if (t.remote) Icons.Default.SouthWest else Icons.Default.NorthEast, t.name.ifBlank { if (t.remote) tr("远程转发", "Remote forward") else tr("本地转发", "Local forward") },
                if (known && err == null) tr("连接中…", "Connecting…") else if (on) tr("运行中", "Running") else tr("已停止", "Stopped"), modifier = Modifier.animateItem(),
                trailing = { SpringSwitch(on, { if (it) Tunnels.start(t) else Tunnels.stop(t.id) }, burst = true) }
            ) {
                val ends = listOf(Triple(Icons.Default.PhoneAndroid, phone, if (t.remote) "" else ":${t.bindPort}"), Triple(Icons.Default.Dns, server?.title ?: "?", if (t.remote) ":${t.bindPort}" else ""), Triple(Icons.Default.Lan, t.destHost, ":${t.destPort}"))
                Route(if (t.remote) listOf(ends[1], ends[0], ends[2]) else ends, on && err != null)
                if (known && !err.isNullOrEmpty()) Text(err, Modifier.padding(horizontal = SIDE), color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth().padding(horizontal = SIDE), Arrangement.End) {
                    SpringIconButton({ edit = t }, enabled = !on) { Icon(Icons.Default.Edit, tr("编辑", "Edit")) }
                    DeleteButton({ Tunnels.stop(t.id); Store.update { d -> d.copy(tunnels = d.tunnels - t) } })
                }
            }
        }
    }
    edit?.let { TunnelDialog(it, data) { edit = null } }
}

/** The stations of a connection in the order in which data is asked for; dots travel along while it is open. */
@Composable
private fun Route(ends: List<Triple<ImageVector, String, String>>, moving: Boolean) {
    val cs = MaterialTheme.colorScheme
    val clock = if (moving) rememberClock(1100) else null
    Box(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 12.dp).clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer.copy(alpha = .55f)).padding(vertical = 12.dp, horizontal = 6.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val y = 22.dp.toPx()
            val gap = 9.dp.toPx()
            drawLine(cs.primary.copy(alpha = if (moving) 1f else .4f), Offset(size.width / 6, y), Offset(size.width * 5 / 6, y), 3.5f.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(.1f, gap), -(clock?.value ?: 0f) * gap))
        }
        Row { ends.forEach { (icon, name, port) ->
            Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).background(cs.primary, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = cs.onPrimary) }
                Text(name, Modifier.padding(top = 6.dp), color = cs.onPrimaryContainer, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                if (port.isNotEmpty()) Text(port, color = cs.onPrimaryContainer, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
            }
        } }
    }
}

@Composable
private fun TunnelDialog(init: Tunnel, data: AppData, close: () -> Unit) {
    var t by remember { mutableStateOf(init) }
    var bind by remember { mutableStateOf(init.bindPort.takeIf { it > 0 }?.toString().orEmpty()) }
    var dest by remember { mutableStateOf(init.destPort.takeIf { it > 0 }?.toString().orEmpty()) }
    val r = t.copy(bindPort = bind.toIntOrNull() ?: 0, destPort = dest.toIntOrNull() ?: 0, destHost = t.destHost.trim())
    // Android apps cannot listen on privileged ports
    val ok = r.bindPort in (if (r.remote) 1 else 1024)..65535 && r.destPort in 1..65535 && r.destHost.isNotEmpty()
    SpringDialog(close, {
        SpringTextButton({ Store.update { d -> d.copy(tunnels = if (d.tunnels.any { it.id == r.id }) d.tunnels.map { if (it.id == r.id) r else it } else d.tunnels + r) }; close() }, enabled = ok) { Text(tr("保存", "Save")) }
    }, dismissButton = { SpringTextButton(close) { Text(tr("取消", "Cancel")) } }, title = { Text(tr("SSH 隧道", "SSH tunnel")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpringChip(!t.remote, { t = t.copy(remote = false) }, { Text(tr("本地 (-L)", "Local (-L)")) })
                SpringChip(t.remote, { t = t.copy(remote = true) }, { Text(tr("远程 (-R)", "Remote (-R)")) })
            }
            Field(tr("名称（可选）", "Name (optional)"), t.name) { t = t.copy(name = it) }
            Pick(tr("服务器", "Server"), data.servers.map { it.id to it.title }, t.serverId) { t = t.copy(serverId = it) }
            Field(if (t.remote) tr("服务器监听端口", "Server listen port") else tr("手机监听端口（≥1024）", "Phone listen port (≥1024)"), bind, type = KeyboardType.Number) { bind = it }
            Field(tr("目标主机", "Target host"), t.destHost, type = KeyboardType.Uri) { t = t.copy(destHost = it) }
            Field(tr("目标端口", "Target port"), dest, type = KeyboardType.Number) { dest = it }
        }
    })
}
