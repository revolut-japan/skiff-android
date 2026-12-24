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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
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

// ---- floating bar ----
@Composable
private fun BarIcon(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val p = held(src)
    val view = LocalView.current
    val w by animateDpAsState((if (on) 58.dp else 44.dp) + if (p) 8.dp else 0.dp, Motion.fast(), label = "w")
    val c by animateDpAsState(if (p) 14.dp else 24.dp, Motion.fast(), label = "c")
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (on) cs.primary else cs.primary.copy(alpha = 0f), Motion.effects(), label = "bg")
    Box(
        Modifier.width(max(w, 20.dp)).fillMaxHeight().clip(RoundedCornerShape(max(c, 0.dp))).background(bg)
            .selectable(on, src, ripple(), role = Role.Tab) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
            .semantics { contentDescription = label }, Alignment.Center
    ) { Icon(icon, null, Modifier.size(22.dp), tint = if (on) cs.onPrimary else cs.onSurface) }
}

fun summary(st: ServerState): String {
    val m = st.metrics
    return when {
        st.status == Status.OFFLINE -> tr("离线", "Offline")
        m == null || st.status == Status.CONNECTING -> tr("连接中", "Connecting")
        else -> tr("内存 ${m.mem.toInt()}% · 磁盘 ${m.disk.toInt()}%", "RAM ${m.mem.toInt()}% · Disk ${m.disk.toInt()}%")
    }
}

/** The server in focus as a tank filled up to its CPU load; opens its page. */
@Composable
private fun NowPill(data: AppData, states: Map<String, ServerState>, modifier: Modifier) {
    val s = Nav.focused(data, states)
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val c by animateDpAsState(if (held(src)) 14.dp else 24.dp, Motion.fast(), label = "c")
    val shape = RoundedCornerShape(max(c, 0.dp))
    if (s == null) {
        Box(modifier.fillMaxHeight().clip(shape).background(cs.primaryContainer).clickable(src, ripple()) { Nav.push(Screen.Edit(null)) }, Alignment.Center) {
            Text(tr("添加第一台服务器", "Add your first server"), style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer, maxLines = 1)
        }
        return
    }
    val st = states[s.id] ?: ServerState()
    val off = st.status == Status.OFFLINE
    val hull = artColor(s.id)
    val (back, water) = tints(if (off) cs.error else hull)
    val fill by animateFloatAsState(if (off) 0f else (st.metrics?.cpu ?: 0f) / 100f, Motion.slow(), label = "fill")
    Row(
        modifier.fillMaxHeight().clip(shape).drawBehind { tank(fill, back, water) }
            .clickable(src, ripple()) { Nav.push(Screen.Detail(s.id)) }.semantics { contentDescription = tr("当前服务器", "Current server") }.padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).background(if (off) cs.error else hull, CircleShape), Alignment.Center) {
            val m = st.metrics
            if (off) Icon(Icons.Default.CloudOff, null, Modifier.size(18.dp), tint = cs.onError)
            else Text(if (m == null || st.history.isEmpty()) "–" else "${m.cpu.toInt()}", color = hull.ink(), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 6.dp)) {
            Text(s.title, Modifier.basicMarquee(iterations = 2), style = MaterialTheme.typography.labelLarge, color = cs.onSurface, maxLines = 1)
            Text(summary(st), style = MaterialTheme.typography.labelSmall, color = cs.onSurface.copy(alpha = .8f), maxLines = 1)
        }
    }
}

@Composable
fun ServerMenu(s: Server, open: Boolean, inPage: Boolean = false, dismiss: () -> Unit) {
    @Composable
    fun row(icon: ImageVector, t: String, danger: Boolean = false, f: () -> Unit) {
        val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        DropdownMenuItem({ Text(t, color = c) }, { dismiss(); f() }, leadingIcon = { Icon(icon, null, tint = c) })
    }
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        // the page of a server has its own buttons for these two
        if (!inPage) {
            row(Icons.Default.Terminal, tr("打开终端", "Open terminal")) { Nav.terminal(s) }
            row(Icons.Default.ViewInAr, "Docker") { Nav.push(Screen.Docker(s.id)) }
        }
        row(Icons.Default.Refresh, tr("重新连接", "Reconnect")) { Monitor.retry(s.id) }
        row(Icons.Default.Notifications, tr("告警设置", "Alert settings")) { Nav.alertFor = s.id }
        row(Icons.Default.Edit, tr("编辑", "Edit")) { Nav.push(Screen.Edit(s.id)) }
        row(Icons.Default.Delete, tr("删除", "Delete"), true) { Nav.deleting = s.id }
    }
}

@Composable
fun FloatingBar(data: AppData, states: Map<String, ServerState>, t: State<Float>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    fun tab(i: Int) { Nav.stack.clear(); Nav.tab = i }
    Surface(
        modifier.graphicsLayer { translationY = (1 - t.value) * (size.height + 60); alpha = t.value.coerceIn(0f, 1f) }
            .navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth(),
        CircleShape, if (themeIsDark()) cs.surfaceContainerHigh else cs.surface, shadowElevation = 6.dp
    ) { CapType {
        Row(Modifier.padding(6.dp).height(48.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            BarIcon(Icons.Default.Home, tr("首页", "Home"), Nav.tab == 0) { tab(0) }
            NowPill(data, states, Modifier.weight(1f))
            BarIcon(Icons.Default.Terminal, tr("终端", "Terminal"), Nav.tab == 1) { tab(1) }
            BarIcon(Icons.Default.Handyman, tr("工具", "Tools"), Nav.tab == 2) { tab(2) }
        }
    } }
}
