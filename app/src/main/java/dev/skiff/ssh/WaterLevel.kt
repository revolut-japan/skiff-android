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
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// Load as a water level: the history is the surface, the alert limit is the flood mark, and the skiff rides on "now".

class Series(val label: String, val of: (Point) -> Float)

/** The flood mark. [open] leads to the exact settings, [set] stores a new limit. */
class FloodMark(val label: String, val value: Int, val on: Boolean, val open: () -> Unit, val set: (Int) -> Unit)

private const val WINDOW = 10 * 60_000L
/** Calm water right of the last sample, where the skiff floats; [CROWDED] if the flood mark's tag needs a berth beside it. */
private val NOW = 84.dp
private val CROWDED = 134.dp
/** Room above 100% for the skiff. */
private val SKY = 46.dp
private val BED = 24.dp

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
 * One series fills the basin from the bottom. Two share a horizon: the first stands above it like hills, the second is their
 * reflection, so that they are told apart by place and not by colour. Moving a finger sideways reads the values at that time.
 */
@Composable
fun WaterLevel(points: List<Point>, series: List<Series>, hi: Float?, interval: Int, live: Boolean, sea: Sea, hull: Color, night: Boolean, format: (Float) -> String, mark: FloodMark? = null) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val density = LocalDensity.current
    var all by rememberSaveable { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Long?>(null) }
    var touching by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(pick, touching) { if (pick != null && !touching) { delay(2500); pick = null } }
    if (points.isEmpty()) {
        Harbour(tr("在线", "Online"), tr("马上就好", "One moment"), tr("正在读取第一组数据", "Reading the first samples"), live, sea, hull, night)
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
    val hot = mark != null && mark.on && live && series[0].of(last) >= mark.value

    Column(Modifier.fillMaxWidth()) {
        CapType { Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
            Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (sel != null) "${clock(sel.at)}  ·  " + tr("${span(end - sel.at)}前", "${span(end - sel.at)} ago")
                    else if (!live) tr("最后一次读数 ${clock(end)}", "Last reading at ${clock(end)}") else tr("现在", "Now"),
                    color = sea.ink, style = type.titleSmall, maxLines = 1
                )
                if (hot && sel == null) Row(Modifier.padding(start = 10.dp).clip(CircleShape).background(cs.error).padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, Modifier.size(14.dp), tint = cs.onError)
                    Text(tr("超过告警线", "Above the alert level"), color = cs.onError, style = type.labelMedium, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                series.forEach { x ->
                    val now = x.of(sel ?: last)
                    if (twin) Column(Modifier.weight(1f)) {
                        Text(x.label, color = sea.ink, style = type.labelLarge, maxLines = 1)
                        Text(format(now), color = sea.ink, style = type.headlineMedium, maxLines = 1, softWrap = false)
                        Text(tr("最高 ", "Peak ") + format(shown.maxOf(x.of)), color = sea.ink.copy(alpha = .8f), style = type.labelMedium, maxLines = 1)
                    } else {
                        Text(format(now), Modifier.weight(1f), color = sea.ink, style = type.displayLarge.copy(fontSize = 72.sp, lineHeight = 76.sp, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
                        Column(Modifier.padding(bottom = 12.dp), horizontalAlignment = Alignment.End) {
                            Text(tr("最高 ", "Peak ") + format(shown.maxOf(x.of)), color = sea.ink, style = type.titleSmall)
                            Text(tr("平均 ", "Mean ") + format(shown.map(x.of).average().toFloat()), color = sea.ink, style = type.titleSmall)
                        }
                    }
                }
            }
        } }

        BoxWithConstraints(Modifier.fillMaxWidth().height(240.dp)) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            fun px(d: Dp) = with(density) { d.toPx() }
            val sky = px(SKY)
            val track = h - sky - px(BED)
            val base = if (twin) sky + track * .56f else sky + track
            fun y(v: Float, i: Int = 0): Float { val f = (v / top).coerceIn(0f, 1f); return if (!twin) base - f * track else if (i == 0) base - f * track * .56f else base + f * track * .44f }
            val level = drag ?: mark?.value?.toFloat()
            val armed = mark != null && (mark.on || drag != null)
            val markY = level?.let { y(it) }
            val current = if (twin) base else y(series[0].of(last))
            val gap = if (markY == null) Float.MAX_VALUE else maxOf(markY - current - px(28.dp), current - markY - px(54.dp))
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
                fun path(run: List<Point>, i: Int) = Path().apply { run.forEachIndexed { k, p -> if (k == 0) moveTo(x(p.at), y(series[i].of(p), i)) else lineTo(x(p.at), y(series[i].of(p), i)) } }
                // the air above the flood mark
                if (armed) drawRect(Color(0xFFE5392F).copy(alpha = .16f), Offset(0f, sky), Size(w, (markY!! - sky).coerceAtLeast(0f)))
                if (twin) {
                    parts.filter { it.size > 1 }.forEach { run ->
                        val hills = path(run, 0)
                        val body = Path().apply { addPath(hills); lineTo(x(run.last().at), base); lineTo(x(run.first().at), base); close() }
                        drawPath(body, Brush.verticalGradient(listOf(sea.mid, sea.surface), sky, base))
                        drawPath(hills, sea.deep, style = Stroke(2.5f.dp.toPx(), join = StrokeJoin.Round))
                    }
                    water(Path().apply { moveTo(0f, base); lineTo(w, base) }, 0f, w, sky, h, sea)
                    parts.filter { it.size > 1 }.forEach { run ->
                        val mirror = path(run, 1)
                        val body = Path().apply { addPath(mirror); lineTo(x(run.last().at), base); lineTo(x(run.first().at), base); close() }
                        drawPath(body, sea.foam.copy(alpha = .5f))
                        drawPath(mirror, Color.White, style = Stroke(2.5f.dp.toPx(), join = StrokeJoin.Round))
                    }
                } else {
                    // low tide where samples are missing
                    drawRect(sea.deep, Offset(0f, base), Size(plot, h - base))
                    parts.forEach { run ->
                        if (run.size == 1) drawCircle(sea.surface, 3.dp.toPx(), Offset(x(run[0].at), y(series[0].of(run[0]))))
                        else water(path(run, 0), x(run.first().at), x(run.last().at), sky, h, sea)
                    }
                }
                // the scale lies over water and sky alike
                if (!twin) for (g in 0..1) (sky + track * g / 2).let { drawLine(sea.ink.copy(alpha = .16f), Offset(0f, it), Offset(w, it), 1.dp.toPx()) }
                if (sel != null) {
                    val sx = x(sel.at)
                    val hit = y(series[0].of(sel))
                    drawLine(sea.ink, Offset(sx, sky - 14.dp.toPx()), Offset(sx, hit), 2.dp.toPx())
                    drawLine(Color.White, Offset(sx, hit), Offset(sx, h), 2.dp.toPx())
                    series.forEachIndexed { i, s -> Offset(sx, y(s.of(sel), i)).let { drawCircle(Color.White, 9.dp.toPx(), it); drawCircle(sea.deep, 5.5f.dp.toPx(), it) } }
                }
            }

            // ---- the skiff on the calm water of "now" ----
            val phase = if (live) rememberInfiniteTransition(label = "sea").animateFloat(0f, 1f, infiniteRepeatable(tween(if (hot) 1500 else 2600, easing = LinearEasing)), label = "phase") else null
            val surf by animateFloatAsState(current, Motion.slow(), label = "surf")
            // in the middle of the calm water, or in its left part while the tag takes the right one
            val boatX = plot + px(31.dp) + (px(CROWDED) - now) / (px(CROWDED) - px(NOW)) * px(11.dp)
            Canvas(Modifier.fillMaxSize()) {
                val p = phase?.value ?: 0f
                val amp = if (phase == null) 0f else if (hot) 4.dp.toPx() else 2.5f.dp.toPx()
                val len = 42.dp.toPx()
                fun wave(x: Float) = amp * ((x - plot) / 16.dp.toPx()).coerceIn(0f, 1f) * sin(2 * PI * (x / len - p)).toFloat()
                fun flood() {
                    if (markY == null) return
                    drawLine(Color.White.copy(alpha = .85f), Offset(0f, markY), Offset(w, markY), 4.dp.toPx())
                    drawLine(if (armed) Color(0xFFC62828) else sea.ink.copy(alpha = .7f), Offset(0f, markY), Offset(w, markY), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())))
                }
                // behind the skiff, or across the water once that has risen above the mark
                val under = markY != null && markY > surf + 9.dp.toPx()
                if (!under) flood()
                skiff(Offset(boatX, surf + wave(boatX)), if (phase == null) 0f else (if (hot) 7f else 3.5f) * sin(2 * PI * p).toFloat(), p * 2, hull, night)
                val line = Path().apply { moveTo(plot, surf) }
                var x = plot
                while (x < w) { x = minOf(x + 4f, w); line.lineTo(x, surf + wave(x)) }
                // the front of the water covers the lower half of the hull
                water(line, plot, w, sky, h, sea)
                if (under) flood()
            }

            CapType {
                if (twin) Text(format(top), Modifier.offset { IntOffset(20.dp.roundToPx(), (sky - 18.dp.toPx()).roundToInt()) }, color = sea.ink, style = type.labelSmall)
                else listOf(sky to format(top), sky + track / 2 to format(top / 2)).forEach { (at, t) ->
                    val covered = markY != null && markY > at - px(20.dp) && markY < at + px(4.dp)
                    val wet = y(series[0].of(shown.first())) < at - px(9.dp)
                    if (!covered) Text(t, Modifier.offset { IntOffset(20.dp.roundToPx(), (at - 18.dp.toPx()).roundToInt()) }, color = if (wet) Color.White else sea.ink, style = type.labelMedium)
                }
            }
            if (mark != null && markY != null) Tag(mark, level!!, armed, drag != null, track, Modifier.offset { IntOffset((w - 72.dp.toPx()).roundToInt(), (markY - 24.dp.toPx()).roundToInt()) }) { drag = it }
        }

        CapType { Row(Modifier.fillMaxWidth().background(sea.deep).padding(horizontal = 20.dp).heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("${span(end - from)}前", "${span(end - from)} ago"), color = Color.White, style = type.labelMedium)
            Box(Modifier.weight(1f), Alignment.Center) {
                if (long) Text(
                    if (all) tr("只看近 10 分钟", "Last 10 min only") else tr("看全部 ${span(end - points.first().at)}", "Show all ${span(end - points.first().at)}"),
                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = .18f)).clickable { all = !all; pick = null }.padding(horizontal = 14.dp, vertical = 6.dp), color = Color.White, style = type.labelLarge
                )
            }
            Text(if (live) tr("现在", "Now") else clock(end), color = Color.White, style = type.labelMedium)
        } }
    }
}

/** The top of a page without a chart: one big line of text over a calm sea. */
@Composable
fun Harbour(label: String, title: String, note: String, live: Boolean, sea: Sea, hull: Color, night: Boolean) {
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxWidth().height(268.dp)) {
        val phase = if (live) rememberInfiniteTransition(label = "sea").animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "phase") else null
        Canvas(Modifier.fillMaxSize()) {
            val p = phase?.value ?: 0f
            val amp = if (phase == null) 0f else 3.dp.toPx()
            val len = 64.dp.toPx()
            val y0 = size.height - 74.dp.toPx()
            fun wave(x: Float) = amp * sin(2 * PI * (x / len - p)).toFloat()
            val bx = size.width - 66.dp.toPx()
            skiff(Offset(bx, y0 + wave(bx)), if (phase == null) 0f else 4f * sin(2 * PI * p).toFloat(), p * 2, hull, night)
            val line = Path().apply { moveTo(0f, y0 + wave(0f)) }
            var x = 0f
            while (x < size.width) { x = minOf(x + 6f, size.width); line.lineTo(x, y0 + wave(x)) }
            water(line, 0f, size.width, y0 - 30.dp.toPx(), size.height, sea)
        }
        CapType { Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
            Text(label, color = sea.ink, style = type.titleSmall)
            Text(title, color = sea.ink, style = type.displayMedium, maxLines = 1, softWrap = false)
            Text(note, Modifier.padding(top = 2.dp, end = 90.dp), color = sea.ink, style = type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } }
    }
}

/** Sticks out from the edge of the screen at the height of the limit. Drag it to move the limit, tap it for exact settings. */
@Composable
private fun Tag(mark: FloodMark, level: Float, armed: Boolean, dragging: Boolean, track: Float, modifier: Modifier, move: (Float?) -> Unit) {
    val view = LocalView.current
    val now by rememberUpdatedState(mark)
    val grow by animateFloatAsState(if (dragging) 1.15f else 1f, Motion.fast(), label = "grow")
    val bg = if (armed) Color(0xFFC62828) else Color.White
    val fg = if (armed) Color.White else Color(0xFF3A3F45)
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
