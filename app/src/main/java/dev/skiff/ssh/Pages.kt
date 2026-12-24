package dev.skiff.ssh

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

// The frame shared by all pages: a title in the sky, a scene on the water, cards below the surface, sand at the bottom.

/** Runs from 0 to 1 in [ms] milliseconds, over and over. */
@Composable
fun rememberClock(ms: Int): State<Float> = rememberInfiniteTransition(label = "clock").animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing)), label = "clock")

@Composable
fun themeIsDark() = MaterialTheme.colorScheme.surface.luminance() < .3f

/** The moving water of a [Stage]: [y] is the calm level, [t] runs from 0 to 1 and repeats. */
class Swell(val y: Float, val t: Float, val wave: (Float) -> Float)

/** The top of a page: [words] in the sky, [scene] on the horizon, [under] below the surface. */
@Composable
fun Stage(sea: Sea, live: Boolean, height: Dp, depth: Dp, under: DrawScope.(Swell) -> Unit = {}, scene: DrawScope.(Swell) -> Unit, words: @Composable BoxScope.() -> Unit = {}) = Box(Modifier.fillMaxWidth().height(height)) {
    val phase = if (live) rememberClock(3600) else null
    Canvas(Modifier.fillMaxSize()) {
        val t = phase?.value ?: 0f
        val amp = if (phase == null) 0f else 3.dp.toPx()
        val len = 64.dp.toPx()
        val y = size.height - depth.toPx()
        fun wave(x: Float) = amp * sin(2 * PI * (x / len - t)).toFloat()
        val swell = Swell(y, t, ::wave)
        scene(swell)
        val line = Path().apply { moveTo(0f, y + wave(0f)) }
        var x = 0f
        while (x < size.width) { x = minOf(x + 6f, size.width); line.lineTo(x, y + wave(x)) }
        water(line, 0f, size.width, y - 30.dp.toPx(), size.height, sea)
        under(swell)
    }
    words()
}

/** Three lines in the sky: a small one, the message, and what else there is to say, in one [line] if ships pass below. */
@Composable
fun Words(sea: Sea, label: String, title: String, note: String = "", modifier: Modifier = Modifier, line: Boolean = false) = CapType {
    val type = MaterialTheme.typography
    Column(modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
        if (label.isNotEmpty()) Text(label, color = sea.ink, style = type.titleSmall)
        Text(title, color = sea.ink, style = if (title.length > 12) type.headlineMedium else type.displayMedium.copy(fontSize = 42.sp, lineHeight = 50.sp), maxLines = 1, softWrap = false)
        if (note.isNotEmpty()) Text(note, Modifier.padding(top = 2.dp, end = if (line) 0.dp else 90.dp), color = sea.ink, style = type.titleSmall, maxLines = if (line) 1 else 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A calm sea with nothing but the skiff on it. */
@Composable
fun Harbour(label: String, title: String, note: String, live: Boolean, sea: Sea, hull: Color) = Stage(sea, live, 268.dp, 74.dp, scene = { w ->
    val x = size.width - 66.dp.toPx()
    skiff(Offset(x, w.y + w.wave(x)), 4f * sin(2 * PI * w.t).toFloat(), w.t * 2, hull, sea.night)
}) { Words(sea, label, title, note) }

/** How far the sand reaches up from the bottom edge: just above the floating bar while that is there. */
@Composable
private fun sand(back: Boolean): Dp = bottomInset() + 12.dp + if (back) 0.dp else 46.dp * LocalBar.current.value.coerceIn(0f, 1f)

/** A list whose first item holds the surface; everything after it lies under water and sinks into the sand. */
@Composable
fun SeaList(sea: Sea, live: Boolean, state: LazyListState, sand: Dp, end: Dp, content: LazyListScope.() -> Unit) {
    val clock = if (live) rememberClock(60_000) else null
    LazyColumn(
        Modifier.fillMaxSize().drawWithContent {
            val floor = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { (it.offset + it.size).toFloat() } ?: 0f
            depths(floor, clock?.value ?: .4f, sea)
            drawContent()
            // scrolled under water, the title floats on the surface
            if (floor <= 0f) drawRect(sea.foam, size = Size(size.width, 3.dp.toPx()))
            dune(sand.toPx(), .7f, sea.sand)
        }, state, PaddingValues(bottom = end), content = content
    )
}

@Composable
private fun TitleRow(title: String, sea: Sea, back: Boolean, actions: @Composable RowScope.() -> Unit) = CompositionLocalProvider(LocalContentColor provides sea.ink) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (back) 8.dp else 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) BackButton(sea.ink)
        Text(title, Modifier.weight(1f).padding(horizontal = if (back) 8.dp else 0.dp).semantics { heading() }, color = sea.ink, style = if (back) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Cards and controls under water take their Material colours from the sea. */
@Composable
fun Submerged(sea: Sea, dark: Boolean = sea.night, content: @Composable () -> Unit) =
    SeaTheme(sea, dark) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content) }

/** Outline of a page that shares the screen with another one. */
@Composable
fun Modifier.pane(sea: Sea): Modifier = (if (LocalWide.current) clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)) else this).background(sea.sand)

/** A page made of cards. [back] pages lie on top of the four main ones. */
@Composable
fun SeaPage(
    title: String, sea: Sea, back: Boolean, live: Boolean = true, actions: @Composable RowScope.() -> Unit = {}, fab: @Composable () -> Unit = {},
    state: LazyListState = rememberLazyListState(), stage: @Composable () -> Unit, content: LazyListScope.() -> Unit,
) {
    // on wide screens the floating bar stays, so pages end above it
    val end = if (back && LocalWide.current) bottomInset() + DOCK * LocalBar.current.value.coerceIn(0f, 1f) else 0.dp
    Box(Modifier.fillMaxSize().then(if (back) Modifier.pane(sea) else Modifier.background(sea.sand)).padding(bottom = end)) {
        Sky(listOf(sea), { 0f }, live, topInset() + 40.dp, Modifier.fillMaxSize(), noon = .74f)
        Column(Modifier.fillMaxSize().padding(top = topInset()).windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))) {
            TitleRow(title, sea, back, actions)
            Submerged(sea) {
                SeaList(sea, live, state, if (end > 0.dp) 12.dp else sand(back), if (back) bottomInset() + 104.dp else barSpace() + 40.dp) {
                    item("stage") { stage() }
                    content()
                }
            }
        }
        Submerged(sea) { Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).padding(bottom = if (end > 0.dp) 0.dp else bottomInset())) { fab() } }
    }
}

/** A page around one tool or form: a strip of sea with the skiff, and the content on a sheet below. */
@Composable
fun Page(title: String, sea: Sea = themeSea(), hull: Color = Color(0xFFE4572E), actions: @Composable RowScope.() -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    val end = if (LocalWide.current) bottomInset() + DOCK * LocalBar.current.value.coerceIn(0f, 1f) else 0.dp
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val high by animateDpAsState(if (typing) 18.dp else 78.dp, Motion.default(), label = "high")
    Box(Modifier.fillMaxSize().pane(sea).padding(bottom = end)) {
        Sky(listOf(sea), { 0f }, true, topInset() + 24.dp, Modifier.fillMaxSize(), noon = .55f)
        Column(Modifier.fillMaxSize().padding(top = topInset()).windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))) {
            TitleRow(title, sea, true, actions)
            Stage(sea, true, high.coerceAtLeast(18.dp), 14.dp, scene = { w ->
                val x = size.width - 62.dp.toPx()
                if (size.height > 60.dp.toPx()) skiff(Offset(x, w.y + w.wave(x)), 4f * sin(2 * PI * w.t).toFloat(), w.t * 2, hull, sea.night)
            })
            val clock = rememberClock(60_000)
            val sand = if (end > 0.dp || typing) 12.dp else sand(true)
            Box(Modifier.weight(1f).fillMaxWidth().drawBehind { depths(0f, clock.value, sea); dune(sand.toPx(), .7f, sea.sand) }) {
                Submerged(sea) {
                    Surface(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = sand + 6.dp).fillMaxWidth(), RoundedCornerShape(28.dp), card(), MaterialTheme.colorScheme.onSurface) { Box(content = content) }
                }
            }
        }
    }
}

@Composable
fun BackButton(tint: Color, onClick: () -> Unit = { Nav.pop() }) =
    SpringIconButton(onClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back"), tint = tint) }

// ---- cards ----
@Composable
fun card(): Color = MaterialTheme.colorScheme.let { if (it.surface.luminance() < .3f) it.surfaceContainer else it.surface }

@Composable
fun Badge(icon: ImageVector, color: Color, ink: Color) = Box(Modifier.size(38.dp).background(color, RoundedCornerShape(13.dp)), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), tint = ink) }

/** Badge with the first letter of a name. */
@Composable
fun Monogram(name: String, color: Color) = Box(Modifier.size(38.dp).background(color, RoundedCornerShape(13.dp)), Alignment.Center) {
    CapType { Text(name.trimStart('(', '[').take(1).uppercase(), color = color.ink(), style = MaterialTheme.typography.titleMedium) }
}

/** Space between the edge of a card and its content. */
val SIDE = 18.dp

/** A card that lies in the water. */
@Composable
fun Board(
    icon: ImageVector, title: String, note: String? = null, trailing: @Composable () -> Unit = {}, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier,
    badge: Color = MaterialTheme.colorScheme.primary, content: @Composable ColumnScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(28.dp)).background(card()).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 14.dp)) {
        Row(Modifier.padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
            Badge(icon, badge, if (badge == cs.primary) cs.onPrimary else badge.ink())
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (!note.isNullOrEmpty()) Text(note, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            trailing()
        }
        content()
    }
}

/** A thick bar filled up to [f]. */
@Composable
fun Rule(f: Float?, color: Color = MaterialTheme.colorScheme.primary) {
    val back = MaterialTheme.colorScheme.primaryContainer
    if (f == null) return Spacer(Modifier.height(2.dp))
    val x by animateFloatAsState(f.coerceIn(0f, 1f), Motion.slow(), label = "rule")
    Canvas(Modifier.fillMaxWidth().padding(horizontal = SIDE).height(9.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(back, cornerRadius = r)
        if (x > .002f) drawRoundRect(Brush.horizontalGradient(listOf(color.copy(alpha = .65f), color)), size = Size((size.width * x).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

/** Fills a tile with [water] up to [level] of its height. */
fun DrawScope.tank(level: Float, back: Color, water: Color) {
    drawRect(back)
    val y = size.height * (1 - level.coerceIn(0f, 1f))
    val a = 3.dp.toPx() * (if (level > .97f) 0f else 1f)
    drawPath(Path().apply {
        moveTo(0f, y); cubicTo(size.width * .3f, y - 2 * a, size.width * .6f, y + 2 * a, size.width, y - a * .3f)
        lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }, water)
}

/** Pale versions of a colour for a [tank] with text on it: the empty part and the water. */
@Composable
fun tints(c: Color): Pair<Color, Color> = MaterialTheme.colorScheme.surface.let { s -> if (s.luminance() < .3f) lerp(s, c, .20f) to lerp(s, c, .48f) else lerp(s, c, .13f) to lerp(s, c, .40f) }

/** A small dot that tells the state of a connection. */
@Composable
fun StatusDot(st: Status) = Box(Modifier.size(9.dp).background(when (st) { Status.ONLINE -> ONLINE; Status.OFFLINE -> Color(0xFFD93025); else -> Color(0xFF9AA3AD) }, CircleShape))

val ONLINE = Color(0xFF2FA84F)
