package dev.skiff.ssh

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The submarine at the bottom ([Dock]) hides while reading downwards and returns on the way back up. */
object Chrome {
    var visible by mutableStateOf(true)
    val scroll = object : NestedScrollConnection {
        private var run = 0f
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y == 0f) return Offset.Zero
            if (consumed.y * run < 0) run = 0f
            run += consumed.y
            if (run < -70) visible = false else if (run > 40) visible = true
            return Offset.Zero
        }
    }
}

/** 1 while the dock is on screen, 0 when it has left. */
val LocalBar = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }
val LocalWide = staticCompositionLocalOf { false }

val screenInsets: WindowInsets @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)
@Composable fun topInset(): Dp = with(LocalDensity.current) { screenInsets.getTop(this).toDp() }
@Composable fun bottomInset(): Dp = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
/** Room that scrolling content leaves for the dock. */
@Composable fun barSpace(): Dp = bottomInset() + 104.dp

fun summary(st: ServerState): String {
    val m = st.metrics
    return when {
        st.status == Status.OFFLINE -> tr("离线", "Offline")
        m == null || st.status == Status.CONNECTING -> tr("连接中", "Connecting")
        else -> tr("内存 ${m.mem.toInt()}% · 磁盘 ${m.disk.toInt()}%", "RAM ${m.mem.toInt()}% · Disk ${m.disk.toInt()}%")
    }
}

@Composable
fun ServerMenu(s: Server, open: Boolean, inPage: Boolean = false, dismiss: () -> Unit) {
    @Composable
    fun row(icon: ImageVector, t: String, danger: Boolean = false, f: () -> Unit) {
        val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        DropdownMenuItem({ Text(t, color = c) }, { dismiss(); f() }, leadingIcon = { Icon(icon, null, tint = c) })
    }
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(22.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        // the page of a server has its own buttons for these two
        if (!inPage) {
            row(Icons.Default.Terminal, tr("打开终端", "Open terminal")) { Nav.terminal(s) }
            row(Icons.Default.ViewInAr, "Docker") { Nav.push(Screen.Docker(s.id)) }
        }
        row(Icons.Default.Refresh, tr("重新连接", "Reconnect")) { Monitor.retry(s.id) }
        row(Icons.Default.Notifications, tr("告警设置", "Alert settings")) { Nav.alertFor = s.id }
        row(Icons.Default.Edit, tr("编辑", "Edit")) { Nav.push(Screen.Edit(s.id)) }
        row(Icons.Default.Delete, tr("删除", "Delete"), true) { Nav.deleting = s.id }
    }
}
