package dev.skiff.ssh

data class Mount(val fs: String, val path: String, val totalKb: Long, val usedKb: Long) {
    val pct get() = if (totalKb > 0) usedKb * 100f / totalKb else 0f
}
data class Proc(val pid: String, val user: String, val cpu: Float, val mem: Float, val rssKb: Long, val name: String)
data class Nic(val name: String, val rx: Long, val tx: Long, val rxRate: Double = 0.0, val txRate: Double = 0.0)

data class Metrics(
    val cpu: Float = 0f,
    val memTotalKb: Long = 0,
    val memUsedKb: Long = 0,
    val swapTotalKb: Long = 0,
    val swapUsedKb: Long = 0,
    val load: String = "",
    val uptimeSec: Long = 0,
    val mounts: List<Mount> = emptyList(),
    /** The busiest processes, and the ones with the most memory. */
    val procs: List<Proc> = emptyList(),
    val memProcs: List<Proc> = emptyList(),
    val nics: List<Nic> = emptyList(),
) {
    val mem get() = if (memTotalKb > 0) memUsedKb * 100f / memTotalKb else 0f
    val rootDisk get() = mounts.find { it.path == "/" } ?: mounts.maxByOrNull { it.totalKb }
    val disk get() = rootDisk?.pct ?: 0f
    val rx get() = nics.sumOf { it.rx }
    val tx get() = nics.sumOf { it.tx }
    val rxRate get() = nics.sumOf { it.rxRate }
    val txRate get() = nics.sumOf { it.txRate }
}

/** Raw counters of one poll; rates come from diffing two of them. */
data class Sample(val atNs: Long, val cpuTotal: Long, val cpuIdle: Long, val metrics: Metrics)

data class Info(
    val os: String = "", val arch: String = "", val kernel: String = "",
    val cores: Int = 0, val cpuModel: String = "",
    val docker: Int? = null, val conns: Int? = null, val updates: Int? = null,
)

/** What the server's exit IP looks like from outside; null = check gave no clear answer. */
data class ExitInfo(val country: String = "", val org: String = "", val unlock: Map<String, Boolean?> = emptyMap())

object Probe {
    val POLL = """
        export LC_ALL=C
        echo @stat; head -n 1 /proc/stat
        echo @mem; cat /proc/meminfo
        echo @load; cat /proc/loadavg
        echo @up; cat /proc/uptime
        echo @net; cat /proc/net/dev
        echo @disk; df -kP 2>/dev/null
        P=${'$'}(ps -eo pid,user,pcpu,pmem,rss,comm --sort=-pcpu 2>/dev/null)
        echo @ps; printf '%s\n' "${'$'}P" | head -n 17
        echo @pm; printf '%s\n' "${'$'}P" | sed 1d | sort -k5,5nr | head -n 16
        echo @end
    """.trimIndent()

    val INFO = """
        export LC_ALL=C
        echo "os=${'$'}(. /etc/os-release 2>/dev/null; echo "${'$'}PRETTY_NAME")"
        echo "arch=${'$'}(uname -m)"
        echo "kernel=${'$'}(uname -r)"
        echo "cores=${'$'}(grep -c ^processor /proc/cpuinfo)"
        echo "cpu=${'$'}(grep -m1 -E '^(model name|Model|Hardware)' /proc/cpuinfo | cut -d: -f2-)"
        command -v docker >/dev/null 2>&1 && { n=${'$'}(docker ps -q 2>/dev/null || sudo -n docker ps -q 2>/dev/null) && echo "docker=${'$'}(printf '%s' "${'$'}n" | grep -c .)"; }
        echo "conns=${'$'}(cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | awk '${'$'}4=="01"' | wc -l)"
        command -v apt-get >/dev/null 2>&1 && echo "updates=${'$'}(timeout 15 apt-get -s -o Debug::NoLocking=true upgrade 2>/dev/null | grep -c ^Inst)"
        true
    """.trimIndent()

    /** Heuristics only: each site changes its pages without notice. */
    val EXIT = """
        command -v curl >/dev/null 2>&1 || exit 0
        U='Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36'
        g() { curl -sL -m 8 -A "${'$'}U" -H 'Accept-Language: en' "${'$'}@"; }
        J=${'$'}(curl -s -m 8 https://ipinfo.io/json)
        echo "country=${'$'}(printf '%s' "${'$'}J" | sed -n 's/.*"country": *"\([^"]*\)".*/\1/p')"
        echo "org=${'$'}(printf '%s' "${'$'}J" | sed -n 's/.*"org": *"\([^"]*\)".*/\1/p')"
        c=${'$'}(g -o /dev/null -w '%{http_code}' https://www.netflix.com/title/81280792)
        case "${'$'}c" in 200) echo Netflix=1;; 403|404) echo Netflix=0;; *) echo Netflix=;; esac
        y=${'$'}(g https://www.youtube.com/premium)
        case "${'$'}y" in *"Premium is not available in your country"*) echo YouTube=0;; *ad-free*) echo YouTube=1;; *) echo YouTube=;; esac
        c=${'$'}(g -o /dev/null -w '%{url_effective} %{http_code}' https://claude.ai/login)
        case "${'$'}c" in *unavailable*) echo Claude=0;; *" 000"|" "*) echo Claude=;; *) echo Claude=1;; esac
        y=${'$'}(g https://gemini.google.com)
        case "${'$'}y" in *'45631641,null,true'*) echo Gemini=1;; "") echo Gemini=;; *) echo Gemini=0;; esac
        y=${'$'}(g https://api.openai.com/compliance/cookie_requirements)
        case "${'$'}y" in *unsupported_country*) echo ChatGPT=0;; "") echo ChatGPT=;; *) echo ChatGPT=1;; esac
        true
    """.trimIndent()

    private val PSEUDO = setOf("tmpfs", "devtmpfs", "overlay", "udev", "none", "shm", "efivarfs", "squashfs")
    private val VIRTUAL_NIC = Regex("^(lo|docker|br-|veth|virbr|cni|flannel|cali|tun|tap|wg|tailscale|CloudflareWARP|ifb|dummy|sit|bond_|kube)")

    fun sections(out: String): Map<String, List<String>> {
        val m = LinkedHashMap<String, MutableList<String>>()
        var cur: MutableList<String>? = null
        for (l in out.lineSequence()) {
            if (l.startsWith("@")) cur = mutableListOf<String>().also { m[l.trim()] = it }
            else if (l.isNotBlank()) cur?.add(l)
        }
        return m
    }

    fun parse(out: String, prev: Sample?, atNs: Long): Sample {
        val s = sections(out)
        require("@end" in s) { tr("服务器返回了意外内容（需要 Linux）", "Unexpected reply (Linux required)") }
        val ws = Regex("\\s+")
        val stat = s["@stat"]?.firstOrNull()?.trim()?.split(ws)?.drop(1)?.mapNotNull { it.toLongOrNull() }.orEmpty()
        // guest time is already included in user time, so only the first eight fields count
        val total = stat.take(8).sum()
        val idle = (stat.getOrNull(3) ?: 0) + (stat.getOrNull(4) ?: 0)
        val dt = if (prev != null) total - prev.cpuTotal else 0
        val cpu = if (dt > 0) ((dt - (idle - prev!!.cpuIdle)) * 100f / dt).coerceIn(0f, 100f) else prev?.metrics?.cpu ?: 0f

        val mem = s["@mem"].orEmpty().associate { l ->
            l.substringBefore(':') to (l.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L)
        }
        val mt = mem["MemTotal"] ?: 0
        val avail = mem["MemAvailable"] ?: ((mem["MemFree"] ?: 0) + (mem["Buffers"] ?: 0) + (mem["Cached"] ?: 0))
        val st = mem["SwapTotal"] ?: 0

        val secs = if (prev != null) (atNs - prev.atNs) / 1e9 else 0.0
        val old = prev?.metrics?.nics.orEmpty().associateBy { it.name }
        val nics = s["@net"].orEmpty().filter { ':' in it }.mapNotNull { l ->
            val name = l.substringBefore(':').trim()
            val f = l.substringAfter(':').trim().split(ws)
            val rx = f.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val tx = f.getOrNull(8)?.toLongOrNull() ?: return@mapNotNull null
            if (VIRTUAL_NIC.containsMatchIn(name) || rx + tx == 0L) return@mapNotNull null
            val o = old[name]
            fun rate(a: Long, b: Long?) = if (b != null && secs > 0 && a >= b) (a - b) / secs else 0.0
            Nic(name, rx, tx, rate(rx, o?.rx), rate(tx, o?.tx))
        }

        val mounts = s["@disk"].orEmpty().drop(1).mapNotNull { l ->
            val f = l.trim().split(ws, 6)
            if (f.size < 6 || f[0] in PSEUDO || f[0].startsWith("/dev/loop") && "/snap" in f[5]) return@mapNotNull null
            val used = f[2].toLongOrNull() ?: return@mapNotNull null
            val free = f[3].toLongOrNull() ?: return@mapNotNull null
            // used+available matches df's own percentage (it leaves out root-reserved blocks)
            Mount(f[0], f[5], used + free, used).takeIf { it.totalKb > 0 }
        }.distinctBy { it.path }

        fun procs(k: String) = s[k].orEmpty().mapNotNull { l ->
            val f = l.trim().split(ws, 6)
            // skips the heading as well
            if (f.size < 6 || !f[0].all { it.isDigit() }) null else Proc(f[0], f[1], f[2].toFloatOrNull() ?: 0f, f[3].toFloatOrNull() ?: 0f, f[4].toLongOrNull() ?: 0, f[5])
        }.filter { it.name != "ps" }

        return Sample(
            atNs, total, idle,
            Metrics(
                cpu, mt, (mt - avail).coerceAtLeast(0), st, st - (mem["SwapFree"] ?: 0),
                s["@load"]?.firstOrNull()?.split(' ')?.take(3)?.joinToString("  ").orEmpty(),
                s["@up"]?.firstOrNull()?.substringBefore('.')?.trim()?.toLongOrNull() ?: 0,
                mounts, procs("@ps"), procs("@pm"), nics,
            )
        )
    }

    private fun kv(out: String) = out.lineSequence().filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

    fun parseInfo(out: String): Info = kv(out).let {
        Info(
            it["os"].orEmpty(), it["arch"].orEmpty(), it["kernel"].orEmpty(), it["cores"]?.toIntOrNull() ?: 0,
            it["cpu"].orEmpty(), it["docker"]?.toIntOrNull(), it["conns"]?.toIntOrNull(), it["updates"]?.toIntOrNull()
        )
    }

    fun parseExit(out: String): ExitInfo = kv(out).let { m ->
        ExitInfo(m["country"].orEmpty(), m["org"].orEmpty(), listOf("Netflix", "YouTube", "Claude", "Gemini", "ChatGPT")
            .filter { it in m }.associateWith { m[it]?.toIntOrNull()?.let { v -> v == 1 } })
    }
}

fun bytes(v: Double): String {
    val u = listOf("B", "KB", "MB", "GB", "TB", "PB")
    var x = v
    var i = 0
    while (x >= 1024 && i < u.lastIndex) { x /= 1024; i++ }
    return if (i == 0) "${x.toInt()} B" else String.format(java.util.Locale.ROOT, "%.1f %s", x, u[i])
}

fun uptime(sec: Long): String = when {
    sec >= 86400 -> tr("${sec / 86400} 天", "${sec / 86400} days")
    sec >= 3600 -> tr("${sec / 3600} 小时", "${sec / 3600} h")
    else -> tr("${sec / 60} 分钟", "${sec / 60} min")
}

fun flag(country: String): String =
    if (country.length != 2 || !country.all { it in 'A'..'Z' }) "" else country.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
