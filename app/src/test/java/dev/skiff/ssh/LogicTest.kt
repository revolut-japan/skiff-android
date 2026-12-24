package dev.skiff.ssh

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class LogicTest {
    private fun Term.rowText(y: Int) = screen[y].text().trimEnd()

    @Test fun printsAndWraps() {
        val t = Term(5, 3); t.feed("abcdefg")
        assertEquals("abcde", t.rowText(0)); assertEquals("fg", t.rowText(1)); assertEquals(2, t.cx)
    }
    @Test fun lastColumnDoesNotWrapEarly() { val t = Term(5, 3); t.feed("abcde\r\nx"); assertEquals("x", t.rowText(1)) }
    @Test fun chineseIsDoubleWidthAcrossChunks() {
        val t = Term(10, 2)
        val b = "中文a".toByteArray()
        for (x in b) t.feed(byteArrayOf(x), 1)
        assertEquals("中文a", t.rowText(0)); assertEquals(5, t.cx)
        t.feed("\r\u001b[Cx")
        assertEquals(" x文a", t.rowText(0))
    }
    @Test fun wideCharWrapsWhole() { val t = Term(3, 2); t.feed("ab中"); assertEquals("ab", t.rowText(0)); assertEquals("中", t.rowText(1)) }
    @Test fun scrollbackAndRegion() {
        val t = Term(10, 3); t.feed("1\r\n2\r\n3\r\n4")
        assertEquals(1, t.history.size); assertEquals("1", t.line(0)!!.text().trim()); assertEquals("4", t.rowText(2))
        t.feed("\u001b[2;3r\u001b[3;1H\n")
        assertEquals("2", t.rowText(0)); assertEquals("4", t.rowText(1)); assertEquals("", t.rowText(2)); assertEquals(1, t.history.size)
    }
    @Test fun altScreenRestores() {
        val t = Term(10, 3); t.feed("shell\u001b[?1049h\u001b[2J\u001b[Hvim")
        assertTrue(t.isAlt); assertEquals("vim", t.rowText(0))
        t.feed("\u001b[?1049l!"); assertEquals("shell!", t.rowText(0))
    }
    @Test fun sgrColours() {
        val t = Term(20, 2)
        t.feed("\u001b[1;31ma\u001b[0;38;5;200mb\u001b[38;2;1;2;3mc\u001b[38:2::4:5:6md\u001b[me")
        fun fg(x: Int) = (t.screen[0].st[x] and Term.COLOR_MASK).toInt()
        assertEquals(2, fg(0)); assertTrue(t.screen[0].st[0] and Term.BOLD != 0L)
        assertEquals(201, fg(1)); assertEquals((1 shl 24) or 0x010203, fg(2)); assertEquals((1 shl 24) or 0x040506, fg(3)); assertEquals(0, fg(4))
    }
    @Test fun insertDeleteAndErase() {
        val t = Term(10, 4); t.feed("abcdef\u001b[1;3H\u001b[2P"); assertEquals("abef", t.rowText(0))
        t.feed("\u001b[2@"); assertEquals("ab  ef", t.rowText(0))
        t.feed("\u001b[K"); assertEquals("ab", t.rowText(0))
        t.feed("\u001b[2;1Hx\u001b[1;1H\u001b[L"); assertEquals("ab", t.rowText(1))
        t.feed("\u001b[M"); assertEquals("ab", t.rowText(0)); assertEquals(0, t.history.size)
    }
    @Test fun repliesAndTitle() {
        val r = StringBuilder(); val t = Term(10, 4) { r.append(it) }
        t.feed("\u001b]0;hi\u0007\u001b[2;3H\u001b[6n"); assertEquals("\u001b[2;3R", r.toString()); assertEquals("hi", t.title)
        t.feed("\u001b]2;yo\u001b\\z"); assertEquals("yo", t.title); assertEquals("  z", t.rowText(1))
    }
    @Test fun resizeKeepsContent() {
        val t = Term(10, 4); t.feed("1\r\n2\r\n3\r\n4")
        t.resize(8, 2); assertEquals("4", t.rowText(1)); assertEquals(1, t.cy)
        t.resize(8, 4); assertEquals("1", t.rowText(0)); assertEquals(3, t.cy)
        t.feed("\u001b[?1049h"); t.resize(8, 2); t.feed("\u001b[?1049l"); assertEquals("4", t.rowText(1)); assertEquals(1, t.cy)
    }
    @Test fun survivesGarbage() {
        val rnd = java.util.Random(7); val t = Term(20, 6)
        repeat(3000) {
            val b = ByteArray(200) { i -> if (rnd.nextInt(6) == 0) "\u001b[;?0123456789HJKLMPXSTrhlm@#]()\u000e".random().code.toByte() else rnd.nextInt(256).toByte() }
            t.feed(b, b.size)
            if (it % 10 == 0) t.resize(2 + rnd.nextInt(60), 2 + rnd.nextInt(30))
            assertTrue(t.cx in 0 until t.cols && t.cy in 0 until t.rows)
        }
        for (i in 0 until t.totalLines) t.line(i)!!.text()
    }

    @Test fun lens() {
        fun f(s: String) = Lens.find(s).map { it.kind to it.value }
        assertEquals(listOf(Kind.PERM to "-rw-r--r--"), f("-rw-r--r-- 1 root root 12 Dec 1 12:30 main.py"))
        assertEquals(listOf(Kind.IP to "10.0.0.1"), f("inet 10.0.0.1/24 up 12:30:45"))
        assertEquals(listOf(Kind.URL to "https://a.com/x?y=1"), f("see https://a.com/x?y=1."))
        assertEquals(listOf(Kind.DOMAIN to "www.example.com"), f("PING www.example.com ok"))
        assertEquals(listOf(Kind.IP to "2001:db8::1"), f("addr 2001:db8::1 dev eth0"))
        assertTrue(f("version 1.2.3.4.5 nginx.service file.tar.gz 999.1.1.1").isEmpty())
    }
    @Test fun perms() {
        assertEquals("644", Perm.octal("-rw-r--r--")); assertEquals("4755", Perm.octal("-rwsr-xr-x")); assertEquals("1777", Perm.octal("drwxrwxrwt"))
        assertEquals("rwsr-xr-x", Perm.symbolic("4755")); assertEquals("rwxrwxrwt", Perm.symbolic("1777")); assertNull(Perm.symbolic("9"))
    }
    @Test fun subnet() {
        val r = Subnet.calc("192.168.1.130/26")!!.map { it.second }
        assertEquals("192.168.1.128/26", r[0]); assertEquals("192.168.1.191", r[3]); assertEquals("62", r[5])
        assertEquals("4294967294", Subnet.calc("1.1.1.1/0")!![5].second); assertNull(Subnet.calc("300.1.1.1/8"))
    }
    @Test fun cron() {
        val t = LocalDateTime.of(2026, 12, 23, 10, 2)
        assertEquals(LocalDateTime.of(2026, 12, 23, 10, 5), Cron.parse("*/5 * * * *")!!.next(t, 1)[0])
        assertEquals(LocalDateTime.of(2028, 2, 29, 0, 0), Cron.parse("0 0 29 2 *")!!.next(t, 1)[0])
        assertEquals(LocalDateTime.of(2026, 12, 27, 0, 0), Cron.parse("0 0 1 * 7")!!.next(t, 1)[0])
        assertNull(Cron.parse("60 * * * *")); assertNull(Cron.parse("* * * *")); assertTrue(Cron.parse("0 0 31 2 *")!!.next(t, 1).isEmpty())
    }
    @Test fun metrics() {
        fun out(u: Int, idle: Int, rx: Int) = """
            @stat
            cpu  $u 0 0 $idle 0 0 0 0 0 0
            @mem
            MemTotal:        1000 kB
            MemAvailable:     250 kB
            @load
            0.10 0.20 0.30 1/100 1234
            @up
            90000.12 1.0
            @net
            Inter-|   Receive
             face |bytes
              eth0:$rx 0 0 0 0 0 0 0 500 0 0 0 0 0 0 0
                lo: 99 0 0 0 0 0 0 0 99 0 0 0 0 0 0 0
            @disk
            Filesystem 1024-blocks Used Available Capacity Mounted on
            /dev/vda1 1000 400 400 50% /
            tmpfs 1000 0 1000 0% /run
            @ps
            PID USER %CPU %MEM RSS COMMAND
            1 root 0.5 1.0 12000 systemd
            7 skiff 0.4 0.0 900 ps
            @pm
            42 mysql 0.1 40.0 400000 mysqld server
            1 root 0.5 1.0 12000 systemd
            @end
        """.trimIndent()
        val a = Probe.parse(out(100, 100, 1000), null, 0)
        val m = Probe.parse(out(175, 125, 3000), a, 2_000_000_000).metrics
        assertEquals(75f, m.cpu, .01f); assertEquals(75f, m.mem, .01f); assertEquals(50f, m.disk, .01f)
        assertEquals(1000.0, m.rxRate, .01); assertEquals(1, m.nics.size); assertEquals(1, m.mounts.size); assertEquals(listOf("systemd"), m.procs.map { it.name })
        assertEquals(listOf("mysqld server", "systemd"), m.memProcs.map { it.name }); assertEquals(400000L, m.memProcs[0].rssKb)
    }
    @Test fun historyBreaksWhereSamplesAreMissing() {
        fun p(sec: Int) = Point(0f, 0f, 0f, 0f, 0f, sec * 1000L)
        fun sizes(interval: Int, vararg sec: Int) = runs(sec.map(::p), interval).map { it.size }
        assertEquals(listOf(5), sizes(3, 0, 3, 6, 9, 12))
        // an outage of one minute, and one single sample between two of them
        assertEquals(listOf(3, 1, 2), sizes(3, 0, 3, 6, 66, 500, 503))
        // a slow interval is not an outage
        assertEquals(listOf(3), sizes(300, 0, 300, 600))
        assertEquals(emptyList<Int>(), sizes(3))
    }
    @Test fun scales() {
        assertEquals(1024f, roundRate(0f), 0f); assertEquals(2048f, roundRate(1500f), 0f)
        assertEquals(1024f * 1024, roundRate(700f * 1024), 0f); assertEquals(5f * 1024 * 1024, roundRate(3f * 1024 * 1024), 0f)
        assertEquals(listOf("0B", "999B", "1.0K", "12K", "1.5M"), listOf(0.0, 999.0, 1024.0, 12_300.0, 1.5 * 1024 * 1024).map(::brief))
        assertEquals(listOf("0%", "3.4%", "10%", "46%", "100%"), listOf(0f, 3.41f, 9.96f, 46.2f, 100f).map(::percent))
    }
    @Test fun backupRoundTrip() {
        val d = AppData(servers = listOf(Server(name = "甲", password = "秘密")))
        val b = Backup.seal(d, "correct horse")
        assertEquals(d, Backup.open(b, "correct horse"))
        assertThrows(javax.crypto.AEADBadTagException::class.java) { Backup.open(b, "wrong") }
        assertFalse(String(b, Charsets.ISO_8859_1).contains("password"))
    }

    private fun keygen(vararg a: String): ByteArray {
        val d = java.nio.file.Files.createTempDirectory("k").toFile(); val f = java.io.File(d, "id")
        val p = ProcessBuilder(listOf("ssh-keygen", "-q", "-f", f.path) + a).redirectErrorStream(true).start()
        assertEquals(p.inputStream.bufferedReader().readText(), 0, p.waitFor())
        val pub = java.io.File(d, "id.pub").readText().split(' ')[1]
        return f.readBytes().also { last = pub; lastFile = f }
    }
    private var last = ""
    private var lastFile = java.io.File("")

    @Test fun readsCommonKeyFiles() {
        for (a in listOf(
            arrayOf("-t", "ed25519", "-N", ""), arrayOf("-t", "rsa", "-b", "2048", "-N", ""), arrayOf("-t", "rsa", "-b", "2048", "-m", "PEM", "-N", ""),
            arrayOf("-t", "ecdsa", "-N", ""), arrayOf("-t", "rsa", "-b", "2048", "-m", "PKCS8", "-N", ""),
        )) {
            val k = Keys.parse("k", keygen(*a), "")
            assertEquals(a.joinToString(" "), last, k.publicKey.split(' ')[1]); assertTrue(k.fingerprint.startsWith("SHA256:"))
        }
        assertThrows(IllegalArgumentException::class.java) { Keys.parse("k", java.io.File(lastFile.path + ".pub").readBytes(), "") }
        assertThrows(IllegalArgumentException::class.java) { Keys.parse("k", "hello".toByteArray(), "") }
        assertThrows(IllegalArgumentException::class.java) { Keys.parse("k", ByteArray(0), "") }
    }
    @Test fun protectedKeysAskForPassphrase() {
        for (a in listOf(arrayOf("-t", "ed25519"), arrayOf("-t", "rsa", "-b", "2048", "-m", "PEM"))) {
            val b = keygen(*a, "-N", "s3cret")
            assertFalse(assertThrows(NeedPassphrase::class.java) { Keys.parse("k", b, "") }.wrong)
            assertTrue(assertThrows(NeedPassphrase::class.java) { Keys.parse("k", b, "nope") }.wrong)
            assertEquals(last, Keys.parse("k", b, "s3cret").publicKey.split(' ')[1])
        }
    }
    @Test fun readsPutty() {
        org.junit.Assume.assumeTrue(java.io.File("/usr/bin/puttygen").exists())
        keygen("-t", "ed25519", "-N", "")
        for (v in listOf("2", "3")) {
            val o = java.io.File(lastFile.path + v + ".ppk")
            assertEquals(0, ProcessBuilder("puttygen", lastFile.path, "-O", "private", "--ppk-param", "version=$v", "-o", o.path).start().waitFor())
            assertEquals("ppk $v", last, Keys.parse("k", o.readBytes(), "").publicKey.split(' ')[1])
        }
    }
    @Test fun generatedKeysLoadAgain() {
        for (rsa in listOf(false, true)) { val k = Keys.generate("手机 a'b", rsa); assertEquals(k.fingerprint, Keys.parse("x", k.privateKey.toByteArray(), "").fingerprint); assertFalse("'" in k.publicKey) }
    }
    @Test fun oldInlineKeysMoveToTheKeyList() {
        val pem = String(keygen("-t", "ed25519", "-N", ""))
        val d = Keys.migrate(AppData(servers = listOf(Server(id = "1", name = "a", privateKey = pem), Server(id = "2", name = "b", privateKey = pem), Server(id = "3", privateKey = "broken"))))
        assertEquals(1, d.keys.size); assertEquals(d.keys[0].id, d.servers[0].keyId); assertEquals(d.keys[0].id, d.servers[1].keyId); assertEquals("", d.servers[0].privateKey)
        assertEquals("broken", d.servers[2].privateKey)
    }
    @Test fun pastedTargets() {
        fun f(t: String) = parseTarget(t, Server())?.let { "${it.user}@${it.host}:${it.port}" }
        assertEquals("root@1.2.3.4:2200", f("ssh -p 2200 root@1.2.3.4")); assertEquals("bob@h.example:22", f("ssh -i ~/.ssh/id bob@h.example")); assertEquals("amy@h:23", f("ssh h -l amy -p23"))
        assertEquals("u@h.io:2022", f("ssh://u@h.io:2022/")); assertEquals("u@1.1.1.1:222", f("u@1.1.1.1:222")); assertEquals("u@2001:db8::1:22", f("u@2001:db8::1"))
        assertNull(f("example.com")); assertNull(f("ssh -p 22"))
    }

    @Test fun upgradeKeepsLaterChoices() {
        val old = AppData(version = 1, settings = Settings(palette = "dynamic"))
        assertEquals(SEEDS[0], Store.upgrade(old).settings.palette)
        assertEquals("FF123456", Store.upgrade(old.copy(settings = Settings(palette = "FF123456"))).settings.palette)
        // a later choice of the wallpaper colours is respected
        assertEquals("dynamic", Store.upgrade(old.copy(version = 2)).settings.palette)
        // 1.3 replaces the red default, but not a red that was chosen afterwards
        val red = Settings(palette = "FF9C4032")
        assertEquals(SEEDS[0], Store.upgrade(old.copy(version = 2, settings = red)).settings.palette)
        assertEquals("FF9C4032", Store.upgrade(old.copy(version = 3, settings = red)).settings.palette)
    }
}
