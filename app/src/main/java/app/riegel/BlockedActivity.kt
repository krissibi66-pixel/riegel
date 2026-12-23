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
        render()
    }

    private fun render() {
        val st = Engine.state(this)
        if (!st.locked) { finish(); return }
        val app = Apps.label(this, intent.getStringExtra(PKG) ?: packageName)
        val p = col().apply { setPadding(dp(28), dp(64), dp(28), dp(16)) }
        val top = row()
        bolt = BoltView(this, small = true).apply { progress = 1f }
        top.addView(bolt)
        top.addView(txt("Riegel ist zu", 13f, P.dim).apply { setPadding(dp(12), 0, 0, 0) })
        p.put(top)
        p.put(txt("$app ist zu bis", 15f, P.soft), 52)
        p.put(big(Rules.hm(Rules.minute(st.end)), 112f), 2)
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
            val s = if (st.auto && st.tempUsed) "Heute Nacht schon entsperrt" else Store(this).str("hint").ifEmpty { "Entsperren mit deinem Schlüssel" }
            foot.addView(txt(s, 13f, P.soft), lp(0, WRAP, 1f))
        }
        foot.addView(link("Etwas stimmt nicht") { startActivity(Intent(this, EmergencyActivity::class.java)) }.apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END; setPadding(dp(12), 0, 0, 0) })
        p.put(foot, 14)
        show(p)
    }

    public override fun onKey(key: Key) {
        val r = Engine.tap(this, key)
        if (r == Tap.TEMP || r == Tap.UNLOCKED) {
            bolt.slideTo(0.06f) {
                if (r == Tap.TEMP) Engine.state(this).temp?.let { toast("Offen bis ${Rules.hm(Rules.minute(it))}.") }
                val i = intent.getStringExtra(PKG)?.let { packageManager.getLaunchIntentForPackage(it) }
                if (i != null) startActivity(i)
                finish()
            }
        } else toast(tapText(r))
    }

    private fun home() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object { const val PKG = "pkg" }
}

fun tapText(t: Tap): String = when (t) {
    Tap.USED -> "Für diese Nacht aufgebraucht."
    Tap.UNKNOWN -> "Dieser Schlüssel ist nicht gekoppelt."
    Tap.OPEN_ALREADY -> "Ist schon offen."
    Tap.NOT_READY -> "Riegel ist noch nicht bereit."
    Tap.LOCKED -> "Zu."
    Tap.UNLOCKED, Tap.TEMP -> "Offen."
}
