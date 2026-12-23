package app.riegel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import android.os.PersistableBundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText

/** Zeigt den geheimen Notfallschlüssel genau einmal. */
class SecretActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val s = Store(this)
        // Schon einer da? Dann wurde er bereits gezeigt.
        if (s.str("secret").isNotEmpty()) { finish(); return }
        val secret = EmergencyCode.newSecret()
        s.put("secret", secret)
        s.put("req", "")
        val p = page("Notfallschlüssel")
        p.put(txt("Du siehst ihn nur jetzt. Bewahre ihn ausserhalb dieses Handys auf, zum Beispiel in deinem Notfall-Projekt.", 16f, P.soft), 16)
        p.put(txt(secret.chunked(4).chunked(4).joinToString("\n") { it.joinToString("  ") }, 19f).apply {
            background = box(P.card, 12)
            setPadding(dp(20), dp(20), dp(20), dp(20))
            typeface = android.graphics.Typeface.MONOSPACE
        }, 28)
        var copied = false
        p.gap()
        p.put(button("Kopieren") {
            val clip = ClipData.newPlainText("Riegel", secret)
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
            copied = true
            toast("Kopiert.")
        }, 32)
        p.put(button("Ich habe ihn gespeichert", false) {
            if (copied) finish() else dialog().setTitle("Wirklich gespeichert?")
                .setMessage("Riegel zeigt ihn nicht noch einmal.")
                .setPositiveButton("Ja") { _, _ -> finish() }.setNegativeButton("Zurück", null).show()
        }, 10)
        show(p)
    }
}

/** «Etwas stimmt nicht»: Anfrage-Nummer und Code. */
class EmergencyActivity : Screen() {
    override fun onResume() { super.onResume(); render() }

    private fun render() {
        val p = page("Etwas stimmt nicht")
        val st = Engine.state(this)
        if (st.emergency) {
            val until = Rules.hm(Rules.minute(Engine.ldt(Store(this).long("emergencyUntil"))))
            p.put(txt("Einstellungen sind offen bis $until. Änderungen gelten sofort.", 17f), 20)
            p.gap()
            p.put(button("Zu den Einstellungen") {
                startActivity(Intent(this, MainActivity::class.java).putExtra("tab", 3).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)); finish()
            }, 32)
            show(p); return
        }
        if (Store(this).str("secret").isEmpty()) {
            p.put(txt("Es ist kein Notfallschlüssel eingerichtet.", 17f, P.soft), 20)
        } else {
            val req = Engine.request(this)
            p.put(txt("Nenne diese Nummer in deinem Notfall-Projekt. Dort bekommst du den Code.", 16f, P.soft), 16)
            p.put(big(req.chunked(4).joinToString(" "), 64f).apply { setTextIsSelectable(true) }, 24)
            p.put(txt("Gilt 30 Minuten.", 13f, P.dim), 6)
            val f = EditText(this).apply {
                hint = "Code"
                inputType = InputType.TYPE_CLASS_NUMBER
                filters = arrayOf(InputFilter.LengthFilter(9))
                textSize = 24f
                typeface = font(R.font.barlow_semibold)
                setTextColor(P.text); setHintTextColor(P.dim)
                background = box(P.card, 6, P.line)
                setPadding(dp(18), dp(16), dp(18), dp(16))
            }
            p.put(f, 32)
            p.put(button("Einlösen") {
                val e = Engine.tryCode(this, req, f.text.toString())
                if (e != null) toast(e)
                render()
            }, 12)
        }
        p.gap()
        p.put(link("Riegel lässt sich gar nicht mehr bedienen") { startActivity(Intent(this, RemoveActivity::class.java)) }, 24)
        show(p)
    }
}

/** Letzter Ausweg. */
class RemoveActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = page("Letzter Ausweg")
        p.put(txt("Im abgesicherten Modus laufen nur die Apps von Android. Dort lässt sich Riegel entfernen.", 16f, P.soft), 16)
        listOf(
            "Ein/Aus-Taste und Lauter-Taste zusammen drücken, bis das Menü kommt.",
            "«Neu starten» oder «Ausschalten» lange gedrückt halten.",
            "«Abgesicherter Modus» mit OK bestätigen. Das Handy startet neu.",
            "Einstellungen, Apps, Riegel öffnen und «Deinstallieren» tippen.",
            "Das Handy normal neu starten.",
        ).forEachIndexed { i, t ->
            val r = row().apply { gravity = Gravity.TOP }
            r.addView(big("${i + 1}", 26f).apply { setTextColor(P.brass) }, lp(dp(32), WRAP))
            r.addView(txt(t, 16f), lp(0, WRAP, 1f))
            p.put(r, 20)
        }
        p.put(txt("Andere Apps und Daten bleiben erhalten. Die Einstellungen von Riegel gehen verloren.", 14f, P.dim), 28)
        show(p)
    }
}

/** Gekoppelte Schlüssel. */
class KeysActivity : Screen() {
    override fun onResume() {
        super.onResume()
        val s = Store(this)
        val can = Engine.state(this).editable
        val p = page("Schlüssel")
        val l = s.keys()
        if (l.isEmpty()) p.put(txt("Noch keiner gekoppelt.", 16f, P.soft), 16)
        else p.put(group(*l.map { k ->
            item(k.name, if (l.size > 1) "Entfernen" else "", enabled = can && l.size > 1) { AuthActivity.start(this, AuthActivity.REMOVE, k) }
        }.toTypedArray()), 24)
        if (!can) p.put(txt("Während der Sperre nur lesbar.", 14f, P.dim), 16)
        else p.put(button("Schlüssel hinzufügen", false) { AuthActivity.start(this, AuthActivity.ADD) }, 16)
        show(p)
    }
}

/** Dieses Handy ist der Schlüssel. */
class KeyModeActivity : Screen() {
    private val adapter by lazy { NfcAdapter.getDefaultAdapter(this) }
    private val can get() = adapter != null && packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        val p = col().apply { setPadding(dp(28), dp(72), dp(28), dp(24)) }
        p.put(txt("Dieses Handy ist der", 15f, P.soft))
        p.put(big("Schlüssel", 72f))
        p.put(BoltView(this).apply { progress = 1f }, 56)
        val t = when {
            !can -> "Dieses Handy kann nicht als Schlüssel dienen. Ihm fehlt das passende NFC."
            adapter?.isEnabled == false -> "NFC ist aus. Schalte es in den Einstellungen ein."
            else -> "Halte die Rückseiten beider Handys zwei Sekunden aneinander. Der Bildschirm muss an sein."
        }
        p.put(txt(t, 16f, P.soft), 28)
        p.gap()
        p.put(link("Dieses Handy doch sperren") {
            dialog().setTitle("Modus wechseln?").setMessage("Dieses Handy ist dann kein Schlüssel mehr.")
                .setPositiveButton("Wechseln") { _, _ ->
                    Store(this).put("role", "")
                    Store(this).put("ready", false)
                    startActivity(Intent(this, MainActivity::class.java)); finish()
                }.setNegativeButton("Abbrechen", null).show()
        }, 24)
        show(p)
        if (can) try {
            CardEmulation.getInstance(adapter).setPreferredService(this, ComponentName(this, KeyApduService::class.java))
        } catch (e: Exception) { }
    }

    override fun onPause() {
        super.onPause()
        if (can) try { CardEmulation.getInstance(adapter).unsetPreferredService(this) } catch (e: Exception) { }
    }
}
