package app.riegel

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent

/** Merkt sich, welche App vorne ist, und schliesst sie, sobald sie gesperrt ist. */
class BlockerService : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var pkg = ""
    private var cls = ""
    private var lastShown = 0L

    private val tick = object : Runnable {
        override fun run() {
            if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) {
                check()
                if (Web.isWindow(cls)) h.post(watch)
            }
            h.postDelayed(this, 10_000)
        }
    }

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_PACKAGE_ADDED || i.action == Intent.ACTION_PACKAGE_REMOVED) { Apps.clearCache(); return }
            Engine.changed(c)
        }
    }

    override fun onServiceConnected() {
        self = this
        val f = IntentFilter(Intent.ACTION_SCREEN_ON).apply {
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val g = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addAction(Intent.ACTION_PACKAGE_REMOVED); addDataScheme("package") }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(rx, f, RECEIVER_NOT_EXPORTED); registerReceiver(rx, g, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(rx, f); registerReceiver(rx, g)
        }
        h.post(tick)
        Sched.next(this)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        window(e.packageName?.toString() ?: return, e.className?.toString() ?: "", e.eventTime)
    }

    /** Wem das Fenster gehört. Bei Web-Apps ist das der Browser, [pkg] ist dann die Web-App. */
    private var owner = ""
    private var lastWeb: String? = null
    private var outside = 0
    private var backs = 0

    internal fun window(p: String, c0: String, time: Long, sure: Boolean = false) {
        // Nur zur Fehlersuche, mit «adb shell setprop log.tag.Riegel DEBUG»
        if (android.util.Log.isLoggable("Riegel", android.util.Log.DEBUG)) android.util.Log.d("Riegel", "$p/$c0 vorne=${Usage.frontWindow(this)} pkg=$pkg")
        // Benachrichtigungen und Tastatur liegen nur darüber
        if (p == "com.android.systemui" || p == "android" || Apps.isKeyboard(this, p)) return
        var c = c0
        // Overlays, Blasen und Hinweise einer App zählen nur, wenn sie wirklich vorne ist. Dann gilt der Bildschirm darunter.
        if (p != packageName && !Apps.fixedOpen(this, p) && !Apps.isScreen(this, p, c)) {
            val f = Usage.frontWindow(this)
            if (f?.first != p) return
            c = f.second.ifEmpty { c }
        }
        if (Web.isLauncher(c)) return
        // Der Browser meldet sein altes Fenster manchmal verspätet, während sich eine Web-App öffnet.
        // Darum zählt sein normales Fenster erst, wenn es laut Android wirklich vorne ist.
        h.removeCallbacks(settle)
        if (!sure && c.startsWith("org.chromium.chrome.") && !Web.isWindow(c)) {
            val f = Usage.frontWindow(this)
            if (if (f != null) f.first != p || Web.isWindow(f.second) else p == owner && Web.isWindow(cls)) { late = p; looks = 0; h.postDelayed(settle, 400); return }
        }
        if (Web.isShell(p)) lastWeb = p else if (p == Apps.homePkg(this)) lastWeb = null
        // Das kleine Fenster des Assistenten liegt über der App. Was darunter ist, bleibt gemerkt.
        if (Apps.isAssistWindow(p, c) && Engine.active(this).s("assist") == "1") { Seen.add(this, p, c, false); return }
        // Das Telefon geht vor: ein Sperrbildschirm, der zu spät kommt, verschwindet sofort wieder
        if (Apps.isPhone(this, p)) {
            phoneAt = time
            h.removeCallbacks(verify)
            BlockedActivity.yieldToPhone()
        } else if (p != packageName) hitAt = time
        val web = Web.isWindow(c)
        owner = p
        pkg = if (web) Web.resolve(this, c, lastWeb) else p
        cls = c
        h.removeCallbacks(watch)
        outside = 0
        backs = 0
        Seen.add(this, p, c, Rules.isBlocked(Engine.active(this), pkg, Apps.autoCat(this, pkg)))
        check()
        if (web) h.postDelayed(watch, 1000)
    }

    private var late = ""
    private var looks = 0
    private val settle = object : Runnable {
        override fun run() {
            val f = Usage.frontWindow(this@BlockerService)
            val now = android.os.SystemClock.uptimeMillis()
            // Ohne Nutzungszugriff entscheidet, ob oben das Adressfeld des Browsers steht
            if (f == null && normalInFront(late)) window(late, Web.NORMAL, now, true)
            else if (f?.first == late && !Web.isWindow(f.second)) window(f.first, f.second, now, true)
            else if (++looks < 6) h.postDelayed(this, 400)
        }
    }

    private fun normalInFront(browser: String): Boolean {
        val root = try { rootInActiveWindow } catch (e: Exception) { null } ?: return false
        return root.packageName?.toString() == browser && Web.isNormal(root, browser)
    }

    /** Führt ein Link aus der Web-App hinaus, bleibt der Browser im selben Fenster. Dann geht Riegel einen Schritt zurück. */
    private val watch = object : Runnable {
        override fun run() {
            h.removeCallbacks(this)
            if (!Web.isWindow(cls) || pkg == packageName) return
            val me = this@BlockerService
            val f = Usage.frontWindow(me)
            if (f != null && f.first == owner && !Web.isWindow(f.second)) { window(f.first, f.second, android.os.SystemClock.uptimeMillis(), true); return }
            if (f == null && normalInFront(owner)) { window(owner, Web.NORMAL, android.os.SystemClock.uptimeMillis(), true); return }
            if (!Engine.state(me).locked || !Rules.isBlocked(Engine.active(me), owner, Apps.autoCat(me, owner))) return
            val root = try { rootInActiveWindow } catch (e: Exception) { null }
            if (root == null || root.packageName?.toString() != owner) { h.postDelayed(this, 1000); return }
            when (Web.place(me, root, owner, pkg)) {
                Web.Place.INSIDE -> { outside = 0; backs = 0 }
                Web.Place.OUTSIDE -> outside += 3
                Web.Place.UNSURE -> outside += 1
            }
            if (outside >= 6) {
                outside = 0
                if (backs++ < 3) {
                    if (backs == 1) android.widget.Toast.makeText(me, "Links nach draussen sind gesperrt.", android.widget.Toast.LENGTH_SHORT).show()
                    performGlobalAction(GLOBAL_ACTION_BACK)
                } else { cover(owner); return }
            }
            h.postDelayed(this, if (outside > 0) 400 else 1000)
        }
    }

    private fun check() {
        if (pkg.isEmpty() || pkg == packageName) { Engine.state(this); return }
        val st = Engine.state(this)
        if (st.openLeft in 1..12_000) { h.removeCallbacks(expire); h.postDelayed(expire, st.openLeft + 50) }
        if (!Apps.blocksNow(this, pkg, cls, st)) return
        val t = android.os.SystemClock.elapsedRealtime()
        if (t - lastShown < 1000) return
        // Eine App kann sich verspätet aus dem Hintergrund melden, während schon das Telefon vorne ist
        if (Usage.phoneInFront(this)) return
        lastShown = t
        // Der Sperrbildschirm legt sich über die App. Klappt das nicht, geht es zum Startbildschirm.
        // Wird die App gerade verlassen, entscheidet erst der zweite Blick eine Sekunde später.
        val leaving = Usage.leaving(this, owner)
        if (!leaving) cover(pkg)
        h.removeCallbacks(verify)
        tries = 0
        h.postDelayed(verify, if (leaving) 600 else 1300)
    }

    private val expire = Runnable { Engine.changed(this) }
    private var tries = 0
    private val verify = object : Runnable {
        override fun run() {
            if (pkg == packageName || !Apps.blocksNow(this@BlockerService, pkg, cls, Engine.state(this@BlockerService))) return
            if (tries++ == 1) performGlobalAction(GLOBAL_ACTION_HOME)
            val hit = pkg
            // Nur wenn dieselbe App noch vorne ist: nie über das Telefon legen
            h.postDelayed({ if (pkg == hit && Apps.blocksNow(this@BlockerService, pkg, cls, Engine.state(this@BlockerService)) && !Usage.phoneInFront(this@BlockerService)) cover(hit) }, 400)
            if (tries < 4) h.postDelayed(this, 1700)
        }
    }

    private fun cover(hit: String) = startActivity(Intent(this, BlockedActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra(BlockedActivity.PKG, hit))

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        self = null
        h.removeCallbacksAndMessages(null)
        try { unregisterReceiver(rx) } catch (e: Exception) { }
        return super.onUnbind(intent)
    }

    companion object {
        @Volatile private var phoneAt = 0L
        @Volatile private var hitAt = 0L
        /** Kam das Telefon nach der gesperrten App nach vorne? */
        val phoneFirst get() = phoneAt >= hitAt && android.os.SystemClock.uptimeMillis() - phoneAt < 5000
        @Volatile private var self: BlockerService? = null
        /** Der Sperrbildschirm ist da: keine weiteren Versuche. */
        fun covered() { self?.let { s -> s.pkg = s.packageName; s.cls = ""; s.h.removeCallbacks(s.verify); s.h.removeCallbacks(s.watch) } }
        fun poke() { self?.let { s -> s.h.post { s.check() } } }
        val running get() = self != null
        /** Nur für Tests. */
        internal fun feed(p: String, c: String) { self?.let { s -> s.h.post { s.window(p, c, android.os.SystemClock.uptimeMillis()) } } }
    }
}
