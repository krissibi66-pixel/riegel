package app.riegel

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import androidx.activity.OnBackPressedCallback

/** Liegt über einer gesperrten App. */
class BlockedActivity : NfcScreen() {
    private lateinit var bolt: BoltView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = home()
        })
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }

    override fun onResume() {
        super.onResume()
        live = java.lang.ref.WeakReference(this)
        if (BlockerService.phoneFirst || Usage.phoneInFront(this)) { finish(); return }
        // Dasselbe nochmals, falls sich das Telefon eben erst öffnet
        for (d in longArrayOf(250, 700, 1500)) h.postDelayed({ if (!isFinishing && Usage.phoneInFront(this)) finish() }, d)
        BlockerService.covered()
        Sched.next(this)
        render()
    }

    private fun render() {
        val st = Engine.state(this)
        if (!st.locked) { finish(); return }
        val hit = intent.getStringExtra(PKG) ?: packageName
        val app = if (hit == Web.OTHER) "Diese Web-App" else Apps.label(this, hit)
        val p = col().apply { setPadding(dp(28), dp(64), dp(28), dp(16)) }
        val top = row()
        bolt = BoltView(this, small = true).apply { progress = 1f }
        top.addView(bolt)
        top.addView(txt("Riegel ist zu", 13f, P.dim).apply { setPadding(dp(12), 0, 0, 0) })
        p.put(top)
        val (over, main) = when {
            st.hold && st.waitLeft == null -> "$app ist noch zu" to "Freier Tag"
            st.hold && st.waitLeft == 0L -> "$app ist noch zu" to "Bereit"
            st.hold -> "$app ist noch zu, Timer läuft" to "${Rules.mins(st.waitLeft!!)} min"
            else -> "$app ist zu bis" to Rules.hm(Rules.minute(st.end))
        }
        p.put(txt(over, 15f, P.soft), 52)
        p.put(big(main, if (main == "Freier Tag") 76f else 112f), 2)
        val more = when {
            st.hold && st.waitLeft == null -> "Einmal antippen startet den Timer."
            st.hold && st.waitLeft != 0L -> "Danach nochmals antippen."
            st.hold -> null
            st.auto -> if (st.left > 0) "${Rules.minutes(st.left)} Guthaben" else "Guthaben leer"
            else -> null
        }
        if (more != null) p.put(txt(more, 15f, P.soft), 10)
        if (hit == Web.OTHER) p.put(txt("Ist sie freigegeben? Dann öffne sie über ihr Symbol.", 15f, P.soft), 10)
        p.gap()

        val note = Engine.active(this).s("note")
        val open = if (note.isNotEmpty()) packageManager.getLaunchIntentForPackage(note) else null
        if (open != null) p.put(button("Frage parken") { startActivity(open); finish() }, 32)
        else p.put(button("Zum Startbildschirm") { home() }, 32)

        val foot = row()
        val hint = nfcHint()
        if (hint == "NFC ist aus.") {
            foot.addView(link("NFC ist aus. Einschalten") { openNfcSwitch() }, lp(0, WRAP, 1f))
        } else {
            foot.addView(txt(Engine.hint(this), 13f, P.soft), lp(0, WRAP, 1f))
        }
        foot.addView(link("Etwas stimmt nicht") { startActivity(Intent(this, EmergencyActivity::class.java)) }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END; setPadding(dp(12), 0, 0, 0) })
        p.put(foot, 14)
        p.put(link("Das ist keine App") { report() })
        show(p)
    }

    public override fun onKey(key: Key) {
        val r = Engine.tap(this, key)
        toast(Engine.say(this, r))
        if (r == Tap.OPEN || r == Tap.UNLOCKED || r == Tap.FREE) {
            bolt.slideTo(0.06f) {
                val i = intent.getStringExtra(PKG)?.let { packageManager.getLaunchIntentForPackage(it) }
                if (i != null) startActivity(i)
                finish()
            }
        } else render()
    }

    // Restzeit aktuell halten, solange der Bildschirm offen ist
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val st = Engine.state(this@BlockedActivity)
            val sig = "${st.locked}${st.waitLeft?.let { Rules.mins(it) }}${st.hold}"
            if (sig != shown) { shown = sig; render() }
            if (!isFinishing) h.postDelayed(this, 2000)
        }
    }
    private var shown = ""
    override fun onStart() { super.onStart(); h.postDelayed(tick, 2000) }
    override fun onStop() { super.onStop(); h.removeCallbacksAndMessages(null) }

    /** Merkt sich nur den Namen. Freigeben geht später in den Einstellungen, mit dem Schlüssel. */
    private fun report() {
        val hit = intent.getStringExtra(PKG) ?: return
        val s = Store(this)
        s.put("reported", s.map("reported") + (hit to Apps.label(this, hit)))
        toast("Gemerkt. Du findest es später in den Einstellungen.")
        home()
    }

    private fun home() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val PKG = "pkg"
        private var live: java.lang.ref.WeakReference<BlockedActivity>? = null
        fun yieldToPhone() { if (BlockerService.phoneFirst) live?.get()?.takeIf { !it.isFinishing }?.finish() }
    }
}
