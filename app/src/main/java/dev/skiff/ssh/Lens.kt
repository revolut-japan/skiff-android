package dev.skiff.ssh

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

enum class Kind { URL, IP, DOMAIN, PERM }
data class Hit(val kind: Kind, val value: String, val start: Int, val end: Int)

/** Recognises things in terminal output. Pure text matching: it never runs anything. */
object Lens {
    private val url = Regex("https?://[^\\s\"'<>()\\[\\]{}|\\\\^`]+")
    private val ip4 = Regex("(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?![\\d.]*\\d)")
    private val ip6 = Regex("(?<![\\w:.])(?:[0-9a-fA-F]{1,4}:){2,7}(?::?[0-9a-fA-F]{1,4}){0,6}(?:::)?(?![\\w:])")
    private val perm = Regex("(?<![\\w-])[-dlbcps](?:[r-][w-][xsS-]){2}[r-][w-][xtT-](?=[\\s.+@]|$)")
    private val domain = Regex("(?<![\\w@./-])(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,18}(?![\\w-]|\\.\\w|/\\w*\\()")
    private val fileExt = setOf(
        "sh", "py", "js", "ts", "md", "rs", "pl", "so", "cc", "go", "rb", "ps", "conf", "log", "json", "yml", "yaml", "txt", "service", "socket",
        "timer", "target", "mount", "slice", "scope", "gz", "xz", "zst", "bz2", "zip", "tar", "deb", "rpm", "lock", "sock", "pid", "toml", "ini", "cfg",
        "html", "css", "java", "kt", "php", "sql", "db", "xml", "png", "jpg", "svg", "key", "pem", "crt", "bak", "tmp", "old", "list", "local", "env", "bin", "exe", "iso", "img",
    )

    fun find(text: String): List<Hit> {
        val hits = ArrayList<Hit>()
        fun add(k: Kind, r: Regex, ok: (String) -> Boolean = { true }) {
            for (m in r.findAll(text)) {
                val v = m.value.trimEnd('.', ',', ';', ':')
                val end = m.range.first + v.length
                if (v.isNotEmpty() && ok(v) && hits.none { it.start < end && m.range.first < it.end }) hits += Hit(k, v, m.range.first, end)
            }
        }
        add(Kind.URL, url)
        add(Kind.PERM, perm)
        add(Kind.IP, ip4)
        // two colons and a hex letter or "::", otherwise clock times would match
        add(Kind.IP, ip6) { "::" in it || it.count { c -> c == ':' } == 7 }
        add(Kind.DOMAIN, domain) { it.substringAfterLast('.').lowercase() !in fileExt }
        return hits.sortedBy { it.start }
    }

    fun commands(h: Hit): List<String> = when (h.kind) {
        Kind.IP -> listOf("ping -c 4 ${h.value}", "traceroute ${h.value}", "ss -tnp | grep -F '${h.value}'", "whois ${h.value}")
        Kind.DOMAIN -> listOf("dig +short ${h.value}", "ping -c 4 ${h.value}", "curl -I https://${h.value}", "openssl s_client -connect ${h.value}:443 -servername ${h.value} </dev/null")
        Kind.URL -> listOf("curl -I '${h.value}'", "curl -L '${h.value}'", "wget '${h.value}'")
        Kind.PERM -> Perm.octal(h.value)?.let { listOf("chmod $it FILE", "stat -c '%a %n' FILE", "find . -perm $it") }.orEmpty()
    }

    fun host(h: Hit): String = if (h.kind == Kind.URL) runCatching { URL(h.value).host }.getOrDefault("") else h.value
}

object Perm {
    fun octal(s: String): String? {
        val p = if (s.length == 10) s.drop(1) else s
        if (p.length != 9) return null
        var special = 0
        val d = (0..2).map { g ->
            val t = p.substring(g * 3, g * 3 + 3)
            if (t[2] in "sStT") special += 4 shr g
            (if (t[0] == 'r') 4 else 0) + (if (t[1] == 'w') 2 else 0) + (if (t[2] in "xst") 1 else 0)
        }
        return (if (special > 0) "$special" else "") + d.joinToString("")
    }

    fun symbolic(octal: String): String? {
        if (octal.length !in 3..4 || octal.any { it !in '0'..'7' }) return null
        val sp = if (octal.length == 4) octal[0] - '0' else 0
        return octal.takeLast(3).mapIndexed { g, c ->
            val v = c - '0'
            val s = sp and (4 shr g) != 0
            val x = v and 1 != 0
            val mark = if (g == 2) 't' else 's'
            "${if (v and 4 != 0) 'r' else '-'}${if (v and 2 != 0) 'w' else '-'}${if (s) (if (x) mark else mark.uppercaseChar()) else if (x) 'x' else '-'}"
        }.joinToString("")
    }
}

/** Blocking network look-ups, started only by an explicit tap. */
object Net {
    private fun get(url: String, accept: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("Accept", accept)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun dns(name: String): String {
        if (name.isBlank()) throw IOException(tr("请输入域名", "Enter a domain"))
        val out = StringBuilder()
        for (t in listOf("A", "AAAA", "CNAME", "MX", "NS", "TXT")) {
            val o = json.parseToJsonElement(get("https://cloudflare-dns.com/dns-query?name=${enc(name)}&type=$t", "application/dns-json")).jsonObject
            val status = o["Status"]?.jsonPrimitive?.contentOrNull
            if (status == "3") return tr("域名不存在 (NXDOMAIN)", "NXDOMAIN")
            for (a in o["Answer"]?.jsonArray.orEmpty()) {
                val r = a.jsonObject
                val type = TYPES[r["type"]?.jsonPrimitive?.contentOrNull] ?: continue
                val line = "$type\t${r["data"]?.jsonPrimitive?.contentOrNull}\tTTL ${r["TTL"]?.jsonPrimitive?.contentOrNull}"
                if (line.substringBeforeLast('\t') !in out) out.appendLine(line)
            }
        }
        return out.toString().trim().ifEmpty { tr("没有记录", "No records") }
    }

    private val TYPES = mapOf("1" to "A", "28" to "AAAA", "5" to "CNAME", "15" to "MX", "2" to "NS", "16" to "TXT")

    fun ip(addr: String): String {
        val o = json.parseToJsonElement(get("https://ipinfo.io/${if (addr.isBlank()) "" else enc(addr) + "/"}json", "application/json")) as JsonObject
        return o.entries.filter { it.key != "readme" && it.value is JsonPrimitive }.joinToString("\n") { "${it.key}: ${it.value.jsonPrimitive.contentOrNull}" }
    }

    private fun whois(server: String, q: String): String = Socket().use { s ->
        s.connect(InetSocketAddress(server, 43), 10_000)
        s.soTimeout = 15_000
        s.getOutputStream().apply { write("$q\r\n".toByteArray()); flush() }
        s.getInputStream().bufferedReader().readText()
    }

    fun whois(q0: String): String {
        val q = q0.trim()
        if (q.isEmpty() || q.any { it.isWhitespace() }) throw IOException(tr("请输入域名或 IP", "Enter a domain or IP"))
        // Registries only know the registered name, so drop subdomains on a miss.
        var name = q
        while (true) {
            val root = whois("whois.iana.org", name)
            val ref = Regex("(?im)^(?:refer|whois):\\s*(\\S+)").find(root)?.groupValues?.get(1) ?: return root.trim()
            val r = whois(ref, name).trim()
            val miss = Regex("(?i)no match|not found|no data found|no entries").containsMatchIn(r.take(400))
            if (miss && ':' !in name && !name.last().isDigit() && name.count { it == '.' } > 1) { name = name.substringAfter('.'); continue }
            return r
        }
    }

    fun tls(host: String, port: Int = 443): String {
        if (host.isBlank()) throw IOException(tr("请输入主机名", "Enter a host"))
        // Accepts any chain on purpose: this only inspects certificates and sends no data.
        val any = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(any), null) }
        val raw = Socket().apply { connect(InetSocketAddress(host, port), 10_000); soTimeout = 10_000 }
        (ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket).use { s ->
            s.startHandshake()
            val c = s.session.peerCertificates.first() as X509Certificate
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
            val days = (c.notAfter.time - Date().time) / 86_400_000
            val sans = runCatching { c.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() } }.getOrNull().orEmpty()
            val sha = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString(":") { "%02X".format(it) }
            return listOf(
                (if (days < 0) "⚠ " + tr("已过期", "EXPIRED") else tr("剩余 $days 天", "$days days left")),
                tr("主体", "Subject") + ": " + c.subjectX500Principal.name,
                tr("签发者", "Issuer") + ": " + c.issuerX500Principal.name,
                tr("有效期", "Valid") + ": ${f.format(c.notBefore)} → ${f.format(c.notAfter)}",
                "SAN: " + sans.joinToString(", "),
                "${s.session.protocol} · ${s.session.cipherSuite}",
                "${c.sigAlgName} · SHA-256 $sha",
                tr("（仅查看证书，未校验信任链）", "(Inspection only; the trust chain is not verified)"),
            ).joinToString("\n")
        }
    }
}
