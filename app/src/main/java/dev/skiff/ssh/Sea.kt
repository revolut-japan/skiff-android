package dev.skiff.ssh

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.materialkolor.rememberDynamicColorScheme
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// The scenery behind every page: a sky for the title, water below it, and the sea bed at the bottom of the screen.
// The five readings of a server have a sea each, other pages borrow one of these or take the colour of the theme.

/** Sky from top to horizon, water from the surface to the ground, and the colour of text on the sky. */
class Sea(val skyTop: Color, val skyLow: Color, val surface: Color, val mid: Color, val deep: Color, val abyss: Color, val ink: Color) {
    val foam get() = lerp(surface, Color.White, .72f)
    val night get() = ink.luminance() > .5f
    val sand get() = if (abyss == Color.Black) Color(0xFF0D0B08) else lerp(abyss, Color(0xFFE9C58F), if (night) .10f else .18f)
}

private val DAY = arrayOf(
    longArrayOf(0xFFB5DBFF, 0xFFFFF1DC, 0xFF3B96E8, 0xFF1F6FC0, 0xFF0E4484, 0xFF0B2747),
    longArrayOf(0xFFB4EEE2, 0xFFFFF6D6, 0xFF22B8A6, 0xFF0F8C82, 0xFF07595A, 0xFF06383A),
    longArrayOf(0xFFDFC9FF, 0xFFFFE6E0, 0xFFA277E6, 0xFF7A4DC4, 0xFF4A2A8A, 0xFF2B1458),
    longArrayOf(0xFFCBF0BA, 0xFFFFF9D2, 0xFF5DB955, 0xFF3A8F3F, 0xFF1C5A2B, 0xFF123818),
    longArrayOf(0xFFFFD6A6, 0xFFFFF4D2, 0xFFF2A03D, 0xFFCC7420, 0xFF84430F, 0xFF452206),
)
private val NIGHT = arrayOf(
    longArrayOf(0xFF040A16, 0xFF143C68, 0xFF2E86D8, 0xFF17508C, 0xFF0A2747, 0xFFE3F0FF),
    longArrayOf(0xFF03100E, 0xFF0F4D47, 0xFF1AA294, 0xFF0D655E, 0xFF06302E, 0xFFDDF9F3),
    longArrayOf(0xFF0B0616, 0xFF40246E, 0xFF8E5BD6, 0xFF56309A, 0xFF261248, 0xFFF1E6FF),
    longArrayOf(0xFF050E05, 0xFF1F5026, 0xFF4BA84C, 0xFF29702F, 0xFF0F3517, 0xFFE5FAE0),
    longArrayOf(0xFF140B03, 0xFF5E3812, 0xFFDE9238, 0xFF96591B, 0xFF45270A, 0xFFFFEEDB),
)

private fun hue(c: Color) = FloatArray(3).also { ColorUtils.colorToHSL(c.toArgb(), it) }[0]
private fun Color.turn(d: Float): Color {
    val h = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), h)
    h[0] = (h[0] + d + 360f) % 360f
    return Color(ColorUtils.HSLToColor(h))
}
private fun Color.fog(k: Float) = luminance().let { l -> lerp(this, Color(ColorUtils.HSLToColor(floatArrayOf(215f, .08f, .15f + .8f * kotlin.math.sqrt(l)))), k) }

/**
 * The five seas, each leaning towards the theme colour the way Material harmonizes custom colours.
 * [fog] greys everything while the server is out of reach; [storm] marks the readings above their alert level.
 */
@Composable
fun seas(dark: Boolean, black: Boolean, fog: Boolean, storm: List<Boolean>): List<Sea> {
    val primary = MaterialTheme.colorScheme.primary
    return remember(primary, dark, black, fog, storm) {
        (if (dark) NIGHT else DAY).mapIndexed { i, a ->
            val c = a.map { Color(it) }
            // the last one is lit by the evening sun and stays amber: any redder and it looks like an alarm
            val lean = if (i == 4) 0f else ((hue(primary) - hue(c[2]) + 540f) % 360f - 180f).coerceIn(-12f, 12f)
            fun tone(k: Int) = c[k].turn(lean).let { if (fog) it.fog(.7f) else it }
            fun sky(k: Int) = tone(k).let { if (storm[i] && !fog) lerp(it, if (dark) Color(0xFF6B1A12) else Color(0xFFFF9C85), if (k == 0) .7f else .45f) else it }
            val deep = tone(4)
            Sea(if (black) Color.Black else sky(0), sky(1), tone(2), tone(3), deep, if (black) Color.Black else lerp(deep, Color.Black, .32f), c[5].turn(lean))
        }
    }
}

private val CALM = List(5) { false }

/** The sea of one of the five readings, for pages that have to do with it. */
@Composable
fun pageSea(i: Int): Sea {
    val cs = MaterialTheme.colorScheme
    return seas(cs.surface.luminance() < .3f, cs.background == Color.Black, false, CALM)[i]
}

/** Blue water under a red evening sky. */
@Composable
fun sunset(): Sea {
    val cs = MaterialTheme.colorScheme
    val black = cs.background == Color.Black
    val abyss = if (black) Color.Black else Color(0xFF0C2436)
    return if (cs.surface.luminance() < .3f) Sea(if (black) Color.Black else Color(0xFF1B0D20), Color(0xFF74353D), Color(0xFF3A86A8), Color(0xFF235C7C), Color(0xFF123248), abyss, Color(0xFFFFE9E0))
    else Sea(Color(0xFFFFB9A3), Color(0xFFFFEFC4), Color(0xFF3F93BD), Color(0xFF276D99), Color(0xFF184566), Color(0xFF0F2C45), Color(0xFF431A10))
}

/** A sea in the colour of the Material theme. */
@Composable
fun themeSea(): Sea {
    val cs = MaterialTheme.colorScheme
    val dark = cs.surface.luminance() < .3f
    val black = cs.background == Color.Black
    return remember(cs.primary, dark, black) {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(cs.primary.toArgb(), it) }
        // a grey wallpaper gives a grey sea
        val k = (hsl[1] / .3f).coerceIn(0f, 1f)
        /** Yellow and green look brighter than blue at the same lightness; [most] keeps white text readable on all of them. */
        fun c(s: Float, l: Float, most: Float = 1f): Color {
            var x = l
            while (true) { val r = Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], s * k, x))); if (r.luminance() <= most || x < .02f) return r; x -= .01f }
        }
        if (dark) Sea(if (black) Color.Black else c(.65f, .06f), c(.6f, .22f, .05f), c(.62f, .5f, .25f), c(.65f, .33f, .10f), c(.66f, .17f, .035f), if (black) Color.Black else c(.66f, .11f, .015f), c(.9f, .94f))
        else Sea(c(.95f, .86f), lerp(c(.8f, .94f), Color(0xFFFFF1DC), .7f), c(.74f, .54f, .30f), c(.76f, .43f, .14f), c(.8f, .29f, .06f), c(.8f, .18f, .025f), c(.75f, .15f, .02f))
    }
}

/** Buttons, switches and cards of a page take their Material colours from its sea. */
@Composable
fun SeaTheme(sea: Sea, dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(rememberDynamicColorScheme(sea.surface, dark, false), typography = MaterialTheme.typography, content = content)

/** Where the sun stands on each page, clear of the text there. */
private val SUN = floatArrayOf(.64f, .64f, .64f, .92f, .64f)

/** The backdrop of a whole page. [place] runs through [seas] while pages are swiped, [below] is where the sun may rise. */
@Composable
fun Sky(seas: List<Sea>, place: () -> Float, moving: Boolean, below: Dp, modifier: Modifier, fog: Boolean = false, noon: Float? = null) {
    val dark = seas[0].night
    val drift = if (moving) rememberInfiniteTransition(label = "sky").animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "drift") else null
    val stars = remember { Random(7).let { r -> List(52) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } } }
    Canvas(modifier) {
        val at = place().coerceIn(0f, seas.lastIndex.toFloat())
        val i = at.toInt()
        val j = (i + 1).coerceAtMost(seas.lastIndex)
        val f = at - i
        fun mix(c: (Sea) -> Color) = lerp(c(seas[i]), c(seas[j]), f)
        val low = mix { it.skyLow }
        val t = drift?.value ?: .3f
        val top = below.toPx()
        drawRect(Brush.verticalGradient(listOf(mix { it.skyTop }, low), 0f, top + 190.dp.toPx()))
        if (dark) stars.forEachIndexed { k, (x, y, z) ->
            drawCircle(Color.White, (.6f + z * 1.1f) * density, Offset(x * size.width, y * (top + 190.dp.toPx())), alpha = (.35f + .4f * z) * (.7f + .3f * sin(2 * PI * (t * 30 + k * .37f)).toFloat()))
        }
        val sun = Offset(size.width * (noon ?: (SUN[i] + (SUN[j] - SUN[i]) * f)), top + 56.dp.toPx())
        val r = 25.dp.toPx()
        val light = if (fog) (if (dark) Color(0xFF8D949C) else Color(0xFFF7F8F6)) else if (dark) Color(0xFFF6EFD2) else Color(0xFFFFCE54)
        if (!fog) drawCircle(Brush.radialGradient(listOf(light.copy(alpha = if (dark) .28f else .6f), light.copy(alpha = 0f)), sun, r * 3), r * 3, sun)
        if (dark) {
            fun disc(o: Offset) = Path().apply { addOval(Rect(o, r)) }
            drawPath(Path.combine(PathOperation.Difference, disc(sun), disc(sun + Offset(-r * .55f, -r * .3f))), light)
        } else {
            drawCircle(light, r, sun)
            for ((x0, y, k) in CLOUDS) {
                val span = size.width + 180.dp.toPx()
                cloud(Offset((x0 * span + t * span * (if (k > 1f) 1f else 2f)) % span - 90.dp.toPx(), top + y.dp.toPx()), k * density, Color.White.copy(alpha = .78f))
            }
        }
    }
}

private val CLOUDS = listOf(Triple(.30f, 44f, .8f), Triple(.72f, 96f, 1.15f), Triple(.98f, 30f, .62f))

private fun DrawScope.cloud(at: Offset, u: Float, c: Color) {
    val p = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(at.x - 34 * u, at.y - 8 * u, at.x + 34 * u, at.y + 10 * u, androidx.compose.ui.geometry.CornerRadius(9 * u)))
    }
    val puffs = Path().apply { addOval(Rect(at + Offset(-10 * u, -8 * u), 13 * u)); addOval(Rect(at + Offset(11 * u, -5 * u), 10 * u)) }
    drawPath(Path.combine(PathOperation.Union, p, puffs), c)
}

/** Fills the water under [line] down to [floor]; two contours below the surface give it depth. */
fun DrawScope.water(line: Path, left: Float, right: Float, top: Float, floor: Float, sea: Sea) {
    val body = Path().apply { addPath(line); lineTo(right, floor + 60.dp.toPx()); lineTo(left, floor + 60.dp.toPx()); close() }
    clipRect(left, -size.height, right, floor) {
        drawPath(body, Brush.verticalGradient(listOf(sea.surface, sea.mid, sea.deep), top, floor))
        body.translate(Offset(0f, 14.dp.toPx())); drawPath(body, Brush.verticalGradient(listOf(sea.mid.copy(alpha = .55f), sea.deep.copy(alpha = .4f)), top, floor))
        body.translate(Offset(0f, 26.dp.toPx())); drawPath(body, Brush.verticalGradient(listOf(sea.deep.copy(alpha = .5f), sea.deep), top, floor))
    }
    drawPath(line, sea.foam, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
}

/** Life between the cards: bubbles, a few fish, and weed on the sea bed. */
fun DrawScope.depths(from: Float, t: Float, sea: Sea) {
    val h = size.height - from
    if (h <= 0) return
    drawRect(Brush.verticalGradient(listOf(sea.deep, sea.abyss), from, size.height), Offset(0f, from), Size(size.width, h))
    for (k in 0 until 14) {
        val a = (k * .618f) % 1f
        val y = 1f - (a + t * (1 + k % 3)) % 1f
        val x = if (k % 2 == 0) (k * .137f) % .06f else 1f - (k * .173f) % .06f
        val r = (1.6f + k % 4) * density
        drawCircle(sea.foam, r, Offset(size.width * (if (k % 5 == 0) (k * .29f) % 1f else x) + 3 * density * sin(2 * PI * (t * 9 + a)).toFloat(), from + h * y), alpha = .35f, style = Stroke(1.2f * density))
    }
    val span = size.width + 120 * density
    FISH.forEachIndexed { k, c ->
        val way = if (k % 2 == 0) 1f else -1f
        val x = (k * .37f + t * (1 + k % 2)) % 1f * span - 60 * density
        val y = from + h * (.2f + .19f * k) + 5 * density * sin(2 * PI * (t * 14 + k * .3f)).toFloat()
        fish(Offset(if (way > 0) x else size.width - x, y), (1f - .13f * k) * density, way, lerp(c, sea.deep, if (sea.night) .45f else .25f), t * 60)
    }
    // weed and the dunes behind the cards
    val floor = size.height - 26 * density
    if (floor < from) return
    val weed = lerp(Color(0xFF37B27A), sea.abyss, if (sea.night) .6f else .35f)
    for ((x, n) in WEED) for (k in 0 until n) {
        val tall = (34 + (k * 17) % 26) * density
        val foot = Offset(size.width * x + k * 8 * density, floor + 20 * density)
        val sway = 7 * density * sin(2 * PI * (t * 16 + k * .21f + x)).toFloat()
        drawPath(Path().apply { moveTo(foot.x, foot.y); cubicTo(foot.x - sway, foot.y - tall * .4f, foot.x + sway * 1.6f, foot.y - tall * .7f, foot.x + sway, foot.y - tall) }, weed, style = Stroke(4 * density, cap = StrokeCap.Round))
    }
    dune(26 * density, .2f, lerp(sea.sand, sea.abyss, .5f))
}

private val FISH = listOf(Color(0xFFFF8A5C), Color(0xFFFFD166), Color(0xFFE8F1FF), Color(0xFFFF6F91))
private val WEED = listOf(.05f to 4, .83f to 5)

/** Sand along the bottom edge, [tall] pixels high. The cards sink behind it. */
fun DrawScope.dune(tall: Float, shift: Float, c: Color) {
    val y = size.height - tall
    val a = 5 * density
    drawPath(Path().apply {
        moveTo(0f, y + a * sin(2 * PI * shift).toFloat())
        val n = 24
        for (i in 1..n) lineTo(size.width * i / n, y + a * sin(2 * PI * (shift + i * 1.7f / n)).toFloat())
        lineTo(size.width, size.height); lineTo(0f, size.height); close()
    }, c)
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
private val FEATHER = Color(0xFF15181C)

/** The bird from the shoulders up; [Offset.Zero] is where it sits, one unit is [u] pixels. */
fun DrawScope.bird(u: Float, night: Boolean) = withTransform({ scale(.36f * u, .36f * u, Offset.Zero); translate(-57f, -102f) }) {
    clipRect(8f, 20f, 112f, 90f) {
        if (night) drawPath(HEAD, Color.White.copy(alpha = .55f), style = Stroke(5f))
        // eyes and beak are holes in the head
        drawCircle(Color.White, 9f, Offset(38.5f, 66f)); drawCircle(Color.White, 10.4f, Offset(67.5f, 65f)); drawOval(Color(0xFFFF9F1C), Offset(45.6f, 71.4f), Size(15.4f, 11.8f))
        drawPath(HEAD, FEATHER)
        drawPath(PUPILS, FEATHER)
    }
}

/** The skiff with its bird. [at] is where the water meets the hull, [flap] runs from 0 to 1 and moves the pennant. */
fun DrawScope.skiff(at: Offset, tilt: Float, flap: Float, hull: Color, night: Boolean, size: Float = 1f, bird: Boolean = true) {
    val u = 1.3f.dp.toPx() * size
    withTransform({ translate(at.x, at.y); rotate(tilt, Offset.Zero) }) {
        // pennant at the stern
        drawLine(Color(0xFFF7E9D0), Offset(-17 * u, -5 * u), Offset(-17 * u, -27 * u), 1.4f * u, StrokeCap.Round)
        val w = 2.2f * u * sin(2 * PI * flap).toFloat()
        drawPath(Path().apply { moveTo(-17 * u, -27 * u); quadraticTo(-23 * u, -27 * u + w, -29 * u, -23.5f * u); quadraticTo(-23 * u, -20 * u + w, -17 * u, -19.5f * u); close() }, if (bird) Color(0xFFFFB627) else Color(0xFFC62828))
        if (bird) bird(u, night)
        drawPath(Path().apply { moveTo(-21 * u, -5 * u); lineTo(21 * u, -5 * u); quadraticTo(18 * u, 8 * u, 9 * u, 8 * u); lineTo(-9 * u, 8 * u); quadraticTo(-18 * u, 8 * u, -21 * u, -5 * u); close() }, hull)
        drawLine(Color.White, Offset(-20.6f * u, -4.4f * u), Offset(20.6f * u, -4.4f * u), 2.2f * u, StrokeCap.Round)
    }
}
