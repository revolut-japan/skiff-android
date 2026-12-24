package dev.skiff.ssh

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

// Every server gets its own "cover": an earthy colour, a backing shape and a live number.

private val EARTH = longArrayOf(0xFF8FB39A, 0xFFA63A2A, 0xFFB0AE8A, 0xFF9E2B3A, 0xFFBFA77E, 0xFF3E4A7C, 0xFF2F5D62, 0xFF8E3F66, 0xFF5E5140, 0xFFD08A3C)

fun artColor(key: String) = Color(EARTH[Math.floorMod(key.hashCode(), EARTH.size)])

/** Readable text colour on top of any art colour. */
fun Color.ink() = if (luminance() > .36f) Color(0xFF2B1A14) else Color.White

/** A shape drawn once at [UNIT] size and scaled to whatever it is applied to. Path unions lose detail at much smaller sizes. */
private const val UNIT = 100f

private class UnitShape(draw: () -> Path) : Shape {
    private val unit by lazy(draw)
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = Path().apply { addPath(unit) }
        p.transform(Matrix().apply { scale(size.width / UNIT, size.height / UNIT) })
        return Outline.Generic(p)
    }
}

private fun round(l: Float, t: Float, r: Float, b: Float, tl: Float, tr: Float, br: Float, bl: Float) =
    Path().apply { addRoundRect(RoundRect(Rect(l * UNIT, t * UNIT, r * UNIT, b * UNIT), CornerRadius(tl * UNIT), CornerRadius(tr * UNIT), CornerRadius(br * UNIT), CornerRadius(bl * UNIT))) }

private fun ovals(vararg r: Rect) = r.map { Path().apply { addOval(Rect(it.left * UNIT, it.top * UNIT, it.right * UNIT, it.bottom * UNIT)) } }.reduce { a, b -> Path.combine(PathOperation.Union, a, b) }

/** Two lobes on the left that flow into a soft square. */
val Clover: Shape = UnitShape { Path.combine(PathOperation.Union, ovals(Rect(0f, 0f, .56f, .53f), Rect(0f, .47f, .56f, 1f)), round(.27f, 0f, 1f, 1f, 0f, .28f, .2f, 0f)) }
val Arch: Shape = UnitShape { round(0f, 0f, 1f, 1f, .5f, .5f, .12f, .32f) }
val Disc: Shape = UnitShape { ovals(Rect(0f, 0f, 1f, 1f)) }
val Peak: Shape = UnitShape {
    val v = listOf(Offset(.5f, -.06f), Offset(1.04f, .97f), Offset(-.04f, .97f)).map { it * UNIT }
    Path().apply {
        v.forEachIndexed { i, c ->
            fun toward(o: Offset): Offset { val d = o - c; return c + d / hypot(d.x, d.y) * (.27f * UNIT) }
            val a = toward(v[(i + 2) % 3]); val b = toward(v[(i + 1) % 3])
            if (i == 0) moveTo(a.x, a.y) else lineTo(a.x, a.y)
            quadraticTo(c.x, c.y, b.x, b.y)
        }
        close()
    }
}
/** Four overlapping petals, sits behind the big cover. */
val Petals: Shape = UnitShape { ovals(Rect(.22f, 0f, .78f, .56f), Rect(.44f, .22f, 1f, .78f), Rect(.22f, .44f, .78f, 1f), Rect(0f, .22f, .56f, .78f)) }

private val SHAPES = listOf(Clover, Peak, Arch, Disc)
fun artShape(key: String) = SHAPES[Math.floorMod(key.hashCode() * 31 + 7, SHAPES.size)]

/** Backing shape with a square tile sitting on its lower right corner; both lean into a press. */
@Composable
fun ShapeArt(shape: Shape, color: Color, size: Dp, modifier: Modifier = Modifier, pressed: Boolean = false, front: @Composable BoxScope.() -> Unit) {
    val turn by animateFloatAsState(if (pressed) -14f else 0f, Motion.fast(), label = "turn")
    val push by animateFloatAsState(if (pressed) .9f else 1f, Motion.fast(), label = "push")
    Box(modifier.size(size)) {
        Box(Modifier.size(size * .88f).graphicsLayer { rotationZ = turn }.background(color, shape))
        Box(Modifier.align(Alignment.BottomEnd).size(size * .7f).graphicsLayer { scaleX = push; scaleY = push; rotationZ = -turn / 3 }.clip(RoundedCornerShape(size * .07f)), content = front)
    }
}

/** The square cover of a server: its CPU load in big digits over the recent history. */
@Composable
fun Cover(s: Server, st: ServerState, modifier: Modifier = Modifier, detailed: Boolean = false) {
    val base = artColor(s.id)
    val dark = lerp(base, Color.Black, if (base.luminance() > .36f) .62f else .3f)
    BoxWithConstraints(modifier.background(dark).clearAndSetSemantics { }) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val v = st.history.takeLast(if (detailed) 32 else 12)
            if (v.isEmpty()) return@Canvas
            val n = if (detailed) 32 else 12
            val step = size.width / n
            v.forEachIndexed { i, p ->
                val h = size.height * (.04f + .9f * (p.cpu / 100f).coerceIn(0f, 1f))
                drawRect(base.copy(alpha = .55f), Offset(size.width - (v.size - i) * step, size.height - h), Size(step * .72f, h))
            }
        }
        val d = LocalDensity.current
        fun sp(k: Float) = with(d) { (w * k).toSp() }
        val m = st.metrics
        when {
            st.status == Status.OFFLINE -> Icon(Icons.Default.CloudOff, null, Modifier.align(Alignment.Center).size(w * .46f), tint = Color.White)
            // the first sample has nothing to compare with, so its load is not known yet
            m == null || st.history.isEmpty() -> Text(s.title.take(1), Modifier.align(Alignment.Center), color = Color.White, fontSize = sp(.5f), lineHeight = sp(.6f), fontWeight = FontWeight.ExtraBold)
            else -> Text("${m.cpu.toInt()}", Modifier.align(Alignment.Center), color = Color.White, fontSize = sp(.42f), lineHeight = sp(.5f), fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
        }
        if (detailed) {
            Text("CPU %", Modifier.align(Alignment.TopStart).padding(w * .06f), color = Color.White.copy(alpha = .85f), fontSize = sp(.055f), fontWeight = FontWeight.Bold)
            Text(s.title, Modifier.align(Alignment.BottomCenter).padding(w * .05f), color = Color.White, fontSize = sp(.06f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tile with an icon instead of a live number, for tools and groups. */
@Composable
fun IconCover(icon: ImageVector, color: Color) {
    val dark = lerp(color, Color.Black, if (color.luminance() > .36f) .62f else .34f)
    Box(Modifier.fillMaxSize().background(dark), Alignment.Center) { Icon(icon, null, Modifier.fillMaxSize(.5f), tint = Color.White) }
}
