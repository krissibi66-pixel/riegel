package app.riegel

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.time.LocalDateTime

/** Läuft auf dem virtuellen Handy. NFC gibt es dort nicht, darum wird der gelesene Schlüssel direkt übergeben. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class E2E {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val c: Context = ins.targetContext
    private val ui: UiAutomation = ins.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val key = Key("phone", "probe-schluessel")
    private lateinit var target: String

    private fun sh(cmd: String): String = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }
    private fun at(t: String) { Engine.offsetMs = Engine.epoch(LocalDateTime.parse(t)) - System.currentTimeMillis() }
    private fun top() = sh("dumpsys activity activities").lines().firstOrNull { "ResumedActivity" in it } ?: ""
    private fun until(what: String, ms: Long = 15000, ok: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (ok()) return; SystemClock.sleep(300) }
        shot("fehler"); fail("$what. Vorne: ${top()}")
    }
    private fun shot(n: String) {
        SystemClock.sleep(900)
        val b = ui.takeScreenshot() ?: return
        File(c.getExternalFilesDir(null), "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun open(cls: Class<*>, f: Intent.() -> Unit = {}) =
        ins.startActivitySync(Intent(c, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).apply(f))
    private fun launch(p: String) = sh("monkey -p $p -c android.intent.category.LAUNCHER 1")
    private fun home() = sh("input keyevent HOME")

    @Before fun fresh() {
        val pm = c.packageManager
        target = listOf("com.google.android.youtube", "com.android.chrome", "com.google.android.apps.photos", "com.android.camera2")
            .first { pm.getLaunchIntentForPackage(it) != null }
        sh("pm grant $target android.permission.POST_NOTIFICATIONS")
        home()
        Engine.offsetMs = 0; Mono.wallShift = 0
        cancelAlarm()
        Store(c).apply {
            clear(); put("role", "lock"); addKey(key); put("ready", true)
            put("secret", "ab".repeat(32)); put("since", 1L)
            put("lastNight", "2027-01-11")
            put("cfg", Apps.suggestOpen(c))
        }
        at("2027-01-12T21:10")
        if (!BlockerService.running) { sh("settings put secure enabled_accessibility_services null"); SystemClock.sleep(1500) }
        sh("settings put secure enabled_accessibility_services app.riegel/app.riegel.BlockerService")
        sh("settings put secure accessibility_enabled 1")
        until("Dienst startet") { BlockerService.running }
    }

    private fun alarmIntent() = PendingIntent.getBroadcast(c, 9, Intent("app.riegel.PROBE"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun am() = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private fun cancelAlarm() = am().cancel(alarmIntent())
    private fun setAlarm(t: String) { am().setAlarmClock(AlarmManager.AlarmClockInfo(Engine.epoch(LocalDateTime.parse(t)), null), alarmIntent()); SystemClock.sleep(500) }

    @Test fun a_nachtUndStreak() {
        assertFalse(Engine.state(c).locked)
        at("2027-01-12T23:59:30"); assertFalse(Engine.state(c).locked)
        at("2027-01-13T00:00:01"); assertTrue(Engine.state(c).locked)
        at("2027-01-13T06:59:30"); assertTrue(Engine.state(c).locked)
        at("2027-01-13T07:00:01"); assertFalse(Engine.state(c).auto); assertTrue("ohne Wecker ein freier Tag", Engine.state(c).hold)
        assertEquals(1L, Store(c).long("streak"))
        at("2027-01-16T12:00"); Engine.state(c)
        assertEquals(4L, Store(c).long("streak")); assertEquals(4L, Store(c).long("best"))
        // Dienst aus während der Sperre bricht die Serie, der Rekord bleibt
        Store(c).night("2027-01-16") { put("breach", true) }
        at("2027-01-17T12:00"); Engine.state(c)
        assertEquals(0L, Store(c).long("streak")); assertEquals(4L, Store(c).long("best"))
    }

    @Test fun b_wecker() {
        setAlarm("2027-01-13T06:00")
        assertEquals("2027-01-12T21:30", Engine.state(c).start.toString())
        at("2027-01-12T21:31"); assertTrue(Engine.state(c).locked)
        // Wecker löschen öffnet nichts
        cancelAlarm(); SystemClock.sleep(500)
        assertTrue(Engine.state(c).locked)
        // Ein Timer am Abend verdeckt den Wecker vom Morgen nicht
        Store(c).put("nights", "{}")
        at("2027-01-12T20:00"); setAlarm("2027-01-13T06:30"); Engine.state(c); setAlarm("2027-01-12T20:30")
        assertEquals("2027-01-12T22:00", Engine.state(c).start.toString())
    }

    @Test fun c_guthaben() {
        at("2027-01-13T00:30:00")
        assertEquals(Tap.UNKNOWN, Engine.tap(c, Key("nfc", "fremd")))
        assertEquals(Tap.OPEN, Engine.tap(c, key)); assertEquals("Offen, noch 20 Minuten", Engine.say(c, Tap.OPEN))
        assertFalse(Engine.state(c).locked); assertFalse(Engine.state(c).editable)
        at("2027-01-13T00:35:00")
        assertEquals(Tap.CLOSED, Engine.tap(c, key)); assertEquals("Zu, 15 Minuten übrig", Engine.say(c, Tap.CLOSED))
        assertTrue(Engine.state(c).locked)
        at("2027-01-13T03:00:00"); assertEquals("Rest bleibt", 15, Rules.mins(Engine.state(c).left))
        assertEquals(Tap.OPEN, Engine.tap(c, key))
        at("2027-01-13T03:14:30"); assertFalse(Engine.state(c).locked)
        at("2027-01-13T03:15:10"); assertTrue(Engine.state(c).locked)
        assertEquals(Tap.USED, Engine.tap(c, key))
        at("2027-01-13T07:00:05"); Engine.state(c); assertEquals("bricht die Serie nicht", 1L, Store(c).long("streak"))
        at("2027-01-14T00:30:00"); assertEquals("neue Nacht", 20, Rules.mins(Engine.state(c).left))
        // Über 07:00 hinaus verfällt der Rest
        at("2027-01-14T06:55:00"); assertEquals(Tap.OPEN, Engine.tap(c, key))
        at("2027-01-14T07:00:10"); assertEquals(0L, Engine.state(c).openLeft); assertTrue(Engine.state(c).hold)
    }

    private fun morningWith(alarm: String?, next: String?): Boolean {
        at("2027-01-12T20:00"); cancelAlarm(); SystemClock.sleep(700)
        Store(c).put("nights", "{}"); Store(c).put("early", ""); Store(c).put("hold", "")
        if (alarm != null) { setAlarm("2027-01-13T$alarm"); Engine.state(c) }
        at("2027-01-13T02:00"); Engine.state(c)
        // Der Wecker hat geklingelt: Android kennt nur noch den nächsten
        if (alarm != null && alarm < "07:00") { at("2027-01-13T$alarm:30"); cancelAlarm(); if (next != null) setAlarm(next); Engine.state(c) }
        at("2027-01-13T07:00:05")
        return Engine.state(c).locked
    }

    @Test fun k_freierTag() {
        assertFalse("06:30: offen um 07:00", morningWith("06:30", null))
        assertFalse("06:30, danach 10:00", morningWith("06:30", "2027-01-13T10:00"))
        assertFalse("07:45: offen um 07:00", morningWith("07:45", null))
        // Wecker nachträglich löschen sperrt nicht wieder
        cancelAlarm(); SystemClock.sleep(400); at("2027-01-13T07:10"); assertFalse(Engine.state(c).locked)
        assertTrue("10:00: freier Tag", morningWith("10:00", null))
        assertTrue("kein Wecker: freier Tag", morningWith(null, null))
        assertFalse(Engine.edit(c, mapOf("wait" to "5")))
        at("2027-01-13T12:59"); assertTrue(Engine.state(c).locked)
        at("2027-01-13T13:00:05"); assertFalse("von selbst offen", Engine.state(c).locked)
        Store(c).put("travel", true); assertFalse("unterwegs", morningWith(null, null)); Store(c).put("travel", false)
    }

    @Test fun l_timerAmMorgen() {
        assertTrue(morningWith(null, null))
        shot("30_frei")
        open(MainActivity::class.java); shot("31_start_frei")
        at("2027-01-13T09:00:00")
        assertEquals(Tap.TIMER, Engine.tap(c, key))
        at("2027-01-13T09:12:15"); assertEquals(Tap.EARLY, Engine.tap(c, key)); assertEquals("Noch 8 Minuten", Engine.say(c, Tap.EARLY))
        assertEquals(Tap.EARLY, Engine.tap(c, key))
        open(MainActivity::class.java); shot("32_start_timer")
        // Uhr vor und zurück: Restzeit bleibt
        val before = Engine.state(c).waitLeft!!
        for (x in listOf(2, -9, 30, 0)) {
            Mono.wallShift = x * 3600_000L; Engine.changed(c)
            assertEquals("Uhr $x h", before.toDouble(), Engine.state(c).waitLeft!!.toDouble(), 4000.0)
        }
        // Neustart mit verstellter und mit wieder richtiger Uhr
        Mono.wallShift = 5 * 3600_000L; Engine.state(c); Mono.bootShift++
        assertEquals("Neustart, Uhr falsch", before.toDouble(), Engine.state(c).waitLeft!!.toDouble(), 4000.0)
        Mono.bootShift++; Mono.wallShift = 0
        assertEquals("Neustart, Uhr richtig", before.toDouble(), Engine.state(c).waitLeft!!.toDouble(), 4000.0)
        at("2027-01-13T09:19:30"); assertEquals(Tap.EARLY, Engine.tap(c, key))
        at("2027-01-13T09:20:05"); assertEquals(0L, Engine.state(c).waitLeft); assertTrue(Engine.state(c).locked)
        open(MainActivity::class.java); shot("33_start_bereit")
        assertEquals(Tap.FREE, Engine.tap(c, key)); assertFalse(Engine.state(c).locked)
        at("2027-01-13T23:59:00"); assertFalse(Engine.state(c).locked)
        at("2027-01-14T00:00:05"); assertTrue(Engine.state(c).locked)
    }

    @Test fun m_anzeige() {
        at("2027-01-13T00:30:00")
        launch(target); until("Sperrbildschirm") { "BlockedActivity" in top() }
        // Tipp aus einer anderen App: ohne echten Tag schliesst sich das Fenster von selbst
        Engine.tap(c, key); SystemClock.sleep(800)
        assertTrue("Restzeit als Benachrichtigung", "Offen, Guthaben" in sh("dumpsys notification --noredact"))
        launch(target); until("App offen") { "Blocked" !in top() && ("GrantPermissions" in top() || target in top()) }
        at("2027-01-13T00:49:15"); Engine.changed(c); SystemClock.sleep(800)
        assertTrue("Hinweis 1 Minute vorher", "Noch 1 Minute" in sh("dumpsys notification --noredact"))
        at("2027-01-13T00:49:56")
        until("geht von selbst zu") { "BlockedActivity" in top() }
        SystemClock.sleep(1500); shot("34_guthaben_leer")
        assertFalse("Offen, Guthaben" in sh("dumpsys notification --noredact").substringBefore("mArchive"))
    }

    @Test fun d_vonHand() {
        assertEquals(Tap.LOCKED, Engine.tap(c, key)); assertTrue(Engine.state(c).locked)
        assertEquals(Tap.UNLOCKED, Engine.tap(c, key)); assertFalse(Engine.state(c).locked)
    }

    @Test fun e_joker() {
        assertFalse(Engine.useJoker(c, "  "))
        assertTrue(Engine.useJoker(c, "Kino"))
        assertFalse(Engine.useJoker(c, "nochmal"))
        at("2027-01-13T01:29"); assertFalse(Engine.state(c).locked)
        at("2027-01-13T01:31"); assertTrue(Engine.state(c).locked)
        at("2027-01-13T20:00"); assertTrue(Engine.useJoker(c, "Fest"))
        at("2027-01-14T20:00"); assertFalse(Engine.useJoker(c, "drei"))
        at("2027-01-18T20:00"); assertTrue(Engine.useJoker(c, "neue Woche"))
    }

    private fun openTimes() = Store(c).run { put("timesAt", Engine.ms() - 1000); put("timesBoot", -1L) }

    @Test fun e2_huerdeFuerZeiten() {
        assertFalse(Engine.edit(c, mapOf("latest" to "60")))
        assertFalse(Engine.edit(c, mapOf("jokers" to "1")))
        assertTrue("Apps gehen weiterhin", Engine.edit(c, mapOf("app.$target" to "open"))); Engine.discard(c)
        val a = open(AuthActivity::class.java) { putExtra("mode", "times") } as AuthActivity
        shot("12_anfrage")
        ins.runOnMainSync { a.onKey(Key("nfc", "fremd")) }
        assertNull(Engine.timesAt(c))
        ins.runOnMainSync { a.onKey(key) }
        assertNotNull(Engine.timesAt(c)); assertFalse(Engine.edit(c, mapOf("latest" to "60")))
        SystemClock.sleep(1200)
        open(MainActivity::class.java) { putExtra("tab", 2) }; shot("13_zeiten_wartet")
        at("2027-01-13T21:00"); assertFalse(Engine.timesOpen(c))
        at("2027-01-13T21:15"); assertTrue(Engine.edit(c, mapOf("latest" to "60")))
        assertTrue(Engine.confirm(c))
        assertFalse("nach dem Bestätigen wieder zu", Engine.edit(c, mapOf("latest" to "90")))
        assertEquals("0", Engine.active(c).s("latest"))
        Engine.requestTimes(c); at("2027-01-15T21:20"); assertFalse("Fenster verpasst", Engine.edit(c, mapOf("latest" to "90")))
        // Einrichten um 23:25: Sperre bleibt 00:00
        Store(c).put("cfg", "{}"); Store(c).put("pending", "{}")
        at("2027-01-18T23:26"); Store(c).put("grace", Engine.epoch(LocalDateTime.parse("2027-01-19T00:25")))
        assertEquals("2027-01-19T00:00", Engine.state(c).start.toString())
    }

    @Test fun f_entwurfUndNfc() {
        openTimes()
        assertTrue(Engine.edit(c, mapOf("app.$target" to "open", "latest" to "-30", "jokers" to "3")))
        assertEquals("0", Engine.active(c).s("latest"))
        val a = open(AuthActivity::class.java) { putExtra("mode", "review") } as AuthActivity
        shot("08_bestaetigen")
        ins.runOnMainSync { a.onKey(Key("nfc", "fremd")) }
        assertEquals(3, Engine.draft(c).size)
        ins.runOnMainSync { a.onKey(key) }
        assertEquals(0, Engine.draft(c).size)
        assertEquals("-30", Engine.active(c).s("latest"))
        assertEquals("", Engine.active(c).s("app.$target").replace("block", ""))
        assertEquals(setOf("app.$target", "jokers"), Engine.pending(c).keys)
        at("2027-01-13T06:00"); Engine.state(c); assertEquals(2, Engine.pending(c).size)
        at("2027-01-13T07:01"); Engine.state(c)
        assertEquals("open", Engine.active(c).s("app.$target")); assertEquals("3", Engine.active(c).s("jokers"))
        // Unbestätigtes verfällt mit der Sperre, danach ist nichts änderbar
        Store(c).put("hold", ""); openTimes(); assertTrue(Engine.edit(c, mapOf("sleep" to "480")))
        at("2027-01-13T23:31"); Engine.state(c)
        assertEquals(0, Engine.draft(c).size)
        assertFalse(Engine.edit(c, mapOf("sleep" to "480")))
        assertFalse(Engine.confirm(c))
    }

    @Test fun g_notfall() {
        at("2027-01-13T00:30"); assertTrue(Engine.state(c).locked)
        val r = Engine.request(c)
        assertNotNull(Engine.tryCode(c, r, "00000000".let { if (EmergencyCode.code("ab".repeat(32), r) == it) "1" else it }))
        val ok = EmergencyCode.code("ab".repeat(32), r)
        at("2027-01-13T01:01"); assertNotNull("abgelaufen", Engine.tryCode(c, r, ok))
        val r2 = Engine.request(c); assertNotEquals(r, r2)
        val ok2 = EmergencyCode.code("ab".repeat(32), r2)
        assertNull(Engine.tryCode(c, r2, ok2))
        assertTrue("Apps bleiben zu", Engine.state(c).locked)
        assertTrue(Engine.edit(c, mapOf("app.$target" to "open")))
        assertEquals("open", Engine.active(c).s("app.$target"))
        assertNotNull("nur einmal", Engine.tryCode(c, r2, ok2))
        at("2027-01-13T01:17"); assertFalse(Engine.edit(c, mapOf("jokers" to "4")))
    }

    @Test fun h_sperrtWirklich() {
        // App ist offen, wenn die Sperre beginnt
        launch(target); until("App offen") { target in top() }
        at("2027-01-13T00:00:05")
        until("Sperrbildschirm erscheint von selbst") { "BlockedActivity" in top() }
        SystemClock.sleep(3000); shot("03_sperrbildschirm")
        until("Text auf dem Sperrbildschirm") { ui.rootInActiveWindow?.findAccessibilityNodeInfosByText("ist zu bis")?.isNotEmpty() == true }
        assertTrue("Ende sichtbar", ui.rootInActiveWindow.findAccessibilityNodeInfosByText("07:00").isNotEmpty())
        home(); SystemClock.sleep(800)
        launch(target); until("Sperrbildschirm beim Öffnen") { "BlockedActivity" in top() }
        home(); SystemClock.sleep(800)
        sh("am start -a android.settings.SETTINGS"); until("Einstellungen gesperrt") { "BlockedActivity" in top() }
        home(); SystemClock.sleep(800)
        sh("am start -a android.intent.action.DELETE -d package:app.riegel"); until("Deinstallieren gesperrt") { "BlockedActivity" in top() }
        home(); SystemClock.sleep(800)
        sh("am start -a android.intent.action.DIAL"); SystemClock.sleep(4000)
        assertFalse("Telefon bleibt offen: ${top()}", "BlockedActivity" in top())
        home(); SystemClock.sleep(800)
        Engine.tap(c, key)
        launch(target); SystemClock.sleep(4000)
        assertTrue("20 Minuten offen: ${top()}", target in top() || "GrantPermissions" in top())
    }

    /** Telefon und Notruf müssen immer gehen, auch direkt nach dem Sperrbildschirm und zu jedem Zeitpunkt. */
    @Test fun n_telefonImmer() {
        // Einmal am Tag öffnen: Beim allerersten Start holt sich die App selbst wieder nach vorne
        at("2027-01-12T15:00:00"); launch(target); SystemClock.sleep(12000); home(); SystemClock.sleep(6000)
        val again = ArrayList<String>()
        at("2027-01-13T00:30:00")
        val before = listOf("monkey -p $target -c android.intent.category.LAUNCHER 1", "am start -a android.settings.SETTINGS", "am start -a android.intent.action.DELETE -d package:app.riegel")
        val bad = ArrayList<String>()
        val calls = listOf("am start -a android.intent.action.DIAL", "am start -a com.android.phone.EmergencyDialer.DIAL")
        for (call in calls) for (b in before) for (wait in listOf(0L, 400L, 900L, 1500L)) {
            sh("logcat -b events -c")
            sh(b); SystemClock.sleep(600 + wait)
            sh("$call -f 0x10000000")
            fun phone() = top().let { "dialer" in it.lowercase() || "com.android.phone" in it }
            val end = SystemClock.elapsedRealtime() + 8000
            while (SystemClock.elapsedRealtime() < end && !phone()) SystemClock.sleep(300)
            var ok = phone()
            SystemClock.sleep(1500)
            repeat(6) { if (!phone()) ok = false; SystemClock.sleep(500) }
            if (!ok) {
                again += "$call nach $b, $wait ms: ${top()}"
                File(c.getExternalFilesDir(null), "telefon${System.currentTimeMillis() % 1000000}.txt").writeText(again.last() + "\n" +
                    sh("logcat -d -b events -v time").lines().filter { "wm_" in it }.joinToString("\n"))
                // Spätestens beim zweiten Antippen muss das Telefon da sein und bleiben
                sh("$call -f 0x10000000"); SystemClock.sleep(4000)
                repeat(6) { if (!phone() && bad.lastOrNull() != again.last()) bad += again.last(); SystemClock.sleep(500) }
            }
        }
        File(c.getExternalFilesDir(null), "zweimal.txt").appendText("${again.size} von 24 erst beim zweiten Mal\n")
        assertTrue("${bad.size} von 24: $bad", bad.isEmpty())
    }

    @Test fun o_systemdienste() {
        val svc = "app.riegel.test"
        assertNotNull("die alte Regel hätte gesperrt", c.packageManager.getLaunchIntentForPackage(svc))
        at("2027-01-13T00:30:00")
        val st = Engine.state(c); assertTrue(st.locked)
        assertFalse(Apps.hasIcon(c, svc)); assertFalse(Apps.blocksNow(c, svc, "app.riegel.InfoOnly", st))
        assertTrue(svc in Apps.wronglyBlocked(c))
        val t0 = SystemClock.elapsedRealtime(); val w = Apps.wronglyBlocked(c)
        File(c.getExternalFilesDir(null), "frueher.png").writeText("${SystemClock.elapsedRealtime() - t0} ms\n" + w.joinToString("\n") { it + " | " + Apps.label(c, it) })
        // Was in der Liste steht und gesperrt ist, wird gesperrt, auch vorinstalliert. Alles andere mit Symbolfrage nicht.
        val cfg = Engine.active(c)
        Apps.list(c).forEach { assertEquals(it.pkg, Rules.isBlocked(cfg, it.pkg, it.auto), Apps.blocksNow(c, it.pkg, "x", st)) }
        val inList = Apps.list(c).map { it.pkg }.toSet()
        c.packageManager.getInstalledApplications(0).map { it.packageName }.filter { it !in inList && it !in Apps.guarded }
            .forEach { assertFalse("$it hat kein Symbol", Apps.blocksNow(c, it, "x", st)) }
        for (p in listOf("com.android.chrome", "com.google.android.youtube")) if (p in inList) assertTrue(p, Apps.blocksNow(c, p, "x", st))

        // Dienst wirklich öffnen: kein Sperrbildschirm
        home(); SystemClock.sleep(1500)
        sh("am start -n $svc/app.riegel.InfoOnly"); SystemClock.sleep(4000)
        assertTrue("Dienst vorne: ${top()}", "InfoOnly" in top())

        // Overlay, Benachrichtigung und Tastatur
        home(); SystemClock.sleep(1500)
        val ime = sh("settings get secure default_input_method").trim().substringBefore('/')
        for ((p, k) in listOf(target to "android.widget.FrameLayout", target to "android.widget.Toast", target to "",
            "com.android.systemui" to "android.widget.FrameLayout", ime to "android.inputmethodservice.SoftInputWindow")) {
            BlockerService.feed(p, k); SystemClock.sleep(2500)
            assertFalse("$p $k: ${top()}", "BlockedActivity" in top())
        }
        sh("cmd statusbar expand-notifications"); SystemClock.sleep(2500); sh("cmd statusbar collapse"); SystemClock.sleep(1500)
        assertFalse("Benachrichtigungen: ${top()}", "BlockedActivity" in top())
        home(); SystemClock.sleep(2500); assertFalse("Startbildschirm: ${top()}", "BlockedActivity" in top())

        // Die richtige App bleibt gesperrt, danach melden
        launch(target); until("App bleibt gesperrt") { "BlockedActivity" in top() }
        SystemClock.sleep(2500); shot("03_sperrbildschirm")
        val link = ui.rootInActiveWindow.findAccessibilityNodeInfosByText("Das ist keine App").first()
        link.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        until("gemeldet") { target in Store(c).map("reported") }
        SystemClock.sleep(1500)
        launch(target); until("Melden gibt nichts frei") { "BlockedActivity" in top() }
        assertFalse(Engine.edit(c, mapOf("app.$target" to "open")))
        home(); SystemClock.sleep(6000)
        open(ServicesActivity::class.java); SystemClock.sleep(6000); shot("40_dienste_nachts")
        // Am Tag freigeben: Entwurf, Schlüssel, gilt ab dem nächsten Morgen
        at("2027-01-13T18:00:00"); assertTrue(Engine.edit(c, mapOf("app.$target" to "open")))
        open(ServicesActivity::class.java); SystemClock.sleep(6000); shot("41_dienste_tag")
        assertTrue(Engine.confirm(c)); assertEquals(setOf("app.$target"), Engine.pending(c).keys)
        home()
    }

    @Test fun i_bilder() {
        Store(c).put("streak", 12L); Store(c).put("best", 19L)
        Store(c).put("cfg", Apps.suggestOpen(c) + mapOf("note" to target))
        listOf(95, 62, 0, 41, 18, 130).forEachIndexed { i, m ->
            Store(c).night("2027-01-${11 + i}") { put("use", JSONObject(mapOf(target to m * 40_000L, "com.android.chrome" to m * 15_000L, "com.google.android.gm" to m * 5_000L))) }
        }
        at("2027-01-12T22:25")
        open(MainActivity::class.java); shot("01_start")
        open(MainActivity::class.java) { putExtra("tab", 2) }; shot("14_zeiten_fest")
        openTimes(); Engine.edit(c, mapOf("sleep" to "480", "jokers" to "1"))
        listOf(1 to "04_statistik", 2 to "05_zeiten", 3 to "06_einstellungen").forEach { (t, n) -> open(MainActivity::class.java) { putExtra("tab", t) }; shot(n) }
        open(MainActivity::class.java); shot("01b_start_entwurf")
        open(AppsActivity::class.java); SystemClock.sleep(2500); shot("07_apps")
        open(RemoveActivity::class.java); shot("10_letzter_ausweg")
        at("2027-01-13T00:30")
        open(MainActivity::class.java); shot("02_start_zu")
        open(EmergencyActivity::class.java); shot("09_notfall")
        Store(c).put("role", "key"); open(KeyModeActivity::class.java); shot("11_schluessel_handy")
        Store(c).clear()
        listOf(0 to "20_einrichten", 1 to "21_dienst", 3 to "22_apps", 4 to "23_zeiten").forEach { (st, n) ->
            Store(c).put("role", "lock"); Store(c).put("step", st.toLong()); open(SetupActivity::class.java); shot(n)
        }
    }

    /** Vorbereitung für Neustart- und Updatetest: echte Uhr, echte Nacht. */
    @Test fun p_assistent() {
        val pr = "app.probe.assistent"
        val robin = "com.google.android.apps.search.assistant.surfaces.voice.robin"
        val floaty = "am start -f 0x10000000 -n $pr/$robin.ui.floaty.activity.FloatyActivity"
        Apps.assistants += pr
        fun covered(what: String) = until(what) { "BlockedActivity" in top() }
        at("2027-01-13T00:30:00"); assertTrue(Engine.state(c).locked)
        assertTrue(Rules.isBlocked(Engine.active(c), pr, Apps.autoCat(c, pr)))
        // Kleines Fenster über dem Sperrbildschirm und über dem Startbildschirm, auch mit Menü darin
        launch(target); covered("App gesperrt"); SystemClock.sleep(3000)
        sh(floaty); SystemClock.sleep(6000); assertTrue("Fenster bleibt: ${top()}", "FloatyActivity" in top())
        home(); SystemClock.sleep(2000)
        sh(floaty); SystemClock.sleep(12000); assertTrue("Fenster bleibt: ${top()}", "FloatyActivity" in top()); shot("50_assistent")
        // Ganze App: gesperrt
        sh("am start -f 0x10000000 -n $pr/$robin.main.MainActivity"); covered("Ganze App gesperrt"); SystemClock.sleep(2500); shot("51_assistent_app")
        // Link aus der Antwort: gesperrt
        home(); SystemClock.sleep(1500); sh(floaty); SystemClock.sleep(3500); assertTrue("Vor dem Link: ${top()}", "FloatyActivity" in top())
        sh("am start -a android.intent.action.VIEW -d https://www.youtube.com/ -f 0x10000000 -p $target"); covered("Link gesperrt"); SystemClock.sleep(2500)
        if (c.packageManager.getLaunchIntentForPackage("com.android.chrome") != null) {
            home(); SystemClock.sleep(1500); sh(floaty); SystemClock.sleep(3500); assertTrue("Vor dem Link: ${top()}", "FloatyActivity" in top())
            sh("am start -a android.intent.action.VIEW -d http://localhost:9/ -f 0x10000000 -p com.android.chrome"); covered("Link in Chrome gesperrt"); SystemClock.sleep(2500)
        }
        // Timer stellen, wie es der Assistent tut
        home(); SystemClock.sleep(2000); sh(floaty); SystemClock.sleep(3000)
        sh("am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 7200 --ez android.intent.extra.alarm.SKIP_UI true"); SystemClock.sleep(5000)
        assertFalse("Timer: ${top()}", "BlockedActivity" in top())
        assertTrue("Timer läuft", "deskclock" in sh("dumpsys alarm").lowercase() || "deskclock" in sh("dumpsys notification").lowercase())
        open(ServicesActivity::class.java); SystemClock.sleep(5000); shot("52_fenster")
        assertTrue(Seen.list(c).any { "FloatyActivity" in it.first && it.second == "Offen" } && Seen.list(c).any { "robin.main.MainActivity" in it.first && it.second == "Gesperrt" })
        // Während der Sperre nicht änderbar, verschärfen gilt am Tag sofort, lockern erst ab dem nächsten Morgen
        assertFalse(Engine.edit(c, mapOf("assist" to "0")))
        at("2027-01-13T18:00:00"); assertTrue(Engine.edit(c, mapOf("assist" to "0"))); assertEquals("1", Engine.active(c).s("assist"))
        assertTrue(Engine.confirm(c)); assertEquals("0", Engine.active(c).s("assist"))
        assertTrue(Engine.edit(c, mapOf("assist" to "1"))); assertTrue(Engine.confirm(c))
        assertEquals("0", Engine.active(c).s("assist")); assertEquals(setOf("assist"), Engine.pending(c).keys)
        at("2027-01-14T00:30:00"); home(); SystemClock.sleep(2000)
        sh(floaty); covered("Schalter aus: auch das kleine Fenster gesperrt")
        home()
    }

    @Test fun z_vorbereiten() {
        Store(c).put("cfg", Store(c).map("cfg") + ("app.org.chromium.webapk.probe1" to "open"))
        Store(c).put("nights", "{}"); Store(c).put("lastNight", "")
        Engine.offsetMs = 0
        assertTrue("Ortszeit ist nachts: ${Engine.now()}", Engine.state(c).auto)
        Store(c).put("since", 1L)
        File(c.filesDir, "ziel.txt").writeText(target)
    }
}
