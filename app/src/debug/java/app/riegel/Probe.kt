package app.riegel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Nur in der Testversion: ersetzt den NFC-Tipp, den es auf dem virtuellen Handy nicht gibt. */
class Probe : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val key = Key("phone", "probe-schluessel")
        val r = when (i.getStringExtra("cmd")) {
            "prep" -> {
                Store(c).apply { clear(); put("role", "lock"); addKey(key); put("ready", true); put("since", 1L); put("hint", "Entsperren unten im Bad") }
                Engine.changed(c); "bereit"
            }
            "tap" -> Engine.tap(c, key).name
            else -> ""
        }
        val st = Engine.state(c)
        resultData = "$r hold=${st.hold} wait=${st.waitLeft?.div(1000)} open=${st.openLeft / 1000} left=${st.left / 1000} locked=${st.locked} zeit=${st.now} ende"
    }
}
