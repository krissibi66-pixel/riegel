package app.riegel

import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Alles, was den Schlüssel braucht: Änderungen bestätigen, koppeln, entfernen, neuer Notfallschlüssel. */
class AuthActivity : NfcScreen() {
    private val mode by lazy { intent.getStringExtra("mode") ?: REVIEW }
    private var trusted = false
    private lateinit var bolt: BoltView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        trusted = mode == ADD && (Store(this).keys().isEmpty() || Engine.state(this).emergency)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!allowed()) { toast("Während der Sperre geht das nicht."); finish(); return }
        render()
    }

    private fun allowed() = !Store(this).ready || Engine.state(this).editable

    private fun render() {
        val p = page(when (mode) {
            REVIEW -> "Das ändert sich"
            ADD -> if (trusted) "Schlüssel koppeln" else "Neuer Schlüssel"
            REMOVE -> "Schlüssel entfernen"
            SECRET -> "Neuer Notfallschlüssel"
            TIMES -> "Zeiten ändern"
            else -> "Handy als Schlüssel"
        })
        when (mode) {
            REVIEW -> {
                val a = Engine.base(this)
                val act = Engine.active(this)
                val d = Engine.draft(this)
                if (d.isEmpty()) { finish(); return }
                val (later, now) = d.entries.partition { Rules.loosens(act, it.key, it.value) { x -> Apps.autoCat(this, x) } }
                if (now.isNotEmpty()) {
                    p.put(section("Gilt sofort"), 24)
                    now.forEach { p.put(txt(Apps.describe(this, a, it.key, it.value)), 10) }
                }
                if (later.isNotEmpty()) {
                    p.put(section("Gilt ab ${Rules.hm(act.i("end"))} am nächsten Morgen"), 24)
                    later.forEach { p.put(txt(Apps.describe(this, a, it.key, it.value)), 10) }
                }
            }
            ADD -> p.put(txt(if (trusted) "Halte einen NFC-Tag oder ein zweites Handy an die Rückseite. Auf dem zweiten Handy muss Riegel als Schlüssel offen sein."
                else "Halte zuerst einen Schlüssel an, der schon gekoppelt ist.", 16f, P.soft), 16)
            REMOVE -> p.put(txt("${intent.getStringExtra("name")} wird entfernt. Bestätige mit einem Schlüssel.", 16f, P.soft), 16)
            SECRET -> p.put(txt("Der alte Notfallschlüssel gilt danach nicht mehr.", 16f, P.soft), 16)
            TIMES -> p.put(txt("Bestätige die Anfrage mit dem Schlüssel. Nach 24 Stunden sind die Zeiten einen Tag lang änderbar.", 16f, P.soft), 16)
            ROLE -> p.put(txt("Dieses Handy sperrt danach keine Apps mehr. Es dient nur noch als Schlüssel.", 16f, P.soft), 16)
        }
        p.gap()
        bolt = BoltView(this).apply { progress = 0.3f }
        p.put(bolt, 40)
        p.put(txt(if (mode == ADD && trusted) "Schlüssel an die Rückseite halten" else "Mit dem Schlüssel bestätigen", 15f, P.soft), 14)
        nfcHint()?.let { h ->
            p.put(txt(h, 15f, P.brass), 14)
            if (nfc != null) p.put(button("NFC einschalten", false) { openNfcSwitch() }, 12)
        }
        if (mode == REVIEW) p.put(link("Entwurf verwerfen") { Engine.discard(this); finish() }, 12)
        show(p)
    }

    public override fun onKey(key: Key) {
        val s = Store(this)
        if (!allowed()) { finish(); return }
        if (mode == ADD && trusted) {
            if (!s.addKey(key)) { toast("Dieser Schlüssel ist schon gekoppelt."); return }
            Engine.buzz(this)
            done()
            return
        }
        if (!s.knows(key)) { toast(Engine.say(this, Tap.UNKNOWN)); return }
        Engine.buzz(this)
        when (mode) {
            REVIEW -> { Engine.confirm(this); done() }
            TIMES -> { Engine.requestTimes(this); done() }
            ADD -> { trusted = true; render() }
            REMOVE -> {
                if (s.keys().size > 1) s.removeKey(Key(intent.getStringExtra("type")!!, intent.getStringExtra("value")!!))
                done()
            }
            SECRET -> { s.put("secret", ""); startActivity(Intent(this, SecretActivity::class.java)); finish() }
            ROLE -> { s.put("role", "key"); startActivity(Intent(this, KeyModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish() }
        }
    }

    private fun done() = bolt.slideTo(1f) { finish() }

    companion object {
        const val REVIEW = "review"; const val ADD = "add"; const val REMOVE = "remove"; const val SECRET = "secret"; const val ROLE = "role"; const val TIMES = "times"
        fun start(c: Context, mode: String, k: Key? = null) = c.startActivity(Intent(c, AuthActivity::class.java)
            .putExtra("mode", mode).putExtra("type", k?.type).putExtra("value", k?.value).putExtra("name", k?.name))
    }
}
