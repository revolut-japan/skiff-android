package dev.skiff.ssh

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// Load as a water level: the history is the surface, the alert limit is the flood mark, and the skiff rides on "now".

class Series(val label: String, val color: Color, val of: (Point) -> Float)

/** The flood mark. [open] leads to the exact settings, [set] stores a new limit. */
class FloodMark(val label: String, val value: Int, val on: Boolean, val open: () -> Unit, val set: (Int) -> Unit)

private const val WINDOW = 10 * 60_000L
/** Calm water right of the last sample, where the skiff floats; [CROWDED] if the flood mark's tag needs a berth beside it. */
private val NOW = 76.dp
private val CROWDED = 118.dp
/** Room above 100% for the skiff. */
private val SKY = 32.dp
private val BED = 10.dp

/** A blue that leans a little towards the theme colour, so that it is always the sea and never an alarm. */
@Composable
fun sea(): Color {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < .3f
    return remember(cs.primary, dark) {
        val h = FloatArray(3)
        ColorUtils.colorToHSL(cs.primary.toArgb(), h)
        val lean = (h[0] - 205f + 540f) % 360f - 180f
        Color(ColorUtils.HSLToColor(floatArrayOf((205f + lean * .1f + 360f) % 360f, if (dark) .62f else .72f, if (dark) .62f else .36f)))
    }
}

/** Splits the history where samples are missing, so that an outage is not drawn as a straight line. */
fun runs(v: List<Point>, intervalSec: Int): List<List<Point>> {
    val max = maxOf(intervalSec, 60) * 3500L
    val out = mutableListOf<MutableList<Point>>()
    var usual = Long.MAX_VALUE / 8
    v.forEachIndexed { i, p ->
        val dt = if (i == 0) 0L else p.at - v[i - 1].at
        if (i == 0 || dt > max || dt > 20_000 && dt > 5 * usual) out += mutableListOf(p) else out.last() += p
        if (i > 0) usual = dt
    }
    return out
}

/** The next round number of bytes above [max], for the top of the scale. */
fun roundRate(max: Float): Float {
    var unit = 1024f
    repeat(5) {
        for (k in intArrayOf(1, 2, 5, 10, 20, 50, 100, 200, 500)) if (max <= k * unit) return k * unit
        unit *= 1024f
    }
    return max
}

fun percent(v: Float): String = if (v < 9.95f && v > 0f) String.format(Locale.ROOT, "%.1f%%", v) else "${v.roundToInt()}%"
fun rate(v: Float): String = bytes(v.toDouble()).replace(".0 ", " ") + "/s"

private fun clock(at: Long) = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(at))
private fun span(ms: Long) = when {
    ms < 60_000 -> tr("${ms / 1000} 秒", "${ms / 1000} s")
    ms < 5_400_000 -> tr("${ms / 60_000} 分钟", "${ms / 60_000} min")
    else -> String.format(Locale.ROOT, "%.1f", ms / 3_600_000f).let { tr("$it 小时", "$it h") }
}

/**
 * One series fills the basin from the bottom; two are mirrored at the middle, so that they are told apart by place and not by colour.
 * Moving a finger sideways reads the values at that time.
 */
@Composable
fun WaterLevel(points: List<Point>, series: List<Series>, hi: Float?, interval: Int, live: Boolean, format: (Float) -> String, mark: FloodMark? = null) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val density = LocalDensity.current
    var all by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Long?>(null) }
    var touching by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(pick, touching) { if (pick != null && !touching) { delay(2500); pick = null } }
    if (points.isEmpty()) {
        Column(Modifier.fillMaxWidth().height(240.dp).padding(20.dp), Arrangement.Center) {
            Text(tr("正在读取第一组数据…", "Reading the first samples…"), color = cs.onSurfaceVariant, style = type.titleSmall)
            Spacer(Modifier.height(12.dp)); WavyLine()
        }
        return
    }
    val last = points.last()
    val end = last.at
    val long = end - points.first().at > WINDOW * 5 / 4
    val from = if (long && !all) end - WINDOW else points.first().at
    val shown = remember(points, from) { points.filter { it.at >= from } }
    val parts = remember(shown, interval) { runs(shown, interval) }
    val sel = pick?.let { t -> shown.minByOrNull { abs(it.at - t) } }
    val twin = series.size == 2
    val top by animateFloatAsState(hi ?: roundRate(shown.maxOf { p -> series.maxOf { it.of(p) } }), Motion.effects(), label = "top")
    val hot = mark != null && mark.on && sel == null && series[0].of(last) >= mark.value

    Column(Modifier.fillMaxWidth()) {
        CapType { Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
            Text(
                when {
                    sel != null -> "${clock(sel.at)}  ·  " + tr("${span(end - sel.at)}前", "${span(end - sel.at)} ago")
                    !live -> tr("最后一次读数 ${clock(end)}", "Last reading at ${clock(end)}")
                    hot -> tr("现在 · 超过告警线", "Now · above the alert level")
                    else -> tr("现在", "Now")
                }, color = if (hot) cs.error else if (sel != null) cs.primary else cs.onSurfaceVariant, style = type.labelLarge, maxLines = 1
            )
            Row(verticalAlignment = Alignment.Bottom) {
                series.forEach { x ->
                    val now = x.of(sel ?: last)
                    if (twin) Column(Modifier.weight(1f).padding(top = 4.dp)) {
                        Text(x.label, color = cs.onSurfaceVariant, style = type.labelMedium, maxLines = 1)
                        Text(format(now), style = type.headlineSmall, maxLines = 1)
                        Text(tr("最高 ", "Peak ") + format(shown.maxOf(x.of)), color = cs.onSurfaceVariant, style = type.labelMedium, maxLines = 1)
                    } else {
                        Text(format(now), Modifier.weight(1f), color = if (hot) cs.error else cs.onSurface, style = type.displayLarge.copy(fontSize = 64.sp, lineHeight = 68.sp, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
                        Column(Modifier.padding(bottom = 10.dp), horizontalAlignment = Alignment.End) {
                            Text(tr("最高 ", "Peak ") + format(shown.maxOf(x.of)), color = cs.onSurfaceVariant, style = type.labelLarge)
                            Text(tr("平均 ", "Mean ") + format(shown.map(x.of).average().toFloat()), color = cs.onSurfaceVariant, style = type.labelLarge)
                        }
                    }
                }
            }
        } }

        BoxWithConstraints(Modifier.fillMaxWidth().height(if (twin) 200.dp else 196.dp)) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            fun px(d: androidx.compose.ui.unit.Dp) = with(density) { d.toPx() }
            val sky = px(SKY)
            val track = h - sky - px(BED)
            val base = if (twin) sky + track / 2 else sky + track
            fun y(v: Float, i: Int = 0): Float { val f = (v / top).coerceIn(0f, 1f); return if (twin) base + (if (i == 0) -f else f) * track / 2 else base - f * track }
            val tide = series.map { if (live) it.color else lerp(it.color, cs.outline, .7f) }
            val grid = cs.outlineVariant
            val level = drag ?: mark?.value?.toFloat()
            val armed = mark != null && (mark.on || drag != null)
            val markY = level?.let { y(it) }
            val current = y(series[0].of(last))
            val gap = if (markY == null || twin) Float.MAX_VALUE else maxOf(markY - current - px(27.dp), current - markY - px(48.dp))
            // leaves later than it comes, so that a load around the limit does not make it flap
            val was = remember { booleanArrayOf(false) }
            val crowded = gap < px(if (was[0]) 16.dp else 4.dp)
            SideEffect { was[0] = crowded }
            val now by animateFloatAsState(px(if (crowded) CROWDED else NOW), Motion.slow(), label = "now")
            val plot = (w - now).roundToInt().toFloat()
            val range = rememberUpdatedState(Triple(from, end, plot))

            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = series.joinToString { tr("${it.label} 曲线，最高 ${format(shown.maxOf(it.of))}", "${it.label} chart, peak ${format(shown.maxOf(it.of))}") } }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            fun at(x: Float) { val (a, b, width) = range.value; pick = a + ((x / width).coerceIn(0f, 1f) * (b - a)).toLong() }
                            val go = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                            if (go == null) {
                                // lifted without moving is a tap; a vertical drag belongs to the list
                                if (currentEvent.changes.any { it.id == down.id && !it.pressed && !it.isConsumed }) at(down.position.x)
                            } else {
                                touching = true
                                try { at(go.position.x); horizontalDrag(down.id) { at(it.position.x); it.consume() } } finally { touching = false }
                            }
                        }
                    }
            ) {
                fun x(t: Long) = if (end == from) plot else plot * (t - from) / (end - from).toFloat()
                for (g in 0..2) (sky + track * g / 2).let { drawLine(grid, Offset(0f, it), Offset(w, it), 1f) }
                if (markY != null) {
                    if (armed) drawRect(cs.error.copy(alpha = .08f), Offset(0f, sky), Size(w, (markY - sky).coerceAtLeast(0f)))
                    drawLine(if (armed) cs.error else cs.outline, Offset(0f, markY), Offset(w, markY), 1.5f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                }
                series.forEachIndexed { i, s ->
                    parts.forEach { run ->
                        if (run.size == 1) drawCircle(tide[i], 2.dp.toPx(), Offset(x(run[0].at), y(s.of(run[0]), i)))
                        else {
                            val line = Path()
                            run.forEachIndexed { k, p -> if (k == 0) line.moveTo(x(p.at), y(s.of(p), i)) else line.lineTo(x(p.at), y(s.of(p), i)) }
                            water(line, tide[i], x(run.first().at), x(run.last().at), if (twin) base else h, sky, h, twin)
                        }
                    }
                }
                if (sel != null) {
                    val sx = x(sel.at)
                    drawLine(cs.onSurface, Offset(sx, sky - 8.dp.toPx()), Offset(sx, h), 1.dp.toPx())
                    series.forEachIndexed { i, s -> Offset(sx, y(s.of(sel), i)).let { drawCircle(cs.surface, 7.dp.toPx(), it); drawCircle(tide[i], 5.dp.toPx(), it) } }
                }
            }

            // ---- the skiff on the calm water of "now" ----
            val phase = if (live) rememberInfiniteTransition(label = "sea").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "phase") else null
            val levels = series.mapIndexed { i, s -> animateFloatAsState(y(s.of(last), i), Motion.slow(), label = "level") }
            // in the middle of the calm water, or in its left part while the tag takes the right one
            val boatX = plot + px(24.dp) + (px(CROWDED) - now) / (px(CROWDED) - px(NOW)) * px(14.dp)
            val hull = cs.primary
            val ink = cs.onSurface
            Canvas(Modifier.fillMaxSize()) {
                val p = phase?.value ?: 0f
                val amp = if (phase != null) 2.dp.toPx() else 0f
                val len = 38.dp.toPx()
                fun wave(x: Float) = amp * ((x - plot) / 16.dp.toPx()).coerceIn(0f, 1f) * sin(2 * PI * (x / len - p)).toFloat()
                if (!twin) skiff(Offset(boatX, levels[0].value + wave(boatX)), if (phase != null) 3.5f * sin(2 * PI * p).toFloat() else 0f, hull, ink, cs.surface)
                series.forEachIndexed { i, _ ->
                    val l = levels[i].value
                    val line = Path().apply { moveTo(plot, l) }
                    var x = plot
                    while (x < w) { x = minOf(x + 4f, w); line.lineTo(x, l + wave(x)) }
                    water(line, tide[i], plot, w, if (twin) base else h, sky, h, twin)
                }
            }

            CapType {
                val names = if (twin) listOf(sky to format(top), sky + track to format(top)) else listOf(sky to format(top), sky + track / 2 to format(top / 2))
                names.forEach { (at, t) ->
                    val covered = markY != null && markY > at - px(18.dp) && markY < at + px(3.dp)
                    if (!covered) Text(t, Modifier.offset { IntOffset(20.dp.roundToPx(), (at - 18.dp.toPx()).roundToInt()) }, color = cs.onSurfaceVariant, style = type.labelSmall)
                }
            }
            if (mark != null && markY != null) Tag(mark, level!!, armed, drag != null, track, Modifier.offset { IntOffset((w - 72.dp.toPx()).roundToInt(), (markY - 24.dp.toPx()).roundToInt()) }) { drag = it }
        }

        CapType { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("${span(end - from)}前", "${span(end - from)} ago"), color = cs.onSurfaceVariant, style = type.labelMedium)
            Box(Modifier.weight(1f), Alignment.Center) {
                if (long) Text(
                    if (all) tr("只看近 10 分钟", "Last 10 min only") else tr("看全部 ${span(end - points.first().at)}", "Show all ${span(end - points.first().at)}"),
                    Modifier.clip(CircleShape).clickable { all = !all; pick = null }.padding(horizontal = 14.dp, vertical = 8.dp), color = cs.primary, style = type.labelLarge
                )
            }
            Text(if (live) tr("现在", "Now") else clock(end), color = cs.onSurfaceVariant, style = type.labelMedium)
        } }
    }
}

/** Fills between [line] and [floor] and strokes the surface. */
private fun DrawScope.water(line: Path, c: Color, left: Float, right: Float, floor: Float, top: Float, bottom: Float, flat: Boolean) {
    val body = Path().apply { addPath(line); lineTo(right, floor); lineTo(left, floor); close() }
    if (flat) drawPath(body, c.copy(alpha = .2f)) else drawPath(body, Brush.verticalGradient(listOf(c.copy(alpha = .42f), c.copy(alpha = .14f)), top, bottom))
    drawPath(line, c, style = Stroke(2.5f.dp.toPx(), join = StrokeJoin.Round))
}

/** The bird of the app icon, up to its shoulders. */
private val HEAD by lazy {
    PathParser().parsePathString(
        "M22,130 C16,104 17,80 26,64 C33,51 45,44 57,44 C57,39 60,35.5 64.5,35 C68,34.6 70.6,37.4 69.6,40.4 C68.9,42.4 66.6,42.6 65.8,45 C80,48 89,60 91,76 C92.5,88 100,97 118,101 L130,130 Z " +
            "M30.1,66 a8.4,8.4 0 1,0 16.8,0 a8.4,8.4 0 1,0 -16.8,0 Z M57.7,65 a9.8,9.8 0 1,0 19.6,0 a9.8,9.8 0 1,0 -19.6,0 Z M46,75.5 C49.5,71.8 56.5,71.6 60.5,75 C59.5,79.5 56,82.6 53.2,82.6 C50.2,82.6 47,79.6 46,75.5 Z"
    ).toPath().apply { fillType = PathFillType.EvenOdd }
}
private val PUPILS by lazy {
    PathParser().parsePathString("M31.2,63.6 a5,5 0 1,0 10,0 a5,5 0 1,0 -10,0 Z M58.8,62.2 a5.8,5.8 0 1,0 11.6,0 a5.8,5.8 0 1,0 -11.6,0 Z").toPath()
}

/** [at] is where the water meets the hull. */
private fun DrawScope.skiff(at: Offset, tilt: Float, hull: Color, ink: Color, paper: Color) {
    val u = 1.dp.toPx()
    withTransform({ translate(at.x, at.y); rotate(tilt, Offset.Zero) }) {
        withTransform({ scale(.36f * u, .36f * u, Offset.Zero); translate(-57f, -102f) }) {
            clipRect(10f, 20f, 112f, 90f) {
                // eyes and beak are holes in the head
                drawCircle(paper, 9f, Offset(38.5f, 66f)); drawCircle(paper, 10.4f, Offset(67.5f, 65f)); drawOval(paper, Offset(45.6f, 72f), Size(15.4f, 11f))
                drawPath(HEAD, ink)
                drawPath(PUPILS, ink)
            }
        }
        val boat = Path().apply { moveTo(-21 * u, -5 * u); lineTo(21 * u, -5 * u); quadraticTo(18 * u, 7 * u, 9 * u, 7 * u); lineTo(-9 * u, 7 * u); quadraticTo(-18 * u, 7 * u, -21 * u, -5 * u); close() }
        drawPath(boat, hull)
    }
}

/** Sticks out from the edge of the screen at the height of the limit. Drag it to move the limit, tap it for exact settings. */
@Composable
private fun Tag(mark: FloodMark, level: Float, armed: Boolean, dragging: Boolean, track: Float, modifier: Modifier, move: (Float?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val now by rememberUpdatedState(mark)
    val grow by animateFloatAsState(if (dragging) 1.15f else 1f, Motion.fast(), label = "grow")
    val bg = if (dragging) cs.error else if (armed) cs.errorContainer else cs.surfaceContainerHighest
    val fg = if (dragging) cs.onError else if (armed) cs.onErrorContainer else cs.onSurfaceVariant
    Box(
        modifier.size(72.dp, 48.dp).semantics {
            contentDescription = mark.label
            stateDescription = if (armed) "${level.roundToInt()}%" else tr("已关闭", "Off")
            progressBarRangeInfo = ProgressBarRangeInfo(level, 10f..99f)
            setProgress { now.set(it.roundToInt().coerceIn(10, 99)); true }
            onClick { now.open(); true }
        }.pointerInput(track) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var v = now.value.toFloat()
                var way = 0f
                var lifted = false
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    // the tag moves along with the finger, so only relative movement can be trusted
                    val dy = c.positionChange().y
                    c.consume()
                    if (!c.pressed) { lifted = true; break }
                    way += abs(dy)
                    if (way > viewConfiguration.touchSlop / 2) {
                        val before = v.roundToInt()
                        v = (v - dy / track * 100).coerceIn(10f, 99f)
                        if (v.roundToInt() != before && v.roundToInt() % 5 == 0) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        move(v)
                    }
                }
                if (way > viewConfiguration.touchSlop / 2) now.set(v.roundToInt()) else if (lifted) now.open()
                move(null)
            }
        }, Alignment.CenterEnd
    ) {
        CapType { Row(
            Modifier.graphicsLayer { scaleX = grow; scaleY = grow; transformOrigin = TransformOrigin(1f, .5f) }.clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)).background(bg).padding(start = 9.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(3.dp), Alignment.CenterVertically
        ) {
            Icon(if (armed) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff, null, Modifier.size(15.dp), tint = fg)
            Text("${level.roundToInt()}%", color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        } }
    }
}
