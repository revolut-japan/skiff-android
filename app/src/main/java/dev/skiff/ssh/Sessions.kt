package dev.skiff.ssh

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jcraft.jsch.ChannelShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.util.concurrent.Executors

/** One interactive shell with its own SSH connection. */
class TermSession(val server: Server) {
    val term = Term(80, 24) { send(it) }
    /** Called from the reader thread whenever the screen changed. */
    @Volatile var onUpdate: (() -> Unit)? = null
    var status by mutableStateOf(Status.CONNECTING); private set
    var error by mutableStateOf<String?>(null); private set
    /** One-shot Ctrl modifier from the key bar. */
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)

    private val writer = Executors.newSingleThreadExecutor()
    @Volatile private var link: SshLink? = null
    @Volatile private var channel: ChannelShell? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var generation = 0

    init { connect() }

    fun connect() {
        val gen = ++generation
        status = Status.CONNECTING; error = null
        appScope.launch(Dispatchers.IO) {
            var l: SshLink? = null
            var why: String? = null
            try {
                val target = Store.now.servers.find { it.id == server.id } ?: server
                l = SshLink.open(target, interactive = true)
                if (gen != generation) { l.close(); return@launch }
                link = l
                val (c, r) = synchronized(term) { term.cols to term.rows }
                val ch = l.shell(c, r)
                val ins = ch.inputStream
                out = ch.outputStream
                ch.connect(15_000)
                channel = ch
                // the view may have been laid out while we were connecting
                synchronized(term) { if (term.cols != c || term.rows != r) ch.setPtySize(term.cols, term.rows, 0, 0) }
                status = Status.ONLINE
                Monitor.reconcile()
                if (target.startup.isNotBlank()) send(target.startup.trim() + "\r")
                val buf = ByteArray(16384)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    synchronized(term) { term.feed(buf, n) }
                    onUpdate?.invoke()
                }
            } catch (e: Exception) {
                why = SshLink.explain(e)
            } finally {
                l?.close()
            }
            if (gen == generation) {
                out = null; channel = null; link = null
                error = why ?: tr("会话已结束", "Session ended")
                status = Status.OFFLINE
                Monitor.reconcile()
            }
        }
    }

    fun send(s: String) = send(s.toByteArray())
    private fun send(b: ByteArray) {
        if (writer.isShutdown) return
        writer.execute { runCatching { out?.run { write(b); flush() } } }
    }

    /** Text typed by the user, with the sticky modifiers applied to its first character. */
    fun type(text: String) {
        if (text.isEmpty()) return
        var t = text.replace('\n', '\r')
        if (ctrl) { t = ctrlChar(t[0]) + t.drop(1); ctrl = false }
        if (alt) { t = "\u001b$t"; alt = false }
        send(t)
    }

    fun paste(text: String) {
        val t = text.replace("\r\n", "\n").replace('\n', '\r')
        val br = synchronized(term) { term.bracketedPaste }
        // an embedded end marker would let pasted text escape the bracket
        send(if (br) "\u001b[200~" + t.replace("\u001b[201~", "") + "\u001b[201~" else t)
    }

    fun arrow(c: Char) {
        val mod = 1 + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
        val app = synchronized(term) { term.appCursor }
        ctrl = false; alt = false
        send(if (mod > 1) "\u001b[1;$mod$c" else if (app) "\u001bO$c" else "\u001b[$c")
    }

    fun resize(cols: Int, rows: Int) {
        synchronized(term) { if (term.cols == cols && term.rows == rows) return; term.resize(cols, rows) }
        if (!writer.isShutdown) writer.execute { runCatching { channel?.setPtySize(cols, rows, 0, 0) } }
    }

    fun close() {
        generation++
        writer.shutdown()
        val l = link
        link = null
        appScope.launch(Dispatchers.IO) { l?.close(); Monitor.reconcile() }
    }

    companion object {
        fun ctrlChar(c: Char): String = when (c) {
            in 'a'..'z' -> (c - 'a' + 1).toChar().toString()
            in '@'..'_' -> (c - '@').toChar().toString()
            ' ' -> "\u0000"
            '?' -> "\u007f"
            else -> c.toString()
        }
    }
}

object Sessions {
    val list = mutableStateListOf<TermSession>()
    var current by mutableStateOf<TermSession?>(null)
    fun anyLive() = list.toList().any { it.status != Status.OFFLINE }

    fun open(s: Server) { TermSession(s).let { list += it; current = it } }
    fun close(t: TermSession) {
        list -= t
        if (current === t) current = list.lastOrNull()
        t.close()
    }
}
