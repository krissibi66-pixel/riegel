package app.riegel

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/** Einrichten: ein Schritt pro Bildschirm. */
class SetupActivity : Screen() {
    private var step = 0

    override fun onCreate(b: Bundle?) { super.onCreate(b); step = Store(this).long("step").toInt() }
    override fun onResume() { super.onResume(); render() }

    private fun next() { step++; Store(this).put("step", step.toLong()); render() }

    private fun render() {
        val s = Store(this)
        val p = col().apply { setPadding(dp(28), dp(72), dp(28), dp(28)) }
        if (step == 0) {
            p.put(BoltView(this).apply { progress = 0.4f })
            p.put(big("Riegel", 72f), 48)
            p.put(txt("Abends gehen deine Apps zu. Auf gehen sie mit einem Schlüssel, der woanders liegt.", 17f, P.soft), 8)
            p.gap()
            p.put(button("Dieses Handy sperren") { s.put("role", "lock"); next() }, 32)
            p.put(button("Dieses Handy ist der Schlüssel", false) {
                s.put("role", "key"); startActivity(Intent(this, KeyModeActivity::class.java)); finish()
            }, 10)
            show(p); return
        }
        p.put(txt("Schritt $step von 8", 13f, P.dim))
        when (step) {
            1 -> perm(p, "Sperrdienst", "Riegel sieht damit, welche App vorne ist. Gelesen wird nur die Adressleiste von Web-Apps, damit Links nicht ins freie Internet führen. Nichts verlässt das Handy.\n\nIst der Schalter grau? Öffne die App-Infos, tippe oben rechts auf die drei Punkte und dann auf «Eingeschränkte Einstellungen zulassen».",
                Engine.serviceOn(this), true, "App-Infos öffnen" to { Perm.openApp(this) }) { Perm.openAccessibility(this) }
            2 -> perm(p, "Schlüssel", "Ein NFC-Tag oder ein zweites Handy mit Riegel. Leg ihn später an einen Ort, zu dem du aufstehen musst.",
                s.keys().isNotEmpty(), true, null) { AuthActivity.start(this, AuthActivity.ADD) }
            3 -> {
                if (!s.bool("suggested")) {
                    Engine.edit(this, Apps.suggestOpen(this) + ("note" to Apps.suggestNote(this)))
                    s.put("suggested", true)
                }
                val a = Engine.active(this)
                p.put(big("Apps", 56f), 8)
                p.put(txt("Diese Apps bleiben offen. Alles andere geht zu. Telefon und Notrufe gehen immer.", 17f, P.soft), 12)
                val free = Apps.list(this).filter { !Rules.isBlocked(a, it.pkg, it.auto) }.map { it.label }
                p.put(txt(if (free.isEmpty()) "Noch keine." else free.joinToString("\n"), 17f), 24)
                p.gap()
                p.put(button("Passt so") { next() }, 32)
                p.put(button("Liste ändern", false) { startActivity(Intent(this, AppsActivity::class.java)) }, 10)
            }
            4 -> {
                p.put(big("Zeiten", 56f), 8)
                p.put(txt("Stell sie jetzt in Ruhe ein. Später brauchst du dafür den Schlüssel und 24 Stunden Geduld.", 17f, P.soft), 12)
                TimesForm.add(this, p, true, true) { Engine.edit(this, it); render() }
                p.put(button("Passt so") { next() }, 32)
            }
            5 -> perm(p, "Notfallschlüssel", "Falls Riegel einmal klemmt. Du siehst ihn nur einmal, halte also den Ort zum Speichern bereit.",
                s.str("secret").isNotEmpty(), true, null) { startActivity(Intent(this, SecretActivity::class.java)) }
            6 -> perm(p, "Nutzungsdaten", "Für die Statistik: Handyzeit nach 22:00. Alles bleibt auf diesem Handy.", Usage.allowed(this), false, null) { Perm.openUsage(this) }
            7 -> perm(p, "Erinnerung", "Eine Nachricht vor der Sperre.", Perm.notify(this), false, null) { Perm.askNotify(this) }
            8 -> perm(p, "Akku", "Damit Android den Riegel nachts nicht schlafen legt.", Perm.battery(this), false, null) { Perm.askBattery(this) }
            else -> {
                s.put("ready", true)
                s.put("since", Engine.ms())
                // War die Sperrzeit heute schon vorbei, bleibt noch eine Stunde
                s.put("grace", Engine.ms() + 60 * 60_000L)
                s.put("lastNight", Rules.nightOf(Engine.now(), Engine.active(this)).minusDays(1).toString())
                Engine.changed(this)
                startActivity(Intent(this, MainActivity::class.java)); finish(); return
            }
        }
        show(p)
    }

    private fun perm(p: LinearLayout, title: String, text: String, ok: Boolean, must: Boolean, extra: Pair<String, () -> Unit>?, go: () -> Unit) {
        p.put(big(title, 56f), 8)
        p.put(txt(text, 17f, P.soft), 12)
        p.gap()
        if (ok) {
            p.put(txt("Erledigt.", 17f, P.brass, true), 32)
            p.put(button("Weiter") { next() }, 14)
        } else {
            p.put(button(if (title == "Schlüssel") "Koppeln" else if (title == "Notfallschlüssel") "Anzeigen" else "Erlauben") { go() }, 32)
            if (extra != null) p.put(button(extra.first, false) { extra.second() }, 10)
            if (!must) p.put(button("Später", false) { next() }, 10)
        }
    }
}
