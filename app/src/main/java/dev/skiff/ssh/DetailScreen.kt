package dev.skiff.ssh

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlin.math.sin

private const val STRIPES = 14

/** Facts about a server, limited to what the user chose to see. */
fun facts(st: ServerState, on: Set<String>): List<String> = buildList {
    val i = st.info
    val e = st.exit
    fun put(k: String, t: String?) { if (k in on && !t.isNullOrBlank()) add(t) }
    put("os", i?.os)
    put("arch", i?.arch)
    put("kernel", i?.kernel?.substringBefore('-')?.let { tr("内核 $it", "Kernel $it") })
    put("region", e?.country?.takeIf { it.isNotBlank() }?.let { "${flag(it)} $it" })
    put("org", e?.org)
    if ("unlock" in on) e?.unlock?.forEach { (n, ok) -> if (ok != null) add(if (ok) "$n ✓" else "$n ✗") }
    put("docker", i?.docker?.let { tr("$it 个容器", "$it containers") })
    put("conns", i?.conns?.let { tr("$it 个连接", "$it connections") })
    put("updates", i?.updates?.takeIf { it > 0 }?.let { tr("$it 个更新", "$it updates") })
    put("uptime", st.metrics?.uptimeSec?.let { tr("运行 ", "up ") + uptime(it) })
    put("latency", st.latencyMs?.let { "$it ms" })
}

/**
 * Two faces of one page: a big cover with the key facts, and a list of numbers. Scrolling moves between them while the
 * cover flies into the corner and falls apart into the stripes of the header.
 */
@Composable
fun DetailScreen(data: AppData, states: Map<String, ServerState>, id: String) {
    val s = data.servers.find { it.id == id } ?: return Page("") {}
    val st = states[id] ?: ServerState()
    val m = st.metrics
    val cs = MaterialTheme.colorScheme
    val accent = accents()
    val wide = LocalWide.current
    val density = LocalDensity.current
    var list by rememberSaveable(id) { mutableStateOf(false) }
    val p by animateFloatAsState(if (list) 1f else 0f, spring(.84f, 170f), label = "face")
    val scroll = rememberLazyListState()
    val threshold = with(density) { 40.dp.toPx() }
    val back = remember(id) {
        object : NestedScrollConnection {
            private var pull = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) pull = 0f
                if (available.y > 0 && source == NestedScrollSource.UserInput) { pull += available.y; if (pull > threshold) { pull = 0f; list = false } }
                return Offset.Zero
            }
        }
    }
    // the header turns dark, so the clock has to turn light
    val dark = isDark(data.settings)
    val view = LocalView.current
    val window = (LocalContext.current as? Activity)?.window
    val covered = Nav.live != null
    if (!wide && window != null) DisposableEffect(list, dark, covered) {
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = !dark && (!list || covered)
        onDispose { c.isAppearanceLightStatusBars = !dark }
    }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val top = topInset()
        val head = top + 88.dp
        val big = minOf(maxWidth * .66f, maxHeight * .38f, 320.dp)
        val small = 52.dp
        val q = p.coerceIn(0f, 1f)
        val size = lerp(big, small, p).coerceAtLeast(40.dp)
        val x = lerp((maxWidth - big) / 2, maxWidth - small - 14.dp, p)
        val y = lerp(top + 96.dp, top + 18.dp, p)
        val base = artColor(id)

        if (p < .72f) {
            val a = (1 - p * 1.8f).coerceIn(0f, 1f)
            var drag by remember { mutableFloatStateOf(0f) }
            Box(Modifier.fillMaxSize().draggable(rememberDraggableState { drag += it; if (drag < -threshold) list = true }, Orientation.Vertical, onDragStarted = { drag = 0f })) {
                Column(Modifier.graphicsLayer { alpha = a }.melt(0.dp).fillMaxSize().padding(start = 20.dp, end = 20.dp, top = top + 96.dp + big * 1.12f + 22.dp, bottom = barSpace())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusSeal(st.status)
                        Round(Icons.Default.Edit, tr("编辑", "Edit"), accent.sky) { Nav.push(Screen.Edit(id)) }
                        Round(Icons.Default.ViewInAr, "Docker", accent.teal) { Nav.push(Screen.Docker(id)) }
                        Round(Icons.Default.MonitorHeart, tr("实时监控", "Live view"), cs.primary) { Nav.live = id }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (m != null) Facts("${m.mem.toInt()}%" to tr("内存", "RAM"), "${m.disk.toInt()}%" to tr("磁盘", "disk"), m.load.substringBefore(' ') to tr("负载", "load"))
                    st.error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.titleMedium) }
                    if (st.status == Status.CONNECTING && m == null) WavyLine()
                    // like a track list set in one breath: every other item steps back
                    Text(buildAnnotatedString {
                        facts(st, data.settings.badges).forEachIndexed { i, t -> withStyle(SpanStyle(if (i % 2 == 0) cs.onSurface else lerp(cs.primary, cs.onSurfaceVariant, .35f))) { append(t); append("  ") } }
                    }, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.headlineSmall, lineHeight = 34.sp, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (p > .28f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((q - .4f) * 1.8f).coerceIn(0f, 1f); translationY = (1 - q) * 160f }.nestedScroll(back)) {
            LazyColumn(Modifier.fillMaxSize().melt(if (wide) top + 2.dp else 0.dp), scroll, PaddingValues(14.dp, head + 10.dp, 14.dp, barSpace() + 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item { Facts((m?.uptimeSec?.let(::uptime) ?: "–") to tr("运行时间", "uptime"), "${st.latencyMs ?: "–"} ms" to tr("响应", "response"), modifier = Modifier.padding(6.dp)) }
                if (m != null) {
                    val h = st.history
                    item { Track(1, "CPU", "%.1f%%".format(m.cpu), h.map { it.cpu }, 100f) { "${it.toInt()}%" } }
                    item { Track(2, tr("内存", "Memory"), "${gb(m.memUsedKb)}/${gb(m.memTotalKb)} GB", h.map { it.mem }, 100f) { "${it.toInt()}%" } }
                    item { Track(3, tr("下载", "Download"), bytes(m.rxRate) + "/s", h.map { it.rx }, null) { bytes(it.toDouble()) + "/s" } }
                    item { Track(4, tr("上传", "Upload"), bytes(m.txRate) + "/s", h.map { it.tx }, null) { bytes(it.toDouble()) + "/s" } }
                    item { Row5(5, tr("负载", "Load"), m.load) }
                    item { Row5(6, "Swap", if (m.swapTotalKb == 0L) tr("未启用", "None") else "${bytes(m.swapUsedKb * 1024.0)} / ${bytes(m.swapTotalKb * 1024.0)}") }
                    item { Gap() ; Section(tr("系统", "System")) {
                        KV(tr("地址", "Address"), "${s.user}@${s.host}:${s.port}")
                        st.info?.let { i -> KV(tr("系统", "OS"), i.os); KV(tr("内核", "Kernel"), "${i.kernel} · ${i.arch}"); KV(tr("处理器", "CPU"), "${i.cpuModel} × ${i.cores}") }
                        // the cover shows these in one breath and may run out of room; here they are complete
                        st.exit?.let { x ->
                            if (x.country.isNotBlank()) KV(tr("地区", "Region"), "${flag(x.country)} ${x.country}")
                            if (x.org.isNotBlank()) KV(tr("网络归属", "Network"), x.org)
                            x.unlock.filterValues { it != null }.takeIf { it.isNotEmpty() }?.let { u -> KV(tr("可用性", "Access"), u.entries.joinToString("   ") { (n, ok) -> "$n ${if (ok == true) "✓" else "✗"}" }) }
                        }
                        st.info?.docker?.let { KV(tr("容器", "Containers"), "$it") }
                        st.info?.conns?.let { KV(tr("连接数", "Connections"), "$it") }
                        st.info?.updates?.let { KV(tr("可更新", "Updates"), "$it") }
                    } }
                    if (m.procs.isNotEmpty()) item {
                        Gap()
                        Section(tr("进程（按 CPU）", "Processes (by CPU)")) {
                            m.procs.take(12).forEachIndexed { i, pr ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${i + 1}", Modifier.width(24.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                    Text(pr.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text("${pr.cpu}%  ·  ${pr.mem}%", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    item {
                        Gap()
                        Section(tr("挂载点", "Mounts")) {
                            m.mounts.forEach { d ->
                                KV(d.path, "${bytes(d.usedKb * 1024.0)} / ${bytes(d.totalKb * 1024.0)} · ${d.pct.toInt()}%")
                                SpringBar(d.pct / 100, if (d.pct >= 90) cs.error else cs.primary, Modifier.fillMaxWidth())
                            }
                        }
                    }
                    item {
                        Gap()
                        Section(tr("网络接口", "Interfaces")) {
                            m.nics.forEach { n -> KV(n.name, "↓ ${bytes(n.rxRate)}/s  ↑ ${bytes(n.txRate)}/s\n${tr("累计", "Total")} ↓ ${bytes(n.rx.toDouble())}  ↑ ${bytes(n.tx.toDouble())}") }
                        }
                    }
                } else item { st.error?.let { Text(it, Modifier.padding(6.dp), color = cs.error) } ?: WavyLine() }
            }
        }

        // petals turn away behind the cover
        val turn by animateFloatAsState(if (list) 90f else 0f, Motion.slow(), label = "petals")
        if (q < .98f) {
            Box(Modifier.offset(x - size * .1f, y - size * .02f).size(size * 1.2f).graphicsLayer { rotationZ = 18f + turn; alpha = 1 - q }.background(accent.plum, Petals))
            Box(Modifier.offset(x - size * .1f, y - size * .02f).size(size * 1.2f).graphicsLayer { rotationZ = 62f - turn; alpha = 1 - q }.background(accent.teal.copy(alpha = .85f), Petals))
        }
        // stripes: slices of the cover that grow into the header one after another
        if (q > .02f) Canvas(Modifier.fillMaxSize()) {
            val hh = head.toPx() - if (wide) top.toPx() else 0f
            val h0 = if (wide) top.toPx() else 0f
            val cx = x.toPx(); val cy = y.toPx(); val c = size.toPx()
            for (i in 0 until STRIPES) {
                val t = ((p * 1.7f - .7f * i / STRIPES)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                val shade = lerp(base, Color.Black, .34f + .26f * ((i * 7) % 5) / 4f)
                val wob = sin(i * 2.4f) * 26.dp.toPx() * (1 - t)
                val left = cx + (i * c / STRIPES).let { it + (i * this.size.width / STRIPES - cx - it) * t }
                val w = c / STRIPES + (this.size.width / STRIPES - c / STRIPES) * t
                val t0 = (cy + wob) + (h0 - cy - wob) * t
                val b0 = (cy + c + wob) + (h0 + hh - cy - c - wob) * t
                if (b0 > t0) drawRect(shade, Offset(left, t0), Size(w + 1f, b0 - t0), alpha = (q * 5).coerceAtMost(1f))
            }
        }
        Cover(s, st, Modifier.offset(x, y).size(size).clip(RoundedCornerShape(lerp(16.dp, 10.dp, q))).clickable { if (list) list = false else Nav.live = id }, detailed = p < .5f)

        val onHead = if (q > .5f) Color.White else cs.onSurface
        CapType { Row(Modifier.padding(top = top + 14.dp, start = 8.dp, end = lerp(16.dp, 76.dp, q)).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onHead)
            Column(Modifier.padding(start = 6.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleLarge, color = lerp(accent.plum, Color.White, q), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Facts2(listOf(s.group.ifBlank { s.user }, when (st.status) { Status.ONLINE -> tr("在线", "Online"); Status.OFFLINE -> tr("离线", "Offline"); else -> tr("连接中", "Connecting") }), onHead, if (q > .5f) Color.White.copy(alpha = .8f) else cs.primary)
            }
        } }
        Row(Modifier.offset(y = top + 70.dp).align(Alignment.TopCenter).clip(CircleShape).clickable { list = !list }.semantics { contentDescription = tr("切换视图", "Switch view") }.padding(horizontal = 12.dp, vertical = 5.dp), Arrangement.spacedBy(8.dp)) {
            for (i in 0..1) Box(Modifier.size(7.dp).background((if (q > .5f) Color.White else accent.teal).copy(alpha = if ((i == 1) == list) 1f else .3f), CircleShape))
        }
    }
}

@Composable private fun Gap() = Spacer(Modifier.height(12.dp))

@Composable
private fun Facts2(words: List<String>, a: Color, b: Color) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    words.forEachIndexed { i, w -> Text(w, color = if (i % 2 == 0) a else b, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
}

/** Round badge with a dashed rim, like a stamp. */
@Composable
private fun StatusSeal(s: Status) {
    val cs = MaterialTheme.colorScheme
    val (t, c) = when (s) {
        Status.ONLINE -> tr("在线", "Online") to cs.primary
        Status.OFFLINE -> tr("离线", "Offline") to cs.error
        else -> tr("连接中", "Wait") to cs.onSurfaceVariant
    }
    Box(Modifier.size(62.dp), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(c.copy(alpha = .14f))
            drawCircle(c.copy(alpha = .6f), this.size.minDimension / 2 - 6.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
        }
        CapType { Text(t, color = c, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
    }
}

@Composable
fun Round(icon: ImageVector, desc: String, color: Color, size: Dp = 46.dp, burst: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, size / 2, size / 3.4f, 1.1f, .92f)
    val spot = remember { Spot() }
    Box(Modifier.track(spot).then(s.modifier).size(size).clip(s.shape).background(color).clickable(src, ripple(), onClick = rememberTap(burst, spot, color, onClick)).semantics { contentDescription = desc }, Alignment.Center) {
        MorphIcon(icon, null, Modifier.size(size * .44f), color.ink())
    }
}

@Composable
private fun Row5(n: Int, name: String, value: String, spark: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
    Text("$n", Modifier.width(26.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
    spark()
    Text(value, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1)
}

/** One metric as a list row; tapping it unfolds the full chart. */
@Composable
private fun Track(n: Int, name: String, value: String, v: List<Float>, max: Float?, label: (Float) -> String) {
    var open by rememberSaveable(name) { mutableStateOf(n == 1) }
    val c = MaterialTheme.colorScheme.primary
    val hi = max ?: ((v.maxOrNull() ?: 0f).coerceAtLeast(1024f) * 1.15f)
    Column(Modifier.bouncy { open = !open }) {
        Row5(n, name, value) { if (!open) Chart(v.takeLast(40), hi, c, Modifier.size(64.dp, 22.dp), false) }
        AnimatedVisibility(open, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) {
            Row(Modifier.height(110.dp).padding(start = 32.dp, end = 6.dp, bottom = 10.dp)) {
                Chart(v, hi, c, Modifier.weight(1f).fillMaxHeight(), true)
                Column(Modifier.fillMaxHeight().padding(start = 6.dp), Arrangement.SpaceBetween) {
                    listOf(hi, hi / 2, 0f).forEach { Text(label(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun Chart(v: List<Float>, hi: Float, color: Color, modifier: Modifier, full: Boolean) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        if (full) for (i in 0..2) (size.height * i / 2).let { drawLine(grid, Offset(0f, it), Offset(size.width, it), 1f) }
        if (v.size < 2) return@Canvas
        val step = size.width / (v.size - 1)
        val line = Path()
        v.forEachIndexed { i, y -> val o = Offset(i * step, size.height * (1 - (y / hi).coerceIn(0f, 1f))); if (i == 0) line.moveTo(o.x, o.y) else line.lineTo(o.x, o.y) }
        if (full) {
            val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, color.copy(alpha = .14f))
        }
        drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
