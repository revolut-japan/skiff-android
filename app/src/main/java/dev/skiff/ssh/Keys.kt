package dev.skiff.ssh

import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.flow.MutableStateFlow
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class NeedPassphrase(val wrong: Boolean) : Exception()

object Keys {
    private const val MAX = 64 * 1024

    /** Reads OpenSSH, PEM, PKCS#8 and PuTTY (.ppk) private keys. */
    fun parse(name: String, bytes: ByteArray, passphrase: String): SshKey {
        require(bytes.size <= MAX) { tr("文件太大，不像是密钥", "File is too large to be a key") }
        val text = String(bytes).replace("\r\n", "\n").trim().removePrefix("\uFEFF") + "\n"
        require(!Regex("^(ssh-|ecdsa-|sk-)\\S+ AAAA").containsMatchIn(text)) { tr("这是公钥（.pub），请选择对应的私钥文件", "This is a public key (.pub); choose the private key") }
        require("PRIVATE KEY" in text || text.startsWith("PuTTY-User-Key-File")) { tr("文件里没有找到私钥", "No private key found in this file") }
        val kp = try { KeyPair.load(JSch(), text.toByteArray(), null) } catch (e: JSchException) {
            throw IllegalArgumentException(tr("无法识别的私钥格式", "Unrecognised private key format"), e)
        }
        try {
            if (kp.isEncrypted && !kp.decrypt(passphrase.toByteArray())) throw NeedPassphrase(passphrase.isNotEmpty())
            val blob = kp.publicKeyBlob ?: throw IllegalArgumentException(tr("无法识别的私钥格式", "Unrecognised private key format"))
            return describe(name, blob, text, passphrase)
        } finally { kp.dispose() }
    }

    fun generate(name: String, rsa: Boolean): SshKey {
        if (rsa) {
            val kp = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 4096)
            try {
                val out = ByteArrayOutputStream()
                kp.writePrivateKey(out)
                return describe(name, kp.publicKeyBlob, out.toString("UTF-8"), "")
            } finally { kp.dispose() }
        }
        // JSch cannot export Ed25519 keys, BouncyCastle writes the OpenSSH format directly
        val key = Ed25519PrivateKeyParameters(SecureRandom())
        val body = Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(OpenSSHPrivateKeyUtil.encodePrivateKey(key))
        val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n$body\n-----END OPENSSH PRIVATE KEY-----\n"
        return describe(name, OpenSSHPublicKeyUtil.encodePublicKey(key.generatePublicKey()), pem, "")
    }

    private fun describe(name: String, blob: ByteArray, text: String, pass: String): SshKey {
        // an SSH public blob starts with its length-prefixed algorithm name
        val n = ((blob[0].toInt() and 255) shl 24) or ((blob[1].toInt() and 255) shl 16) or ((blob[2].toInt() and 255) shl 8) or (blob[3].toInt() and 255)
        val alg = String(blob, 4, n)
        val b64 = Base64.getEncoder().encodeToString(blob)
        val label = name.filter { it.isLetterOrDigit() || it in "._-" }.ifEmpty { "key" }
        return SshKey(name = name, type = alg, fingerprint = fingerprint(b64), publicKey = "$alg $b64 skiff-$label", privateKey = text, passphrase = pass)
    }

    /** Same key imported twice stays one entry. */
    fun save(k: SshKey): SshKey {
        var kept = k
        Store.update { d ->
            val old = d.keys.find { it.fingerprint == k.fingerprint }
            if (old == null) d.copy(keys = d.keys + k)
            else { kept = k.copy(id = old.id, name = old.name); d.copy(keys = d.keys.map { if (it.id == old.id) kept else it }) }
        }
        return kept
    }

    /** ssh-copy-id: adds the public key once, then proves that it logs in before relying on it. Blocking. */
    fun install(k: SshKey, server: Server) {
        val pub = k.publicKey.replace("'", "")
        val l = SshLink.open(server, interactive = true)
        try {
            val o = l.script(
                """
                umask 077; mkdir -p ~/.ssh && touch ~/.ssh/authorized_keys || exit 1
                f=~/.ssh/authorized_keys
                [ -s "${'$'}f" ] && [ -n "${'$'}(tail -c 1 "${'$'}f")" ] && echo >> "${'$'}f"
                grep -qF '${pub.split(' ')[1]}' "${'$'}f" || printf '%s\n' '$pub' >> "${'$'}f"
                grep -qF '${pub.split(' ')[1]}' "${'$'}f" && echo INSTALLED
                """.trimIndent()
            )
            check("INSTALLED" in o) { tr("写入 authorized_keys 失败", "Could not write authorized_keys") }
        } finally { l.close() }
        try { SshLink.open(server.copy(password = "", privateKey = k.privateKey, passphrase = k.passphrase, keyId = null)).close() } catch (e: Exception) {
            throw IllegalStateException(tr("公钥已写入，但服务器仍拒绝用它登录：", "Key was added, but the server still rejects it: ") + SshLink.explain(e), e)
        }
        Store.update { d -> d.copy(servers = d.servers.map { if (it.id == server.id) it.copy(keyId = k.id, privateKey = "", passphrase = "") else it }) }
    }

    /** Moves keys stored inside server entries (version 1.0) to the shared key list. */
    fun migrate(d: AppData): AppData {
        if (d.servers.none { it.privateKey.isNotBlank() }) return d
        val keys = d.keys.toMutableList()
        val servers = d.servers.map { s ->
            if (s.privateKey.isBlank()) return@map s
            val k = runCatching { parse(s.title, s.privateKey.toByteArray(), s.passphrase) }.getOrNull() ?: return@map s
            val id = keys.find { it.fingerprint == k.fingerprint }?.id ?: k.id.also { keys += k }
            s.copy(keyId = id, privateKey = "", passphrase = "")
        }
        return d.copy(servers = servers, keys = keys)
    }
}

/** Accepts "ssh -p 22 user@host", "ssh://user@host:22" and "user@host:22". */
fun parseTarget(text: String, s: Server): Server? {
    var t = text.trim()
    var port: Int? = null
    var user: String? = null
    if (t.startsWith("ssh ")) {
        val a = t.split(Regex("\\s+")).drop(1)
        var i = 0
        var host: String? = null
        while (i < a.size) {
            when {
                a[i] == "-p" -> port = a.getOrNull(++i)?.toIntOrNull()
                a[i].startsWith("-p") -> port = a[i].drop(2).toIntOrNull()
                a[i] == "-l" -> user = a.getOrNull(++i)
                a[i] in setOf("-i", "-J", "-L", "-R", "-D", "-o", "-F") -> i++
                a[i].startsWith("-") -> {}
                host == null -> host = a[i]
            }
            i++
        }
        t = host ?: return null
    } else if (!t.startsWith("ssh://") && '@' !in t) return null
    t = t.removePrefix("ssh://").substringBefore('/')
    if ('@' in t) { user = t.substringBeforeLast('@').substringBefore(':'); t = t.substringAfterLast('@') }
    if (t.startsWith("[")) { t.substringAfter("]:", "").toIntOrNull()?.let { port = it }; t = t.substringAfter('[').substringBefore(']') }
    else if (t.count { it == ':' } == 1) { port = t.substringAfter(':').toIntOrNull() ?: port; t = t.substringBefore(':') }
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    return s.copy(host = t, port = port?.takeIf { it in 1..65535 } ?: s.port, user = user?.ifEmpty { null } ?: s.user)
}

/** Questions a server asks while logging in: missing passwords and one-time codes. */
object Ask {
    class Request(val server: String, val title: String, val prompts: List<String>, val echo: List<Boolean>, val answer: CompletableFuture<List<String>?> = CompletableFuture())

    val current = MutableStateFlow<Request?>(null)
    /** Passwords typed for this run only; never written to disk. */
    val passwords = ConcurrentHashMap<String, String>()

    @Synchronized
    private fun ask(r: Request): List<String>? {
        current.value = r
        return try { r.answer.get(110, TimeUnit.SECONDS) } catch (e: Exception) { null } finally { current.value = null }
    }

    class Prompter(private val s: Server) : UserInfo, UIKeyboardInteractive {
        var typed: String? = null; private set
        private var usedSaved = false

        override fun getPassword(): String? = typed
        override fun getPassphrase(): String? = null
        override fun promptPassword(m: String?): Boolean {
            typed = ask(Request(s.title, tr("输入密码", "Enter password"), listOf("${s.user}@${s.host}"), listOf(false)))?.first()
            return typed != null
        }
        override fun promptPassphrase(m: String?) = false
        override fun promptYesNo(m: String?) = false
        override fun showMessage(m: String?) {}
        override fun promptKeyboardInteractive(dest: String?, name: String?, instruction: String?, prompt: Array<String>, echo: BooleanArray): Array<String>? {
            if (prompt.isEmpty()) return emptyArray()
            val saved = s.password.ifEmpty { typed ?: passwords[s.id].orEmpty() }
            if (!usedSaved && saved.isNotEmpty() && prompt.size == 1 && "assword" in prompt[0]) { usedSaved = true; return arrayOf(saved) }
            val a = ask(Request(s.title, instruction?.trim()?.ifEmpty { null } ?: tr("登录验证", "Verification"), prompt.map { it.trim().trimEnd(':') }, echo.toList())) ?: return null
            if (prompt.size == 1 && "assword" in prompt[0]) typed = a[0]
            return a.toTypedArray()
        }
    }
}
