package dev.skiff.ssh

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DeleteServer(data: AppData, s: Server, dismiss: () -> Unit) =
    Confirm(tr("删除 ${s.title}？", "Delete ${s.title}?"), tr("会同时删除它的密码和隧道配置，密钥列表里的密钥会保留。", "Its password and tunnels are deleted too. Keys in the key list stay."), dismiss) {
        data.tunnels.filter { it.serverId == s.id }.forEach { Tunnels.stop(it.id) }
        Nav.stack.removeAll { it is Screen.Detail && it.id == s.id }
        Store.update { d ->
            d.copy(
                servers = d.servers.filter { it.id != s.id }.map { if (it.bastionId == s.id) it.copy(bastionId = null) else it },
                tunnels = d.tunnels.filter { it.serverId != s.id }, hostKeys = d.hostKeys - s.hostAlias
            )
        }
    }

@Composable
fun Confirm(title: String, text: String, dismiss: () -> Unit, ok: () -> Unit) = SpringDialog(
    dismiss, { SpringTextButton({ ok(); dismiss() }) { Text(tr("确定", "OK"), color = MaterialTheme.colorScheme.error) } },
    dismissButton = { SpringTextButton(dismiss) { Text(tr("取消", "Cancel")) } }, title = { Text(title) }, danger = true) { Text(text) }

fun gb(kb: Long) = (kb / 1048576.0).let { if (it >= 10) "%.0f".format(it) else "%.1f".format(it) }

@Composable
fun AlertDialogFor(s: Server, dismiss: () -> Unit) {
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

/** A block of results inside a sheet. */
@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f)).padding(16.dp), Arrangement.spacedBy(8.dp)
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
fun KV(k: String, v: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(k, Modifier.weight(.35f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Text(v, Modifier.weight(.65f), style = MaterialTheme.typography.bodyMedium)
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
    Page(if (original == null || copied) tr("添加服务器", "Add server") else tr("编辑服务器", "Edit server"), hull = artColor(s.id), actions = {
        if (original != null && !copied) SpringIconButton({ edit(s.copy(id = newId(), name = s.title + tr(" 副本", " copy"))); copied = true }) { Icon(Icons.Default.ContentCopy, tr("复制为新服务器", "Duplicate")) }
    }) {
        // Test and Save stay in view, and so does what the test has to say
        val foot = @Composable {
            if (testing) WavyLine()
            result?.let { (ok, t) -> Text(t, Modifier.appear(0), color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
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
        }
        BoxWithConstraints {
            // little is left beside a keyboard in landscape
            val pinned = maxHeight > 300.dp
            Column {
                Column(Modifier.weight(1f, false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    OutlinedTextField(s.password, { edit(s.copy(password = it)) }, Modifier.fillMaxWidth(), shape = FieldShape,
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
                    data.hostKeys[ready.hostAlias]?.let { k ->
                        Section(tr("主机指纹", "Host key")) {
                            Text(fingerprint(k), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            SpringTextButton({ Store.update { it.copy(hostKeys = it.hostKeys - ready.hostAlias) } }) { Text(tr("清除（重装系统后使用）", "Clear (after a reinstall)")) }
                        }
                    }
                    if (!pinned) foot()
                }
                if (pinned) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) { foot() }
                }
            }
        }
    }
}

val FieldShape = RoundedCornerShape(18.dp)

@Composable
fun Field(label: String, v: String, mod: Modifier = Modifier.fillMaxWidth(), type: KeyboardType = KeyboardType.Text, set: (String) -> Unit) =
    OutlinedTextField(v, set, mod, shape = FieldShape, label = { Text(label) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Pick(label: String, options: List<Pair<T, String>>, value: T, set: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(options.find { it.first == value }?.second.orEmpty(), {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(), shape = FieldShape, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        ExposedDropdownMenu(open, { open = false }) { options.forEach { (v, t) -> DropdownMenuItem({ Text(t) }, { set(v); open = false }) } }
    }
}
