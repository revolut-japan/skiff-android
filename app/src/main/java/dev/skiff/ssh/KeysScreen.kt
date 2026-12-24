package dev.skiff.ssh

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Pending(val name: String, val bytes: ByteArray, val wrong: Boolean)

/** Parses key material, asking for a passphrase when needed. Returns a function to feed it with. */
@Composable
private fun rememberKeyIntake(done: (SshKey) -> Unit): (String, ByteArray) -> Unit {
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pending?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun take(name: String, bytes: ByteArray, pass: String) {
        scope.launch {
            // key derivation of protected files is deliberately slow
            val r = withContext(Dispatchers.Default) { runCatching { Keys.save(Keys.parse(name, bytes, pass)) } }
            pending = null
            r.onSuccess(done).onFailure { e -> if (e is NeedPassphrase) pending = Pending(name, bytes, e.wrong) else error = e.message ?: "$e" }
        }
    }
    pending?.let { p ->
        var pass by remember(p) { mutableStateOf("") }
        var busy by remember(p) { mutableStateOf(false) }
        SpringDialog({ pending = null }, { SpringButton({ busy = true; take(p.name, p.bytes, pass) }, enabled = pass.isNotEmpty() && !busy) { Text(tr("解锁", "Unlock")) } },
            dismissButton = { SpringTextButton({ pending = null }) { Text(tr("取消", "Cancel")) } }, icon = { Icon(Icons.Default.Lock, null) }, title = { Text(tr("密钥有口令保护", "Key is protected")) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.name)
                OutlinedTextField(pass, { pass = it }, label = { Text(tr("密钥口令", "Passphrase")) }, singleLine = true, isError = p.wrong && pass.isEmpty(),
                    supportingText = if (p.wrong) ({ Text(tr("口令不对，请重试", "Wrong passphrase, try again")) }) else null,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (busy) WavyLine()
            }
        }
    }
    error?.let { SpringDialog({ error = null }, { SpringTextButton({ error = null }) { Text(tr("好", "OK")) } }, title = { Text(tr("无法导入", "Cannot import")) }) { Text(it) } }
    return { n, b -> take(n, b, "") }
}

/** Returns a click handler that opens the system file picker for a private key. */
@Composable
fun rememberKeyImporter(done: (SshKey) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val intake = rememberKeyIntake(done)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val (name, bytes) = withContext(Dispatchers.IO) {
                val n = runCatching { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
                // one byte past the limit is enough for the size check to fail
                (n ?: "key") to runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { s ->
                        val out = java.io.ByteArrayOutputStream()
                        val b = ByteArray(8192)
                        while (out.size() <= 64 * 1024) { val k = s.read(b); if (k < 0) break; out.write(b, 0, k) }
                        out.toByteArray()
                    }
                }.getOrDefault(ByteArray(0))
            }
            intake(name.removeSuffix(".pem").removeSuffix(".ppk").removeSuffix(".key"), bytes)
        }
    }
    // key files rarely have a registered type, so nothing may be filtered out
    return { pick.launch(arrayOf("*/*")) }
}

@Composable
fun KeysScreen(data: AppData) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<SshKey?>(null) }
    var installing by remember { mutableStateOf<SshKey?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val import = rememberKeyImporter { }
    val intake = rememberKeyIntake { }
    Page(tr("SSH 密钥", "SSH keys")) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpringButton(import) { Icon(Icons.Default.FileOpen, null, Modifier.size(18.dp)); Text(tr(" 导入文件", " Import file")) }
                    SpringTonalButton({ dialog = "paste" }) { Text(tr("粘贴", "Paste")) }
                    SpringTonalButton({ dialog = "generate" }) { Text(tr("生成新密钥", "Generate")) }
                }
                Text(tr("支持 OpenSSH、PEM、PKCS#8 与 PuTTY (.ppk) 格式，带口令的也可以。私钥只加密保存在本机。", "OpenSSH, PEM, PKCS#8 and PuTTY (.ppk), with or without passphrase. Private keys stay encrypted on this device."),
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (data.keys.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Key, null, Modifier.size(52.dp).appear(1), tint = MaterialTheme.colorScheme.primary)
                    Text(tr("还没有密钥", "No keys yet"), textAlign = TextAlign.Center)
                }
            }
            itemsIndexed(data.keys, key = { _, k -> k.id }) { i, k ->
                val used = data.servers.filter { it.keyId == k.id }
                Box(Modifier.animateItem(Motion.effects(), Motion.default(), Motion.effects()).appear(i)) {
                    Section(k.name) {
                        Text(k.type, style = MaterialTheme.typography.labelLarge)
                        Text(k.fingerprint, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (used.isEmpty()) tr("尚未使用", "Not in use") else tr("用于：", "Used by: ") + used.joinToString("、") { it.title }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SpringTonalButton({ installing = k }, enabled = data.servers.isNotEmpty()) { Text(tr("安装到服务器", "Install on server")) }
                            Spacer(Modifier.weight(1f))
                            SpringIconButton({ ctx.copy(k.publicKey) }) { Icon(Icons.Default.ContentCopy, tr("复制公钥", "Copy public key")) }
                            DeleteButton({ deleting = k })
                        }
                    }
                }
            }
        }
    }
    val cancel = @Composable { SpringTextButton({ dialog = null; installing = null }) { Text(tr("取消", "Cancel")) } }
    if (dialog == "paste") {
        var name by remember { mutableStateOf("") }
        var text by remember { mutableStateOf("") }
        SpringDialog({ dialog = null }, { SpringButton({ dialog = null; intake(name.ifBlank { tr("粘贴的密钥", "Pasted key") }, text.toByteArray()) }, enabled = text.isNotBlank()) { Text(tr("导入", "Import")) } }, cancel, title = { Text(tr("粘贴私钥", "Paste private key")) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(tr("名称", "Name"), name) { name = it }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("-----BEGIN …") }, minLines = 5, maxLines = 8, textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        }
    }
    if (dialog == "generate") {
        var name by remember { mutableStateOf("") }
        var rsa by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        SpringDialog({ if (!busy) dialog = null }, {
            SpringButton({
                busy = true
                scope.launch {
                    runCatching { withContext(Dispatchers.Default) { Keys.save(Keys.generate(name.ifBlank { android.os.Build.MODEL }, rsa == 1)) } }.onFailure { message = "$it" }
                    dialog = null
                }
            }, enabled = !busy) { Text(tr("生成", "Generate")) }
        }, cancel, icon = { Icon(Icons.Default.Key, null) }, title = { Text(tr("生成新密钥", "Generate key")) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(tr("名称", "Name"), name) { name = it }
                SegmentedPill(listOf(tr("Ed25519（推荐）", "Ed25519"), "RSA 4096"), rsa, { rsa = it })
                if (busy) WavyLine()
            }
        }
    }
    installing?.let { k ->
        var target by remember(k) { mutableStateOf(data.servers.first().id) }
        var busy by remember(k) { mutableStateOf(false) }
        SpringDialog({ if (!busy) installing = null }, {
            SpringButton({
                busy = true
                scope.launch {
                    val s = data.servers.first { it.id == target }
                    message = withContext(Dispatchers.IO) { runCatching { Keys.install(k, s) }.fold({ tr("已安装，${s.title} 现在使用密钥登录", "Installed. ${s.title} now logs in with this key") }, { SshLink.explain(it) }) }
                    installing = null
                }
            }, enabled = !busy) { Text(tr("安装", "Install")) }
        }, cancel, icon = { Icon(Icons.Default.Key, null) }, title = { Text(tr("安装公钥", "Install public key")) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("用现有方式登录服务器，把「${k.name}」的公钥加入 ~/.ssh/authorized_keys，验证成功后改用密钥登录。", "Logs in the current way, adds the public key of “${k.name}” to ~/.ssh/authorized_keys, and switches to it once it works."))
                Pick(tr("服务器", "Server"), data.servers.map { it.id to it.title }, target) { target = it }
                if (busy) WavyLine()
            }
        }
    }
    deleting?.let { k ->
        Confirm(tr("删除密钥 ${k.name}？", "Delete key ${k.name}?"), tr("使用它的服务器会改回密码登录。没有其他备份的话，这把私钥将无法找回。", "Servers using it fall back to passwords. Without a backup this private key is gone for good."), { deleting = null }) {
            Store.update { d -> d.copy(keys = d.keys.filter { it.id != k.id }, servers = d.servers.map { if (it.keyId == k.id) it.copy(keyId = null) else it }) }
        }
    }
    message?.let { SpringDialog({ message = null }, { SpringTextButton({ message = null }) { Text(tr("好", "OK")) } }) { Text(it) } }
}

/** Login questions raised by [Ask], on top of whatever page is showing. */
@Composable
fun AskDialog() {
    val r by Ask.current.collectAsStateWithLifecycle()
    val q = r ?: return
    key(q) {
        val a = remember { mutableStateListOf(*Array(q.prompts.size) { "" }) }
        val cancel = { q.answer.complete(null); Unit }
        SpringDialog(cancel, { SpringButton({ q.answer.complete(a.toList()) }) { Text(tr("登录", "Log in")) } }, { SpringTextButton(cancel) { Text(tr("取消", "Cancel")) } },
            icon = { Icon(Icons.Default.Lock, null) }, title = { Text(q.title) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(q.server)
                q.prompts.forEachIndexed { i, p ->
                    OutlinedTextField(a[i], { a[i] = it }, Modifier.fillMaxWidth(), label = { Text(p) }, singleLine = true,
                        visualTransformation = if (q.echo[i]) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = if (q.echo[i]) KeyboardType.Text else KeyboardType.Password))
                }
                Text(tr("只在本次运行期间记住，不会保存", "Kept for this run only, never saved"), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
