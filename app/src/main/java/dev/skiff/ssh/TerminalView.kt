package dev.skiff.ssh

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputType
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.ceil

data class TermColors(val fg: Int, val bg: Int, val cursor: Int, val selection: Int, val link: Int, val dark: Boolean)

@SuppressLint("ViewConstructor")
class TerminalView(ctx: Context) : View(ctx) {
    private var session: TermSession? = null
    private var colors = TermColors(Color.WHITE, Color.BLACK, Color.WHITE, Color.GRAY, Color.CYAN, true)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val fill = Paint()
    private var cw = 1f
    private var ch = 1f
    private var ascent = 0f
    /** Lines scrolled up from the live screen. */
    private var offset = 0
    private var historySeen = 0
    private var composing = ""
    private val pad = 6f * resources.displayMetrics.density

    var onHit: (Hit) -> Unit = {}
    var onSelected: (String?) -> Unit = {}
    private var selA: Pair<Int, Int>? = null
    private var selB: Pair<Int, Int>? = null
    private var selecting = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        contentDescription = "terminal"
    }

    fun bind(s: TermSession) {
        if (session === s) return
        release()
        session = s
        offset = 0; composing = ""; clearSelection()
        s.onUpdate = redraw
        layoutGrid()
        invalidate()
    }

    private val redraw: () -> Unit = { postInvalidateOnAnimation() }

    /** During a page transition two views may show one session; only drop our own callback. */
    private fun release() { session?.let { if (it.onUpdate === redraw) it.onUpdate = null }; session = null }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); release() }

    fun style(c: TermColors, sp: Int) {
        val size = sp * resources.displayMetrics.scaledDensity
        if (c == colors && size == paint.textSize) return
        colors = c
        paint.textSize = size
        cw = paint.measureText("M")
        val m = paint.fontMetrics
        ascent = -m.ascent
        ch = ceil(m.descent - m.ascent)
        layoutGrid()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = layoutGrid()

    private fun layoutGrid() {
        if (width == 0 || height == 0) return
        val c = ((width - 2 * pad) / cw).toInt().coerceIn(2, 500)
        val r = ((height - 2 * pad) / ch).toInt().coerceIn(2, 300)
        session?.resize(c, r)
        offset = 0
    }

    // ---- drawing ----
    private fun cube(x: Int) = if (x == 0) 0 else 55 + x * 40

    private fun palette(i: Int): Int {
        if (i < 16) return (if (colors.dark) DARK else LIGHT)[i]
        if (i < 232) return Color.rgb(cube((i - 16) / 36), cube((i - 16) / 6 % 6), cube((i - 16) % 6))
        val g = 8 + (i - 232) * 10
        return Color.rgb(g, g, g)
    }

    private fun color(v: Int, def: Int, bold: Boolean): Int = when {
        v == 0 -> def
        v and (1 shl 24) != 0 -> v or (0xff shl 24)
        else -> palette(if (bold && v in 1..8) v + 7 else v - 1)
    }

    private val sb = StringBuilder()

    override fun onDraw(cv: Canvas) {
        cv.drawColor(colors.bg)
        val s = session ?: return
        synchronized(s.term) {
            val t = s.term
            // keep the viewed lines still while new output arrives below
            if (offset > 0 && !t.isAlt) offset += (t.history.size - historySeen).coerceAtLeast(0)
            historySeen = t.history.size
            offset = offset.coerceIn(0, t.totalLines - t.rows)
            val first = t.totalLines - t.rows - offset
            for (y in 0 until t.rows) t.line(first + y)?.let { drawRow(cv, t, it, first + y, pad + y * ch) }
            if (offset == 0 && t.cursorVisible) drawCursor(cv, t)
        }
    }

    private fun drawRow(cv: Canvas, t: Term, r: Term.Row, abs: Int, y: Float) {
        val hits = if (r.cp.any { it != 32 }) hitsOf(r) else emptyList()
        var x = 0
        val n = minOf(t.cols, r.cp.size)
        while (x < n) {
            val st = r.st[x]
            val sel = selected(abs, x)
            val wide = x + 1 < n && r.cp[x + 1] == Term.WIDE_TAIL
            val start = x
            sb.setLength(0)
            if (wide) { sb.appendCodePoint(r.cp[x]); x += 2 }
            else if (r.cp[x] >= 128 || r.cp[x] < 32) { if (r.cp[x] > 0) sb.appendCodePoint(r.cp[x]); x++ }
            else while (x < n && r.st[x] == st && r.cp[x] in 32..127 && selected(abs, x) == sel && !(x + 1 < n && r.cp[x + 1] == Term.WIDE_TAIL)) sb.append(r.cp[x++].toChar())
            val bold = st and Term.BOLD != 0L
            var fg = color((st and Term.COLOR_MASK).toInt(), colors.fg, bold)
            var bg = color((st shr 25 and Term.COLOR_MASK).toInt(), colors.bg, false)
            if (st and Term.INVERSE != 0L) { val q = fg; fg = bg; bg = q }
            if (st and Term.DIM != 0L) fg = (fg and 0xffffff) or (0x99 shl 24)
            if (sel) bg = colors.selection
            val l = pad + start * cw
            val right = pad + x * cw
            if (bg != colors.bg) { fill.color = bg; cv.drawRect(l, y, right, y + ch, fill) }
            if (st and Term.HIDDEN != 0L) continue
            paint.color = fg
            paint.isFakeBoldText = bold
            paint.textSkewX = if (st and Term.ITALIC != 0L) -0.2f else 0f
            if (sb.isNotBlank()) cv.drawText(sb, 0, sb.length, l, y + ascent, paint)
            fill.color = fg
            if (st and Term.UNDER != 0L) cv.drawRect(l, y + ch - 3, right, y + ch - 1, fill)
            if (st and Term.STRIKE != 0L) cv.drawRect(l, y + ch / 2, right, y + ch / 2 + 2, fill)
        }
        fill.color = colors.link
        for (h in hits) cv.drawRect(pad + h.start * cw, y + ch - 2, pad + h.end * cw, y + ch - 1, fill)
    }

    /** Hits with cell columns: wide characters occupy two cells but one text position. */
    private val hitCache = object : LinkedHashMap<String, List<Hit>>(128, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Hit>>?) = size > 400
    }
    private fun hitsOf(r: Term.Row): List<Hit> {
        val key = String(IntArray(r.cp.size) { r.cp[it].let { c -> if (c == Term.WIDE_TAIL || c > 0xffff) 1 else c } }, 0, r.cp.size)
        return hitCache.getOrPut(key) { if ('.' in key || ':' in key || "r" in key) Lens.find(key) else emptyList() }
    }

    private fun drawCursor(cv: Canvas, t: Term) {
        val x = pad + t.cx * cw
        val y = pad + t.cy * ch
        fill.color = colors.cursor
        if (composing.isNotEmpty()) {
            val w = paint.measureText(composing)
            val l = x.coerceAtMost((width - pad - w).coerceAtLeast(pad))
            cv.drawRect(l, y, l + w, y + ch, fill)
            paint.color = colors.bg; paint.isFakeBoldText = false; paint.textSkewX = 0f
            cv.drawText(composing, l, y + ascent, paint)
            return
        }
        val row = t.screen[t.cy]
        val wide = t.cx + 1 < t.cols && row.cp[t.cx + 1] == Term.WIDE_TAIL
        val right = x + if (wide) 2 * cw else cw
        if (hasFocus()) {
            cv.drawRect(x, y, right, y + ch, fill)
            if (row.cp[t.cx] > 32) {
                paint.color = colors.bg; paint.isFakeBoldText = false; paint.textSkewX = 0f
                cv.drawText(String(Character.toChars(row.cp[t.cx])), x, y + ascent, paint)
            }
        } else cv.drawRect(x, y + ch - 4, right, y + ch, fill)
    }

    override fun onFocusChanged(f: Boolean, d: Int, r: android.graphics.Rect?) { super.onFocusChanged(f, d, r); invalidate() }

    // ---- touch ----
    private val scroller = OverScroller(ctx)
    private var acc = 0f
    private var lastFling = 0

    private val gestures = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); acc = 0f; return true }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (selA != null) { clearSelection(); return true }
            val (line, col) = cell(e)
            val hit = session?.let { s -> synchronized(s.term) { s.term.line(line)?.let(::hitsOf) } }?.find { col >= it.start && col < it.end }
            if (hit != null) onHit(hit) else showKeyboard()
            return true
        }

        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean { scrollPx(-dy); return true }

        override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
            val alt = session?.let { synchronized(it.term) { it.term.isAlt || it.term.mouse } } ?: return false
            if (alt) return true
            lastFling = 0
            scroller.fling(0, 0, 0, vy.toInt(), 0, 0, -1_000_000, 1_000_000)
            postInvalidateOnAnimation()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val s = session ?: return
            val (line, col) = cell(e)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            synchronized(s.term) {
                val r = s.term.line(line) ?: return
                var a = col.coerceIn(0, r.cp.size - 1)
                var b = a
                if (r.cp[a] != 32) {
                    while (a > 0 && r.cp[a - 1] != 32) a--
                    while (b < r.cp.size - 1 && r.cp[b + 1] != 32) b++
                }
                selA = line to a; selB = line to b
            }
            selecting = true
            invalidate()
        }
    })

    private fun cell(e: MotionEvent): Pair<Int, Int> {
        val t = session?.term ?: return 0 to 0
        val y = ((e.y - pad) / ch).toInt()
        val x = ((e.x - pad) / cw).toInt()
        return synchronized(t) { (t.totalLines - t.rows - offset + y.coerceIn(0, t.rows - 1)) to x.coerceIn(0, t.cols - 1) }
    }

    private fun scrollPx(dy: Float) {
        val s = session ?: return
        acc += dy
        val n = (acc / ch).toInt()
        if (n == 0) return
        acc -= n * ch
        var app = false
        synchronized(s.term) {
            val t = s.term
            if (t.mouse && t.mouseSgr) {
                app = true
                s.send("\u001b[<${if (n > 0) 64 else 65};${t.cols / 2};${t.rows / 2}M".repeat(abs(n)))
            } else if (t.isAlt) {
                app = true
                val k = if (n > 0) 'A' else 'B'
                s.send((if (t.appCursor) "\u001bO$k" else "\u001b[$k").repeat(abs(n)))
            } else offset = (offset + n).coerceIn(0, t.history.size)
        }
        if (!app) invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollPx((scroller.currY - lastFling).toFloat())
            lastFling = scroller.currY
            postInvalidateOnAnimation()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (selecting) when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { selB = cell(e); invalidate(); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                selecting = false
                onSelected(selectedText())
                gestures.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
                return true
            }
        }
        return gestures.onTouchEvent(e)
    }

    private fun range(): Pair<Pair<Int, Int>, Pair<Int, Int>>? {
        val a = selA ?: return null
        val b = selB ?: return null
        return if (a.first < b.first || a.first == b.first && a.second <= b.second) a to b else b to a
    }

    private fun selected(line: Int, col: Int): Boolean {
        val (a, b) = range() ?: return false
        if (line < a.first || line > b.first) return false
        return (line > a.first || col >= a.second) && (line < b.first || col <= b.second)
    }

    private fun selectedText(): String? {
        val (a, b) = range() ?: return null
        val t = session?.term ?: return null
        return synchronized(t) {
            buildString {
                for (l in a.first..b.first) {
                    val r = t.line(l) ?: continue
                    val from = if (l == a.first) a.second else 0
                    val to = if (l == b.first) b.second else r.cp.size - 1
                    val part = StringBuilder()
                    for (i in from..to.coerceAtMost(r.cp.size - 1)) if (r.cp[i] != Term.WIDE_TAIL) part.appendCodePoint(r.cp[i])
                    if (l == b.first || r.wrapped) append(if (r.wrapped) part else part.trimEnd()) else append(part.trimEnd()).append('\n')
                }
            }
        }
    }

    fun clearSelection() {
        selA = null; selB = null; selecting = false
        onSelected(null)
        invalidate()
    }

    // ---- keyboard ----
    fun showKeyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0)
    }

    override fun onCheckIsTextEditor() = true

    override fun onCreateInputConnection(info: EditorInfo): InputConnection {
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, true) {
            private fun typed(s: String) {
                offset = 0
                session?.type(s)
                invalidate()
            }

            override fun commitText(text: CharSequence, pos: Int): Boolean {
                composing = ""
                editable?.clear()
                typed(text.toString())
                return true
            }

            override fun setComposingText(text: CharSequence, pos: Int): Boolean {
                // a pending Ctrl/Alt applies to the key just pressed, not to a word being composed
                val s = session
                if (s != null && (s.ctrl || s.alt) && text.isNotEmpty()) {
                    composing = ""
                    typed(text.last().toString())
                    editable?.clear()
                    context.getSystemService(InputMethodManager::class.java).restartInput(this@TerminalView)
                    return true
                }
                composing = text.toString()
                invalidate()
                return super.setComposingText(text, pos)
            }

            override fun finishComposingText(): Boolean {
                val c = composing
                composing = ""
                editable?.clear()
                if (c.isNotEmpty()) typed(c)
                return true
            }

            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                repeat(before.coerceIn(1, 100)) { session?.send("\u007f") }
                return true
            }

            override fun performEditorAction(action: Int): Boolean { typed("\r"); return true }
        }
    }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val s = session ?: return super.onKeyDown(code, e)
        val seq = when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "\r"
            KeyEvent.KEYCODE_DEL -> "\u007f"
            KeyEvent.KEYCODE_FORWARD_DEL -> "\u001b[3~"
            KeyEvent.KEYCODE_TAB -> if (e.isShiftPressed) "\u001b[Z" else "\t"
            KeyEvent.KEYCODE_ESCAPE -> "\u001b"
            KeyEvent.KEYCODE_PAGE_UP -> "\u001b[5~"
            KeyEvent.KEYCODE_PAGE_DOWN -> "\u001b[6~"
            KeyEvent.KEYCODE_INSERT -> "\u001b[2~"
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> FKEYS[code - KeyEvent.KEYCODE_F1]
            else -> null
        }
        if (seq != null) { offset = 0; s.send(seq); return true }
        val arrow = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> 'A'; KeyEvent.KEYCODE_DPAD_DOWN -> 'B'
            KeyEvent.KEYCODE_DPAD_RIGHT -> 'C'; KeyEvent.KEYCODE_DPAD_LEFT -> 'D'
            KeyEvent.KEYCODE_MOVE_HOME -> 'H'; KeyEvent.KEYCODE_MOVE_END -> 'F'
            else -> null
        }
        if (arrow != null) {
            if (e.isCtrlPressed) s.ctrl = true
            if (e.isAltPressed) s.alt = true
            s.arrow(arrow)
            return true
        }
        if (e.isSystem) return super.onKeyDown(code, e)
        val u = e.getUnicodeChar(e.metaState and (KeyEvent.META_CTRL_MASK or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_ON).inv())
        if (u == 0 || u and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return super.onKeyDown(code, e)
        if (e.isCtrlPressed) s.ctrl = true
        if (e.metaState and KeyEvent.META_ALT_LEFT_ON != 0) s.alt = true
        offset = 0
        s.type(String(Character.toChars(u)))
        return true
    }

    companion object {
        private val FKEYS = listOf("\u001bOP", "\u001bOQ", "\u001bOR", "\u001bOS", "\u001b[15~", "\u001b[17~", "\u001b[18~", "\u001b[19~", "\u001b[20~", "\u001b[21~", "\u001b[23~", "\u001b[24~")
        private fun c(vararg v: Long) = IntArray(v.size) { (0xff000000 or v[it]).toInt() }
        private val DARK = c(0x2E3436, 0xEF5350, 0x81C784, 0xFFD54F, 0x64B5F6, 0xCE93D8, 0x4DD0E1, 0xD7DBDE, 0x7A8288, 0xFF8A80, 0xA5D6A7, 0xFFE57F, 0x90CAF9, 0xE1BEE7, 0x80DEEA, 0xFFFFFF)
        // light set is darkened so yellow and white stay readable on pale backgrounds
        private val LIGHT = c(0x1F2328, 0xB3261E, 0x2E7D32, 0x8A5A00, 0x1565C0, 0x7B1FA2, 0x00707C, 0x6B7075, 0x4A4F55, 0xC62828, 0x1B7A2B, 0x9A6700, 0x0B57D0, 0x8E24AA, 0x00838F, 0x50555A)
    }
}
