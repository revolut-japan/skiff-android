package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Material 3 Expressive springs. "Spatial" ones overshoot; colour and alpha use [effects], which never does. */
object Motion {
    fun <T> fast() = spring<T>(0.6f, 800f)
    fun <T> default() = spring<T>(0.8f, 380f)
    fun <T> slow() = spring<T>(0.8f, 200f)
    fun <T> effects() = spring<T>(1f, 1600f)
}

/** Pressed state that lasts at least [hold] ms, so that even a quick tap plays the whole gesture. */
@Composable
fun held(src: InteractionSource, hold: Long = 120): Boolean {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(src) {
        var at = 0L
        src.interactions.filterIsInstance<PressInteraction>().collectLatest {
            if (it is PressInteraction.Press) { at = System.currentTimeMillis(); on = true }
            else { delay((hold - (System.currentTimeMillis() - at)).coerceAtLeast(0)); on = false }
        }
    }
    return on
}

private class Springy(val shape: Shape, val modifier: Modifier)

/** The common press reaction: corners tighten while the body squashes, then both spring back. */
@Composable
private fun springy(src: InteractionSource, enabled: Boolean, rest: Dp = 20.dp, tight: Dp = 9.dp, sx: Float = 1.05f, sy: Float = .9f): Springy {
    val p = held(src) && enabled
    val corner by animateDpAsState(if (p) tight else rest, Motion.fast(), label = "corner")
    val x by animateFloatAsState(if (p) sx else 1f, Motion.fast(), label = "x")
    val y by animateFloatAsState(if (p) sy else 1f, Motion.fast(), label = "y")
    return Springy(RoundedCornerShape(corner.coerceAtLeast(0.dp)), Modifier.graphicsLayer { scaleX = x; scaleY = y })
}

// ---- halftone burst ----
/** A ring of halftone dots that runs outwards from whatever was just confirmed. */
object Burst {
    class Item(val center: Offset, val color: Color)
    val live = mutableStateListOf<Item>()
    fun fire(center: Offset, color: Color) { if (live.size < 4 && center.isSpecified()) live += Item(center, color) }
    private fun Offset.isSpecified() = !x.isNaN() && !y.isNaN()
}

@Composable
fun BurstHost() {
    Burst.live.forEach { b ->
        key(b) {
            val t = remember { Animatable(0f) }
            LaunchedEffect(b) { t.animateTo(1f, tween(720, easing = LinearOutSlowInEasing)); Burst.live.remove(b) }
            Canvas(Modifier.fillMaxSize()) {
                val step = 9.dp.toPx()
                val reach = 210.dp.toPx()
                val r = reach * t.value
                val band = 46.dp.toPx() * (.5f + t.value * .5f)
                val alpha = (1f - t.value) * .9f
                val n = (reach / step).toInt() + 1
                for (j in -n..n) for (i in -n..n) {
                    val dx = i * step + if (j and 1 == 0) 0f else step / 2
                    val dy = j * step * .866f
                    val k = 1f - abs(hypot(dx, dy) - r) / band
                    if (k > .08f) drawCircle(b.color, step * .42f * k, b.center + Offset(dx, dy), alpha)
                }
            }
        }
    }
}

private class Spot { var at = Offset.Unspecified }
private fun Modifier.track(s: Spot) = onGloballyPositioned { s.at = it.boundsInRoot().center }

@Composable
private fun rememberTap(burst: Boolean, spot: Spot, color: Color, f: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (burst) Burst.fire(spot.at, color)
        f()
    }
}

// ---- buttons ----
@Composable
fun SpringButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, burst: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, enabled)
    val spot = remember { Spot() }
    Button(rememberTap(burst, spot, MaterialTheme.colorScheme.primary, onClick), modifier.track(spot).then(s.modifier), enabled, s.shape, interactionSource = src, content = content)
}

@Composable
fun SpringTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, burst: Boolean = false, contentPadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, enabled)
    val spot = remember { Spot() }
    FilledTonalButton(rememberTap(burst, spot, MaterialTheme.colorScheme.primary, onClick), modifier.track(spot).then(s.modifier), enabled, s.shape, contentPadding = contentPadding, interactionSource = src, content = content)
}

@Composable
fun SpringOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, enabled)
    OutlinedButton(rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), modifier.then(s.modifier), enabled, s.shape, interactionSource = src, content = content)
}

@Composable
fun SpringTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, enabled)
    TextButton(rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), modifier.then(s.modifier), enabled, s.shape, interactionSource = src, content = content)
}

/** [spin] turns the icon by that many degrees on every tap. */
@Composable
fun SpringIconButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tonal: Boolean = false, spin: Float = 0f, burst: Boolean = false, content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val p = held(src) && enabled
    val s = springy(src, enabled, 20.dp, 11.dp, 1.14f, .9f)
    val bg by animateColorAsState(if (tonal || p) cs.secondaryContainer else cs.secondaryContainer.copy(alpha = 0f), Motion.effects(), label = "bg")
    var turns by remember { mutableFloatStateOf(0f) }
    val angle by animateFloatAsState(turns, Motion.slow(), label = "spin")
    val spot = remember { Spot() }
    val base = if (tonal) cs.onSecondaryContainer else LocalContentColor.current
    Surface(
        rememberTap(burst, spot, cs.primary) { turns += spin; onClick() }, modifier.track(spot).then(s.modifier).semantics { role = Role.Button }, enabled, s.shape,
        bg, if (enabled) base else base.copy(alpha = .38f), interactionSource = src
    ) { Box(Modifier.size(40.dp).graphicsLayer { rotationZ = angle }, Alignment.Center) { content() } }
}

/** A circle whose edge ripples into [lobes] petals as [depth] grows. */
class CookieShape(private val depth: Float, private val turn: Float = 0f, private val lobes: Int = 9) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = minOf(size.width, size.height) / 2
        val p = Path()
        for (i in 0..180) {
            val a = 2 * PI * i / 180
            val q = r * (1 - depth + depth * cos(lobes * a + turn)).toFloat()
            val x = size.width / 2 + q * cos(a).toFloat()
            val y = size.height / 2 + q * sin(a).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        return Outline.Generic(p)
    }
}

/** Destructive action: blooms into a red cookie while the bin rattles. */
@Composable
fun DeleteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val p = held(src, 420)
    val depth by animateFloatAsState(if (p) .09f else 0f, Motion.fast(), label = "depth")
    val size by animateFloatAsState(if (p) 1.22f else 1f, Motion.fast(), label = "size")
    val bg by animateColorAsState(if (p) cs.error else cs.error.copy(alpha = 0f), Motion.effects(), label = "bg")
    val fg by animateColorAsState(if (p) cs.onError else cs.error, Motion.effects(), label = "fg")
    val shake = remember { Animatable(0f) }
    LaunchedEffect(p) { if (p) shake.animateTo(0f, keyframes { durationMillis = 420; -16f at 70; 14f at 150; -10f at 230; 6f at 310 }) }
    Surface(
        rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), modifier.graphicsLayer { scaleX = size; scaleY = size }.semantics { role = Role.Button },
        shape = CookieShape(depth.coerceAtLeast(0f)), color = bg, contentColor = fg, interactionSource = src
    ) { Box(Modifier.size(40.dp).graphicsLayer { rotationZ = shake.value }, Alignment.Center) { Icon(Icons.Default.Delete, tr("删除", "Delete")) } }
}

@Composable
fun SpringFab(onClick: () -> Unit, content: @Composable () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, 18.dp, 28.dp, 1.08f, .92f)
    var turns by remember { mutableFloatStateOf(0f) }
    val angle by animateFloatAsState(turns, Motion.default(), label = "spin")
    val inn = remember { Animatable(.3f) }
    LaunchedEffect(Unit) { inn.animateTo(1f, Motion.fast()) }
    FloatingActionButton(rememberTap(false, remember { Spot() }, Color.Unspecified) { turns += 90f; onClick() }, Modifier.graphicsLayer { scaleX = inn.value; scaleY = inn.value }.then(s.modifier), s.shape, interactionSource = src) {
        Box(Modifier.graphicsLayer { rotationZ = angle }) { content() }
    }
}

// ---- chips, switches, cards, rows ----
@Composable
fun SpringChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, if (selected) 16.dp else 9.dp, 4.dp, 1.06f, .9f)
    FilterChip(selected, rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(selected, enter = expandHorizontally(Motion.fast()) + scaleIn(Motion.fast()) + fadeIn(Motion.effects()), exit = shrinkHorizontally(Motion.default()) + scaleOut(Motion.default()) + fadeOut(Motion.effects())) {
                Icon(Icons.Default.Check, null, Modifier.padding(end = 6.dp).size(16.dp))
            }
            label()
        }
    }, modifier.then(s.modifier), shape = s.shape, interactionSource = src)
}

@Composable
fun SpringAssistChip(onClick: () -> Unit, label: @Composable () -> Unit, enabled: Boolean = true) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, enabled, 16.dp, 5.dp, 1.06f, .9f)
    AssistChip(rememberTap(false, remember { Spot() }, Color.Unspecified, onClick), label, s.modifier, enabled, shape = s.shape, interactionSource = src)
}

@Composable
fun SpringSwitch(on: Boolean, set: (Boolean) -> Unit, enabled: Boolean = true, burst: Boolean = false) {
    val spot = remember { Spot() }
    val view = LocalView.current
    val color = MaterialTheme.colorScheme.primary
    var last by remember { mutableStateOf(on) }
    LaunchedEffect(on) { if (on != last) { last = on; view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); if (on && burst) Burst.fire(spot.at, color) } }
    Switch(on, set, Modifier.track(spot), {
        AnimatedContent(on, transitionSpec = { scaleIn(Motion.fast()) + fadeIn(Motion.effects()) togetherWith scaleOut(Motion.fast()) + fadeOut(Motion.effects()) }, label = "thumb") {
            Icon(if (it) Icons.Default.Check else Icons.Default.Close, null, Modifier.size(SwitchDefaults.IconSize))
        }
    }, enabled)
}

@Composable
fun SpringCard(onClick: () -> Unit, modifier: Modifier = Modifier, rest: Dp = 28.dp, content: @Composable ColumnScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, rest, rest / 2, .97f, .97f)
    Card(onClick, modifier.then(s.modifier), shape = s.shape, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow), interactionSource = src, content = content)
}

/** Clickable for list rows: a slight squeeze with rounded corners instead of a flat flash. */
@Composable
fun Modifier.bouncy(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val s = springy(src, true, 6.dp, 24.dp, .97f, .95f)
    return this.then(s.modifier).clip(s.shape).clickable(src, ripple(), onClick = onClick)
}

/** Joined options that share their width: the chosen or pressed one grows, its neighbours give way. */
@Composable
fun SegmentedPill(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().height(46.dp).selectableGroup(), Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, t ->
            val src = remember { MutableInteractionSource() }
            val p = held(src)
            val on = i == selected
            val w by animateFloatAsState(if (p) 1.25f else 1f, Motion.fast(), label = "w")
            val c by animateDpAsState(if (p) 10.dp else if (on) 23.dp else 12.dp, Motion.fast(), label = "c")
            val bg by animateColorAsState(if (on) cs.primary else cs.surfaceContainerHighest, Motion.effects(), label = "bg")
            val fg by animateColorAsState(if (on) cs.onPrimary else cs.onSurfaceVariant, Motion.effects(), label = "fg")
            Box(Modifier.weight(w.coerceAtLeast(.2f)).fillMaxHeight().clip(RoundedCornerShape(c.coerceAtLeast(0.dp))).background(bg).selectable(on, src, ripple(), role = Role.Tab) { onSelect(i) }, Alignment.Center) {
                Text(t, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** Terminal key: widens under the finger while the keys beside it are squeezed, so the row keeps its length. */
@Composable
fun KeyRow(keys: List<Triple<String, Boolean, () -> Unit>>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val srcs = remember(keys.size) { List(keys.size) { MutableInteractionSource() } }
    val down = srcs.map { held(it, 90) }
    val view = LocalView.current
    Row(modifier, Arrangement.spacedBy(6.dp)) {
        keys.forEachIndexed { i, (t, on, f) ->
            val near = down.getOrElse(i - 1) { false } || down.getOrElse(i + 1) { false }
            val pad by animateDpAsState(if (down[i]) 23.dp else if (near) 12.5.dp else 16.dp, Motion.fast(), label = "pad")
            val corner by animateDpAsState(if (down[i] || on) 10.dp else 20.dp, Motion.fast(), label = "corner")
            val bg by animateColorAsState(if (on) cs.primary else if (down[i]) cs.primaryContainer else cs.secondaryContainer, Motion.effects(), label = "bg")
            Surface({ view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); f() }, shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)), color = bg,
                contentColor = if (on) cs.onPrimary else cs.onSecondaryContainer, interactionSource = srcs[i]) {
                Text(t, Modifier.padding(horizontal = pad.coerceAtLeast(4.dp), vertical = 10.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
            }
        }
    }
}

// ---- navigation ----
@Composable
private fun NavItem(on: Boolean, icon: ImageVector, label: String, modifier: Modifier, vertical: Boolean, src: MutableInteractionSource, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val p = held(src)
    val view = LocalView.current
    val corner by animateDpAsState(if (p) 14.dp else 28.dp, Motion.fast(), label = "corner")
    val bg by animateColorAsState(if (on) cs.primaryContainer else cs.primaryContainer.copy(alpha = 0f), Motion.effects(), label = "bg")
    val fg by animateColorAsState(if (on) cs.onPrimaryContainer else cs.onSurfaceVariant, Motion.effects(), label = "fg")
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) { if (on) { pop.snapTo(.6f); pop.animateTo(1f, Motion.fast()) } }
    Box(
        modifier.clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(bg)
            .selectable(on, src, ripple(), role = Role.Tab) { if (!on) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
            .semantics { contentDescription = label },
        Alignment.Center
    ) {
        val ic = @Composable { Icon(icon, null, Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = fg) }
        val tx = @Composable { m: Modifier -> Text(label, m, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
        if (vertical) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ic()
            AnimatedVisibility(on, enter = expandVertically(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkVertically(Motion.default()) + fadeOut(Motion.effects())) { tx(Modifier.padding(top = 2.dp)) }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            ic()
            AnimatedVisibility(on, enter = expandHorizontally(Motion.default()) + fadeIn(Motion.effects()), exit = shrinkHorizontally(Motion.default()) + fadeOut(Motion.effects())) { tx(Modifier.padding(start = 8.dp)) }
        }
    }
}

/** Floating pill bar: the selected tab stretches to show its name and pushes the others aside. */
@Composable
fun PillBar(tabs: List<Pair<String, ImageVector>>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), CircleShape, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(6.dp).height(52.dp).selectableGroup(), Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { i, (t, ic) ->
                val src = remember { MutableInteractionSource() }
                val w by animateFloatAsState((if (i == selected) 2.2f else 1f) + if (held(src)) .3f else 0f, Motion.fast(), label = "w")
                NavItem(i == selected, ic, t, Modifier.weight(w.coerceAtLeast(.2f)).fillMaxHeight(), false, src) { onSelect(i) }
            }
        }
    }
}

@Composable
fun PillRail(tabs: List<Pair<String, ImageVector>>, selected: Int, onSelect: (Int) -> Unit) {
    Box(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).padding(start = 12.dp), Alignment.Center) {
        Surface(shape = RoundedCornerShape(36.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(6.dp).width(64.dp).selectableGroup(), Arrangement.spacedBy(6.dp)) {
                tabs.forEachIndexed { i, (t, ic) ->
                    val src = remember { MutableInteractionSource() }
                    val h by animateDpAsState((if (i == selected) 84.dp else 54.dp) + if (held(src)) 10.dp else 0.dp, Motion.fast(), label = "h")
                    NavItem(i == selected, ic, t, Modifier.fillMaxWidth().height(h.coerceAtLeast(30.dp)), true, src) { onSelect(i) }
                }
            }
        }
    }
}

/** Direction-aware page change: the new page springs in from the side it belongs to. */
fun slideBy(forward: Boolean): ContentTransform {
    val d = if (forward) 1 else -1
    return (slideInHorizontally(Motion.default<IntOffset>()) { it / 5 * d } + scaleIn(Motion.default(), .94f) + fadeIn(Motion.effects())) togetherWith
        (slideOutHorizontally(Motion.default<IntOffset>()) { -it / 8 * d } + scaleOut(Motion.default(), .96f) + fadeOut(Motion.effects()))
}

// ---- content ----
/** One-time staggered entrance for list items. */
@Composable
fun Modifier.appear(index: Int): Modifier {
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!shown) { delay(index.coerceAtMost(12) * 40L); shown = true } }
    val s by animateFloatAsState(if (shown) 1f else .82f, Motion.default(), label = "appear")
    val a by animateFloatAsState(if (shown) 1f else 0f, Motion.effects(), label = "alpha")
    return graphicsLayer { scaleX = s; scaleY = s; alpha = a; translationY = (1 - s) * 220 }
}

/** Swaps icons with a springy pop, e.g. pause <-> follow. */
@Composable
fun MorphIcon(icon: ImageVector, desc: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    AnimatedContent(icon, transitionSpec = { scaleIn(Motion.fast(), .3f) + fadeIn(Motion.effects()) togetherWith scaleOut(Motion.default(), .3f) + fadeOut(Motion.effects()) }, label = "icon") { Icon(it, desc, modifier, tint) }
}

@Composable
fun RollingNumber(n: Int, style: TextStyle, color: Color) {
    AnimatedContent(n, transitionSpec = {
        val d = if (targetState > initialState) 1 else -1
        (slideInVertically(Motion.fast<IntOffset>()) { it * d } + fadeIn(Motion.effects())) togetherWith (slideOutVertically(Motion.default<IntOffset>()) { -it * d } + fadeOut(Motion.effects())) using SizeTransform(false)
    }, label = "number") { Text("$it", style = style, color = color) }
}

/** Indeterminate progress as a travelling wave. */
@Composable
fun WavyLine(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.secondaryContainer
    val inf = rememberInfiniteTransition(label = "wave")
    val phase by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")
    val run by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing)), label = "run")
    Canvas(modifier.fillMaxWidth().height(12.dp).semantics { contentDescription = tr("加载中", "Loading") }) {
        val w = 4.dp.toPx()
        val y = size.height / 2
        val l = size.width - 2 * w
        drawLine(track, Offset(w, y), Offset(w + l, y), w, StrokeCap.Round)
        val a = (run * 1.45f - .45f).coerceIn(0f, 1f) * l
        val b = (run * 1.45f).coerceIn(0f, 1f) * l
        if (b - a < 2) return@Canvas
        val len = 26.dp.toPx()
        val p = Path()
        var x = a
        while (x <= b) {
            // the wave flattens towards both ends so that it joins the track smoothly
            val e = (minOf(x - a, b - x) / len).coerceIn(0f, 1f)
            val yy = y + 3.2f.dp.toPx() * e * sin(2 * PI * (x / len - phase)).toFloat()
            if (x == a) p.moveTo(w + x, yy) else p.lineTo(w + x, yy)
            x += 3f
        }
        drawPath(p, c, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SpringBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), Motion.slow(), label = "bar")
    LinearProgressIndicator({ f.coerceIn(0f, 1f) }, modifier, color = color, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
}

/** Alert dialog that springs open instead of fading. */
@Composable
fun SpringDialog(
    onDismiss: () -> Unit, confirm: @Composable () -> Unit, dismissButton: @Composable (() -> Unit)? = null, icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null, danger: Boolean = false, text: @Composable () -> Unit,
) {
    val s = remember { Animatable(.72f) }
    LaunchedEffect(Unit) { s.animateTo(1f, Motion.fast()) }
    val cs = MaterialTheme.colorScheme
    BasicAlertDialog(onDismiss) {
        Surface(Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }, RoundedCornerShape(32.dp), cs.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp)) {
                if (danger || icon != null) {
                    val turn by rememberInfiniteTransition(label = "cookie").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "turn")
                    Box(Modifier.align(Alignment.CenterHorizontally).size(60.dp).background(if (danger) cs.errorContainer else cs.primaryContainer, CookieShape(.07f, turn)), Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides if (danger) cs.onErrorContainer else cs.onPrimaryContainer) { icon?.invoke() ?: Icon(Icons.Default.Delete, null) }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                if (title != null) {
                    Box(if (danger || icon != null) Modifier.align(Alignment.CenterHorizontally) else Modifier) { ProvideTextStyle(MaterialTheme.typography.headlineSmall) { title() } }
                    Spacer(Modifier.height(14.dp))
                }
                Box(Modifier.weight(1f, false)) { CompositionLocalProvider(LocalContentColor provides cs.onSurfaceVariant) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() } } }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.align(Alignment.End), Arrangement.spacedBy(8.dp)) { dismissButton?.invoke(); confirm() }
            }
        }
    }
}
