package dev.skiff.ssh

/**
 * xterm-compatible screen model without any Android dependency.
 * Callers must hold the instance lock while feeding or reading it.
 *
 * A style packs fg (25 bits), bg (25 bits) and flags. Colours: 0 = default,
 * 1..256 = palette index + 1, bit 24 set = 24-bit RGB.
 */
class Term(cols: Int, rows: Int, private val reply: (String) -> Unit = {}) {
    class Row(cols: Int) {
        var cp = IntArray(cols) { 32 }
        var st = LongArray(cols)
        var wrapped = false
        fun fill(from: Int, to: Int, style: Long) { for (i in from.coerceAtLeast(0) until to.coerceAtMost(cp.size)) { cp[i] = 32; st[i] = style } }
        fun resize(n: Int) {
            val o = cp.size
            cp = cp.copyOf(n); st = st.copyOf(n)
            for (i in o until n) cp[i] = 32
        }
        fun text(): String = buildString { for (c in cp) if (c != WIDE_TAIL) appendCodePoint(c) }
    }

    var cols = cols; private set
    var rows = rows; private set
    private var main = Array(rows) { Row(cols) }
    private var alt = Array(rows) { Row(cols) }
    val history = ArrayDeque<Row>()
    var isAlt = false; private set
    val screen: Array<Row> get() = if (isAlt) alt else main

    var cx = 0; private set
    var cy = 0; private set
    private var pendingWrap = false
    private var style = 0L
    private var top = 0
    private var bottom = rows - 1
    private var tabs = defaultTabs(cols)
    private var origin = false
    private var autowrap = true
    private var insert = false
    var cursorVisible = true; private set
    var appCursor = false; private set
    var bracketedPaste = false; private set
    var mouse = false; private set
    var mouseSgr = false; private set
    var title = ""; private set
    private var lineDraw = booleanArrayOf(false, false)
    private var shift = 0
    private var lastCp = 32

    private class Saved(val x: Int, val y: Int, val style: Long, val origin: Boolean, val ld: BooleanArray, val shift: Int)
    private var saved: Saved? = null
    private var savedMain: Saved? = null

    private fun defaultTabs(n: Int) = BooleanArray(n) { it % 8 == 0 }

    // ---- input decoding ----
    private var need = 0
    private var acc = 0
    private enum class S { GROUND, ESC, ESC_SKIP, CHARSET, CSI, STR, STR_ESC }
    private var state = S.GROUND
    private var csSlot = 0
    private val buf = StringBuilder()
    private var strKind = 0

    fun feed(b: ByteArray, n: Int) {
        for (i in 0 until n) {
            val v = b[i].toInt() and 0xff
            if (need > 0) {
                if (v and 0xC0 == 0x80) { acc = (acc shl 6) or (v and 0x3f); if (--need == 0) step(acc); continue }
                need = 0
                step(0xFFFD)
            }
            when {
                v < 0x80 -> step(v)
                v in 0xC2..0xDF -> { need = 1; acc = v and 0x1f }
                v in 0xE0..0xEF -> { need = 2; acc = v and 0x0f }
                v in 0xF0..0xF4 -> { need = 3; acc = v and 0x07 }
                else -> step(0xFFFD)
            }
        }
    }

    fun feed(s: String) = s.toByteArray().let { feed(it, it.size) }

    private fun step(raw: Int) {
        // overlong or out-of-range sequences would crash appendCodePoint later
        val c = if (Character.isValidCodePoint(raw) && raw !in 0xD800..0xDFFF) raw else 0xFFFD
        when (state) {
            S.STR -> when {
                c == 7 -> endStr()
                c == 27 -> state = S.STR_ESC
                c == 0x18 || c == 0x1a -> state = S.GROUND
                buf.length < 4096 -> buf.appendCodePoint(c)
            }
            S.STR_ESC -> if (c == '\\'.code) endStr() else { state = S.ESC; esc(c) }
            else -> when {
                c == 27 -> { state = S.ESC; buf.setLength(0) }
                c == 0x18 || c == 0x1a -> state = S.GROUND
                c < 32 -> ctrl(c)
                c == 127 -> {}
                state == S.GROUND -> put(c)
                state == S.ESC -> esc(c)
                state == S.ESC_SKIP -> { if (c == '8'.code) for (r in screen) for (i in r.cp.indices) { r.cp[i] = 'E'.code; r.st[i] = 0 }; state = S.GROUND }
                state == S.CHARSET -> { if (csSlot < 2) lineDraw[csSlot] = c == '0'.code; state = S.GROUND }
                state == S.CSI -> if (c in 0x40..0x7e) { state = S.GROUND; csi(buf.toString(), c.toChar()) } else if (buf.length < 256) buf.appendCodePoint(c)
            }
        }
    }

    private fun ctrl(c: Int) {
        when (c) {
            8 -> { if (cx > 0) cx--; pendingWrap = false }
            9 -> { do cx++ while (cx < cols - 1 && !tabs[cx]); cx = cx.coerceAtMost(cols - 1) }
            10, 11, 12 -> lineFeed()
            13 -> { cx = 0; pendingWrap = false }
            14 -> shift = 1
            15 -> shift = 0
        }
    }

    private fun esc(c: Int) {
        state = S.GROUND
        when (c.toChar()) {
            '[' -> { state = S.CSI; buf.setLength(0) }
            ']' -> { state = S.STR; strKind = 1; buf.setLength(0) }
            'P', '_', '^', 'X' -> { state = S.STR; strKind = 0; buf.setLength(0) }
            '(' -> { state = S.CHARSET; csSlot = 0 }
            ')' -> { state = S.CHARSET; csSlot = 1 }
            '*', '+' -> { state = S.CHARSET; csSlot = 2 }
            '#' -> state = S.ESC_SKIP
            '7' -> saved = save()
            '8' -> restore(saved)
            'D' -> lineFeed()
            'E' -> { cx = 0; lineFeed() }
            'M' -> { pendingWrap = false; if (cy == top) scrollDown(1, top) else if (cy > 0) cy-- }
            'H' -> tabs[cx] = true
            'c' -> reset()
        }
    }

    private fun endStr() {
        state = S.GROUND
        if (strKind == 1) {
            val s = buf.toString()
            if (s.startsWith("0;") || s.startsWith("2;")) title = s.substring(2)
        }
    }

    private fun save() = Saved(cx, cy, style, origin, lineDraw.copyOf(), shift)
    private fun restore(s: Saved?) {
        pendingWrap = false
        cx = (s?.x ?: 0).coerceIn(0, cols - 1); cy = (s?.y ?: 0).coerceIn(0, rows - 1)
        style = s?.style ?: 0; origin = s?.origin ?: false
        lineDraw = s?.ld?.copyOf() ?: booleanArrayOf(false, false); shift = s?.shift ?: 0
    }

    private fun reset() {
        isAlt = false
        for (r in main) r.fill(0, cols, 0)
        for (r in alt) r.fill(0, cols, 0)
        restore(null)
        saved = null; top = 0; bottom = rows - 1; tabs = defaultTabs(cols)
        autowrap = true; insert = false; cursorVisible = true; appCursor = false; bracketedPaste = false; mouse = false; mouseSgr = false
    }

    // ---- screen edits ----
    /** Erased cells keep only the background, as xterm does. */
    private val blank: Long get() = style and (COLOR_MASK shl 25)

    private fun put(c0: Int) {
        val c = if (lineDraw[shift] && c0 in 0x60..0x7e) LINE[c0 - 0x60].code else c0
        val w = width(c)
        if (w == 0) return
        if (pendingWrap && autowrap) { screen[cy].wrapped = true; cx = 0; lineFeed() }
        pendingWrap = false
        if (w == 2 && cx == cols - 1) {
            if (!autowrap || cols < 2) return
            screen[cy].wrapped = true; cx = 0; lineFeed()
        }
        val r = screen[cy]
        if (insert) shiftRight(r, w)
        // don't leave half of a wide character behind
        if (r.cp[cx] == WIDE_TAIL && cx > 0) r.cp[cx - 1] = 32
        val end = cx + w
        if (end < cols && r.cp[end] == WIDE_TAIL) r.cp[end] = 32
        r.cp[cx] = c; r.st[cx] = style
        if (w == 2) { r.cp[cx + 1] = WIDE_TAIL; r.st[cx + 1] = style }
        lastCp = c
        if (end >= cols) { cx = cols - 1; pendingWrap = true } else cx = end
    }

    private fun shiftRight(r: Row, n0: Int) {
        val n = n0.coerceAtMost(cols - cx)
        r.cp.copyInto(r.cp, cx + n, cx, cols - n); r.st.copyInto(r.st, cx + n, cx, cols - n)
        r.fill(cx, cx + n, blank)
    }

    private fun lineFeed() {
        pendingWrap = false
        if (cy == bottom) scrollUp(1, top) else if (cy < rows - 1) cy++
    }

    private fun scrollUp(n: Int, from: Int) {
        val s = screen
        repeat(n.coerceAtMost(bottom - from + 1)) {
            val first = s[from]
            val fresh = if (!isAlt && from == 0) { history.addLast(first); if (history.size > MAX_HISTORY) history.removeFirst(); Row(cols) } else first
            for (i in from until bottom) s[i] = s[i + 1]
            fresh.fill(0, cols, blank); fresh.wrapped = false
            s[bottom] = fresh
        }
    }

    private fun scrollDown(n: Int, from: Int) {
        val s = screen
        repeat(n.coerceAtMost(bottom - from + 1)) {
            val last = s[bottom]
            for (i in bottom downTo from + 1) s[i] = s[i - 1]
            last.fill(0, cols, blank); last.wrapped = false
            s[from] = last
        }
    }

    private fun move(x: Int, y: Int) {
        pendingWrap = false
        cx = x.coerceIn(0, cols - 1)
        cy = if (origin) (y + top).coerceIn(top, bottom) else y.coerceIn(0, rows - 1)
    }

    private fun csi(s: String, f: Char) {
        val pre = s.firstOrNull()?.takeIf { it in "?><=" }
        val body = if (pre != null) s.substring(1) else s
        val inter = body.lastOrNull()?.takeIf { it in ' '..'/' }
        if (inter != null) { if (inter == '!' && f == 'p') { style = 0; origin = false; insert = false; top = 0; bottom = rows - 1; cursorVisible = true; appCursor = false }; return }
        if (f == 'm') { if (pre == null) sgr(body); return }
        val p = body.split(';', ':').map { it.toIntOrNull() ?: 0 }
        fun a(i: Int, d: Int = 1) = p.getOrNull(i)?.takeIf { it > 0 }?.coerceAtMost(9999) ?: d
        if (pre == '?') { if (f == 'h' || f == 'l') p.forEach { mode(it, f == 'h') }; return }
        if (pre == '>') { if (f == 'c') reply("\u001b[>0;10;1c"); return }
        if (pre != null) return
        val sc = screen
        val r = sc[cy]
        when (f) {
            'A' -> { pendingWrap = false; cy = (cy - a(0)).coerceAtLeast(if (cy >= top) top else 0) }
            'B', 'e' -> { pendingWrap = false; cy = (cy + a(0)).coerceAtMost(if (cy <= bottom) bottom else rows - 1) }
            'C', 'a' -> { pendingWrap = false; cx = (cx + a(0)).coerceAtMost(cols - 1) }
            'D' -> { pendingWrap = false; cx = (cx - a(0)).coerceAtLeast(0) }
            'E' -> { pendingWrap = false; cx = 0; cy = (cy + a(0)).coerceAtMost(bottom.coerceAtLeast(cy)) }
            'F' -> { pendingWrap = false; cx = 0; cy = (cy - a(0)).coerceAtLeast(top.coerceAtMost(cy)) }
            'G', '`' -> { pendingWrap = false; cx = (a(0) - 1).coerceAtMost(cols - 1) }
            'H', 'f' -> move(a(1) - 1, a(0) - 1)
            'd' -> move(cx, a(0) - 1)
            'J' -> when (p[0]) {
                0 -> { r.fill(cx, cols, blank); for (y in cy + 1 until rows) sc[y].fill(0, cols, blank) }
                1 -> { r.fill(0, cx + 1, blank); for (y in 0 until cy) sc[y].fill(0, cols, blank) }
                2 -> for (q in sc) q.fill(0, cols, blank)
                3 -> history.clear()
            }
            'K' -> when (p[0]) { 0 -> r.fill(cx, cols, blank); 1 -> r.fill(0, cx + 1, blank); 2 -> r.fill(0, cols, blank) }
            'L' -> if (cy in top..bottom) { scrollDown(a(0), cy); cx = 0; pendingWrap = false }
            'M' -> if (cy in top..bottom) { deleteLines(a(0)); cx = 0; pendingWrap = false }
            '@' -> shiftRight(r, a(0))
            'P' -> {
                val n = a(0).coerceAtMost(cols - cx)
                r.cp.copyInto(r.cp, cx, cx + n, cols); r.st.copyInto(r.st, cx, cx + n, cols)
                r.fill(cols - n, cols, blank)
            }
            'X' -> r.fill(cx, cx + a(0), blank)
            'S' -> scrollUp(a(0), top)
            'T' -> scrollDown(a(0), top)
            'b' -> repeat(a(0).coerceAtMost(cols * rows)) { put(lastCp) }
            'I' -> repeat(a(0).coerceAtMost(cols)) { ctrl(9) }
            'Z' -> repeat(a(0).coerceAtMost(cols)) { if (cx > 0) { do cx-- while (cx > 0 && !tabs[cx]) } }
            'g' -> if (p[0] == 3) tabs.fill(false) else tabs[cx] = false
            'h', 'l' -> if (4 in p) insert = f == 'h'
            'r' -> {
                val t = a(0) - 1
                val b = a(1, rows).coerceAtMost(rows) - 1
                if (t < b) { top = t; bottom = b; move(0, 0) }
            }
            's' -> saved = save()
            'u' -> restore(saved)
            'n' -> if (p[0] == 6) reply("\u001b[${cy + 1 - (if (origin) top else 0)};${cx + 1}R") else if (p[0] == 5) reply("\u001b[0n")
            'c' -> reply("\u001b[?62;22c")
        }
    }

    /** Like scrollUp from the cursor row, but deleted lines never enter the scrollback. */
    private fun deleteLines(n: Int) {
        val s = screen
        repeat(n.coerceAtMost(bottom - cy + 1)) {
            val gone = s[cy]
            for (i in cy until bottom) s[i] = s[i + 1]
            gone.fill(0, cols, blank); gone.wrapped = false
            s[bottom] = gone
        }
    }

    private fun mode(m: Int, on: Boolean) {
        when (m) {
            1 -> appCursor = on
            6 -> { origin = on; move(0, 0) }
            7 -> autowrap = on
            25 -> cursorVisible = on
            47, 1047 -> switchAlt(on)
            1048 -> if (on) saved = save() else restore(saved)
            1049 -> if (on) { if (!isAlt) savedMain = save(); switchAlt(true) } else if (isAlt) { switchAlt(false); restore(savedMain) }
            1000, 1002, 1003 -> mouse = on
            1006 -> mouseSgr = on
            2004 -> bracketedPaste = on
        }
    }

    private fun switchAlt(on: Boolean) {
        if (on == isAlt) return
        isAlt = on
        pendingWrap = false
        if (on) for (r in alt) r.fill(0, cols, 0)
        top = 0; bottom = rows - 1
    }

    private fun sgr(body: String) {
        // "38:2::r:g:b" carries an empty colour-space field that "38;2;r;g;b" doesn't have
        val p = body.replace(Regex("([34]8):2:\\d*:(\\d+):(\\d+):(\\d+)"), "$1;2;$2;$3;$4").split(';')
        var i = 0
        while (i < p.size) {
            val parts = p[i].split(':')
            val v = parts[0].toIntOrNull() ?: 0
            when (v) {
                0 -> style = 0
                1 -> flag(BOLD, true); 2 -> flag(DIM, true); 3 -> flag(ITALIC, true)
                4 -> flag(UNDER, parts.getOrNull(1) != "0")
                7 -> flag(INVERSE, true); 8 -> flag(HIDDEN, true); 9 -> flag(STRIKE, true)
                21 -> flag(UNDER, true)
                22 -> { flag(BOLD, false); flag(DIM, false) }
                23 -> flag(ITALIC, false); 24 -> flag(UNDER, false); 27 -> flag(INVERSE, false); 28 -> flag(HIDDEN, false); 29 -> flag(STRIKE, false)
                in 30..37 -> color(0, v - 29); 39 -> color(0, 0)
                in 40..47 -> color(25, v - 39); 49 -> color(25, 0)
                in 90..97 -> color(0, v - 90 + 9)
                in 100..107 -> color(25, v - 100 + 9)
                38, 48 -> {
                    val sh = if (v == 38) 0 else 25
                    val q = if (parts.size > 1) parts.drop(1) else p.drop(i + 1)
                    fun n(k: Int) = (q.getOrNull(k)?.toIntOrNull() ?: 0).coerceIn(0, 255)
                    var used = 0
                    if (q.getOrNull(0) == "5") { color(sh, n(1) + 1); used = 2 }
                    else if (q.getOrNull(0) == "2") { color(sh, (1 shl 24) or (n(1) shl 16) or (n(2) shl 8) or n(3)); used = 4 }
                    if (parts.size == 1) i += used
                }
            }
            i++
        }
    }

    private fun flag(f: Long, on: Boolean) { style = if (on) style or f else style and f.inv() }
    private fun color(sh: Int, v: Int) { style = (style and (COLOR_MASK shl sh).inv()) or (v.toLong() shl sh) }

    fun resize(c: Int, r: Int) {
        if (c < 2 || r < 2 || c == cols && r == rows) return
        if (c != cols) {
            for (x in main) x.resize(c)
            for (x in alt) x.resize(c)
            for (x in history) x.resize(c)
            tabs = BooleanArray(c) { if (it < tabs.size) tabs[it] else it % 8 == 0 }
            cols = c
        }
        if (r != rows) {
            val my = if (isAlt) savedMain?.y ?: 0 else cy
            var rowsList = main.toMutableList()
            var shiftBy = 0
            // Shrinking pushes lines above the cursor into history; growing pulls them back.
            while (rowsList.size > r) {
                if (my - shiftBy < rowsList.size - 1) rowsList.removeAt(rowsList.size - 1)
                else { history.addLast(rowsList.removeAt(0)); shiftBy++ }
            }
            while (rowsList.size < r) {
                if (history.isNotEmpty()) { rowsList.add(0, history.removeLast()); shiftBy-- } else rowsList.add(Row(cols))
            }
            main = rowsList.toTypedArray()
            alt = Array(r) { alt.getOrNull(it) ?: Row(cols) }
            rows = r
            if (!isAlt) cy -= shiftBy
            else savedMain = savedMain?.let { Saved(it.x, it.y - shiftBy, it.style, it.origin, it.ld, it.shift) }
        }
        top = 0; bottom = rows - 1; pendingWrap = false
        cx = cx.coerceIn(0, cols - 1); cy = cy.coerceIn(0, rows - 1)
    }

    /** Row by absolute index: 0 is the oldest history line. */
    fun line(i: Int): Row? = if (isAlt) screen.getOrNull(i) else if (i < history.size) history.getOrNull(i) else screen.getOrNull(i - history.size)
    val totalLines get() = if (isAlt) rows else history.size + rows

    companion object {
        const val WIDE_TAIL = -1
        const val MAX_HISTORY = 5000
        const val COLOR_MASK = 0x1FFFFFFL
        const val BOLD = 1L shl 50
        const val DIM = 1L shl 51
        const val ITALIC = 1L shl 52
        const val UNDER = 1L shl 53
        const val INVERSE = 1L shl 54
        const val STRIKE = 1L shl 55
        const val HIDDEN = 1L shl 56
        private const val LINE = "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·"

        fun width(c: Int): Int {
            if (c < 0x300) return 1
            when (Character.getType(c).toByte()) {
                Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT -> return 0
            }
            return if (c in 0x1100..0x115F || c in 0x2E80..0x303E || c in 0x3041..0xA4CF || c in 0xAC00..0xD7A3 ||
                c in 0xF900..0xFAFF || c in 0xFE30..0xFE6F || c in 0xFF00..0xFF60 || c in 0xFFE0..0xFFE6 ||
                c in 0x1F300..0x1F64F || c in 0x1F680..0x1F6FF || c in 0x1F900..0x1F9FF || c in 0x20000..0x3FFFD
            ) 2 else 1
        }
    }
}
