package app.riegel

import android.app.Activity
import android.app.TimePickerDialog
import android.widget.LinearLayout

/** Die Sperrzeiten, beim Einrichten und im Bereich «Zeiten» gleich. */
object TimesForm {
    fun add(a: Activity, p: LinearLayout, open: Boolean, soft: Boolean, edit: (Map<String, String>) -> Unit) = with(a) {
        val t = Engine.target(this)
        val b = Engine.active(this)
        val ready = Store(this).ready
        fun time(name: String, k: String, from: Int, to: Int, on: Boolean = open) =
            item(name, Rules.hm(t.i(k)), ready && t.s(k) != b.s(k), on) { pickTime(a, name, t.i(k)) { m ->
                // Abendzeiten vor Mitternacht als negative Minuten
                val v = if (k == "latest" && m >= 720) m - 1440 else m
                if (v in from..to) edit(mapOf(k to "$v")) else toast("Möglich ist ${Rules.hm(from)} bis ${Rules.hm(to)}.")
            } }
        fun num(name: String, k: String, opts: List<Int>, on: Boolean = open, show: (Int) -> String) =
            item(name, show(t.i(k)), ready && t.s(k) != b.s(k), on) { pick(a, name, opts.map(show), opts.indexOf(t.i(k))) { edit(mapOf(k to "${opts[it]}")) } }
        p.put(section("Sperre"), 28)
        p.put(group(
            num("Vor dem Wecker", "sleep", (12..22).map { it * 30 }) { Rules.hours(it) },
            time("Spätestens zu", "latest", -240, 180),
            time("Offen ab", "end", 240, 719),
        ), 10)
        p.put(section("Welche Wecker zählen"), 28)
        p.put(group(time("Ab", "alarmFrom", 0, t.i("alarmTo")), time("Bis", "alarmTo", t.i("alarmFrom"), 1439)), 10)
        p.put(section("Joker"), 28)
        p.put(group(
            num("Pro Woche", "jokers", listOf(0, 1, 2, 3, 4)) { "$it" },
            time("Einlösbar bis", "jokerUntil", 720, 1439),
            time("Mit Joker zu um", "jokerLock", 0, 239),
        ), 10)
        p.put(section("In der Nacht"), 28)
        p.put(group(num("Guthaben", "unlock", listOf(5, 10, 15, 20, 30, 45), soft) { "$it Minuten" }), 10)
        p.put(section("Morgen an freien Tagen"), 28)
        p.put(group(
            time("Frei ohne Wecker bis", "free", t.i("alarmFrom"), 719, soft),
            num("Timer", "wait", listOf(5, 10, 15, 20, 30, 45, 60), soft) { "$it Minuten" },
            time("Spätestens offen", "cap", t.i("end") + 30, 1080, soft),
        ), 10)
    }

    private fun pickTime(a: Activity, title: String, min: Int, done: (Int) -> Unit) {
        val m = Math.floorMod(min, 1440)
        TimePickerDialog(a, R.style.Time_Riegel, { _, h, mm -> done(h * 60 + mm) }, m / 60, m % 60, true).apply { setTitle(title) }.show()
    }

    fun pick(a: Activity, title: String, names: List<String>, sel: Int, done: (Int) -> Unit) {
        a.dialog().setTitle(title).setSingleChoiceItems(names.toTypedArray(), sel) { d, i -> d.dismiss(); done(i) }.setNegativeButton("Abbrechen", null).show()
    }
}
