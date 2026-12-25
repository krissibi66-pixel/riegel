package app.riegel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import androidx.core.content.IntentCompat

/** Tipp aus jeder App heraus: kurze Anzeige, dann ist man wieder dort, wo man war. */
class TapActivity : NfcScreen() {
    private val h = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null) read(intent) else finish()
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); read(i) }

    private fun read(i: Intent) {
        val tag = IntentCompat.getParcelableExtra(i, NfcAdapter.EXTRA_TAG, Tag::class.java)
        if (tag == null) { finish(); return }
        h.postDelayed({ finish() }, 5000)
        Thread {
            val k = NfcKeys.read(tag)
            runOnUiThread {
                // Fremde Karten bleiben ohne Meldung
                if (k == null || !Store(this).knows(k)) finish()
                else if (gate.pass(android.os.SystemClock.elapsedRealtime())) onKey(k) else finish()
            }
        }.start()
    }

    public override fun onKey(key: Key) {
        if (isFinishing || isDestroyed || !Store(this).knows(key)) return
        h.removeCallbacksAndMessages(null)
        if (Engine.draft(this).isNotEmpty() && Engine.state(this).editable) { AuthActivity.start(this, AuthActivity.REVIEW); finish(); return }
        val r = Engine.tap(this, key)
        val shut = r !in setOf(Tap.OPEN, Tap.UNLOCKED, Tap.FREE)
        val bolt = BoltView(this, small = true).apply { progress = if (r == Tap.EARLY || r == Tap.USED || r == Tap.TIMER) 1f else if (shut) 0.06f else 1f }
        val card = row().apply {
            background = box(P.card, 16, P.line)
            setPadding(dp(18), dp(16), dp(22), dp(16))
            addView(bolt)
            addView(txt(Engine.say(this@TapActivity, r), 17f).apply { setPadding(dp(16), 0, 0, 0) }, lp(WRAP, WRAP))
        }
        setContentView(android.widget.FrameLayout(this).apply {
            addView(card, android.widget.FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        })
        bolt.slideTo(if (shut) 1f else 0.06f)
        h.postDelayed({ finish() }, 1900)
    }

    override fun finish() { super.finish(); @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }

    companion object {
        /** Nur auf dem gesperrten Handy, nicht auf dem Schlüssel. */
        fun enable(c: Context) {
            val s = Store(c)
            val on = s.ready && s.role == "lock"
            c.packageManager.setComponentEnabledSetting(ComponentName(c, TapActivity::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
    }
}
