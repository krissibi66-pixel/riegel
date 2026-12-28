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
            if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) check()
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

    internal fun window(p: String, c: String, time: Long) {
        // Benachrichtigungen und Tastatur liegen nur darüber
        if (p == "com.android.systemui" || p == "android" || Apps.isKeyboard(this, p)) return
        // Overlays, Blasen und Hinweise einer App zählen nur, wenn sie wirklich vorne ist
        if (p != packageName && !Apps.fixedOpen(this, p) && !Apps.isScreen(this, p, c) && Usage.front(this) != p) return
        // Das Telefon geht vor: ein Sperrbildschirm, der zu spät kommt, verschwindet sofort wieder
        if (Apps.isPhone(this, p)) {
            phoneAt = time
            h.removeCallbacks(verify)
            BlockedActivity.yieldToPhone()
        } else if (p != packageName) hitAt = time
        pkg = p
        cls = c
        check()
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
        val leaving = Usage.leaving(this, pkg)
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
        fun covered() { self?.let { s -> s.pkg = s.packageName; s.h.removeCallbacks(s.verify) } }
        fun poke() { self?.let { s -> s.h.post { s.check() } } }
        val running get() = self != null
        /** Nur für Tests. */
        internal fun feed(p: String, c: String) { self?.let { s -> s.h.post { s.window(p, c, android.os.SystemClock.uptimeMillis()) } } }
    }
}
