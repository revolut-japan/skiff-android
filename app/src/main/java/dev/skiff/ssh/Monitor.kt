package dev.skiff.ssh

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException

enum class Status { CONNECTING, ONLINE, OFFLINE }

class Point(val cpu: Float, val mem: Float, val rx: Float, val tx: Float)

data class ServerState(
    val status: Status = Status.CONNECTING,
    val error: String? = null,
    val metrics: Metrics? = null,
    val info: Info? = null,
    val exit: ExitInfo? = null,
    val latencyMs: Long? = null,
    val history: List<Point> = emptyList(),
)

val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

object Monitor {
    private class Running(val key: Any, val job: Job) { @Volatile var link: SshLink? = null }

    private val running = HashMap<String, Running>()
    private val flow = MutableStateFlow<Map<String, ServerState>>(emptyMap())
    val states: StateFlow<Map<String, ServerState>> = flow
    /** Servers whose refresh the user has put on hold; not persisted, a restart resumes them. */
    val paused = MutableStateFlow<Set<String>>(emptySet())
    fun pause(id: String, on: Boolean) = paused.update { if (on) it + id else it - id }
    @Volatile private var foreground = false
    private lateinit var app: Application

    fun init(a: Application) {
        app = a
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { foreground = true; reconcile() }
            override fun onStop(owner: LifecycleOwner) { foreground = false; reconcile() }
        })
        appScope.launch { Store.data.collect { reconcile() } }
    }

    /** Connection-relevant fields only, so editing alerts or names doesn't drop the link. */
    private fun key(s: Server, all: List<Server>, depth: Int = 0): Any = listOf(
        s.host, s.port, s.user, s.password, s.privateKey, s.passphrase, s.keyId, Store.now.keys.find { it.id == s.keyId }?.fingerprint,
        s.bastionId?.takeIf { depth < 8 }?.let { b -> all.find { it.id == b }?.let { key(it, all, depth + 1) } ?: "missing" },
    )

    @Synchronized
    fun reconcile() {
        val d = Store.now
        KeepAliveService.sync(app, foreground)
        val want = if (foreground || d.settings.background) d.servers else emptyList()
        val keys = want.associate { it.id to key(it, d.servers) }
        running.entries.removeAll { (id, r) -> (keys[id] != r.key).also { if (it) { r.job.cancel(); r.link?.let { l -> appScope.launch(Dispatchers.IO) { l.close() } } } } }
        flow.update { m -> m.filterKeys { id -> d.servers.any { it.id == id } } }
        for (s in want) if (s.id !in running) start(s.id, keys.getValue(s.id))
    }

    @Synchronized
    fun retry(id: String) {
        pause(id, false)
        set(id) { it.copy(status = Status.CONNECTING, error = null) }
        running.remove(id)?.let { r -> r.job.cancel(); r.link?.let { l -> appScope.launch(Dispatchers.IO) { l.close() } } }
        reconcile()
    }

    private fun set(id: String, f: (ServerState) -> ServerState) = flow.update { it + (id to f(it[id] ?: ServerState())) }

    private fun start(id: String, key: Any) {
        lateinit var r: Running
        val job = appScope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) { loop(id, r) }
        r = Running(key, job)
        running[id] = r
        job.start()
    }

    private suspend fun loop(id: String, r: Running) {
        var fails = 0
        val alerts = Alerts(id)
        while (true) {
            val server = Store.now.servers.find { it.id == id } ?: return
            set(id) { it } // a retry keeps showing the last status and error until it succeeds
            var link: SshLink? = null
            try {
                link = SshLink.open(server)
                r.link = link
                poll(id, link) { fails = 0; alerts.sample(it) }
            } catch (e: Exception) {
                if (e is CancellationException || !currentlyActive()) throw CancellationException()
                fails++
                set(id) { it.copy(status = Status.OFFLINE, error = SshLink.explain(e)) }
                if (fails >= 2 && hasNetwork()) alerts.offline(SshLink.explain(e))
            } finally {
                r.link = null
                link?.close()
            }
            val wasForeground = foreground
            var left = (5 shl fails.coerceIn(0, 4)).coerceAtMost(60)
            while (left-- > 0 && (wasForeground || !foreground)) delay(1000)
        }
    }

    private suspend fun currentlyActive() = kotlin.coroutines.coroutineContext.isActive

    private suspend fun poll(id: String, link: SshLink, onSample: (Metrics) -> Unit) {
        var prev: Sample? = null
        var infoAt = 0L
        var exitAt = 0L
        while (true) {
            val t0 = System.nanoTime()
            val out = runInterruptible { link.script(Probe.POLL) }
            val t1 = System.nanoTime()
            val s = Probe.parse(out, prev, t1)
            val first = prev == null
            prev = s
            val m = s.metrics
            set(id) {
                it.copy(
                    status = Status.ONLINE, error = null, metrics = m, latencyMs = (t1 - t0) / 1_000_000,
                    // the first poll has no baseline for CPU and network rates
                    history = if (first) it.history else (it.history + Point(m.cpu, m.mem, m.rxRate.toFloat(), m.txRate.toFloat())).takeLast(240)
                )
            }
            if (!first) onSample(m)
            if (first) { delay(1000); continue }
            if (infoAt == 0L || t1 - infoAt > 600_000_000_000) {
                infoAt = t1
                runCatching { runInterruptible { link.script(Probe.INFO, 30_000) } }.onSuccess { o -> set(id) { it.copy(info = Probe.parseInfo(o)) } }
            }
            if (Store.now.settings.probes && (exitAt == 0L || t1 - exitAt > 3_600_000_000_000)) {
                exitAt = t1
                // Slow third-party checks must not hold up the metrics loop.
                appScope.launch(Dispatchers.IO) {
                    runCatching { link.script(Probe.EXIT, 60_000) }.onSuccess { o -> set(id) { it.copy(exit = Probe.parseExit(o)) } }
                }
            }
            // re-evaluated every second, so returning to the app refreshes at once
            var waited = 0
            while (id in paused.value || waited < Store.now.settings.interval.coerceIn(1, 300).let { if (foreground) it else it.coerceAtLeast(60) }) { delay(1000); waited++ }
        }
    }

    private fun hasNetwork() = app.getSystemService(ConnectivityManager::class.java).activeNetwork != null

    /** Reuses the monitoring link for Docker and similar one-off commands. */
    suspend fun <T> withLink(id: String, f: (SshLink) -> T): T = withContext(Dispatchers.IO) {
        val shared = synchronized(this@Monitor) { running[id]?.link }?.takeIf { it.alive }
        if (shared != null) return@withContext runInterruptible { f(shared) }
        val s = Store.now.servers.find { it.id == id } ?: throw IOException(tr("服务器不存在", "Server not found"))
        val l = SshLink.open(s)
        try { runInterruptible { f(l) } } finally { l.close() }
    }

    /** Edge-triggered: one notification when a threshold is crossed, re-armed after it clears. */
    private class Alerts(private val id: String) {
        private val over = HashMap<String, Int>()
        private var down = false
        private val server get() = Store.now.servers.find { it.id == id }

        fun sample(m: Metrics) {
            val s = server ?: return
            if (down) {
                down = false
                if (s.alert.enabled && s.alert.offline) Notifier.alert(app, "$id:conn", s.title, tr("已恢复在线", "Back online"))
            }
            if (!s.alert.enabled) { over.clear(); return }
            check(s, "cpu", "CPU", m.cpu, s.alert.cpu)
            check(s, "mem", tr("内存", "Memory"), m.mem, s.alert.mem)
            check(s, "disk", tr("磁盘", "Disk"), m.disk, s.alert.disk)
        }

        private fun check(s: Server, k: String, label: String, v: Float, limit: Int) {
            val n = over[k] ?: 0
            if (v >= limit) {
                over[k] = n + 1
                if (n + 1 == 3) Notifier.alert(app, "$id:$k", s.title, tr("$label 使用率 ${v.toInt()}%，超过 $limit%", "$label at ${v.toInt()}%, above $limit%"))
            } else if (n < 3 || v < limit - 5) over[k] = 0
        }

        fun offline(why: String) {
            val s = server ?: return
            if (down) return
            down = true
            if (s.alert.enabled && s.alert.offline) Notifier.alert(app, "$id:conn", s.title, tr("已离线：$why", "Offline: $why"))
        }
    }
}

object Notifier {
    const val CH_ALERT = "alerts"
    const val CH_KEEP = "keepalive"

    fun init(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, tr("服务器告警", "Server alerts"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_KEEP, tr("后台连接", "Background connections"), NotificationManager.IMPORTANCE_LOW))
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun alert(ctx: Context, tag: String, title: String, text: String) {
        val n = NotificationCompat.Builder(ctx, CH_ALERT).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).setContentIntent(open(ctx))
            .setPriority(NotificationCompat.PRIORITY_HIGH).build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(tag, 1, n) }
    }

    fun keepAlive(ctx: Context): Notification = NotificationCompat.Builder(ctx, CH_KEEP).setSmallIcon(R.drawable.ic_notify)
        .setContentTitle(tr("Skiff 正在保持连接", "Skiff is keeping connections open"))
        .setContentText(tr("监控、终端或隧道运行中", "Monitoring, terminals or tunnels are active"))
        .setOngoing(true).setContentIntent(open(ctx)).build()
}

class KeepAliveService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, 7, Notifier.keepAlive(this),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        active = true // also covers a restart by the system
        if (!needed()) { stopSelf(); return START_NOT_STICKY }
        if (lock == null) lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "skiff:keepalive").apply { setReferenceCounted(false); acquire() }
        return START_STICKY
    }

    override fun onDestroy() { lock?.release(); lock = null; active = false }

    companion object {
        @Volatile private var active = false
        private fun needed() = Store.now.settings.background && Store.now.servers.isNotEmpty() || Sessions.anyLive() || Tunnels.anyLive()

        /** Android only lets us start this while the app is visible, so it starts early and stops when idle. */
        fun sync(ctx: Context, foreground: Boolean) {
            val i = Intent(ctx, KeepAliveService::class.java)
            if (needed()) {
                if (!active && foreground) try {
                    ContextCompat.startForegroundService(ctx, i)
                    active = true
                } catch (e: Exception) { Log.w("Skiff", "service start refused", e) }
            } else if (active) { ctx.stopService(i); active = false }
        }
    }
}

object Tunnels {
    private val links = HashMap<String, SshLink>()
    /** id -> null while starting, "" when up, otherwise the error */
    private val flow = MutableStateFlow<Map<String, String?>>(emptyMap())
    val states: StateFlow<Map<String, String?>> = flow
    fun anyLive() = flow.value.values.any { it == "" }

    fun start(t: Tunnel) {
        if (flow.value.containsKey(t.id) && flow.value[t.id].isNullOrEmpty()) return
        flow.update { it + (t.id to null) }
        appScope.launch(Dispatchers.IO) {
            var l: SshLink? = null
            try {
                val s = Store.now.servers.find { it.id == t.serverId } ?: throw IOException(tr("服务器不存在", "Server not found"))
                l = SshLink.open(s)
                if (t.remote) l.session.setPortForwardingR("127.0.0.1", t.bindPort, t.destHost, t.destPort)
                else l.session.setPortForwardingL("127.0.0.1", t.bindPort, t.destHost, t.destPort)
                val kept = synchronized(links) { (t.id in flow.value).also { if (it) links[t.id] = l } }
                if (!kept) { l.close(); return@launch }
                flow.update { it + (t.id to "") }
                Monitor.reconcile()
                while (l.alive && synchronized(links) { links[t.id] === l }) delay(3000)
                if (synchronized(links) { links[t.id] === l }) throw IOException(tr("连接已断开", "Connection lost"))
            } catch (e: Exception) {
                l?.close()
                synchronized(links) { links.remove(t.id) }
                flow.update { it + (t.id to SshLink.explain(e)) }
            }
            Monitor.reconcile()
        }
    }

    fun stop(id: String) {
        val l = synchronized(links) { flow.update { it - id }; links.remove(id) }
        appScope.launch(Dispatchers.IO) { l?.close(); Monitor.reconcile() }
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Notifier.init(this)
        Monitor.init(this)
    }
}
