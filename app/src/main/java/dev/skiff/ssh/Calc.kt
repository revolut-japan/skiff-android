package dev.skiff.ssh

import java.math.BigInteger
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

object Subnet {
    private fun parse(ip: String): Long? {
        val p = ip.split('.')
        if (p.size != 4) return null
        return p.fold(0L) { a, s -> val v = s.toIntOrNull()?.takeIf { it in 0..255 } ?: return null; (a shl 8) or v.toLong() }
    }
    fun str(v: Long) = listOf(24, 16, 8, 0).joinToString(".") { ((v shr it) and 255).toString() }

    fun calc(input: String): List<Pair<String, String>>? {
        val (a, b) = (input.trim() + if ('/' in input) "" else "/24").split('/', limit = 2)
        val ip = parse(a) ?: return null
        val bits = b.toIntOrNull() ?: parse(b)?.let { m -> (0..32).find { mask(it) == m } } ?: return null
        if (bits !in 0..32) return null
        val m = mask(bits)
        val net = ip and m
        val bc = net or (m xor 0xFFFFFFFFL)
        val total = 1L shl (32 - bits)
        return listOf(
            tr("网络", "Network") to "${str(net)}/$bits",
            tr("子网掩码", "Netmask") to str(m),
            tr("通配符", "Wildcard") to str(m xor 0xFFFFFFFFL),
            tr("广播", "Broadcast") to str(bc),
            tr("可用范围", "Host range") to if (bits >= 31) "${str(net)} – ${str(bc)}" else "${str(net + 1)} – ${str(bc - 1)}",
            tr("可用主机", "Usable hosts") to (if (bits >= 31) total else total - 2).toString(),
        )
    }
    private fun mask(bits: Int) = if (bits == 0) 0L else (0xFFFFFFFFL shl (32 - bits)) and 0xFFFFFFFFL
}

class Cron private constructor(private val f: List<Set<Int>>, private val domAny: Boolean, private val dowAny: Boolean) {
    private fun dayOk(t: LocalDateTime): Boolean {
        val dom = t.dayOfMonth in f[2]
        val dow = t.dayOfWeek.value % 7 in f[4]
        // cron's rule: when both day fields are restricted, either may match
        return if (!domAny && !dowAny) dom || dow else dom && dow
    }

    fun next(from: LocalDateTime, n: Int): List<LocalDateTime> {
        val out = ArrayList<LocalDateTime>()
        var t = from.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        val limit = from.plusYears(9)
        while (out.size < n && t < limit) {
            if (t.monthValue !in f[3]) t = t.truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1).plusMonths(1)
            else if (!dayOk(t)) t = t.truncatedTo(ChronoUnit.DAYS).plusDays(1)
            else if (t.hour !in f[1]) t = t.truncatedTo(ChronoUnit.HOURS).plusHours(1)
            else { if (t.minute in f[0]) out += t; t = t.plusMinutes(1) }
        }
        return out
    }

    companion object {
        private val RANGE = listOf(0..59, 0..23, 1..31, 1..12, 0..7)

        fun parse(s: String): Cron? {
            val p = s.trim().split(Regex("\\s+"))
            if (p.size != 5) return null
            val f = p.mapIndexed { i, x -> field(x, RANGE[i]) ?: return null }.toMutableList()
            f[4] = f[4].map { it % 7 }.toSet()
            return Cron(f, p[2].startsWith("*"), p[4].startsWith("*"))
        }

        private fun field(s: String, r: IntRange): Set<Int>? {
            val out = HashSet<Int>()
            for (part in s.split(',')) {
                val seg = part.split('/')
                if (seg.size > 2) return null
                val step = if (seg.size == 2) seg[1].toIntOrNull()?.takeIf { it > 0 } ?: return null else 1
                val b = seg[0]
                val range = when {
                    b == "*" -> r
                    '-' in b -> (b.substringBefore('-').toIntOrNull() ?: return null)..(b.substringAfter('-').toIntOrNull() ?: return null)
                    else -> (b.toIntOrNull() ?: return null).let { if (seg.size == 2) it..r.last else it..it }
                }
                if (range.first !in r || range.last !in r || range.isEmpty()) return null
                out += range step step
            }
            return out
        }
    }
}

object Bases {
    fun convert(s: String, from: Int): List<Pair<String, String>>? {
        val t = s.trim().replace("_", "").replace(" ", "").let {
            when (from) { 16 -> it.removePrefix("0x").removePrefix("0X"); 2 -> it.removePrefix("0b"); 8 -> it.removePrefix("0o"); else -> it }
        }
        val v = runCatching { BigInteger(t, from) }.getOrNull() ?: return null
        return listOf(tr("二进制", "Binary") to 2, tr("八进制", "Octal") to 8, tr("十进制", "Decimal") to 10, tr("十六进制", "Hex") to 16)
            .map { (n, r) -> n to v.toString(r).uppercase() }
    }
}
