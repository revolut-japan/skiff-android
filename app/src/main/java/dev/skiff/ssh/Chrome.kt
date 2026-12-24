package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** The floating bar hides while reading downwards and returns on the way back up. */
object Chrome {
    var visible by mutableStateOf(true)
    val scroll = object : NestedScrollConnection {
        private var run = 0f
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y == 0f) return Offset.Zero
            if (consumed.y * run < 0) run = 0f
            run += consumed.y
            if (run < -70) visible = false else if (run > 40) visible = true
            return Offset.Zero
        }
    }
}

/** 1 while the floating bar is on screen, 0 when it has left. */
val LocalBar = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }
val LocalWide = staticCompositionLocalOf { false }

val screenInsets: WindowInsets @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)
@Composable fun topInset(): Dp = with(LocalDensity.current) { screenInsets.getTop(this).toDp() }
@Composable fun bottomInset(): Dp = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
/** Room that scrolling content leaves for the floating bar. */
@Composable fun barSpace(): Dp = bottomInset() + 92.dp

/** The warm wash behind everything. */
@Composable
fun Modifier.backdrop(): Modifier {
    val cs = MaterialTheme.colorScheme
    if (cs.background == Color.Black) return background(Color.Black)
    val top = lerp(cs.surface, cs.primaryContainer, .55f)
    return background(Brush.verticalGradient(listOf(top, lerp(cs.surface, cs.primaryContainer, .16f), lerp(cs.surface, cs.primaryContainer, .24f))))
}

/** Opaque everywhere except for holes that shrink towards the bottom. Used to punch content into halftone dots. */
private fun halftone(step: Int, height: Int): ImageBitmap {
    val bmp = ImageBitmap(step, height)
    val c = Canvas(bmp)
    c.drawRect(0f, 0f, step.toFloat(), height.toFloat(), Paint().apply { color = Color.Black })
    val hole = Paint().apply { blendMode = BlendMode.Clear; isAntiAlias = true }
    val dy = step / 2f
    val rows = (height / dy).toInt() + 1
    for (j in 0..rows) {
        val r = step * (.56f - .3f * j / rows)
        val y = j * dy
        if (j and 1 == 0) { c.drawCircle(Offset(0f, y), r, hole); c.drawCircle(Offset(step.toFloat(), y), r, hole) } else c.drawCircle(Offset(step / 2f, y), r, hole)
    }
    return bmp
}

/** Content dissolves into halftone dots behind the floating bar and is cut by a wavy edge at [top]. */
@Composable
fun Modifier.melt(top: Dp, phase: () -> Float = { 0f }): Modifier {
    val bar = LocalBar.current
    val band = bottomInset() + 74.dp
    val density = LocalDensity.current
    val h = with(density) { band.toPx().roundToInt().coerceAtLeast(1) }
    val dots = remember(density, h) { ShaderBrush(ImageShader(halftone(with(density) { 6.dp.toPx().roundToInt().coerceAtLeast(4) }, h), TileMode.Repeated, TileMode.Clamp)) }
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val edge = Path()
        onDrawWithContent {
            drawContent()
            val t = bar.value.coerceIn(0f, 1f)
            if (t > .01f) translate(0f, size.height - h) { drawRect(dots, size = Size(size.width, h.toFloat()), alpha = t, blendMode = BlendMode.DstOut) }
            val y = top.toPx()
            val amp = 2.5f.dp.toPx()
            val len = 46.dp.toPx()
            edge.rewind()
            edge.moveTo(0f, -1f); edge.lineTo(0f, y)
            var x = 0f
            while (x <= size.width + 6) { edge.lineTo(x, y + amp * sin(2 * PI * (x + phase()) / len).toFloat()); x += 6 }
            edge.lineTo(size.width, -1f); edge.close()
            drawPath(edge, Color.Black, blendMode = BlendMode.DstOut)
        }
    }
}

// ---- floating bar ----
@Composable
private fun BarIcon(icon: ImageVector, label: String, on: Boolean, strong: Color, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val p = held(src)
    val view = LocalView.current
    val w by animateDpAsState((if (on) 58.dp else 44.dp) + if (p) 8.dp else 0.dp, Motion.fast(), label = "w")
    val c by animateDpAsState(if (p) 14.dp else 24.dp, Motion.fast(), label = "c")
    val bg by animateColorAsState(if (on) strong else strong.copy(alpha = 0f), Motion.effects(), label = "bg")
    Box(
        Modifier.width(max(w, 20.dp)).fillMaxHeight().clip(RoundedCornerShape(max(c, 0.dp))).background(bg)
            .selectable(on, src, ripple(), role = Role.Tab) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
            .semantics { contentDescription = label }, Alignment.Center
    ) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) =
    SpringIconButton(onClick, Modifier.size(40.dp)) { MorphIcon(icon, label, Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimaryContainer) }

fun summary(st: ServerState, paused: Boolean): String {
    val m = st.metrics
    return when {
        st.status == Status.OFFLINE -> tr("离线", "Offline")
        paused -> tr("已暂停", "Paused")
        m == null || st.status == Status.CONNECTING -> tr("连接中", "Connecting")
        else -> tr("内存 ${m.mem.toInt()}% · 磁盘 ${m.disk.toInt()}%", "RAM ${m.mem.toInt()}% · Disk ${m.disk.toInt()}%")
    }
}

/** The "now playing" pill: the server in focus, filled up to its CPU load. */
@Composable
private fun NowPill(data: AppData, states: Map<String, ServerState>, strong: Color, wide: Boolean, modifier: Modifier) {
    val s = Nav.focused(data, states)
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val c by animateDpAsState(if (held(src)) 14.dp else 24.dp, Motion.fast(), label = "c")
    val shape = RoundedCornerShape(max(c, 0.dp))
    if (s == null) {
        Box(modifier.fillMaxHeight().clip(shape).background(strong).clickable(src, ripple()) { Nav.push(Screen.Edit(null)) }, Alignment.Center) {
            Text(tr("添加第一台服务器", "Add your first server"), style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer, maxLines = 1)
        }
        return
    }
    val st = states[s.id] ?: ServerState()
    val paused by Monitor.paused.collectAsState()
    val fill by animateFloatAsState((st.metrics?.cpu ?: 0f) / 100f, Motion.slow(), label = "fill")
    val ink = cs.primary.copy(alpha = .28f)
    Row(
        modifier.fillMaxHeight().clip(shape).background(strong).drawBehind { drawRect(ink, size = Size(size.width * fill.coerceIn(0f, 1f), size.height)) }
            .clickable(src, ripple()) { Nav.live = s.id }.semantics { contentDescription = tr("正在监控", "Now monitoring") }.padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(s, st, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 6.dp)) {
            Text(s.title, Modifier.basicMarquee(iterations = 2), style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer, maxLines = 1)
            Text(summary(st, s.id in paused), style = MaterialTheme.typography.labelSmall, color = cs.onPrimaryContainer.copy(alpha = .75f), maxLines = 1)
        }
        if (wide) {
            SmallAction(if (s.id in paused) Icons.Default.PlayArrow else Icons.Default.Pause, tr("暂停或继续", "Pause or resume")) { Monitor.pause(s.id, s.id !in paused) }
            if (data.servers.size > 1) SmallAction(Icons.Default.SkipNext, tr("下一台", "Next")) { Nav.step(data, s.id, 1)?.let { Nav.focus = it } }
        }
    }
}

/** Actions of the page that is open, docked into the bar like a split button. */
@Composable
private fun RowScope.ContextGroup(s: Server, grow: Boolean) {
    val cs = MaterialTheme.colorScheme
    val accent = accents()
    var menu by remember { mutableStateOf(false) }
    val a = remember { MutableInteractionSource() }
    val b = remember { MutableInteractionSource() }
    val view = LocalView.current
    val ra by animateDpAsState(if (held(a)) 14.dp else 5.dp, Motion.fast(), label = "ra")
    val rb by animateDpAsState(if (held(b) || menu) 22.dp else 5.dp, Motion.fast(), label = "rb")
    val spin by animateFloatAsState(if (menu) 180f else 0f, Motion.fast(), label = "spin")
    val ink = accent.plum.ink()
    Row((if (grow) Modifier.weight(1f) else Modifier).fillMaxHeight(), Arrangement.spacedBy(2.dp)) {
        Row(
            (if (grow) Modifier.weight(1f) else Modifier).fillMaxHeight().clip(RoundedCornerShape(24.dp, max(ra, 0.dp), max(ra, 0.dp), 24.dp)).background(accent.plum)
                .clickable(a, ripple()) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); Nav.terminal(s) }.semantics { contentDescription = tr("打开终端", "Open terminal") }.padding(horizontal = 18.dp),
            Arrangement.Center, Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Terminal, null, Modifier.size(20.dp), tint = ink)
            Text(tr("终端", "Terminal"), Modifier.padding(start = 8.dp), color = ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Box(
            Modifier.width(44.dp).fillMaxHeight().clip(RoundedCornerShape(max(rb, 0.dp), 24.dp, 24.dp, max(rb, 0.dp))).background(accent.plum).clickable(b, ripple()) { menu = true }
                .semantics { contentDescription = tr("更多操作", "More actions") }, Alignment.Center
        ) {
            Icon(Icons.Default.ExpandMore, null, Modifier.graphicsLayer { rotationZ = spin }, tint = ink)
            ServerMenu(s, menu, terminal = false) { menu = false }
        }
    }
    SpringIconButton({ Monitor.retry(s.id) }, spin = 360f) { Icon(Icons.Default.Refresh, tr("重新连接", "Reconnect"), tint = cs.onPrimaryContainer) }
}

@Composable
fun ServerMenu(s: Server, open: Boolean, terminal: Boolean = true, dismiss: () -> Unit) {
    @Composable
    fun row(icon: ImageVector, t: String, danger: Boolean = false, f: () -> Unit) {
        val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        DropdownMenuItem({ Text(t, color = c) }, { dismiss(); f() }, leadingIcon = { Icon(icon, null, tint = c) })
    }
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (terminal) row(Icons.Default.Terminal, tr("打开终端", "Open terminal")) { Nav.terminal(s) }
        row(Icons.Default.ViewInAr, "Docker") { Nav.push(Screen.Docker(s.id)) }
        row(Icons.Default.GraphicEq, tr("实时监控", "Live view")) { Nav.live = s.id }
        row(Icons.Default.Notifications, tr("告警设置", "Alert settings")) { Nav.alertFor = s.id }
        row(Icons.Default.Edit, tr("编辑", "Edit")) { Nav.push(Screen.Edit(s.id)) }
        row(Icons.Default.Delete, tr("删除", "Delete"), true) { Nav.deleting = s.id }
    }
}

@Composable
fun FloatingBar(data: AppData, states: Map<String, ServerState>, t: State<Float>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val wide = LocalWide.current
    val detail = (Nav.stack.lastOrNull() as? Screen.Detail)?.let { d -> data.servers.find { it.id == d.id } }
    val strong = lerp(cs.primaryContainer, cs.primary, .26f)
    fun tab(i: Int) { Nav.stack.clear(); Nav.tab = i }
    Surface(
        modifier.graphicsLayer { translationY = (1 - t.value) * (size.height + 60); alpha = t.value.coerceIn(0f, 1f) }
            .navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = if (detail != null) 720.dp else 560.dp).fillMaxWidth(),
        CircleShape, cs.primaryContainer.copy(alpha = .95f)
    ) {
        Row(Modifier.padding(6.dp).height(48.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            BarIcon(Icons.Default.Home, tr("首页", "Home"), Nav.tab == 0, strong) { tab(0) }
            if (wide || detail == null) {
                NowPill(data, states, strong, wide, Modifier.weight(1f))
                BarIcon(Icons.Default.Terminal, tr("终端", "Terminal"), Nav.tab == 1, strong) { tab(1) }
                BarIcon(Icons.Default.Handyman, tr("工具", "Tools"), Nav.tab == 2, strong) { tab(2) }
            }
            if (detail != null) ContextGroup(detail, !wide)
        }
    }
}
