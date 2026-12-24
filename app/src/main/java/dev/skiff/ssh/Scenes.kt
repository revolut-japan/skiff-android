package dev.skiff.ssh

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// What stands on the horizon of each page. All sizes are in dp around the given point; t runs from 0 to 1 and repeats.

private val WHITE = Color(0xFFFFFBF2)
private val RED = Color(0xFFE4473A)
private val GOLD = Color(0xFFFFC83D)
private val WOOD = Color(0xFF9A5B2E)

private fun shape(vararg p: Float) = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }
private inline fun DrawScope.at(o: Offset, turn: Float = 0f, size: Float = 1f, crossinline f: DrawScope.() -> Unit) =
    withTransform({ translate(o.x, o.y); rotate(turn, Offset.Zero); scale(density * size, density * size, Offset.Zero) }) { f() }

/** Terminal: a lighthouse whose beam sweeps across the sky. */
fun DrawScope.lighthouse(o: Offset, t: Float, night: Boolean) = at(o) {
    val turn = cos(2 * PI * t).toFloat()
    val lamp = Offset(0f, -91f)
    for (side in listOf(-1f, 1f)) {
        val reach = 230f * abs(turn) * if (side * turn > 0) 1f else .75f
        if (reach < 14f) continue
        drawPath(
            Path().apply { moveTo(lamp.x, lamp.y - 3); lineTo(side * reach, lamp.y - 26); lineTo(side * reach, lamp.y + 26); lineTo(lamp.x, lamp.y + 3); close() },
            Brush.horizontalGradient(listOf(Color(0xFFFFE28A).copy(alpha = if (night) .6f else .75f), Color(0xFFFFE28A).copy(alpha = 0f)).let { if (side < 0) it.reversed() else it }, minOf(0f, side * reach), maxOf(0f, side * reach))
        )
    }
    drawPath(Path().apply { moveTo(-54f, 14f); quadraticTo(-46f, -10f, -26f, -11f); quadraticTo(-12f, -20f, 6f, -15f); quadraticTo(28f, -18f, 38f, -6f); quadraticTo(52f, -2f, 56f, 14f); close() }, Color(0xFF6B6278))
    drawPath(Path().apply { moveTo(-54f, 14f); quadraticTo(-40f, -2f, -20f, -4f); quadraticTo(4f, -8f, 20f, 14f); close() }, Color(0xFF857B93))
    val tower = shape(-14f, -12f, -9f, -80f, 9f, -80f, 14f, -12f)
    drawPath(tower, WHITE)
    clipPath(tower) {
        drawRect(RED, Offset(-20f, -68f), Size(40f, 14f)); drawRect(RED, Offset(-20f, -40f), Size(40f, 14f))
        drawRect(Color.Black.copy(alpha = .10f), Offset(3f, -84f), Size(20f, 80f))
    }
    drawRoundRect(Color(0xFF3A3F55), Offset(-4f, -24f), Size(8f, 13f), CornerRadius(4f))
    drawCircle(Color(0xFF3A3F55), 2.6f, Offset(0f, -47f))
    drawRoundRect(Color(0xFF3A3F55), Offset(-14f, -84f), Size(28f, 5f), CornerRadius(2f))
    drawRect(Color(0xFFFFE28A), Offset(-7f, -98f), Size(14f, 14f))
    drawRect(Color(0xFF3A3F55), Offset(-1f, -98f), Size(2f, 14f))
    drawPath(shape(-11f, -98f, 0f, -110f, 11f, -98f), RED)
    drawCircle(RED, 2.4f, Offset(0f, -111f))
}

/** Colours of shipping containers, in the order of the list below the ship. */
val CARGO = listOf(0xFFE4572E, 0xFFF2A541, 0xFF2E9E6B, 0xFF2F80ED, 0xFFD6457A, 0xFF17A2A2, 0xFF8E5BD6).map { Color(it) }

/** Docker: a ship that carries one container per container; those that are stopped are grey. */
fun DrawScope.cargo(o: Offset, tilt: Float, load: List<Color>, night: Boolean) = at(o, tilt) {
    load.take(15).forEachIndexed { i, c ->
        val x = -50f + (i % 5) * 27.5f
        val y = -30f - (i / 5) * 14.5f
        drawRoundRect(c, Offset(x, y), Size(26f, 13f), CornerRadius(1.5f))
        for (k in 1..5) drawLine(Color.Black.copy(alpha = .2f), Offset(x + k * 4.4f, y + 2f), Offset(x + k * 4.4f, y + 11f), 1.4f)
    }
    // bridge with its captain
    withTransform({ translate(-73f, -51f) }) { bird(.62f, night) }
    drawRoundRect(WHITE, Offset(-88f, -53f), Size(31f, 38f), CornerRadius(3f))
    drawRoundRect(Color(0xFF3A4C6B), Offset(-84f, -47f), Size(23f, 8f), CornerRadius(2f))
    for (k in 0..2) drawCircle(Color(0xFF3A4C6B), 2.2f, Offset(-81f + k * 8f, -30f))
    drawPath(Path().apply { moveTo(-94f, -17f); lineTo(92f, -17f); lineTo(100f, -25f); quadraticTo(94f, 2f, 80f, 15f); lineTo(-82f, 15f); quadraticTo(-92f, 4f, -94f, -17f); close() }, Color(0xFF24324A))
    drawLine(WHITE, Offset(-91f, -9f), Offset(93f, -9f), 2.4f)
    drawPath(Path().apply { moveTo(-90f, 2f); lineTo(89f, 2f); quadraticTo(86f, 9f, 80f, 15f); lineTo(-82f, 15f); quadraticTo(-88f, 9f, -90f, 2f); close() }, RED)
}

/** Tunnels: a submarine with its periscope above the water. [up] is the way from its middle to the surface. */
fun DrawScope.submarine(o: Offset, t: Float, up: Float, night: Boolean) = at(o) {
    val rise = up / density
    drawPath(Path().apply { moveTo(6f, -30f); lineTo(6f, -rise - 16f); quadraticTo(6f, -rise - 22f, 12f, -rise - 22f); lineTo(20f, -rise - 22f) }, Color(0xFFC98F1F), style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(Color(0xFFBFE8FF), 3f, Offset(22f, -rise - 22f))
    // screw
    val s = cos(2 * PI * t * 3).toFloat()
    drawOval(Color(0xFFC98F1F), Offset(-76f, -15f * abs(s) - 1f), Size(7f, 30f * abs(s) + 2f))
    drawPath(shape(-50f, -6f, -72f, -17f, -72f, 17f, -50f, 6f), Color(0xFFE5A92B))
    drawRoundRect(Color(0xFFE5A92B), Offset(-14f, -36f), Size(38f, 22f), CornerRadius(8f))
    drawRoundRect(GOLD, Offset(-62f, -24f), Size(124f, 48f), CornerRadius(24f))
    drawPath(Path().apply { moveTo(-59f, 9f); lineTo(59f, 9f); quadraticTo(52f, 24f, 38f, 24f); lineTo(-38f, 24f); quadraticTo(-52f, 24f, -59f, 9f); close() }, Color(0xFFE5A92B))
    for (x in listOf(-36f, -10f)) { drawCircle(WHITE, 9f, Offset(x, -3f)); drawCircle(Color(0xFF7CC8F2), 6.4f, Offset(x, -3f)) }
    drawCircle(WHITE, 18f, Offset(31f, -3f)); drawCircle(Color(0xFFBFE8FF), 14.6f, Offset(31f, -3f))
    clipPath(Path().apply { addOval(Rect(Offset(31f, -3f), 14.6f)) }) { withTransform({ translate(31f, 15f) }) { bird(.78f, false) } }
    drawArc(Color.White.copy(alpha = .8f), 200f, 60f, false, Offset(20f, -14f), Size(22f, 22f), style = Stroke(2.4f, cap = StrokeCap.Round))
    for (k in 0..3) ((t + k * .25f) % 1f).let { drawCircle(Color.White, 2f + k % 2 * 1.4f, Offset(-84f - k * 5f, -rise * it * .8f), alpha = (1 - it) * .7f, style = Stroke(1.2f)) }
}

/** An island with a palm tree; [thing] stands beside it on the sand. */
fun DrawScope.island(o: Offset, t: Float, thing: DrawScope.() -> Unit) = at(o) {
    val sway = 2.5f * sin(2 * PI * t).toFloat()
    drawPath(Path().apply { moveTo(26f, -12f); cubicTo(32f, -34f, 30f, -48f, 42f + sway, -66f) }, WOOD, style = Stroke(6f, cap = StrokeCap.Round))
    val top = Offset(42f + sway, -67f)
    for ((dx, dy) in listOf(-34f to -6f, -26f to -22f, -4f to -32f, 24f to -24f, 32f to -4f, -20f to 14f, 24f to 14f)) drawPath(
        Path().apply {
            moveTo(top.x, top.y); quadraticTo(top.x + dx * .55f, top.y + dy - 10f, top.x + dx + sway, top.y + dy + 10f); quadraticTo(top.x + dx * .4f, top.y + dy * .4f + 2f, top.x, top.y); close()
        }, if (dy < 0) Color(0xFF2E9E6B) else Color(0xFF1F7F55)
    )
    drawCircle(WOOD, 3.6f, Offset(38f + sway, -62f)); drawCircle(Color(0xFF7A4522), 3.6f, Offset(45f + sway, -61f))
    drawPath(Path().apply { moveTo(-82f, 12f); cubicTo(-52f, -16f, -20f, -18f, 8f, -17f); cubicTo(42f, -17f, 62f, -8f, 84f, 12f); close() }, Color(0xFFF6DCA4))
    drawPath(Path().apply { moveTo(-82f, 12f); cubicTo(-40f, -4f, 30f, -2f, 84f, 12f); close() }, Color(0xFFE6BE7A))
    thing()
}

/** Keys: a treasure chest, open once there is something in it. */
fun DrawScope.chest(open: Boolean) = withTransform({ translate(-28f, -10f) }) {
    if (open) {
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE28A).copy(alpha = .9f), Color(0xFFFFE28A).copy(alpha = 0f)), Offset(0f, -26f), 34f), 34f, Offset(0f, -26f))
        withTransform({ rotate(-16f, Offset(-20f, -20f)) }) { lid(-32f) }
        for ((x, y) in listOf(-12f to -21f, -3f to -24f, 6f to -21f, 13f to -20f)) { drawCircle(GOLD, 5f, Offset(x, y)); drawCircle(Color(0xFFE5A92B), 5f, Offset(x, y), style = Stroke(1.2f)) }
        // a key among the coins
        drawCircle(GOLD, 6f, Offset(2f, -36f), style = Stroke(3.4f)); drawLine(GOLD, Offset(2f, -30f), Offset(2f, -18f), 3.4f); drawLine(GOLD, Offset(2f, -25f), Offset(7f, -25f), 3f)
    } else lid(-20f)
    drawRoundRect(WOOD, Offset(-22f, -20f), Size(44f, 24f), CornerRadius(3f))
    for (x in listOf(-17f, 12f)) drawRect(GOLD, Offset(x, -20f), Size(5f, 24f))
    drawRect(GOLD, Offset(-22f, -20f), Size(44f, 3.4f))
    drawRoundRect(Color(0xFFE5A92B), Offset(-5f, -18f), Size(10f, 11f), CornerRadius(2f)); drawCircle(Color(0xFF4A2A10), 1.8f, Offset(0f, -13f))
}

private fun DrawScope.lid(y: Float) {
    drawPath(Path().apply { moveTo(-22f, y); lineTo(-22f, y - 5f); quadraticTo(-22f, y - 15f, -10f, y - 15f); lineTo(10f, y - 15f); quadraticTo(22f, y - 15f, 22f, y - 5f); lineTo(22f, y); close() }, Color(0xFFB06C38))
    for (x in listOf(-17f, 12f)) drawRect(GOLD, Offset(x, y - 14f), Size(5f, 14f))
}

/** Tools: a red box with a spanner sticking out. */
fun DrawScope.toolbox() = withTransform({ translate(-30f, -10f) }) {
    withTransform({ rotate(24f, Offset(8f, -20f)) }) {
        drawLine(Color(0xFFB9C4D0), Offset(8f, -16f), Offset(8f, -40f), 5f)
        drawArc(Color(0xFFB9C4D0), -60f, 300f, false, Offset(1f, -53f), Size(14f, 14f), style = Stroke(5f))
    }
    withTransform({ rotate(-16f, Offset(-10f, -20f)) }) { drawLine(GOLD, Offset(-10f, -28f), Offset(-10f, -42f), 7f, StrokeCap.Round); drawLine(Color(0xFFB9C4D0), Offset(-10f, -16f), Offset(-10f, -28f), 3f) }
    drawRoundRect(Color(0xFF3A3F55), Offset(-10f, -30f), Size(20f, 14f), CornerRadius(5f), Stroke(3.4f))
    drawRoundRect(RED, Offset(-25f, -21f), Size(50f, 26f), CornerRadius(4f))
    drawRect(Color(0xFFB9342A), Offset(-25f, -11f), Size(50f, 3f))
    drawRoundRect(GOLD, Offset(-5f, -14f), Size(10f, 8f), CornerRadius(2f))
}

/** Settings: a ship's wheel. */
fun DrawScope.helm(o: Offset, turn: Float) = at(o, turn) {
    for (k in 0..7) {
        val a = PI * k / 4
        val d = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(WOOD, d * 8f, d * 62f, 6f)
        drawLine(Color(0xFFB9773F), d * 58f, d * 73f, 9f, StrokeCap.Round)
    }
    drawCircle(WOOD, 46f, Offset.Zero, style = Stroke(12f)); drawCircle(Color(0xFFC98A4E), 46f, Offset.Zero, style = Stroke(5f))
    drawCircle(Color(0xFF7A4522), 53f, Offset.Zero, style = Stroke(2f))
    drawCircle(WOOD, 14f, Offset.Zero); drawCircle(GOLD, 7f, Offset.Zero)
}

fun DrawScope.fish(o: Offset, u: Float, way: Float, c: Color, t: Float) = withTransform({ translate(o.x, o.y); scale(way * u, u, Offset.Zero) }) {
    val w = 3f * sin(2 * PI * t).toFloat()
    drawPath(Path().apply { moveTo(-9f, 0f); lineTo(-20f, -7f + w); quadraticTo(-17f, 0f, -20f, 7f + w); close() }, c)
    drawPath(Path().apply { moveTo(-12f, 0f); quadraticTo(0f, -13f, 14f, 0f); quadraticTo(0f, 13f, -12f, 0f); close() }, c)
    drawPath(Path().apply { moveTo(-2f, -1f); quadraticTo(-7f, 2f, -5f, 6f); quadraticTo(0f, 5f, 2f, 1f); close() }, Color.Black.copy(alpha = .16f))
    drawCircle(Color.White, 2.2f, Offset(7.5f, -1.6f)); drawCircle(Color.Black, 1.1f, Offset(8f, -1.6f))
}

/** A ring buoy around whatever is drawn in its middle. */
fun DrawScope.buoy(c: Color, turn: Float) {
    val r = size.minDimension / 2
    val w = r * .34f
    val box = Offset(center.x - r + w / 2, center.y - r + w / 2)
    drawCircle(Color.Black.copy(alpha = .10f), r, center + Offset(0f, 2 * density))
    drawCircle(c, r - w / 2, style = Stroke(w))
    for (k in 0..3) drawArc(WHITE, turn + 45f + 90f * k - 19f, 38f, false, box, Size(2 * r - w, 2 * r - w), style = Stroke(w))
    drawCircle(Color.White.copy(alpha = .35f), r - w * .28f, style = Stroke(w * .12f))
}

/** A bottle with a letter in it, lying on its side in the lower right corner. */
fun DrawScope.bottle(o: Offset) = at(o, -24f) {
    drawRoundRect(Color(0xFFFFF7E2), Offset(-22f, -9f), Size(38f, 18f), CornerRadius(5f))
    for (k in 0..2) drawLine(Color(0xFFC9A66B), Offset(-15f, -4f + 4f * k), Offset(9f, -4f + 4f * k), 1.4f)
    val glass = Path().apply { moveTo(-26f, -16f); lineTo(14f, -16f); cubicTo(26f, -16f, 24f, -6f, 34f, -6f); lineTo(44f, -6f); lineTo(44f, 6f); lineTo(34f, 6f); cubicTo(24f, 6f, 26f, 16f, 14f, 16f); lineTo(-26f, 16f); quadraticTo(-36f, 16f, -36f, 8f); lineTo(-36f, -8f); quadraticTo(-36f, -16f, -26f, -16f); close() }
    drawPath(glass, Color(0xFF58B7A5).copy(alpha = .42f)); drawPath(glass, Color(0xFF2B7F72), style = Stroke(2.4f, join = StrokeJoin.Round))
    drawLine(Color.White.copy(alpha = .8f), Offset(-28f, -10f), Offset(6f, -10f), 2.4f, StrokeCap.Round)
    drawRoundRect(WOOD, Offset(43f, -5f), Size(10f, 10f), CornerRadius(2f))
}
