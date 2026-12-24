package dev.skiff.ssh

import com.jcraft.jsch.Channel
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Proxy
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64

/** Trust on first use; a changed key is refused until the user clears the pinned one. */
private object PinnedKeys : HostKeyRepository {
    override fun check(host: String, key: ByteArray): Int {
        val b64 = Base64.getEncoder().encodeToString(key)
        val known = Store.now.hostKeys[host]
        if (known == null) {
            Store.update { it.copy(hostKeys = it.hostKeys + (host to b64)) }
            return HostKeyRepository.OK
        }
        return if (known == b64) HostKeyRepository.OK else HostKeyRepository.CHANGED
    }

    override fun add(hostkey: HostKey?, ui: UserInfo?) {}
    override fun remove(host: String?, type: String?) {}
    override fun remove(host: String?, type: String?, key: ByteArray?) {}
    override fun getKnownHostsRepositoryID(): String = "skiff"
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> {
        val b64 = Store.now.hostKeys[host] ?: return emptyArray()
        val hk = HostKey(host, Base64.getDecoder().decode(b64))
        return if (type == null || hk.type == type) arrayOf(hk) else emptyArray()
    }
}

fun fingerprint(b64: String): String = "SHA256:" + Base64.getEncoder().withoutPadding()
    .encodeToString(MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(b64)))

/** Carries a session over a direct-tcpip channel of the bastion, like OpenSSH's ProxyJump. */
private class JumpProxy(private val via: Session) : Proxy {
    private var ch: ChannelDirectTCPIP? = null
    private var ins: InputStream? = null
    private var outs: OutputStream? = null
    override fun connect(sf: SocketFactory?, host: String, port: Int, timeout: Int) {
        val c = via.openChannel("direct-tcpip") as ChannelDirectTCPIP
        c.setHost(host)
        c.setPort(port)
        ins = c.inputStream
        outs = c.outputStream
        c.connect(timeout)
        ch = c
    }

    override fun getInputStream(): InputStream? = ins
    override fun getOutputStream(): OutputStream? = outs
    override fun getSocket(): Socket? = null
    override fun close() { ch?.disconnect() }
}

class SshLink private constructor(val session: Session, private val parent: SshLink?) {
    val alive: Boolean get() = session.isConnected && (parent?.alive ?: true)

    fun close() {
        runCatching { session.disconnect() }
        parent?.close()
    }

    /** Runs [cmd], optionally feeding [stdin]; returns combined output. Blocking and interruptible. */
    fun exec(cmd: String, stdin: String? = null, timeoutMs: Long = 20_000): String {
        val ch = session.openChannel("exec") as ChannelExec
        try {
            ch.setCommand(cmd)
            val out = ByteArrayOutputStream()
            ch.setInputStream(stdin?.byteInputStream())
            ch.setErrStream(ByteArrayOutputStream())
            val ins = ch.inputStream
            ch.connect(10_000)
            val buf = ByteArray(8192)
            val deadline = System.nanoTime() + timeoutMs * 1_000_000
            while (true) {
                while (ins.available() > 0) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                if (ch.isClosed && ins.available() == 0) break
                if (!alive) throw IOException(tr("连接已断开", "Connection lost"))
                if (System.nanoTime() > deadline) throw IOException(tr("命令超时", "Command timed out"))
                Thread.sleep(15)
            }
            return out.toString("UTF-8")
        } finally {
            ch.disconnect()
        }
    }

    /** Feeds a POSIX script to `sh`, so the user's login shell doesn't matter. */
    fun script(text: String, timeoutMs: Long = 20_000) = exec("sh", text + "\n", timeoutMs)

    /** Follows a long-running command; a pty makes the remote side exit when we disconnect. */
    fun follow(cmd: String): Pair<Channel, InputStream> {
        val ch = session.openChannel("exec") as ChannelExec
        ch.setCommand(cmd)
        ch.setPty(true)
        val ins = ch.inputStream
        ch.connect(10_000)
        return ch to ins
    }

    fun shell(cols: Int, rows: Int): ChannelShell {
        val ch = session.openChannel("shell") as ChannelShell
        ch.setPtyType("xterm-256color", cols, rows, 0, 0)
        return ch
    }

    companion object {
        /** [interactive] lets the server ask the user for a password or one-time code. */
        fun open(server: Server, visited: Set<String> = emptySet(), interactive: Boolean = false): SshLink {
            if (server.id in visited) throw IOException(tr("跳板机配置形成循环", "Bastion loop"))
            val parent = server.bastionId?.let { bid ->
                val b = Store.now.servers.find { it.id == bid } ?: throw IOException(tr("跳板机不存在", "Bastion not found"))
                open(b, visited + server.id, interactive)
            }
            try {
                val jsch = JSch()
                jsch.hostKeyRepository = PinnedKeys
                val key = server.keyId?.let { id -> Store.now.keys.find { it.id == id } ?: throw IOException(tr("所选密钥已被删除", "The selected key was deleted")) }
                val pemText = key?.privateKey ?: server.privateKey
                val pass = key?.passphrase ?: server.passphrase
                if (pemText.isNotBlank()) {
                    val pem = pemText.trim().replace("\r\n", "\n") + "\n"
                    jsch.addIdentity("key", pem.toByteArray(), null, pass.ifEmpty { null }?.toByteArray())
                }
                val s = jsch.getSession(server.user, server.host, server.port)
                s.setHostKeyAlias(server.hostAlias)
                val password = server.password.ifEmpty { Ask.passwords[server.id].orEmpty() }
                if (password.isNotEmpty()) s.setPassword(password)
                val prompter = if (interactive) Ask.Prompter(server).also { s.userInfo = it } else null
                s.setConfig("StrictHostKeyChecking", "yes")
                s.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive")
                if (parent != null) s.setProxy(JumpProxy(parent.session))
                s.serverAliveInterval = 15_000
                s.serverAliveCountMax = 3
                s.connect(15_000)
                prompter?.typed?.let { Ask.passwords[server.id] = it; Monitor.retry(server.id) }
                return SshLink(s, parent)
            } catch (e: Exception) {
                parent?.close()
                throw e
            }
        }

        fun explain(e: Throwable): String {
            val m = e.message ?: e.javaClass.simpleName
            return when {
                "has been changed" in m || "HostKey" in m -> tr("服务器指纹已改变，已拒绝连接。确认是你重装了系统后，可在编辑页清除旧指纹。", "Host key changed; connection refused. If you reinstalled the server, clear the pinned key in Edit.")
                "Auth fail" in m || "Auth cancel" in m || "Too many authentication" in m -> tr("登录失败：用户名、密码或密钥不对", "Authentication failed")
                "invalid privatekey" in m -> tr("私钥格式无法识别", "Unrecognised private key")
                "UnknownHost" in m || "Unable to resolve" in m -> tr("找不到主机", "Unknown host")
                "timeout" in m || "timed out" in m -> tr("连接超时", "Timed out")
                "refused" in m -> tr("连接被拒绝", "Connection refused")
                else -> m
            }
        }
    }
}
