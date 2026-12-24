package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// The bar at the bottom is a submarine floating above the sea bed, with the page visible all around it. Its portholes are the
// tabs, the one in use is lit, and the bird follows along in a glass dome on top. The long window in the middle shows the server
// in focus, filled up to its load.

/** Open water below the hull and beside it. */
private val LIFT = 18.dp
private val BESIDE = 8.dp
private val HULL = 66.dp
private val DOME = 19.dp
/** Left of the hull for the propeller, right of it for the lamp. */
private val STERN = 30.dp
private val BOW = 14.dp
private val PAD = 11.dp
private val HOLE = 52.dp
private val GAP = 3.dp
private val GLASS = 38.dp
private val BRASS = Color(0xFFF3B63F)
private val DARK_BRASS = Color(0xFFB97A1A)

/** The paint of the submarine; it takes on the colour of the water it is in. */
private class Paint(val hull: Color, val shine: Color, val belly: Color, val ring: Color, val pane: Color, val depth: Color)

@Composable
private fun paint(sea: Sea): Paint {
    val surface by animateColorAsState(sea.surface, Motion.effects(), label = "surface")
    val mid by animateColorAsState(sea.mid, Motion.effects(), label = "mid")
    val deep by animateColorAsState(sea.deep, Motion.effects(), label = "deep")
    return if (sea.night) Paint(lerp(mid, Color.Black, .12f), lerp(mid, Color.White, .16f), lerp(mid, Color.Black, .5f), lerp(mid, Color.White, .42f), lerp(deep, Color.Black, .1f), lerp(deep, Color.Black, .5f))
    // bright enough to stand out from white cards and from deep water
    else Paint(surface, lerp(surface, Color.White, .4f), mid, lerp(Color.White, surface, .2f), lerp(mid, deep, .6f), deep)
}

@Composable
fun Dock(data: AppData, states: Map<String, ServerState>, t: State<Float>, modifier: Modifier = Modifier) {
    val sea = when (Nav.tab) { 1 -> pageSea(DISK); 2 -> pageSea(NET); else -> themeSea() }
    val c = paint(sea)
    val glass = if (sea.night) lerp(sea.skyLow, Color.White, .18f) else lerp(sea.skyTop, Color.White, .35f)
    fun tab(i: Int) { Nav.stack.clear(); Nav.tab = i }
    val swell = rememberClock(5200)
    fun bob() = sin(2 * PI * swell.value).toFloat()
    BoxWithConstraints(modifier.navigationBarsPadding().widthIn(max = 596.dp).fillMaxWidth().padding(horizontal = BESIDE)) {
        // the shadow on the sea bed is what makes it float: wider and darker as the hull comes down
        Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(LIFT)) {
            val k = t.value.coerceIn(0f, 1f)
            val r = (size.width - (STERN + BOW).toPx()) * (.47f + .012f * bob())
            val o = Offset((size.width + (STERN - BOW).toPx()) / 2, size.height - 1.dp.toPx())
            val flat = 7.dp.toPx() / r
            if (k > 0f) withTransform({ scale(1f, flat, o) }) {
                drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = (.42f + .05f * bob()) * k), .6f to Color.Black.copy(alpha = .26f * k), 1f to Color.Transparent, center = o, radius = r), r, o)
            }
        }
        // room for the long window, and for a second value in it, measured at normal type size
        val width = maxWidth
        val room = (width - STERN - BOW - PAD * 2 - (HOLE + GAP) * 3) / LocalDensity.current.fontScale.coerceIn(1f, 1.15f)
        Box(
            // it bobs in the swell, dives with the bow down and comes back up
            Modifier.padding(bottom = LIFT).fillMaxWidth().height(HULL + DOME + 11.dp).graphicsLayer {
                translationY = (1 - t.value) * (size.height + 70.dp.toPx()) + 1.8f * density * bob()
                rotationZ = (1 - t.value) * 5f; alpha = t.value.coerceIn(0f, 1f)
            }
        ) {
            val goal = when (Nav.tab) { 1 -> width - BOW - PAD - HOLE * 1.5f - GAP; 2 -> width - BOW - PAD - HOLE / 2 - 3.dp; else -> STERN + PAD + HOLE / 2 + 3.dp }
            val x by animateDpAsState(goal, Motion.slow(), label = "dome")
            val clock = rememberClock(2600)
            Canvas(Modifier.matchParentSize()) {
                val d = density
                val top = size.height - HULL.toPx()
                val axis = size.height - HULL.toPx() / 2
                val left = STERN.toPx()
                // the propeller turns faster while the bird is on its way
                val spin = 2 * PI * (clock.value + x.toPx() / (70 * d))
                val hub = Offset(left - 15 * d, axis)
                for (k in 0..3) {
                    val f = (clock.value + k / 4f) % 1f
                    drawCircle(Color.White, (1.6f + k % 2) * d, Offset(hub.x - 3 * d + 4 * d * sin(2 * PI * (f + k * .3)).toFloat(), axis - 10 * d - 48 * d * f), alpha = .6f * (1 - f), style = Stroke(1.2f * d))
                }
                for (k in 0..1) {
                    val h = 18 * d * abs(cos(spin + k * PI / 2)).toFloat()
                    drawOval(if (k == 0) BRASS else DARK_BRASS, Offset(hub.x - 3 * d, axis - h), Size(6 * d, 2 * h))
                }
                drawPath(Path().apply { moveTo(left + 16 * d, axis - 19 * d); lineTo(left - 11 * d, axis - 4.5f * d); lineTo(left - 11 * d, axis + 4.5f * d); lineTo(left + 16 * d, axis + 19 * d); close() }, c.belly)
                drawCircle(DARK_BRASS, 4 * d, hub)
                // the lamp at the bow
                val lamp = Offset(size.width - BOW.toPx(), axis)
                drawCircle(Brush.radialGradient(listOf(BRASS.copy(alpha = .7f), BRASS.copy(alpha = 0f)), lamp, 18 * d), 18 * d, lamp)
                drawCircle(BRASS, 6.5f * d, lamp)
                // the dome, its lower part below deck
                val o = Offset(x.toPx(), top - 5 * d)
                val r = DOME.toPx()
                drawCircle(glass, r, o)
                val lean = ((goal - x).value * .14f).coerceIn(-18f, 18f)
                withTransform({ rotate(lean, o); translate(o.x - 1.5f * d, o.y + 9 * d) }) { bird(.94f * d, sea.night) }
                drawArc(Color.White, 200f, 50f, false, Offset(o.x - r + 4 * d, o.y - r + 4 * d), Size(2 * r - 8 * d, 2 * r - 8 * d), .75f, Stroke(2 * d, cap = StrokeCap.Round))
                drawCircle(c.ring, r, o, style = Stroke(2.4f * d))
                drawRoundRect(BRASS, Offset(o.x - r, top - 3 * d), Size(2 * r, 10 * d), CornerRadius(4 * d))
            }
            CapType {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(start = STERN, end = BOW).fillMaxWidth().height(HULL).shadow(16.dp, CircleShape).clip(CircleShape)
                        // the gaps between the portholes must not let touches through to the page
                        .pointerInput(Unit) {}
                        .drawBehind {
                            val d = density
                            drawRect(Brush.verticalGradient(listOf(c.shine, c.hull), 0f, size.height * .6f))
                            val y = size.height - 20 * d
                            drawPath(Path().apply {
                                moveTo(0f, y)
                                var x0 = 0f
                                while (x0 < size.width) { x0 += 4 * d; lineTo(x0, y + 1.6f * d * sin(2 * PI * x0 / (38 * d)).toFloat()) }
                                lineTo(size.width, size.height); lineTo(0f, size.height); close()
                            }, c.belly)
                        }.border(1.2.dp, Color.White.copy(alpha = if (sea.night) .24f else .5f), CircleShape).padding(horizontal = PAD),
                    Arrangement.spacedBy(GAP)
                ) {
                    Porthole(Icons.Default.Home, tr("首页", "Home"), Nav.tab == 0, c) { tab(0) }
                    if (room >= 94.dp) Lookout(data, states, c, room >= 156.dp, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                    Porthole(Icons.Default.Terminal, tr("终端", "Terminal"), Nav.tab == 1, c) { tab(1) }
                    Porthole(Icons.Default.Handyman, tr("工具", "Tools"), Nav.tab == 2, c) { tab(2) }
                }
            }
        }
    }
}

/** Text on the belly of the hull. */
@Composable
private fun Plate(text: String, color: Color = Color.White) = Box(Modifier.fillMaxWidth().height(20.dp).padding(bottom = 2.dp), Alignment.Center) {
    Text(text, color = color, style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}

@Composable
private fun squeeze(src: MutableInteractionSource): Modifier {
    val s by animateFloatAsState(if (held(src)) .86f else 1f, Motion.fast(), label = "squeeze")
    return Modifier.graphicsLayer { scaleX = s; scaleY = s }
}

@Composable
private fun Porthole(icon: ImageVector, label: String, on: Boolean, c: Paint, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val lit by animateFloatAsState(if (on) 1f else 0f, Motion.default(), label = "lit")
    Column(
        Modifier.width(HOLE).fillMaxHeight().selectable(on, src, null, role = Role.Tab) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
            .clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.padding(top = 5.dp).then(squeeze(src)).size(GLASS).drawBehind {
            val k = lit.coerceIn(0f, 1f)
            val r = size.minDimension / 2
            if (k > 0f) drawCircle(Brush.radialGradient(listOf(BRASS.copy(alpha = .65f * k), BRASS.copy(alpha = 0f)), center, r * 1.5f), r * 1.5f)
            drawCircle(lerp(c.ring, BRASS, k), r)
            for (i in 0 until 8) { val a = 2 * PI * (i + .5) / 8; drawCircle(Color.Black.copy(alpha = .3f), r * .045f, center + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * .92f)) }
            drawCircle(Brush.verticalGradient(listOf(lerp(c.pane, Color(0xFFFFF3C4), k), lerp(c.depth, Color(0xFFFFCB52), k))), r * .84f)
        }, Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp).graphicsLayer { val s = 1 + .12f * lit; scaleX = s; scaleY = s }, tint = lerp(Color.White, Color(0xFF3A2500), lit.coerceIn(0f, 1f)))
        }
        Spacer(Modifier.weight(1f))
        Plate(label, lerp(Color.White, Color(0xFFFFE08A), lit.coerceIn(0f, 1f)))
    }
}

/** The long window: the server in focus as a tank filled up to its CPU load, and its memory if there is [room]. Opens its page. */
@Composable
private fun Lookout(data: AppData, states: Map<String, ServerState>, c: Paint, room: Boolean, modifier: Modifier) {
    val s = Nav.focused(data, states)
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val src = remember { MutableInteractionSource() }
    val st = s?.let { states[it.id] } ?: ServerState()
    val off = st.status == Status.OFFLINE
    val m = st.metrics?.takeIf { st.history.isNotEmpty() && st.status != Status.CONNECTING }
    val (back, water) = tints(if (off) cs.error else if (s != null) artColor(s.id) else cs.primary)
    val fill by animateFloatAsState(if (off) 0f else if (s == null) .45f else (m?.cpu ?: 0f) / 100f, Motion.slow(), label = "fill")
    val facts = when {
        off -> tr("离线", "Offline")
        m == null -> tr("连接中", "Connecting")
        else -> "CPU ${m.cpu.toInt()}%"
    }
    val more = if (off || m == null) "" else tr("内存 ${m.mem.toInt()}%", "RAM ${m.mem.toInt()}%")
    val click = Modifier.clickable(src, null, role = Role.Button) { Nav.push(if (s == null) Screen.Edit(null) else Screen.Detail(s.id)) }
    Column(
        modifier.fillMaxHeight().then(click).then(
            if (s == null) Modifier.semantics { contentDescription = tr("添加第一台服务器", "Add your first server") }
            else Modifier.clearAndSetSemantics { contentDescription = tr("当前服务器", "Current server"); stateDescription = "${s.title} $facts $more" }
        )
    ) {
        Row(
            Modifier.padding(top = 5.dp).then(squeeze(src)).fillMaxWidth().height(GLASS).background(c.ring, CircleShape).padding(3.dp).clip(CircleShape).drawBehind { tank(fill, back, water) }.padding(horizontal = if (room) 12.dp else 6.dp),
            if (room) Arrangement.spacedBy(6.dp) else Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically
        ) {
            if (s == null) Text(tr("添加服务器", "Add a server"), Modifier.fillMaxWidth(), color = cs.onSurface, style = type.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            else {
                if (off) Icon(Icons.Default.CloudOff, null, Modifier.size(17.dp), tint = cs.error)
                Text(facts, color = cs.onSurface, style = type.labelLarge, maxLines = 1, softWrap = false)
                if (room) Text(more, Modifier.weight(1f), color = cs.onSurface.copy(alpha = .85f), style = type.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
            }
        }
        Spacer(Modifier.weight(1f))
        Plate(s?.title ?: tr("还没有服务器", "No servers yet"))
    }
}
