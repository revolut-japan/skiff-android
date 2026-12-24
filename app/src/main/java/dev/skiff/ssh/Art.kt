package dev.skiff.ssh

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import android.view.HapticFeedbackConstants

/** Paint for hulls. A server keeps its colour everywhere, so that it is recognised at a glance. */
private val PAINT = longArrayOf(0xFFE4572E, 0xFFF2A541, 0xFF2E9E6B, 0xFF2F80ED, 0xFF8E5BD6, 0xFFD6457A, 0xFF17A2A2, 0xFFB5482F, 0xFF5B6EE1, 0xFF7A9E2E)

fun artColor(key: String) = Color(PAINT[Math.floorMod(key.hashCode(), PAINT.size)])

/** Readable text colour on top of any of these. */
fun Color.ink() = if (luminance() > .36f) Color(0xFF2B1A14) else Color.White

/** A tool as a ring buoy; the ring turns when it is touched. */
@Composable
fun Buoy(t: ToolDef, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    val p = held(src)
    val turn by animateFloatAsState(if (p) 45f else 0f, Motion.fast(), label = "turn")
    val size by animateFloatAsState(if (p) .9f else 1f, Motion.fast(), label = "size")
    val view = LocalView.current
    val dark = themeIsDark()
    Column(modifier.clickable(src, null) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); Nav.push(Screen.Tool(t.key)) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(70.dp).graphicsLayer { scaleX = size; scaleY = size }, Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) { buoy(t.color, turn) }
            Icon(t.icon, null, Modifier.size(25.dp), tint = if (dark) lerp(t.color, Color.White, .5f) else lerp(t.color, Color.Black, .25f))
        }
        Text(t.title, Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp), color = LocalContentColor.current, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
