package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Rises out of the floating bar; can be dragged back down. */
@Composable
fun BoxScope.LiveHost(data: AppData, states: Map<String, ServerState>) {
    val want = Nav.live?.takeIf { id -> data.servers.any { it.id == id } }
    var shown by remember { mutableStateOf<String?>(null) }
    val up = remember { Animatable(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(want) {
        if (want != null) { shown = want; Nav.focus = want; up.animateTo(1f, spring(.8f, 300f)) } else { up.animateTo(0f, spring(1f, 420f)); shown = null; drag = 0f }
    }
    BackHandler(want != null) { Nav.live = null }
    val s = data.servers.find { it.id == shown } ?: return
    val swallow = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = up.value.coerceIn(0f, 1f) * .5f }.background(Color.Black).clickable(swallow, null) { Nav.live = null })
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = constraints.maxHeight.toFloat()
        val settle by animateFloatAsState(drag, if (drag == 0f) Motion.default() else snap(), label = "drag")
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationY = ((1 - up.value) * h + settle).coerceAtLeast(0f)
                shape = RoundedCornerShape((36 * (translationY / 200f).coerceIn(0f, 1f)).dp)
                clip = translationY > 0f
            }.clickable(swallow, null) { }
                .draggable(rememberDraggableState { drag = (drag + it).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { v -> if (drag > h * .2f || v > 1800) Nav.live = null else drag = 0f })
        ) { Live(data, states, s) { up.value } }
    }
}

/** Slowly drifting pools of colour. [glow] marks where a finger is working on the threshold. */
@Composable
private fun Pools(calm: Boolean, glow: Offset?, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val a = accents()
    val dark = cs.surface.luminance() < .3f
    val t by rememberInfiniteTransition(label = "pools").animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "t")
    val low by animateFloatAsState(if (calm) .8f else .98f, spring(1f, 40f), label = "low")
    val heat by animateFloatAsState(if (glow != null) 1f else 0f, Motion.default(), label = "heat")
    var last by remember { mutableStateOf(Offset.Zero) }
    if (glow != null) last = glow
    val k = if (dark) .34f else 1f
    val warm = lerp(cs.primaryContainer, cs.primary, .1f)
    val cool = lerp(a.sky, cs.surface, if (dark) 0f else .5f)
    val pale = lerp(a.sky, cs.surface, if (dark) .5f else .8f)
    Canvas(modifier.background(cs.surface)) {
        fun pool(c: Color, x: Float, y: Float, r: Float, alpha: Float) {
            val o = Offset(size.width * x, size.height * y); val rad = size.maxDimension * r
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha * k), c.copy(alpha = 0f)), o, rad), rad, o)
        }
        pool(pale, .3f, .02f, .5f, 1f)
        pool(warm, .75f + .1f * cos(t), .42f + .05f * sin(t), .5f, .95f)
        pool(warm, .1f + .06f * sin(t), .56f, .36f, .5f)
        pool(cool, .35f + .18f * sin(t), low + .03f * cos(t), .42f, .95f)
        if (heat > .01f) drawCircle(Brush.radialGradient(listOf(cs.primary.copy(alpha = .55f * heat.coerceIn(0f, 1f)), Color.Transparent), last, 120.dp.toPx()), 120.dp.toPx(), last)
    }
}

/** Tall capsule that is filled up to the CPU alert threshold; drag to set it. */
@Composable
private fun ThresholdSlider(s: Server, modifier: Modifier, glow: (Offset?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val act = LocalContext.current as? MainActivity
    var live by remember(s.id) { mutableStateOf<Int?>(null) }
    val value = live ?: s.alert.cpu.takeIf { s.alert.enabled }
    val f by animateFloatAsState(((value ?: 0) / 99f).coerceIn(0f, 1f), Motion.fast(), label = "fill")
    val wide by animateFloatAsState(if (live != null) 1.12f else 1f, Motion.fast(), label = "wide")
    val origin = remember { mutableStateOf(Offset.Zero) }
    val label = tr("CPU 告警线", "CPU alert level")
    fun commit(v: Int) {
        Store.update { d -> d.copy(servers = d.servers.map { if (it.id == s.id) it.copy(alert = it.alert.copy(enabled = true, cpu = v)) else it }) }
        act?.requestNotifications()
    }
    Box(
        modifier.onGloballyPositioned { origin.value = it.boundsInRoot().topLeft }.graphicsLayer { scaleX = wide }.clip(CircleShape).background(lerp(cs.primaryContainer, cs.surface, .25f))
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo((value ?: 0).toFloat(), 0f..99f)
                setProgress { commit(it.roundToInt().coerceIn(10, 99)); true }
            }
            .pointerInput(s.id) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun at(y: Float) {
                        val v = (99 * (1 - y / size.height)).roundToInt().coerceIn(10, 99)
                        if (v != live) { if (live != null && (v % 5 == 0 || v == 99)) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); live = v }
                        glow(origin.value + Offset(size.width / 2f, y.coerceIn(0f, size.height.toFloat())))
                    }
                    at(down.position.y)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed) break
                        at(c.position.y)
                    }
                    live?.let { v -> commit(v); if (v == 99) Burst.fire(origin.value + Offset(size.width / 2f, 0f), cs.primary) }
                    live = null
                    glow(null)
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) { val h = size.height * f.coerceIn(0f, 1f); drawRoundRect(cs.primary, Offset(0f, size.height - h), Size(size.width, h), CornerRadius(size.width / 2)) }
        // the number stands above the filling, or inside it once there is no room left above
        if (value != null) BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = maxHeight * (1 - f.coerceIn(0f, 1f))
            val inside = top < 40.dp
            CapType { Text("$value", Modifier.align(Alignment.TopCenter).offset(y = if (inside) top + 10.dp else 12.dp), color = if (inside) cs.onPrimary else cs.primary, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** The one thing people come here for, as the largest button on the page. */
@Composable
private fun TerminalButton(color: Color, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, 26.dp, 14.dp, 1.08f, .9f)
    val spot = remember { Spot() }
    Row(
        Modifier.track(spot).then(s.modifier).height(52.dp).clip(s.shape).background(color).clickable(src, ripple(), onClick = rememberTap(true, spot, color, onClick)).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Terminal, null, tint = color.ink())
        Text(tr("终端", "Terminal"), Modifier.padding(start = 10.dp), color = color.ink(), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Live(data: AppData, states: Map<String, ServerState>, s: Server, rise: () -> Float) {
    val st = states[s.id] ?: ServerState()
    val cs = MaterialTheme.colorScheme
    val a = accents()
    val act = LocalContext.current as? MainActivity
    val online = st.status == Status.ONLINE
    // swiping the cover moves through the servers
    val pager = rememberPagerState(data.servers.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) { data.servers.size }
    LaunchedEffect(s.id) { data.servers.indexOfFirst { it.id == s.id }.let { if (it >= 0 && it != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(it) } }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { p -> Store.now.servers.getOrNull(p)?.let { if (Nav.live != null) Nav.live = it.id } } }
    var glow by remember { mutableStateOf<Offset?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val main = if (cs.surface.luminance() < .3f) cs.primaryContainer else lerp(cs.primary, artColor("skiff"), .15f)

    val art: @Composable (Modifier) -> Unit = { m ->
        HorizontalPager(pager, m.graphicsLayer { val k = .55f + .45f * rise(); scaleX = k; scaleY = k; transformOrigin = TransformOrigin(.1f, .7f) }, pageSpacing = 14.dp,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .2f)) { i ->
            data.servers.getOrNull(i)?.let { x -> Cover(x, states[x.id] ?: ServerState(), Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)), true) }
        }
    }
    val rail: @Composable (Modifier) -> Unit = { m ->
        Column(m.width(48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            ThresholdSlider(s, Modifier.fillMaxWidth().weight(1f)) { glow = it }
            Round(if (s.alert.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, tr("告警开关", "Toggle alerts"), if (s.alert.enabled) a.teal else lerp(cs.primaryContainer, cs.surface, .25f), 46.dp, !s.alert.enabled) {
                val on = !s.alert.enabled
                Store.update { d -> d.copy(servers = d.servers.map { if (it.id == s.id) it.copy(alert = it.alert.copy(enabled = on)) else it }) }
                if (on) act?.requestNotifications()
            }
            Text(tr("告警线", "Alert at"), color = cs.primary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m.clipToBounds()) {
            WordTabs(listOf(tr("进程", "Processes"), tr("信息", "Facts"), tr("网络", "Network")), tab) { tab = it }
            val lines = when (tab) {
                0 -> st.metrics?.procs.orEmpty().map { "${it.name}   ${it.cpu}%" }
                1 -> facts(st, data.settings.badges)
                else -> st.metrics?.nics.orEmpty().map { "${it.name}   ↓ ${bytes(it.rxRate)}/s   ↑ ${bytes(it.txRate)}/s" }
            }.ifEmpty { listOf(st.error ?: tr("正在读取…", "Reading…")) }
            val scroll = remember(s.id, tab) { ScrollState(0) }
            Column(
                // while everything fits, a drag that starts here still pulls the whole page down
                Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp).scrollEdges(scroll, cs.primary).verticalScroll(scroll, enabled = scroll.maxValue > 0)
                    .padding(start = 6.dp, end = 14.dp, bottom = 10.dp), Arrangement.spacedBy(9.dp)
            ) {
                lines.forEachIndexed { i, t ->
                    Text(t, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, color = if (i == 0) cs.primary else cs.primary.copy(alpha = .75f))
                }
            }
        }
    }
    val controls: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TerminalButton(main) { Nav.terminal(s) }
            Spacer(Modifier.weight(1f))
            Round(Icons.Default.Refresh, tr("重新连接", "Reconnect"), a.sky, 52.dp) { Monitor.retry(s.id) }
        }
        Row(Modifier.padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                WaveLevel((st.metrics?.cpu ?: 0f) / 100f, online, Modifier.fillMaxWidth())
                Row {
                    Text("CPU ${st.metrics?.cpu?.toInt() ?: 0}%", Modifier.weight(1f), color = cs.primary, style = MaterialTheme.typography.labelMedium)
                    Text(summary(st), color = cs.primary, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, maxLines = 1)
                }
            }
        }
        Text(s.group.ifBlank { "${s.user}@${s.host}" }, Modifier.padding(top = 10.dp), color = cs.primary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(s.title, Modifier.basicMarquee(iterations = 2), style = MaterialTheme.typography.headlineLarge, maxLines = 1)
        PillGroup(listOf(
            Triple(Icons.Default.ViewInAr, "Docker") { Nav.push(Screen.Docker(s.id)) },
            Triple(Icons.Default.Notifications, tr("告警", "Alerts")) { Nav.alertFor = s.id },
            Triple(Icons.Default.Edit, tr("编辑", "Edit")) { Nav.push(Screen.Edit(s.id)) },
        ), main, Modifier.padding(top = 10.dp))
    }

    CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
        Pools(!online, glow, Modifier.fillMaxSize())
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(screenInsets).padding(horizontal = 22.dp, vertical = 8.dp)) {
            val side = maxWidth > 600.dp || maxHeight < 560.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    SpringIconButton({ Nav.live = null }) { Icon(Icons.Default.KeyboardArrowDown, tr("收起", "Collapse"), tint = cs.primary) }
                    Text(tr("正在监控", "NOW MONITORING"), Modifier.weight(1f).padding(start = 8.dp), color = cs.primary.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium)
                    if (data.servers.size > 1) Row(Modifier.clearAndSetSemantics { contentDescription = tr("第 ${pager.currentPage + 1} 台，共 ${data.servers.size} 台，左右滑动封面切换", "Server ${pager.currentPage + 1} of ${data.servers.size}, swipe the cover to switch") }.padding(end = 6.dp), Arrangement.spacedBy(6.dp)) {
                        repeat(data.servers.size.coerceAtMost(12)) { i -> Box(Modifier.size(7.dp).background(a.teal.copy(alpha = if (i == pager.currentPage) 1f else .28f), CircleShape)) }
                    }
                }
                if (side) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(28.dp)) {
                    val c = minOf(this@BoxWithConstraints.maxWidth * .46f, this@BoxWithConstraints.maxHeight - 60.dp)
                    Row(Modifier.height(c).align(Alignment.CenterVertically), Arrangement.spacedBy(14.dp)) { art(Modifier.size(c)); rail(Modifier.fillMaxHeight()) }
                    Column(Modifier.weight(1f).fillMaxHeight()) { words(Modifier.weight(1f).fillMaxWidth()); controls() }
                } else {
                    val c = minOf(this@BoxWithConstraints.maxWidth - 64.dp, this@BoxWithConstraints.maxHeight * .42f)
                    Row(Modifier.fillMaxWidth().height(c), Arrangement.SpaceBetween) { art(Modifier.size(c)); rail(Modifier.fillMaxHeight()) }
                    words(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp))
                    controls()
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/** Fades the edges behind which there is more to scroll to, and shows a thin thumb beside the text. */
private fun Modifier.scrollEdges(scroll: ScrollState, thumb: Color) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.clipToBounds().drawWithContent {
    drawContent()
    val max = scroll.maxValue
    if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
    val fade = 28.dp.toPx().coerceAtMost(size.height / 3)
    val up = (scroll.value / fade).coerceIn(0f, 1f)
    val down = ((max - scroll.value) / fade).coerceIn(0f, 1f)
    drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1 - up), Color.Black), 0f, fade), size = Size(size.width, fade), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1 - down)), size.height - fade, size.height), Offset(0f, size.height - fade), Size(size.width, fade), blendMode = BlendMode.DstIn)
    val w = 3.dp.toPx()
    val h = (size.height * size.height / (size.height + max)).coerceAtLeast(24.dp.toPx())
    drawRoundRect(thumb.copy(alpha = .4f), Offset(size.width - w, (size.height - h) * scroll.value / max), Size(w, h), CornerRadius(w / 2))
}
