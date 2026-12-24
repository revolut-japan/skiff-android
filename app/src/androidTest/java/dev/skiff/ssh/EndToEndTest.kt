package dev.skiff.ssh

import android.app.NotificationManager
import android.content.Intent
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.Socket

/** Needs a real sshd on the host; see .github/workflows/build.yml. */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val ctx = ins.targetContext
    private val ui = UiDevice.getInstance(ins)
    private var shot = 0

    private fun snap(name: String) { Thread.sleep(1200); ui.takeScreenshot(File(ctx.getExternalFilesDir(null), "%02d-%s.png".format(++shot, name))) }
    /** The emulator's own launcher sometimes hangs and covers everything with a dialog. */
    private fun unblock() { ui.findObject(By.res("android", "aerr_wait"))?.let { runCatching { it.click() }; Thread.sleep(800) } }
    /** The test framework caches the screen, and a flood of live updates can leave it with an old picture. */
    private fun find(by: androidx.test.uiautomator.BySelector, ms: Long): androidx.test.uiautomator.UiObject2? {
        unblock()
        val end = System.currentTimeMillis() + ms
        while (true) {
            ui.wait(Until.findObject(by), minOf(1000L, ms))?.let { return it }
            if (System.currentTimeMillis() >= end) return null
            if (android.os.Build.VERSION.SDK_INT >= 34) ins.uiAutomation.clearCache()
        }
    }
    private fun text(t: String, ms: Long = 20_000) = find(By.textContains(t), ms) ?: run { snap("missing"); throw AssertionError("not on screen: $t") }
    private fun desc(t: String, ms: Long = 20_000) = find(By.desc(t), ms) ?: run { snap("missing"); throw AssertionError("not on screen: $t") }
    /** Live updates can recycle a node between finding and clicking it. */
    private fun tap(find: () -> androidx.test.uiautomator.UiObject2) {
        repeat(5) { try { find().click(); return } catch (e: androidx.test.uiautomator.StaleObjectException) { Thread.sleep(300) } }
        throw AssertionError("node kept going stale")
    }
    /** The same name also appears in the floating bar at the bottom. */
    private fun tapTop(t: String) { text(t); tap { ui.findObjects(By.textContains(t)).minByOrNull { it.visibleBounds.top } ?: text(t) } }
    private fun until(what: String, ms: Long = 40_000, f: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!f()) { if (System.currentTimeMillis() > end) { snap("timeout"); throw AssertionError("timed out: $what") }; Thread.sleep(300) }
    }
    /** One of the five readings on top of a server's page. */
    private fun tapReading(t: String) { ui.wait(Until.findObject(By.text(t)), 5000); tap { ui.findObjects(By.text(t)).minByOrNull { it.visibleBounds.top } ?: text(t) }; Thread.sleep(900) }
    /** Slides a finger sideways and keeps it down while [then] looks at the screen. */
    private fun hold(from: Float, y: Float, to: Float, then: () -> Unit) {
        val start = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) = android.view.MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action, x, y, 0).let {
            it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; ins.uiAutomation.injectInputEvent(it, true); it.recycle()
        }
        send(android.view.MotionEvent.ACTION_DOWN, from)
        try { for (i in 1..24) { Thread.sleep(16); send(android.view.MotionEvent.ACTION_MOVE, from + (to - from) * i / 24) }; then() } finally { send(android.view.MotionEvent.ACTION_UP, to) }
    }
    private fun swipeUp() { ui.swipe(ui.displayWidth * 3 / 4, ui.displayHeight * 7 / 10, ui.displayWidth * 3 / 4, ui.displayHeight * 3 / 10, 20); Thread.sleep(700) }
    private fun screen() = Sessions.current!!.term.let { t -> synchronized(t) { (0 until t.totalLines).joinToString("\n") { t.line(it)!!.text() } } }

    @Test fun everything() {
        // live metrics keep the UI busy, so waiting for "idle" would only burn time
        Configurator.getInstance().waitForIdleTimeout = 300
        val pw = args.getString("pw")!!
        val key = String(Base64.decode(args.getString("key")!!, Base64.DEFAULT))
        val a = Server(id = "a", name = "测试服务器", host = "10.0.2.2", port = 2222, user = "skiff", password = pw, group = "CI")
        val b = Server(id = "b", name = "经跳板机", host = "127.0.0.1", port = 2222, user = "skiff", privateKey = key, bastionId = "a", group = "内网")
        Store.update { AppData(servers = listOf(a, b), settings = Settings(lang = "zh", theme = "light")) }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        // password login, and key login through the bastion
        until("both online", 90_000) { listOf("a", "b").all { Monitor.states.value[it]?.status == Status.ONLINE && Monitor.states.value[it]?.info != null } }
        Thread.sleep(8000)
        snap("dashboard")
        val m = Monitor.states.value["a"]!!.metrics!!
        assertTrue(m.memTotalKb > 0 && m.disk > 0 && m.procs.isNotEmpty() && m.nics.isNotEmpty())

        tapTop("测试服务器"); desc("CPU 告警线"); text("告警提醒"); Thread.sleep(6000); snap("server-cpu")
        // a process opens in place and shows its whole command line
        swipeUp(); val busy = Monitor.states.value["a"]!!.metrics!!.procs[0].name
        tap { text(busy) }
        text("已运行"); until("command line") { !ui.hasObject(By.textContains("已运行 …")) }; snap("server-process")
        swipeUp(); text("复制命令"); snap("server-process-2")
        for ((t, inside) in listOf("内存" to "已用", "磁盘" to "挂载点", "网络" to "网卡", "系统" to "处理器")) { tapReading(t); text(inside); snap("server-$t") }
        swipeUp(); text("出口检测"); snap("server-more")
        ui.pressBack(); text("我的服务器"); tapTop("测试服务器")

        tap { desc("Docker") }; text("skiff-web"); snap("docker")
        tap { text("日志") }; text("hello-log"); snap("logs")
        ui.pressBack(); text("skiff-web"); ui.pressBack()

        tap { desc("打开终端") }
        until("shell online") { Sessions.current?.status == Status.ONLINE }
        Thread.sleep(1500)
        ui.findObject(By.desc("terminal")).click(); Thread.sleep(1500)
        ui.executeShellCommand("input text echo%sresult-\$((6*7))"); ui.pressEnter()
        until("typed command") { "result-42" in screen() }
        Sessions.current!!.send("export PS1='$ '; clear; echo 你好，世界; ls -la --color=always / | head -12; echo 1.1.1.1 https://example.com\r")
        until("chinese") { "你好，世界" in screen() }
        snap("terminal")
        Sessions.current!!.send("top\r"); until("top") { "load average" in screen() }; snap("terminal-top"); Sessions.current!!.send("q")
        ui.pressBack(); Thread.sleep(800)
        ins.runOnMainSync { Sessions.close(Sessions.current!!); Nav.tab = 0 }

        // local forward reaches the container's web server
        val t = Tunnel(id = "t", name = "网页", serverId = "a", bindPort = 18080, destPort = 8088)
        Store.update { it.copy(tunnels = listOf(t)) }
        Tunnels.start(t); until("tunnel") { Tunnels.states.value["t"] == "" }
        val http = Socket("127.0.0.1", 18080).use { s -> s.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".toByteArray()); s.getInputStream().bufferedReader().readText() }
        assertTrue(http, "hello-page" in http)
        ins.runOnMainSync { Nav.push(Screen.TunnelList) }; text("运行中"); snap("tunnel"); ins.runOnMainSync { Nav.pop() }
        Tunnels.stop("t")

        // threshold alert
        Store.update { d -> d.copy(servers = d.servers.map { if (it.id == "a") it.copy(alert = AlertCfg(true, 99, 1, 99)) else it }) }
        until("alert") { ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag == "a:mem" } }
        // the heads-up banner lies over the first card for a few seconds
        snap("alert-banner"); Thread.sleep(8000)
        tapTop("测试服务器"); tap { desc("更多操作") }; tap { text("告警设置") }; text("启用告警"); snap("alert"); ui.pressBack()
        tapReading("内存"); text("超过告警线"); snap("above-limit")
        // another server opens at the same reading
        tap { desc("切换服务器") }; tap { text("经跳板机") }
        until("switched server") { Nav.stack.lastOrNull() == Screen.Detail("b", 1) }; text("已用"); snap("switched")
        ui.pressBack(); text("我的服务器")

        // a server that cannot be reached says why and offers to try again
        Store.update { it.copy(servers = it.servers + Server(id = "c", name = "关机的服务器", host = "10.0.2.2", port = 9, user = "skiff", password = "x")) }
        ins.runOnMainSync { Nav.push(Screen.Detail("c")) }; text("重新连接", 60_000); snap("offline")
        ins.runOnMainSync { Nav.stack.clear() }; Store.update { d -> d.copy(servers = d.servers.filter { it.id != "c" }) }

        // a different host key must be refused
        val real = Store.now.hostKeys.getValue(a.hostAlias)
        val fake = Store.now.hostKeys + (a.hostAlias to real.dropLast(6) + "AAAA" + real.takeLast(2))
        Store.update { it.copy(hostKeys = fake) }
        val e = runCatching { SshLink.open(a).close() }.exceptionOrNull()
        assertNotNull("changed host key accepted", e)
        assertTrue("$e", "指纹" in SshLink.explain(e!!))
        Store.update { it.copy(hostKeys = it.hostKeys + (a.hostAlias to real)) }
        val bad = runCatching { SshLink.open(a.copy(password = "nope")).close() }.exceptionOrNull()
        assertTrue("$bad", bad != null && "登录失败" in SshLink.explain(bad))

        ins.runOnMainSync { Nav.tab = 2 }; text("子网计算"); snap("tools"); swipeUp(); snap("tools-2")
        tap { text("Cron 生成") }; text("接下来"); snap("cron"); ui.pressBack()
        ins.runOnMainSync { Nav.tab = 3 }; text("主题配色"); snap("settings")
        Store.settings { it.copy(theme = "dark", palette = SEEDS[1]) }; ins.runOnMainSync { Nav.tab = 0 }; text("我的服务器"); snap("dashboard-dark-green")
        for ((i, t) in listOf(1 to "terminals", 2 to "tools", 3 to "settings")) { ins.runOnMainSync { Nav.tab = i }; Thread.sleep(900); snap("dark-$t") }
        for ((p, t) in listOf(Screen.Docker("a") to "docker", Screen.TunnelList to "tunnels", Screen.KeyList to "keys")) { ins.runOnMainSync { Nav.push(p) }; Thread.sleep(3000); snap("dark-$t"); ins.runOnMainSync { Nav.pop() } }
        ins.runOnMainSync { Nav.tab = 0 }
        Store.settings { it.copy(palette = SEEDS[3], amoled = true, lang = "en") }; text("My Servers"); snap("dashboard-amoled-purple-en")
        ins.runOnMainSync { Nav.push(Screen.Detail("a")) }; desc("CPU alert level"); snap("server-amoled-en")
        ins.runOnMainSync { Nav.push(Screen.Detail("b", 3)) }; text("Interfaces"); snap("server-amoled-network")
        ui.setOrientationLeft(); Thread.sleep(2500); snap("server-landscape"); ui.setOrientationNatural(); ui.unfreezeRotation(); Thread.sleep(1500)
        ins.runOnMainSync { Nav.stack.clear() }

        // data on disk must not contain the password
        Thread.sleep(500)
        val blob = String(File(ctx.filesDir, "data.bin").readBytes(), Charsets.ISO_8859_1)
        assertFalse(pw in blob)
    }

    private fun terminalView(): TerminalView {
        var v: TerminalView? = null
        fun walk(x: android.view.View) { if (x is TerminalView) v = x else if (x is android.view.ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i)) }
        ins.runOnMainSync { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).forEach { walk(it.window.decorView) } }
        return v ?: throw AssertionError("no terminal view")
    }

    @Test fun formInputMethodBackgroundAndLookups() {
        Configurator.getInstance().waitForIdleTimeout = 300
        shot = 20
        val pw = args.getString("pw")!!
        Store.update { AppData(settings = Settings(lang = "zh", theme = "light")) }
        ins.runOnMainSync { Nav.stack.clear(); Nav.tab = 0 }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        // add a server the way a user does
        text("还没有服务器"); snap("empty")
        tap { desc("添加服务器") }; text("主机")
        fun field(i: Int, v: String) { ui.wait(Until.findObjects(By.clazz("android.widget.EditText")), 5000)[i].text = v; Thread.sleep(300) }
        field(0, "表单服务器"); field(1, "10.0.2.2"); field(2, "2222"); field(3, "skiff"); field(4, pw)
        snap("form")
        repeat(4) { if (!ui.hasObject(By.text("测试连接"))) ui.swipe(ui.displayWidth / 2, ui.displayHeight / 2, ui.displayWidth / 2, ui.displayHeight / 6, 20) }
        tap { text("测试连接") }; text("连接成功"); snap("form-tested")
        Thread.sleep(1000); tap { text("保存") }
        until("saved server online") { Monitor.states.value.values.any { it.status == Status.ONLINE } }
        val s = Store.now.servers.single()
        assertEquals("表单服务器", s.name)

        // Chinese through the input connection an IME uses
        ins.runOnMainSync { Sessions.open(s); Nav.tab = 1 }
        until("shell") { Sessions.current?.status == Status.ONLINE }
        Thread.sleep(1500)
        val v = terminalView()
        ins.runOnMainSync {
            val ic = v.onCreateInputConnection(android.view.inputmethod.EditorInfo())
            ic.commitText("echo ", 1)
            ic.setComposingText("ni", 1); ic.setComposingText("ni'hao", 1); ic.commitText("你好输入法", 1)
            ic.finishComposingText()
        }
        until("composed text") { "echo 你好输入法" in screen() && "ni" !in screen().substringAfter("echo") }
        ins.runOnMainSync { v.onHit(Hit(Kind.IP, "1.1.1.1", 0, 7)) }
        text("相关命令"); snap("lens"); ui.pressBack()
        ins.runOnMainSync { v.onHit(Hit(Kind.DOMAIN, "example.com", 0, 11)) }
        tap { text("DNS") }; text("TTL"); snap("lens-dns"); ui.pressBack()
        ins.runOnMainSync { Sessions.close(Sessions.current!!); Nav.tab = 0 }

        assertTrue("A" in Net.dns("example.com"))
        val tls = Net.tls("example.com"); assertTrue(tls, "SAN" in tls)
        val who = Net.whois("www.example.com"); assertTrue(who.take(300), "example.com" in who.lowercase())

        // remote forward: the server reaches a socket listening on the phone
        java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            Thread { runCatching { srv.accept().use { it.getOutputStream().write("from-phone\n".toByteArray()) } } }.start()
            val t = Tunnel(id = "r", serverId = s.id, remote = true, bindPort = 18999, destPort = srv.localPort)
            Tunnels.start(t); until("remote tunnel") { Tunnels.states.value["r"] == "" }
            val l = SshLink.open(s)
            try { val o = l.exec("bash -c 'head -n1 </dev/tcp/127.0.0.1/18999'"); assertTrue(o, "from-phone" in o) } finally { l.close() }
            Tunnels.stop("r")
        }

        // background monitoring survives leaving the app and can be switched off again
        val nm = ctx.getSystemService(NotificationManager::class.java)
        Store.settings { it.copy(background = true) }
        until("foreground service") { nm.activeNotifications.any { it.id == 7 } }
        ui.pressHome(); Thread.sleep(6000)
        assertEquals(Status.ONLINE, Monitor.states.value[s.id]?.status)
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        text("我的服务器")
        Store.settings { it.copy(background = false) }
        until("service stopped") { nm.activeNotifications.none { it.id == 7 } }

        val d = Store.now
        assertEquals(d, Backup.open(Backup.seal(d, "12345678"), "12345678"))
        for (t in listOf("dns", "whois", "tls", "ip", "subnet", "regex", "base", "time", "perm", "linux", "c")) {
            ins.runOnMainSync { Nav.push(Screen.Tool(t)) }; desc("返回"); Thread.sleep(500)
            if (t == "regex" || t == "perm" || t == "linux") snap("tool-$t")
            ins.runOnMainSync { Nav.pop() }
        }
    }

    private fun open(data: AppData, tab: Int = 0) {
        Configurator.getInstance().waitForIdleTimeout = 300
        Store.update { data }
        ins.runOnMainSync { Nav.stack.clear(); Nav.tab = tab }
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Key file from storage through the real system picker, public key installation, and a password typed on demand. */
    @Test fun keysAndPrompts() {
        shot = 40
        val pw = args.getString("pw")!!
        val s = Server(id = "k", name = "密钥测试", host = "10.0.2.2", port = 2222, user = "skiff", password = pw)
        open(AppData(servers = listOf(s), settings = Settings(lang = "zh", theme = "light")))
        ins.runOnMainSync { Nav.push(Screen.KeyList) }
        text("还没有密钥"); snap("keys-empty")
        tap { text("导入文件") }
        if (ui.wait(Until.findObject(By.textContains("ci_key")), 6000) == null) {
            tap { desc("Show roots") }; Thread.sleep(800); tap { text("Downloads") }
        }
        tap { text("ci_key") }
        text("ssh-ed25519"); snap("keys-imported")
        val imported = Store.now.keys.single()
        SshLink.open(s.copy(password = "", keyId = imported.id)).close()

        val mine = Keys.save(Keys.generate("手机", false))
        text("手机")
        Keys.install(mine, s); Keys.install(mine, s)
        assertEquals(mine.id, Store.now.servers.single().keyId)
        val l = SshLink.open(s.copy(password = "", keyId = mine.id))
        try { assertEquals("1", l.exec("grep -c '${mine.publicKey.split(' ')[1]}' ~/.ssh/authorized_keys").trim()) } finally { l.close() }
        SshLink.open(s.copy(password = "", keyId = Keys.save(Keys.generate("rsa", true)).also { Keys.install(it, s) }.id)).close()
        snap("keys-list")

        // no stored password: the terminal asks, and monitoring picks the answer up
        Store.update { it.copy(servers = listOf(s.copy(password = "", keyId = null))) }
        ins.runOnMainSync { Nav.stack.clear(); Sessions.open(Store.now.servers.single()); Nav.tab = 1 }
        text("输入密码"); snap("ask-password")
        ui.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000).text = pw
        tap { ui.wait(Until.findObject(By.text("登录")), 5000) }
        until("prompted login") { Sessions.current?.status == Status.ONLINE }
        until("monitor uses it") { Monitor.states.value["k"]?.status == Status.ONLINE }
        assertEquals("", Store.now.servers.single().password)
        ins.runOnMainSync { Sessions.close(Sessions.current!!); Nav.tab = 0 }
        Ask.passwords.clear()

        // the form keeps its draft while the key list is open
        ins.runOnMainSync { Nav.push(Screen.Edit(null)) }; text("主机")
        ui.wait(Until.findObjects(By.clazz("android.widget.EditText")), 5000)[1].text = "ssh -p 2222 skiff@10.0.2.2"
        text("2222"); tap { text("密钥登录") }; text("导入密钥文件"); snap("form-key")
        ins.runOnMainSync { Nav.push(Screen.KeyList) }; text("安装到服务器"); ui.pressBack(); text("10.0.2.2")
        ins.runOnMainSync { Nav.stack.clear() }
    }

    /** Larger system type must not cut off any line; e2e.sh sets the font size. */
    @Test fun largeText() {
        shot = 50
        val a = Server(id = "a", name = "AWS-JP", host = "10.0.2.2", port = 2222, user = "skiff", password = args.getString("pw")!!, group = "生产")
        open(AppData(servers = listOf(a, a.copy(id = "b", name = "法兰克福 · 备份"), a.copy(id = "c", name = "新加坡 · 测试")), settings = Settings(lang = "zh", theme = "light")))
        until("online") { listOf("a", "b", "c").all { Monitor.states.value[it]?.let { s -> s.info != null && s.history.isNotEmpty() } == true } }
        Thread.sleep(1500); snap("large-home")
        val scale = ctx.resources.configuration.fontScale
        assertTrue("font size not applied: $scale", scale > 1.2f)
        // 16sp is the line height of this style; a clipped node reports only its visible part
        val line = 16 * scale * ctx.resources.displayMetrics.density
        for (t in listOf("内存 ", "磁盘 ", "已运行 ")) text(t).visibleBounds.let { assertTrue("$t is cut off: ${it.height()} < $line", it.height() >= line * .95f) }
        swipeUp(); snap("large-home-2"); swipeUp(); snap("large-home-3")
        ins.runOnMainSync { Nav.push(Screen.Detail("a")) }; desc("CPU 告警线"); snap("large-cpu")
        for ((t, inside) in listOf("内存" to "已用", "磁盘" to "挂载点", "网络" to "网卡", "系统" to "处理器")) {
            // the names above the readings stop growing at 1.15
            ui.findObjects(By.text(t)).minByOrNull { it.visibleBounds.top }!!.visibleBounds.let { assertTrue("$t is cut off: ${it.height()}", it.height() >= 16 * 1.15f * ctx.resources.displayMetrics.density * .95f) }
            tapReading(t); snap("large-$t"); swipeUp(); text(inside)
        }
        // the end of the longest page can be reached and is not covered by the buttons
        repeat(5) { swipeUp() }
        val end = text("出口检测").visibleBounds
        snap("large-end")
        assertTrue("last line is covered: $end", end.height() > line * 1.9f && end.bottom <= desc("打开终端").visibleBounds.top)
        ins.runOnMainSync { Nav.stack.clear(); Nav.tab = 2 }; Thread.sleep(500); snap("large-tools")
        ins.runOnMainSync { Nav.tab = 3 }; Thread.sleep(500); snap("large-settings")
        ins.runOnMainSync { Nav.tab = 0; Nav.push(Screen.Edit("a")) }; Thread.sleep(500); snap("large-form")
        ins.runOnMainSync { Nav.stack.clear() }
    }

    /** Slow walk through the animated controls; e2e.sh records the screen meanwhile. */
    @Test fun motionTour() {
        shot = 60
        val pw = args.getString("pw")!!
        val a = Server(id = "a", name = "东京 · 主站", host = "10.0.2.2", port = 2222, user = "skiff", password = pw, group = "生产")
        open(AppData(servers = listOf(a, a.copy(id = "b", name = "法兰克福 · 备份", group = "备份")), settings = Settings(lang = "zh", theme = "light", palette = args.getString("palette") ?: SEEDS[0])))
        until("online") { Monitor.states.value["a"]?.info != null && Monitor.states.value["b"]?.info != null }
        Thread.sleep(6000); snap("home")
        fun press(o: androidx.test.uiautomator.UiObject2, ms: Int = 350) { val c = o.visibleCenter; ui.swipe(c.x, c.y, c.x, c.y, ms / 5); Thread.sleep(500) }
        ui.swipe(ui.displayWidth / 4, ui.displayHeight * 7 / 10, ui.displayWidth / 4, ui.displayHeight / 4, 25); Thread.sleep(500); snap("home-scrolled")
        ui.swipe(ui.displayWidth / 4, ui.displayHeight * 4 / 10, ui.displayWidth / 4, ui.displayHeight * 6 / 10, 25); Thread.sleep(500); snap("home-back")
        repeat(3) { ui.swipe(ui.displayWidth / 4, ui.displayHeight * 3 / 10, ui.displayWidth / 4, ui.displayHeight * 8 / 10, 15) }
        for (t in listOf("终端", "工具", "首页")) { press(desc(t), 200); Thread.sleep(300); if (t != "首页") snap("tab-$t") }
        press(desc("设置"), 200); text("主题配色"); snap("tab-设置"); press(desc("首页"), 200); text("我的服务器"); Thread.sleep(800)
        tapTop("东京 · 主站"); desc("CPU 告警线"); Thread.sleep(600); snap("server")
        assertEquals("a", (Nav.stack.last() as Screen.Detail).id)
        // beside an open page the dock floats over the list only
        if (ui.displayWidth > 1500) assertTrue("the dock covers the page", desc("工具").visibleBounds.right <= desc("返回").visibleBounds.left)
        // reading the history with a finger must not turn the page
        val chart = (ui.wait(Until.findObject(By.descStartsWith("CPU 曲线")), 5000) ?: throw AssertionError("no chart")).visibleBounds
        hold(chart.left + chart.width() * .6f, chart.exactCenterY(), chart.left + chart.width() * .2f) {
            // "12:34:56  ·  40 秒前"
            find(By.text(java.util.regex.Pattern.compile("\\d\\d:\\d\\d:\\d\\d .*前")), 10_000) ?: run { snap("missing"); throw AssertionError("no reading under the finger") }; snap("reading")
        }
        desc("CPU 告警线").visibleBounds.let { r -> ui.swipe(r.centerX(), r.centerY(), r.centerX(), r.centerY() + r.height() * 3 / 2, 60) }
        until("flood mark") { Store.now.servers.first { it.id == "a" }.alert.let { it.enabled && it.cpu in 25..65 } }
        snap("flood-mark")
        // a real alert would cover the title in a moment
        Store.update { d -> d.copy(servers = d.servers.map { it.copy(alert = AlertCfg()) }) }
        // below the chart the pages turn with a swipe, and the server keeps its reading when switched
        ui.swipe(chart.right - 200, chart.bottom + 40, chart.left + 200, chart.bottom + 40, 20); desc("内存 告警线"); snap("memory")
        press(desc("切换服务器"), 200); snap("servers"); tap { ui.findObjects(By.textContains("法兰克福 · 备份")).maxByOrNull { it.visibleBounds.left } ?: text("法兰克福 · 备份") }
        until("switched server") { Nav.stack.lastOrNull() == Screen.Detail("b", 1) }; desc("内存 告警线"); snap("next-server")
        tap { desc("更多操作") }; Thread.sleep(400); snap("menu"); tap { text("删除") }; Thread.sleep(700); snap("delete"); tap { text("取消") }; Thread.sleep(400)
        press(desc("打开终端"), 200)
        until("shell") { Sessions.current?.status == Status.ONLINE }
        Thread.sleep(800); for (t in listOf("Esc", "Ctrl", "Ctrl", "Alt", "Alt")) press(text(t), 250)
        snap("shell")
        ins.runOnMainSync { Sessions.close(Sessions.current!!); Nav.tab = 0 }
        Thread.sleep(500)
    }
}
